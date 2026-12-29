package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.AddonSubtitles
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.player.PlayerButton
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SampleSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Subtitles › More from my add-ons while a video plays (the add-on's subtitles.py list). */
class PlayerSubtitlesTest {
    private class Video : Engine {
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        val added = mutableListOf<Engine.OutsideSubtitle>()
        var refuse = false
        override val subtitleTracks get() = listOf(Engine.Track("0:0", "English", false)) + added.mapIndexed { i, a -> Engine.Track("x$i", a.label, true) }
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            positionMs = startMs
            durationMs = 6_000_000
            listener?.state(playing = true, buffering = false, ended = false)
        }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(ms: Long) {
            positionMs = ms
        }
        override fun stop() = Unit
        var lent: String? = null
        override fun lendSubtitles(id: String): Boolean {
            lent = id
            return true
        }
        override fun takeBackSubtitles() {
            lent = null
        }
        override fun addSubtitleNow(sub: Engine.OutsideSubtitle): Boolean {
            if (refuse) return false
            added += sub
            return true
        }
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }

    private val video = Video()
    private val said = mutableListOf<String>()
    private val store = SettingsStore(MemoryBackend())
    private val keep = Keep({ store[it] }, { id, v -> store[id] = v })
    private val progress = Progress(keep, Accounts(object : com.prismtv.core.net.Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }, keep))
    private var offers = listOf(
        Engine.OutsideSubtitle("u1", "en", "English · Subs one"),
        Engine.OutsideSubtitle("u2", "fr", "French · Subs one"),
    )
    private val asked = mutableListOf<String>()
    private var muted = false
    private val model = PlayerModel(
        worker, engine = { video }, progress = { progress }, say = { said += it }, failed = { _, _, _ -> }, close = {},
        subtitleOffers = { offers },
        setting = { if (it == "subs_auto") store[it] else "" },
        soundOff = { muted },
        fetchSubtitle = { o -> asked += o.url; if (o.url == "bad") null else o.copy(text = "1\n00:00:01,000 --> 00:00:02,000\nHi\n") },
    )

    private fun openSubtitles() {
        model.onKey(Nav.UP)
        while (model.buttons[model.buttonAt] != PlayerButton.SUBTITLES) model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
    }

    @Test
    fun moreListsTheOffersAndOkAddsOneWhileItPlays() {
        model.start(SampleSources.item, SampleSources.sources(), 0, fallBack = false)
        openSubtitles()
        assertEquals("More from my add-ons…", model.menu!!.tracks.last().name)
        // OK on More: the offers, each downloaded only when chosen
        repeat(2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.OK)
        assertEquals("Subtitles from your add-ons", model.menu!!.title)
        assertEquals(listOf("English · Subs one", "French · Subs one"), model.menu!!.tracks.map { it.name })
        assertEquals(emptyList<String>(), asked)
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
        assertNull(model.menu)
        assertEquals(listOf("u2"), asked)
        assertEquals("fr", video.added.single().language)
        assertTrue(video.added.single().text!!.contains("Hi"))
        assertEquals("Subtitles: French · Subs one", said.last())
    }

    @Test
    fun theyComeOnByThemselvesAfterSkippingBackAndWhileMuted() {
        model.start(SampleSources.item, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 600_000
        model.tick()
        assertNull(video.lent)
        // Left: ten seconds back, and what was said there is read as it is heard again
        model.onKey(Nav.LEFT)
        assertEquals(590_000L, video.positionMs)
        assertEquals("0:0", video.lent)
        video.positionMs = 601_000
        model.tick()
        assertNull(video.lent)
        // on, Right doesn't bring them; muted does, until the sound is back
        model.onKey(Nav.RIGHT)
        model.tick()
        assertNull(video.lent)
        muted = true
        model.tick()
        assertEquals("0:0", video.lent)
        muted = false
        model.tick()
        assertNull(video.lent)
        // Settings › Playback › Subtitles by themselves, off: read as the next video starts
        store["subs_auto"] = "off"
        model.start(SampleSources.item, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 600_000
        muted = true
        model.onKey(Nav.LEFT)
        model.tick()
        assertNull(video.lent)
    }

    @Test
    fun noOffersOrAFailedDownloadSaySo() {
        model.start(SampleSources.item, SampleSources.sources(), 0, fallBack = false)
        offers = emptyList()
        openSubtitles()
        repeat(2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.OK)
        assertEquals("None of your add-ons has subtitles for this.", said.last())
        assertNull(model.menu)
        // a link that isn't a subtitle, then a video that can't take one
        offers = listOf(Engine.OutsideSubtitle("bad", "en", "English · Broken"), Engine.OutsideSubtitle("u3", "en", "English · Fine"))
        openSubtitles()
        repeat(2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.OK)
        model.onKey(Nav.OK)
        assertEquals("That subtitle couldn’t be downloaded: try another.", said.last())
        video.refuse = true
        openSubtitles()
        repeat(2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.OK)
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
        assertEquals("Subtitles can’t be added to this video.", said.last())
    }

    @Test
    fun untrackedPlaysAndTitlesWithoutAnImdbIdHaveNoMore() {
        val live = PlayItem(SampleFeed.title(2).copy(imdb = ""))
        model.start(live, SampleSources.sources(), 0, fallBack = false)
        openSubtitles()
        assertEquals(listOf("Off", "English"), model.menu!!.tracks.map { it.name })
    }

    @Test
    fun theListPutsMyLanguagesFirstThenTheRestByName() {
        val o = listOf(
            AddonSubtitles.Offer("a", "fr", "One"), AddonSubtitles.Offer("b", "en", "One"), AddonSubtitles.Offer("c", "de", "Two"),
            AddonSubtitles.Offer("b", "en", "One"), AddonSubtitles.Offer("d", "vi", "Two"), AddonSubtitles.Offer("e", "en", "Two"),
        )
        // yours in your order (each link once), then French before German
        assertEquals(listOf("d", "b", "e", "a", "c"), AddonSubtitles.listed(o, listOf("vi", "en")).map { it.url })
        assertEquals(2, AddonSubtitles.listed(o, emptyList(), max = 2).size)
    }
}
