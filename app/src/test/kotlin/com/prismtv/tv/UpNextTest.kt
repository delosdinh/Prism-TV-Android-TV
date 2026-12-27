package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.play.Segments
import com.prismtv.tv.player.PlayerButton
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SampleSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTest {
    private class Video : Engine {
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        var playing = false
        var shape: Engine.Shape? = null
        val calls = mutableListOf<String>()
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            positionMs = startMs
            durationMs = 2_700_000
            shape?.let { listener?.videoShape(it) }
            playing = true
            listener?.state(playing = true, buffering = false, ended = false)
        }
        override fun play() {
            calls += "play"
            playing = true
            listener?.state(true, false, false)
        }
        override fun pause() {
            calls += "pause"
            playing = false
            listener?.state(false, false, false)
        }
        override fun seekTo(ms: Long) {
            positionMs = ms
        }
        override fun stop() {
            playing = false
        }
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }

    private var now = 1_000_000L
    private val video = Video()
    private val settings = mutableMapOf("upnext_when" to "credits", "upnext_percent" to "95", "upnext_seconds" to "20", "autoplay_next" to "true")
    private val played = mutableListOf<PlayItem>()
    private val show = SampleFeed.title(1).copy(imdb = "tt0000001")
    private val episode = PlayItem(show, 1, 4, "Four")
    private val next = PlayItem(show, 1, 5, "Five")
    private var closed = 0
    private val store = SettingsStore(MemoryBackend())
    private val keep = Keep({ store[it] }, { id, v -> store[id] = v })
    private val progress = Progress(keep, Accounts(object : com.prismtv.core.net.Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }, keep))
    private val model = PlayerModel(
        worker, engine = { video }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = { closed++ },
        clock = { now }, setting = { settings[it].orEmpty() }, nextEpisode = { if (it == episode) next else null },
        playNext = { played += it },
        segmentsOf = { _, _ -> segments },
    )
    // none known unless a test says so: Up Next then comes at the percentage
    private var segments: Map<String, List<Segments.Span>> = emptyMap()
    private val introAndCredits = mapOf("intro" to listOf(Segments.Span(60.0, 120.0)), "credits" to listOf(Segments.Span(2600.0, null)))

    @Test
    fun theCardComesUpNearTheEndAndCountsDownToTheNextEpisode() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_500_000
        model.tick()
        assertNull(model.upNext)
        // 95 % watched (no credits known): the card, counting down 20 s
        video.positionMs = 2_570_000
        model.tick()
        assertEquals(next, model.upNext!!.next)
        assertEquals("Next episode in 20", model.upNextLine)
        now += 12_000
        assertEquals("Next episode in 8", model.upNextLine)
        now += 8_000
        model.tick()
        assertNull(model.upNext)
        assertEquals(listOf(next), played)
        // the player didn't close to the page it came from: the next episode takes its place
        assertEquals(0, closed)
    }

    @Test
    fun keepWatchingPutsTheCardAwayAndPlayNowPlaysAtOnce() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        assertNotNull(model.upNext)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertNull(model.upNext)
        now += 30_000
        model.tick()
        assertEquals(emptyList<PlayItem>(), played)
        // a film never asks; nor does a second card come for the same episode
        model.start(episode.copy(season = null, episode = null), SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_690_000
        model.tick()
        assertNull(model.upNext)
    }

    @Test
    fun withoutAutoplayTheCardSaysUpNextAndGoes() {
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        assertEquals("Up next", model.upNextLine)
        model.onKey(Nav.OK)
        assertEquals(listOf(next), played)
    }

    /** The video runs to its end at [atMs]. */
    private fun ends(atMs: Long) {
        video.positionMs = atMs
        video.playing = false
        video.listener?.state(playing = false, buffering = false, ended = true)
    }

    @Test
    fun theEpisodeRunningOutUnderTheCardPlaysTheNextOneAtOnce() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        assertNotNull(model.upNext)
        ends(2_700_000)
        assertEquals(listOf(next), played)
        assertEquals(0, closed)
    }

    @Test
    fun withoutAutoplayTheCardStaysAfterTheEndSayingNotNow() {
        // (0.99.122) the card used to go with the player as the file ended under it
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        assertEquals("Keep Watching", model.upNext!!.keep)
        ends(2_700_000)
        assertEquals(true, model.afterEnd)
        assertEquals("Not Now", model.upNext!!.keep)
        assertEquals(false, model.controls)
        assertEquals(0, closed)
        // the rest of its time, then it goes and the player with it
        now += 20_000
        model.tick()
        assertNull(model.upNext)
        assertEquals(1, closed)
        assertEquals(emptyList<PlayItem>(), played)
    }

    @Test
    fun notNowAfterTheEndLeavesAndPlayNowPlays() {
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        ends(2_700_000)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertEquals(1, closed)
        assertNull(model.item)
        // again, Play Now this time
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        ends(2_700_000)
        model.onKey(Nav.OK)
        assertEquals(listOf(next), played)
    }

    @Test
    fun anEpisodeThatEndsBeforeItsCardGetsOneAfterTheEnd() {
        // a source shorter than it was said to be: the card's moment (99 %) never came
        settings["upnext_percent"] = "99"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_500_000
        model.tick()
        assertNull(model.upNext)
        ends(2_640_000)
        val card = model.upNext!!
        assertEquals(next, card.next)
        assertEquals(true, card.ended)
        assertEquals("Next episode in 10", model.upNextLine)
        assertEquals(0, closed)
        now += 10_000
        model.tick()
        assertEquals(listOf(next), played)
    }

    @Test
    fun aStreamBrokenOffEarlyOrALastEpisodeJustCloses() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 1_000_000
        model.tick()
        ends(1_200_000)
        assertNull(model.upNext)
        assertEquals(false, model.afterEnd)
        assertEquals(1, closed)
        // no episode after it
        val last = PlayItem(show, 1, 9, "Nine")
        model.start(last, SampleSources.sources(), 0, fallBack = false)
        ends(2_700_000)
        assertNull(model.upNext)
        assertEquals(2, closed)
    }

    @Test
    fun theSkipButtonJumpsOverTheIntroAndTheCreditsBringUpNext() {
        segments = introAndCredits
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 70_000
        model.tick()
        assertEquals("Skip Intro", model.skip!!.label)
        model.onKey(Nav.OK)
        assertNull(model.skip)
        assertEquals(120_000L, video.positionMs)
        // offered once: back into the intro, no button
        video.positionMs = 80_000
        model.tick()
        assertNull(model.skip)
        // the credits are known: Up Next comes at them, not at 95 %
        video.positionMs = 2_590_000
        model.tick()
        assertNull(model.upNext)
        video.positionMs = 2_601_000
        model.tick()
        assertNotNull(model.upNext)
        assertEquals("Next episode in 20", model.upNextLine)
    }

    @Test
    fun skipAutomaticallyJumpsWithoutAButton() {
        settings["skip_mode"] = "auto"
        segments = introAndCredits
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 61_000
        model.tick()
        assertNull(model.skip)
        assertEquals(120_000L, video.positionMs)
    }

    @Test
    fun theNextButtonPlaysTheNextEpisodeOnceItIsKnown() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        assertEquals(next, model.nextUp)
        model.onKey(Nav.UP)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.RIGHT)
        assertEquals(PlayerButton.SKIP, model.buttons[model.buttonAt])
        assertEquals("Next episode", model.hint)
        model.onKey(Nav.OK)
        assertEquals(listOf(next), played)
    }

    @Test
    fun theVideoWaitsWhileTheTvSwitchesItsMode() {
        val asked = mutableListOf<Engine.Shape?>()
        val m = PlayerModel(
            worker, engine = { video }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
            clock = { now }, screen = { asked += it; it != null }, screenWould = { true },
        )
        video.shape = Engine.Shape(23.976f, 1920, 1080)
        m.start(episode, SampleSources.sources(), 0, fallBack = false)
        assertEquals(listOf<Engine.Shape?>(Engine.Shape(23.976f, 1920, 1080)), asked)
        // paused for the switch, then on by itself
        assertEquals(listOf("pause", "play"), video.calls)
        m.stopAndClose()
        // the video ended: the TV may go back
        assertNull(asked.last())
    }

    @Test
    fun theTvTakesTheModeFromTheHeaderBeforeTheVideoOpens() {
        val order = mutableListOf<String>()
        var tvOn: Engine.Shape? = null
        val probed = object : Engine by video {
            override var listener: Engine.Listener?
                get() = video.listener
                set(v) { video.listener = v }
            override fun probeShape(url: String, headers: Map<String, String>): Engine.Shape? {
                order += "probe"
                return Engine.Shape(23.976f, 3840, 2160)
            }
            override fun open(url: String, headers: Map<String, String>, startMs: Long) {
                order += "open"
                video.open(url, headers, startMs)
            }
        }
        val m = PlayerModel(
            worker, engine = { probed }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
            clock = { now }, preflight = { true },
            screen = { s -> if (s != null) { order += "tv ${s.fps}"; tvOn = s }; s != null },
            screenWould = { s -> tvOn?.fps != s.fps },
        )
        // the format says the same rate as the header: no second switch, no pause
        video.shape = Engine.Shape(23.976f, 3840, 2160)
        m.start(episode, SampleSources.sources(), 0, fallBack = false)
        assertEquals(listOf("probe", "tv 23.976", "open"), order)
        assertEquals(emptyList<String>(), video.calls)
        assertTrue(m.playing)
    }

    @Test
    fun anAccountsPlaceOpensAtOnceWhenTheHeaderSaysTheLength() {
        val opened = mutableListOf<Long>()
        val seeks = mutableListOf<Long>()
        val probed = object : Engine by video {
            override var listener: Engine.Listener?
                get() = video.listener
                set(v) { video.listener = v }
            override fun probeShape(url: String, headers: Map<String, String>): Engine.Shape? = Engine.Shape(23.976f, 3840, 2160)
            override fun probedLengthMs(url: String): Long = 2_700_000
            override fun open(url: String, headers: Map<String, String>, startMs: Long) {
                opened += startMs
                video.open(url, headers, startMs)
            }
            override fun seekTo(ms: Long) {
                seeks += ms
                video.seekTo(ms)
            }
        }
        val m = PlayerModel(
            worker, engine = { probed }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
            clock = { now }, preflight = { true }, screen = { s -> s != null }, screenWould = { false },
        )
        // the account says 40 % (a Continue Watching card), nothing kept on this box
        m.start(episode.copy(resumePercent = 40.0), SampleSources.sources(), 0, fallBack = false)
        assertEquals(listOf(1_080_000L), opened)
        // opened there, not at the start and moved once it played
        assertEquals(emptyList<Long>(), seeks)
        assertTrue(m.playing)
    }

    @Test
    fun aDolbyVisionVideoTakesTheTvModeBeforeItOpens() {
        val order = mutableListOf<String>()
        val probed = object : Engine by video {
            override var listener: Engine.Listener?
                get() = video.listener
                set(v) { video.listener = v }
            override fun probeShape(url: String, headers: Map<String, String>): Engine.Shape? {
                order += "probe"
                return Engine.Shape(23.976f, 3840, 2076)
            }
            override fun open(url: String, headers: Map<String, String>, startMs: Long) {
                order += "open"
                video.open(url, headers, startMs)
            }
        }
        val m = PlayerModel(
            worker, engine = { probed }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
            clock = { now }, preflight = { true },
            screen = { s -> if (s != null) order += "tv ${s.fps}"; s != null }, screenWould = { true },
        )
        val dv = SampleSources.sources().first { it.dv }
        m.start(episode, listOf(dv), 0, fallBack = false)
        // the TV takes the rate before the Dolby Vision decoder is made (an Amlogic box sets its colour as it starts)
        assertEquals(listOf("probe", "tv 23.976", "open"), order)
        assertTrue(m.playing)
    }

    @Test
    fun theGlassPanelHasItsOwnRowWithTheBarAbove() {
        settings["osd_layout"] = "panel"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        model.onKey(Nav.UP)
        // (Episodes only when the player has the seasons bar and an episode of a show from TMDb plays)
        assertEquals(PlayerModel.PANEL_ORDER - PlayerButton.EPISODES, model.buttons)
        assertEquals(PlayerButton.PLAY, model.buttons[model.buttonAt])
        // Stop is three presses right of Play, as on the floating row
        repeat(3) { model.onKey(Nav.RIGHT) }
        assertEquals(PlayerButton.STOP, model.buttons[model.buttonAt])
        // the bar is above the panel's row: Up to it, Down back
        model.onKey(Nav.UP)
        assertEquals(true, model.onBar)
        model.onKey(Nav.DOWN)
        assertEquals(false, model.onBar)
        assertEquals(listOf("4K", "DOLBY VISION", "ATMOS"), PlayerModel.chipsOf("3840×2160 · Dolby Vision profile 8 · DD+ Atmos 7.1"))
        // Stream info names the codec underneath and the profile's picture (25 Dec 2026): "8.1" is not a sound
        assertEquals(listOf("4K", "DOLBY VISION", "7.1"), PlayerModel.chipsOf("3840×2160 · HEVC · Dolby Vision profile 8.1 · TrueHD 7.1"))
        assertEquals(listOf("4K", "DOLBY VISION"), PlayerModel.chipsOf("3840×2160 · AV1 · Dolby Vision profile 10.1 · AAC 2.0"))
        assertEquals(listOf("1080p", "HDR10", "5.1"), PlayerModel.chipsOf("1920×800 · Dolby Vision profile 7, played as HDR10 · DTS-HD 5.1"))
    }

    /** A player whose server sends nothing ([loads]: or sends a little more with every second of the clock). */
    private inner class Silent(val loads: Boolean = false) : Engine {
        val opened = mutableListOf<String>()
        private var openedAt = 0L
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override val durationMs = 0L
        /** What the loading page said at each look (set [page] to read it). */
        val pages = mutableListOf<String>()
        var page: () -> String = { "" }
        override val bufferedMs: Long get() {
            pages += page()
            return if (loads) (now - openedAt) / 10 else 0L
        }
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            opened += url
            openedAt = now
        }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
    }

    /** Its waits move the clock, as real ones do. */
    private val ticking = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) {
            now += ms
        }
    }

    @Test
    fun aSourceWhoseServerSendsNothingIsNotLeftOnStarting() {
        val silent = Silent()
        val said = mutableListOf<String>()
        var backToTheList = -1L
        val began = now
        val m = PlayerModel(
            ticking, engine = { silent }, progress = { progress }, say = { said += it },
            failed = { _, _, _ -> backToTheList = now - began }, close = {}, clock = { now },
        )
        m.start(episode, SampleSources.sources(), 0, fallBack = false)
        // 45 s with nothing loaded: the sources come back, with a word on why
        assertEquals(45_000L, backToTheList)
        assertTrue(said.last(), said.last().startsWith("That source didn’t start"))
        assertEquals(1, silent.opened.size)
    }

    @Test
    fun withPlayTheFirstSourceTheNextOneIsTried() {
        val silent = Silent()
        var gaveUp = false
        val m = PlayerModel(
            ticking, engine = { silent }, progress = { progress }, say = {},
            failed = { _, _, _ -> gaveUp = true }, close = {}, clock = { now },
        )
        m.start(episode, SampleSources.sources(), 0, fallBack = true)
        // the first and two more (the add-on's rule), then the list
        assertEquals(3, silent.opened.size)
        assertTrue(gaveUp)
    }

    @Test
    fun aSlowServerThatKeepsSendingIsGivenLonger() {
        val slow = Silent(loads = true)
        var after = -1L
        val began = now
        val m = PlayerModel(
            ticking, engine = { slow }, progress = { progress }, say = {},
            failed = { _, _, _ -> after = now - began }, close = {}, clock = { now },
        )
        slow.page = { m.status }
        m.start(episode, SampleSources.sources(), 0, fallBack = false)
        // "Starting…" at the first look, then a word that the server is slow
        assertEquals("Starting…", slow.pages.first())
        assertEquals("Still starting… the server is slow to send the video", slow.pages.last())
        // still loading at 45 s: it waits on, up to two minutes in all
        assertEquals(120_000L, after)
    }
}
