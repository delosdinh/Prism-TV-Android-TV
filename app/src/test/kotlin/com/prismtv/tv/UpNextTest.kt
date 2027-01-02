package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.play.Segments
import com.prismtv.tv.player.EndArea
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
        var chapterStarts: List<Long> = emptyList()
        var chapterTitles: List<String> = emptyList()
        override val chapters: List<Long> get() = chapterStarts
        override val chapterNames: List<String> get() = chapterTitles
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
    private val film = PlayItem(SampleFeed.title(2).copy(imdb = "tt0000002"))
    private val more = (3..5).map { SampleFeed.title(it) }
    private val picked = mutableListOf<Pair<com.prismtv.core.browse.Title, Boolean>>()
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
        moreLike = { if (it == film) more else emptyList() },
        endPick = { t, playIt -> picked += t to playIt },
        creditsLine = { lines[it].orEmpty() },
        creditsLearnt = { show, line -> lines[show] = line },
    )
    // the shows' learnt credits lengths (CreditsGuess), as the box keeps them
    private val lines = mutableMapOf<String, String>()
    // none known unless a test says so: Up Next then comes at the percentage
    private var segments: Map<String, List<Segments.Span>> = emptyMap()
    private val introAndCredits = mapOf("intro" to listOf(Segments.Span(60.0, 120.0)), "credits" to listOf(Segments.Span(2600.0, null)))

    @Test
    fun theEndScreenWaitsForTheControlsAndThePauseToGo() {
        // (the Kodi add-on's 0.99.146) it comes once they are gone, rather than closing them under his hands
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_570_000
        model.tick()
        assertNull(model.endScreen)          // the controls the start brought up are still there
        now += PlayerModel.CONTROLS_MS
        model.onKey(Nav.PLAY_PAUSE)
        assertEquals(false, model.playing)
        model.tick()
        assertNull(model.endScreen)          // paused: the controls stay
        model.onKey(Nav.PLAY_PAUSE)
        model.tick()
        assertNull(model.endScreen)
        now += PlayerModel.CONTROLS_MS
        model.tick()
        assertEquals("Next Episode in 20", model.endScreen!!.nextLabel(now))
    }

    @Test
    fun theEndScreenComesNearTheEndAndCountsDownToTheNextEpisode() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_500_000
        model.tick()
        assertNull(model.endScreen)
        // 95 % watched (no credits known): the end screen, the video in the corner, counting down 20 s
        video.positionMs = 2_570_000
        model.tick()
        val card = model.endScreen!!
        assertEquals(next, card.next)
        assertEquals(EndArea.TOP, card.area)
        assertEquals("Next Episode in 20", card.nextLabel(now))
        assertEquals(false, model.controls)
        now += 12_000
        assertEquals("Next Episode in 8", card.nextLabel(now))
        now += 8_000
        model.tick()
        assertNull(model.endScreen)
        assertEquals(listOf(next), played)
        // the player didn't close to the page it came from: the next episode takes its place
        assertEquals(0, closed)
    }

    @Test
    fun watchCreditsPutsTheScreenAwayUntilTheVideoRunsOut() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_600_000
        model.tick()
        assertNotNull(model.endScreen)
        // Right from Next Episode: Watch Credits above the corner (no scenes: alone)
        model.onKey(Nav.RIGHT)
        assertEquals(EndArea.CORNER, model.endScreen!!.area)
        assertEquals("Watch Credits", model.endScreen!!.labels[model.endScreen!!.cornerIndex])
        model.onKey(Nav.OK)
        assertNull(model.endScreen)
        now += 30_000
        model.tick()
        assertNull(model.endScreen)
        assertEquals(emptyList<PlayItem>(), played)
        // the video runs out: the screen comes back, a short countdown, the watched episode's picture in the corner
        ends(2_700_000)
        val back = model.endScreen!!
        assertEquals(true, back.ended)
        assertEquals(false, back.corner)
        assertEquals("Next Episode in 10", back.nextLabel(now))
        now += 10_000
        model.tick()
        assertEquals(listOf(next), played)
        // a title that is neither an episode nor a film never asks
        model.start(episode.copy(season = null, episode = null), SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_690_000
        model.tick()
        assertNull(model.endScreen)
    }

    @Test
    fun withoutAutoplayTheButtonSaysPlayNextEpisode() {
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_600_000
        model.tick()
        assertEquals("Play Next Episode", model.endScreen!!.nextLabel(now))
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
    fun theEpisodeRunningOutUnderTheScreenPlaysTheNextOneAtOnce() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_600_000
        model.tick()
        assertNotNull(model.endScreen)
        ends(2_700_000)
        assertEquals(listOf(next), played)
        assertEquals(0, closed)
    }

    @Test
    fun withoutAutoplayTheScreenStaysAfterTheEndUntilBack() {
        // (0.99.122) the card used to go with the player as the file ended under it
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_600_000
        model.tick()
        assertEquals(true, model.endScreen!!.corner)
        ends(2_700_000)
        assertEquals(true, model.afterEnd)
        assertEquals(true, model.endScreen!!.ended)
        assertEquals(false, model.controls)
        assertEquals(0, closed)
        // no countdown: it stays
        now += 60_000
        model.tick()
        assertNotNull(model.endScreen)
        // Back after the end leaves
        model.onKey(Nav.BACK)
        assertNull(model.endScreen)
        assertEquals(1, closed)
        assertEquals(emptyList<PlayItem>(), played)
    }

    @Test
    fun backAfterTheEndLeavesAndNextEpisodePlays() {
        settings["autoplay_next"] = "false"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        ends(2_700_000)
        model.onKey(Nav.BACK)
        assertEquals(1, closed)
        assertNull(model.item)
        // again, Next Episode this time
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_600_000
        model.tick()
        ends(2_700_000)
        model.onKey(Nav.OK)
        assertEquals(listOf(next), played)
    }

    @Test
    fun anEpisodeThatEndsBeforeItsScreenGetsOneAfterTheEnd() {
        // a source shorter than it was said to be: the screen's moment (99 %) never came
        settings["upnext_percent"] = "99"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_500_000
        model.tick()
        assertNull(model.endScreen)
        ends(2_640_000)
        val card = model.endScreen!!
        assertEquals(next, card.next)
        assertEquals(true, card.ended)
        assertEquals("Next Episode in 10", card.nextLabel(now))
        assertEquals(0, closed)
        now += 10_000
        model.tick()
        assertEquals(listOf(next), played)
    }

    @Test
    fun aStreamBrokenOffEarlyOrALastEpisodeWithNothingLikeItJustCloses() {
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 1_000_000
        model.tick()
        ends(1_200_000)
        assertNull(model.endScreen)
        assertEquals(false, model.afterEnd)
        assertEquals(1, closed)
        // no episode after it, and no title like it
        val last = PlayItem(show, 1, 9, "Nine")
        model.start(last, SampleSources.sources(), 0, fallBack = false)
        ends(2_700_000)
        assertNull(model.endScreen)
        assertEquals(2, closed)
    }

    @Test
    fun theSkipButtonJumpsOverTheIntroAndTheCreditsBringTheEndScreen() {
        segments = introAndCredits
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 70_000
        model.tick()
        assertEquals("Skip Intro", model.skip!!.label)
        model.onKey(Nav.OK)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        assertNull(model.skip)
        assertEquals(120_000L, video.positionMs)
        // offered once: back into the intro, no button
        video.positionMs = 80_000
        model.tick()
        assertNull(model.skip)
        // the credits are known: the end screen comes at them, not at 95 %
        video.positionMs = 2_590_000
        model.tick()
        assertNull(model.endScreen)
        video.positionMs = 2_601_000
        model.tick()
        assertEquals("Next Episode in 20", model.endScreen!!.nextLabel(now))
    }

    @Test
    fun withNoCreditsTimeAChapterNamedForThemBringsTheEndScreen() {
        // (the Kodi add-on's 0.99.143; Trung, 29 Dec 2026: WandaVision 1x03's card came minutes into the credits)
        video.chapterStarts = listOf(0L, 1_200_000L, 2_550_000L)
        video.chapterTitles = listOf("Chapter 1", "Chapter 2", "End Credits")
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_540_000
        model.tick()
        assertNull(model.endScreen)
        video.positionMs = 2_551_000
        model.tick()
        assertEquals("Next Episode in 20", model.endScreen!!.nextLabel(now))
    }

    @Test
    fun anEpisodeWithACreditsTimeTeachesTheShowsCreditsLength() {
        // 1x04 has TheIntroDB's credits at 2600 s of 2700: the show's credits last 100 s
        segments = introAndCredits
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        model.tick()
        assertEquals("1x4=100", lines[show.tmdb.toString()])
    }

    @Test
    fun withNoCreditsTimeTheShowsOwnLengthBringsTheEndScreen() {
        // the box learnt from 1x05 that the show's credits last 100 s; 1x04 has no time: its card comes 100 s before
        // its end, not at 95 %
        lines[show.tmdb.toString()] = "1x5=100"
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_590_000
        model.tick()
        assertNull(model.endScreen)
        video.positionMs = 2_601_000
        model.tick()
        assertNotNull(model.endScreen)
    }

    @Test
    fun nextEpisodeInTheCreditsMarksTheEpisodeWatched() {
        // (Trung's list of 27 Dec 2026) a half-hour show's credits start at 85 %: Next Episode there used to tell the
        // accounts 85 % and keep the place, so the episode stayed in Continue Watching
        segments = mapOf("credits" to listOf(Segments.Span(2295.0, null)))
        val stops = mutableListOf<Double>()
        progress.stopped = { _, pct -> stops += pct }
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        video.positionMs = 2_300_000
        model.tick()
        assertNotNull(model.endScreen)
        model.onKey(Nav.OK)
        assertEquals(listOf(next), played)
        assertEquals(listOf(100.0), stops)
        assertEquals(0L, progress.resumeAt(episode.playing))
        assertTrue(progress.places().none { it.ref.key() == episode.playing.ref!!.key() })
    }

    @Test
    fun stoppedInTheCreditsIsWatchedButBackInTheMiddleIsNot() {
        segments = mapOf("credits" to listOf(Segments.Span(2295.0, null)))
        val stops = mutableListOf<Double>()
        progress.stopped = { _, pct -> stops += pct }
        // Back from the end screen, then Stop while the credits play: watched
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_310_000
        model.tick()
        model.onKey(Nav.BACK)
        model.stopAndClose()
        assertEquals(listOf(100.0), stops)
        // gone back to the middle after the screen came: its place is kept
        model.start(episode, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_310_000
        model.tick()
        model.onKey(Nav.BACK)
        video.positionMs = 1_200_000
        model.tick()
        model.stopAndClose()
        assertEquals(2, stops.size)
        assertTrue(stops[1] < 50.0)
        assertEquals(1_200_000L, progress.resumeAt(episode.playing))
    }

    @Test
    fun aFilmEndsOnMoreLikeThisWithItsScenesAboveTheCorner() {
        // two stretches of credits: a scene between them (mid-credits) and one after the last (post-credits)
        segments = mapOf("credits" to listOf(Segments.Span(2400.0, 2460.0), Segments.Span(2500.0, 2620.0)))
        model.start(film, SampleSources.sources(), 0, fallBack = false)
        now += PlayerModel.CONTROLS_MS     // the controls it brought up are gone (the end screen waits for them)
        // the first stretch of credits: no Skip Credits, the end screen instead
        video.positionMs = 2_401_000
        model.tick()
        assertNull(model.skip)
        val card = model.endScreen!!
        assertEquals(null, card.next)
        assertEquals(more, card.more)
        assertEquals(listOf("Watch Credits", "Mid-Credits", "Post-Credits"), card.labels)
        assertEquals(listOf(listOf(0), listOf(1, 2)), card.rows)
        // More Like This has the focus; Up goes to Play, Right to More Info, Right again to Watch Credits
        assertEquals(EndArea.ROW, card.area)
        model.onKey(Nav.UP)
        assertEquals(EndArea.TOP to 0, model.endScreen!!.area to model.endScreen!!.topAt)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.RIGHT)
        assertEquals(EndArea.CORNER, model.endScreen!!.area)
        assertEquals(0, model.endScreen!!.cornerIndex)
        // Down to the scenes, Right to Post-Credits: it jumps there, the video full screen again
        model.onKey(Nav.DOWN)
        model.onKey(Nav.RIGHT)
        assertEquals("Post-Credits", model.endScreen!!.labels[model.endScreen!!.cornerIndex])
        model.onKey(Nav.OK)
        assertNull(model.endScreen)
        assertEquals(2_620_000L, video.positionMs)
        // the film runs out: More Like This again, the scene buttons gone
        ends(2_700_000)
        val after = model.endScreen!!
        assertEquals(true, after.ended)
        assertEquals(EndArea.ROW, after.area)
        // Right along the row, then OK: its page (the player closes, its place kept)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertEquals(listOf(more[1] to false), picked)
        assertNull(model.item)
        assertEquals(1, closed)
    }

    @Test
    fun playOnTheEndScreenPlaysTheTitleAndBackWatchesTheCredits() {
        model.start(film, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_570_000
        model.tick()
        // Back while the video plays: the credits, full screen
        model.onKey(Nav.BACK)
        assertNull(model.endScreen)
        assertNotNull(model.item)
        // the screen comes back only when the film runs out; then Up to Play
        ends(2_700_000)
        model.onKey(Nav.UP)
        model.onKey(Nav.OK)
        assertEquals(listOf(more[0] to true), picked)
        // Play: the player hands over without going back to the page first
        assertEquals(0, closed)
        assertNull(model.item)
    }

    @Test
    fun withMoreLikeThisAtTheEndOffAFilmKeepsItsSkipCredits() {
        settings["morelike_end"] = "false"
        segments = mapOf("credits" to listOf(Segments.Span(2400.0, 2460.0), Segments.Span(2500.0, 2620.0)))
        model.start(film, SampleSources.sources(), 0, fallBack = false)
        video.positionMs = 2_401_000
        model.tick()
        assertNull(model.endScreen)
        assertEquals("Skip Credits", model.skip!!.label)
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
    fun withSwitchSourcesOnEveryOtherOneIsTriedInTurn() {
        val silent = Silent()
        var gaveUp = false
        val m = PlayerModel(
            ticking, engine = { silent }, progress = { progress }, say = {},
            failed = { _, _, _ -> gaveUp = true }, close = {}, clock = { now },
        )
        m.start(episode, SampleSources.sources(), 0, fallBack = true)
        // all of them but the one that isn't cached (Trung, 2 Jan 2027: until one works; it was two more), then the list
        assertEquals(SampleSources.sources().count { it.cached != false }, silent.opened.size)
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

    /** His 29 Dec 2026 ask: Cast and Continue Watching in the player's side panel, for films as for episodes. */
    @Test
    fun aFilmsPanelHasItsCastAndCarriesOnWithAnotherTitle() {
        val bar = com.prismtv.tv.title.SeasonsBar(com.prismtv.design.motion.FocusMotion()) { SampleFeed }
        val opened = mutableListOf<Int>()
        val with = mutableListOf<com.prismtv.core.browse.Title>()
        val m = PlayerModel(
            worker, engine = { video }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = { closed++ },
            clock = { now }, setting = { settings[it].orEmpty() }, episodesBar = bar,
            castOf = { SampleFeed.cast(it.title, it.season, it.episode) },
            // the film that plays was stopped once too: it is not offered
            alsoStopped = { listOf(film.title, more[0]) },
            openPerson = { opened += it.id }, carryOnWith = { with += it },
        )
        m.start(film, SampleSources.sources(), 0, fallBack = false)
        m.onKey(Nav.UP)
        val at = m.buttons.indexOf(PlayerButton.EPISODES)
        assertTrue(at >= 0)
        repeat(at - m.buttonAt) { m.onKey(Nav.RIGHT) }
        repeat(m.buttonAt - at) { m.onKey(Nav.LEFT) }
        assertEquals("Cast", m.hint)
        m.onKey(Nav.OK)
        assertTrue(bar.open)
        assertEquals(com.prismtv.tv.title.BarTab.CAST, bar.tab)
        assertTrue(bar.guests.isEmpty())
        m.onKey(Nav.OK)
        assertEquals(listOf(bar.people!!.first().id), opened)
        // the video is still there, behind the person's page
        assertEquals(film, m.item)

        m.onKey(Nav.UP)
        repeat(m.buttons.size) { if (m.buttons[m.buttonAt] != PlayerButton.EPISODES) m.onKey(Nav.RIGHT) }
        m.onKey(Nav.OK)
        m.onKey(Nav.UP)
        m.onKey(Nav.RIGHT)
        assertEquals(listOf(more[0]), bar.going)
        m.onKey(Nav.DOWN)
        m.onKey(Nav.OK)
        assertEquals(listOf(more[0]), with)
        // this one stopped, and the player did not close to the page it came from
        assertNull(m.item)
        assertEquals(0, closed)
    }
}
