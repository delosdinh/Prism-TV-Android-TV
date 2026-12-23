package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.ServerRef
import com.prismtv.core.browse.Title
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.sources.Sources
import com.prismtv.core.stremio.Stream
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.player.PlayerButton
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Servers hub card plays the server's file from the server's place, and the place goes back to the server only. */
class ServerPlayTest {
    private class Video : Engine {
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        var opened: Triple<String, Map<String, String>, Long>? = null
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            opened = Triple(url, headers, startMs)
            positionMs = startMs
            durationMs = 6_000_000
            listener?.state(playing = true, buffering = false, ended = false)
        }
        override fun play() = listener?.state(true, false, false) ?: Unit
        override fun pause() = listener?.state(false, false, false) ?: Unit
        override fun seekTo(ms: Long) {
            positionMs = ms
        }
        override fun stop() = Unit
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }

    private var now = 1_000_000L
    private val video = Video()
    private val store = SettingsStore(MemoryBackend())
    private val keep = Keep({ store[it] }, { id, v -> store[id] = v })
    private val progress = Progress(keep, Accounts(object : com.prismtv.core.net.Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }, keep))
    private val told = mutableListOf<Pair<String, Long>>()
    private var asked = 0
    private val model = PlayerModel(
        worker, engine = { video }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
        clock = { now }, nextEpisode = { asked++; null }, subtitlesFor = { asked++; emptyList() },
        toServer = { _, what, at, _, _ -> told += what to at },
    )

    private val film = Title(Kind.MOVIE, title = "A Film", server = ServerRef("jellyfin", "m1"))
    private val episode = Title(Kind.EPISODE, title = "A Show", season = 2, episode = 3, server = ServerRef("plex", "77", "Ep"))
    private val source = Sources.describe(Stream("http://srv/Videos/m1/stream.mkv?static=true", mapOf("Authorization" to "x"), "Jellyfin", "", "", "", 0, "Jellyfin"), 0)

    @Test
    fun itStartsAtTheServersPlaceAndTellsTheServerAsItPlays() {
        model.start(PlayItem(film, startAtMs = 90_000), listOf(source), 0, fallBack = false)
        assertEquals(90_000L, video.opened!!.third)
        assertEquals(mapOf("Authorization" to "x"), video.opened!!.second)
        assertEquals("start" to 90_000L, told.single())
        // every ten seconds while it plays
        video.positionMs = 95_000
        now += 5_000
        model.tick()
        assertEquals(1, told.size)
        now += 6_000
        model.tick()
        assertEquals("progress" to 95_000L, told.last())
        video.pause()
        assertEquals("pause", told.last().first)
        model.stopAndClose()
        assertEquals("stop", told.last().first)
        // nothing kept on this box, nothing asked of the add-ons, no Up Next for a server's file
        assertEquals(0L, progress.resumeAt(PlayItem(film).playing))
        assertEquals(0, asked)
    }

    @Test
    fun fromTheBeginningStartsAtNoughtAndTheEndTellsTheWholeLength() {
        model.start(PlayItem(episode, 2, 3, "Ep", fromStart = true, startAtMs = 0), listOf(source), 0, fallBack = false)
        assertEquals(0L, video.opened!!.third)
        assertEquals("S2 E3  ·  Ep", model.item!!.line)
        video.positionMs = 5_990_000
        video.listener!!.state(playing = false, buffering = false, ended = true)
        assertEquals("stop" to 6_000_000L, told.last())
        assertNull(model.item)
    }

    @Test
    fun aServersFileHasNoStreamsOrPartyButton() {
        model.start(PlayItem(film), listOf(source), 0, fallBack = false)
        assertFalse(PlayerButton.STREAMS in model.buttons)
        assertFalse(PlayerButton.PARTY in model.buttons)
        assertTrue(PlayerButton.SUBTITLES in model.buttons)
    }
}
