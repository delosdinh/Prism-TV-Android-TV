package com.prismtv.tv

import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.core.stremio.Stream
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A source whose server sends another episode's file (Trung, 29 Dec 2026: "several sources is playing a different
 * episodes (usually the same episode)"): passed over, or back to the list with it tagged.
 */
class NextEpisodeSourceTest {
    /** Plays at once; [files] says which file each link leads to, known once it is opened. */
    private class Video(val files: Map<String, String>) : Engine {
        val opened = mutableListOf<String>()
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        override fun fileName(url: String): String = if (url in opened) files[url].orEmpty() else ""
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            opened += url
            positionMs = startMs
            durationMs = 2_700_000
            listener?.state(playing = true, buffering = false, ended = false)
        }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }
    private val store = SettingsStore(MemoryBackend())
    private val keep = Keep({ store[it] }, { id, v -> store[id] = v })
    private val progress = Progress(keep, Accounts(object : com.prismtv.core.net.Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }, keep))

    private val episode = PlayItem(SampleFeed.title(1).copy(imdb = "tt0000001"), 2, 5, "Five")
    private fun url(n: Int) = "https://a.invalid/play/$n"
    private fun list(n: Int) = (1..n).map { Sources.describe(Stream(url(it), emptyMap(), "[TB+] One", "1080p WEB-DL pack", "", "", 2_000_000_000, "One"), it) }

    private val said = mutableListOf<String>()
    private val kept = mutableListOf<Source>()
    private val wrong = mutableListOf<Source>()
    private var back: Triple<PlayItem, List<Source>, Source>? = null

    private fun model(v: Video) = PlayerModel(
        worker, engine = { v }, progress = { progress }, say = { said += it }, failed = { p, l, s -> back = Triple(p, l, s) }, close = {},
        played = { _, s -> kept += s }, otherEpisode = { _, s -> wrong += s },
    )

    @Test
    fun theNextSourceIsTriedUntilOneSendsTheEpisode() {
        // two packs hand over their largest file, the season's first episode; the third has the right one
        val v = Video((1..2).associate { url(it) to "Show.S01E01.1080p.mkv" } + (url(3) to "Show.S02E05.1080p.mkv"))
        val m = model(v)
        m.start(episode, list(5), 0, fallBack = true)
        assertEquals((1..3).map(::url), v.opened)
        assertEquals(url(3), m.source?.stream?.url)
        assertEquals("", m.status)
        assertEquals("That source holds S01E01, not this episode. Trying the next one…", said.first())
        assertEquals(2, wrong.size)
        // only the one that played is kept for the next episode
        assertEquals(listOf(url(3)), kept.map { it.stream.url })
        assertEquals(listOf("S01E01", "S01E01", "", "", ""), m.sourceRows.map { it.otherEpisode })
    }

    @Test
    fun threeWrongOnesBringTheList() {
        val v = Video((1..5).associate { url(it) to "Show.S01E01.1080p.mkv" })
        val m = model(v)
        m.start(episode, list(5), 0, fallBack = true)
        assertEquals((1..3).map(::url), v.opened)
        assertNull(m.item)
        assertEquals(3, back!!.second.count { it.holdsOther })
        assertEquals("That source holds S01E01, not this episode. Choose another source.", said.last())
    }

    @Test
    fun oneChosenInTheListComesBackThereTaggedAndPlaysWhenChosenAgain() {
        val v = Video(mapOf(url(1) to "Show.S01E01.1080p.mkv"))
        val m = model(v)
        m.start(episode, list(3), 0, fallBack = false)
        assertNull(m.item)
        assertEquals(listOf("That source holds S01E01, not this episode. Choose another source."), said)
        val (p, l, s) = back!!
        assertEquals(episode, p)
        assertTrue(s.holdsOther && s in l)
        // chosen again all the same: it plays
        m.start(episode, l, 0, fallBack = false)
        assertEquals(episode, m.item)
        assertEquals("", m.status)
    }

    @Test
    fun theRightFileANamelessOneAndAnimePlayAsBefore() {
        for (name in listOf("Show.S02E05.mkv", "Show.S02E04E05.mkv", "movie.mkv", "")) {
            val v = Video(mapOf(url(1) to name))
            val m = model(v)
            m.start(episode, list(2), 0, fallBack = true)
            assertEquals(name, listOf(url(1)), v.opened)
        }
        val anime = episode.copy(title = episode.title.copy(language = "ja", genres = listOf("Animation")))
        val v = Video(mapOf(url(1) to "Show.S01E30.mkv"))
        model(v).start(anime, list(2), 0, fallBack = true)
        assertEquals(listOf(url(1)), v.opened)
    }
}
