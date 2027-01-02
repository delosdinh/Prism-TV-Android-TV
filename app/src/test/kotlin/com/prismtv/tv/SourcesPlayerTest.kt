package com.prismtv.tv

import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.play.Engine
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.player.PlayerButton
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SampleSources
import com.prismtv.tv.sources.SourcesModel
import com.prismtv.tv.sources.SourcesZone
import com.prismtv.tv.title.TitlePart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesPlayerTest {
    /** A player that plays at once and lets the test move the clock. */
    private class FakeEngine : Engine {
        val opened = mutableListOf<Pair<String, Long>>()
        var stopped = 0
        var isPlaying = false
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        var refuse = false
        var refuseUrl: String? = null
        var subtitlesChosen: String? = "x"
        override val subtitleTracks = listOf(Engine.Track("0:0", "English", false), Engine.Track("0:1", "French · Forced", false))
        override fun chooseSubtitles(id: String?) {
            subtitlesChosen = id
        }

        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            opened += url to startMs
            positionMs = startMs
            if (refuse || url == refuseUrl) {
                listener?.failed("This source didn’t play.")
                return
            }
            durationMs = 6_000_000
            isPlaying = true
            listener?.state(playing = true, buffering = false, ended = false)
        }

        override fun play() {
            isPlaying = true
            listener?.state(true, false, false)
        }

        override fun pause() {
            isPlaying = false
            listener?.state(false, false, false)
        }

        override fun seekTo(ms: Long) {
            positionMs = ms
        }

        override fun stop() {
            stopped++
            isPlaying = false
        }
    }

    private class Box(val e: FakeEngine) : Platform {
        override val play = false
        override val versionName = "0.1.0"
        override val engine: Engine get() = e
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
    }

    private val engine = FakeEngine()
    private val graph = AppGraph(SettingsStore(MemoryBackend()), Box(engine)).also { it.sampleTitles = true }

    private fun keys(vararg k: Nav) = k.forEach { graph.onKey(it) }

    @Test
    fun theListShowsTheBestFirstWithTabsPerAddonAndFilters() {
        graph.openSampleSources()
        val m = graph.sources
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals(listOf("All", "Sample Streams", "Second Source", "Third One"), m.tabs.map { it.second })
        assertEquals("4K", m.shown.first().pill)
        assertEquals("3 add-ons  ·  7 sources  ·  best first", m.summary)
        // Up to the tabs, Right to the first add-on
        keys(Nav.UP, Nav.RIGHT)
        assertEquals(SourcesZone.TABS, m.zone)
        assertEquals(3, m.shown.size)
        keys(Nav.LEFT, Nav.DOWN, Nav.LEFT)
        assertEquals(SourcesZone.FILTER, m.zone)
        keys(Nav.OK)
        val labels = m.menu!!.map { it.label }
        assertEquals("✓  All qualities  (7)", labels.first())
        assertTrue("4K  (2)" in labels)
        keys(Nav.DOWN, Nav.OK)
        assertEquals("4k", m.filter)
        assertEquals("Filters  ·  4K", m.filterLabel)
        assertEquals(2, m.shown.size)
        assertEquals(SourcesZone.LIST, m.zone)
        keys(Nav.BACK)
        assertEquals(Screen.TITLE, graph.screen)
    }

    @Test
    fun theListSaysWhyTheSourcePickedDidNotPlayAndKeepsIt() {
        // one source at a time (on, the next ones are tried: SwitchSourcesTest)
        graph.store[com.prismtv.core.settings.AndroidCatalogue.SWITCH_SOURCES] = "false"
        graph.openSampleSources()
        val m = graph.sources
        val picked = m.shown[1].stream
        val after = m.shown[2].stream
        engine.refuseUrl = picked.url
        keys(Nav.DOWN, Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals("This source didn’t play.", m.note)
        assertTrue(m.shown.any { it.stream == picked })
        assertEquals(after, m.focused?.stream)
        // it stays while looking round, and goes with the next pick
        keys(Nav.DOWN)
        assertEquals("This source didn’t play.", m.note)
        keys(Nav.OK)
        assertEquals(Screen.PLAYER, graph.screen)
        assertEquals("", m.note)
        // another title's list starts without one
        engine.refuse = true
        graph.openSampleSources()
        keys(Nav.OK)
        assertEquals("This source didn’t play.", m.note)
        graph.openSampleSources()
        assertEquals("", m.note)
    }

    @Test
    fun aSourceWhoseServerDidNotAnswerOrThatIsNotReadyGoesLastAtOnce() {
        graph.openSampleSources()
        val m = graph.sources
        val n = m.shown.size
        val (first, second) = m.shown.map { it.stream }
        // not cached after all: still listed, further down, tagged
        graph.sourceNotReady(m.shown[0])
        m.reopenAfter(m.shown[0], "Not ready.")
        assertEquals(n, m.shown.size)
        assertFalse(m.shown[0].stream == first)
        assertEquals(false, m.shown.first { it.stream == first }.cached)
        assertEquals(second, m.focused?.stream)
        // another episode's file: last, and the one that took its place in focus
        val wrong = m.focused!!.copy(otherEpisode = "S01E09")
        val next = m.shown[m.at + 1].stream
        m.otherEpisode(wrong)
        m.reopenAfter(wrong, "That source holds S01E09, not this episode. Choose another source.")
        assertEquals(n, m.shown.size)
        assertEquals(next, m.focused?.stream)
        assertEquals("That source holds S01E09, not this episode. Choose another source.", m.note)
    }

    @Test
    fun aTrailerOrExtraEndsOnTheTitlesPage() {
        val t = SampleFeed.title(0)
        graph.openTitle(t)
        runBlocking { graph.title.load(); graph.title.loadExtras() }
        keys(Nav.DOWN, Nav.DOWN, Nav.RIGHT)
        fun onItsExtras(how: String) {
            assertEquals(how, Screen.TITLE, graph.screen)
            assertEquals(how, t.title, graph.title.title?.title)
            assertEquals(how, TitlePart.EXTRAS to 1, graph.title.part to graph.title.at(TitlePart.EXTRAS))
            assertNull(how, graph.player.item)
        }
        // in Prism TV's player: Back, the remote's Stop, and its own end
        val stops = listOf<Pair<String, () -> Unit>>(
            // the first Back puts the bar away, as in a film
            "Back" to { keys(Nav.BACK, Nav.BACK) },
            "Stop" to { graph.onMediaKey(MediaKey.STOP) },
            "its end" to {
                engine.positionMs = engine.durationMs
                engine.isPlaying = false
                engine.listener?.state(playing = false, buffering = false, ended = true)
            },
        )
        stops.forEach { (how, stop) ->
            graph.playClip(t, "https://example.invalid/clip.mp4")
            assertEquals(how, Screen.PLAYER, graph.screen)
            stop()
            onItsExtras(how)
        }
        // in YouTube's own player
        listOf<Pair<String, () -> Unit>>(
            "YouTube, Back" to { keys(Nav.BACK) },
            "YouTube, Stop" to { graph.onMediaKey(MediaKey.STOP) },
            "YouTube, its end" to { graph.youtube.onState(0) },
        ).forEach { (how, stop) ->
            graph.playYoutube("dQw4w9WgXcQ", t.title)
            assertEquals(how, Screen.YOUTUBE, graph.screen)
            stop()
            onItsExtras(how)
        }
    }

    @Test
    fun okPlaysTheSourceAndBackKeepsThePlace() {
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        assertEquals(Screen.PLAYER, graph.screen)
        val p = graph.player
        assertEquals("https://example.invalid/sample/1.mkv", engine.opened.single().first)
        assertTrue(p.playing)
        // Right goes on ten seconds
        engine.positionMs = 1_200_000
        keys(Nav.RIGHT)
        assertEquals(1_210_000L, engine.positionMs)
        // OK opens the controls with their buttons, Play / Pause in focus (Kodi's OSD); it does not pause yet
        keys(Nav.OK)
        assertTrue(p.buttonsOpen)
        assertEquals(PlayerButton.PLAY, p.buttons[p.buttonAt])
        assertTrue(engine.isPlaying)
        // OK again pauses
        keys(Nav.OK)
        assertFalse(engine.isPlaying)
        // the remote's Play / Pause key plays on and pauses without the buttons
        keys(Nav.BACK)
        assertFalse(p.buttonsOpen)
        keys(Nav.PLAY_PAUSE)
        assertTrue(engine.isPlaying)
        keys(Nav.PLAY_PAUSE)
        assertFalse(engine.isPlaying)
        // paused: the controls stay; Back stops and goes back to the list
        keys(Nav.BACK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertNull(p.item)
        assertEquals(1, engine.stopped)
        assertEquals(1_210_000L, graph.progress.resumeAt(SampleSources.item.playing))
        // the next time it starts where it stopped
        keys(Nav.OK)
        assertEquals(1_210_000L, engine.opened.last().second)
    }

    @Test
    fun theRemotesMediaKeysSkipAndStopInAFilm() {
        // nothing playing: Stop is not Prism TV's (it used to be Back, which on Home opened the Control Centre)
        assertFalse(graph.onMediaKey(MediaKey.STOP))
        assertFalse(graph.onMediaKey(MediaKey.FORWARD))
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        assertEquals(Screen.PLAYER, graph.screen)
        engine.positionMs = 1_200_000
        assertTrue(graph.onMediaKey(MediaKey.FORWARD))
        assertEquals(1_210_000L, engine.positionMs)
        assertTrue(graph.onMediaKey(MediaKey.REWIND))
        assertTrue(graph.onMediaKey(MediaKey.REWIND))
        assertEquals(1_190_000L, engine.positionMs)
        // Stop stops the film and goes back to the list
        assertTrue(graph.onMediaKey(MediaKey.STOP))
        assertEquals(Screen.SOURCES, graph.screen)
        assertNull(graph.player.item)
    }

    @Test
    fun aSourceThatDoesNotPlayGoesBackToTheListOnTheNextOne() {
        // one source at a time (on, the next ones are tried: SwitchSourcesTest)
        graph.store[com.prismtv.core.settings.AndroidCatalogue.SWITCH_SOURCES] = "false"
        graph.openSampleSources()
        engine.refuse = true
        keys(Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals(1, graph.sources.at)
        assertEquals("This source didn’t play.", graph.notice)
    }

    @Test
    fun playOnATitleOpensTheListAndATitleWithoutAnImdbIdSaysSo() {
        graph.openTitle(SampleFeed.title(0))
        keys(Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals("This title has no IMDb ID, so the add-ons can’t be asked for it.", graph.sources.empty)
        graph.sources.open(PlayItem(SampleFeed.title(0).copy(imdb = "tt0000001")))
        assertEquals("No add-ons to ask. Add your add-ons on the Add-ons card (Settings › Accounts › Accounts and sync), or sign in to Nuvio or Stremio.", graph.sources.empty)
    }

    @Test
    fun tabNamesAreShortened() {
        assertEquals("AIOStreams", SourcesModel.shortName("AIOStreams | ElfHosted (TB)"))
        assertEquals("Torrentio", SourcesModel.shortName("Torrentio Plus Extra"))
        assertEquals("Averyverylong…", SourcesModel.shortName("Averyverylongname"))
    }

    @Test
    fun theButtonRowOpensWithUpAndItsButtonsWork() {
        // the floating buttons (new installs start on the glass panel, Trung 21 Dec 2026)
        graph.store[PlayerModel.LAYOUT] = "floating"
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        val p = graph.player
        engine.positionMs = 600_000
        // Up opens the row on Play/Pause; Right is Forward 10 seconds
        keys(Nav.UP)
        assertTrue(p.buttonsOpen)
        assertEquals(PlayerButton.PLAY, p.buttons[p.buttonAt])
        assertEquals("Pause", p.hint)
        keys(Nav.RIGHT, Nav.OK)
        assertEquals(610_000L, engine.positionMs)
        assertEquals("Forward 10 seconds", p.hint)
        // Down: the bar, where Left goes back ten seconds; Up: the buttons again
        keys(Nav.DOWN, Nav.LEFT)
        assertTrue(p.onBar)
        assertEquals(600_000L, engine.positionMs)
        keys(Nav.UP)
        assertFalse(p.onBar)
        // Subtitles: Off, the video's two and more from your add-ons; OK on the second turns it on
        repeat(3) { keys(Nav.RIGHT) }
        assertEquals(PlayerButton.SUBTITLES, p.buttons[p.buttonAt])
        keys(Nav.OK)
        assertEquals(listOf("Off", "English", "French · Forced", "More from my add-ons…"), p.menu!!.tracks.map { it.name })
        keys(Nav.DOWN, Nav.DOWN, Nav.OK)
        assertNull(p.menu)
        assertEquals("0:1", engine.subtitlesChosen)
        // Stream info opens and Back closes it; Back closes the row; Back again hides the controls
        keys(Nav.RIGHT, Nav.RIGHT, Nav.OK)
        assertEquals(PlayerButton.INFO, p.buttons[p.buttonAt])
        assertTrue(p.info!!.any { it.first == "Source" })
        keys(Nav.BACK)
        assertNull(p.info)
        keys(Nav.BACK)
        assertFalse(p.buttonsOpen)
        assertEquals(Screen.PLAYER, graph.screen)
        // Streams: the panel from the right, on the source playing; the film plays on under it
        keys(Nav.UP, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT)
        assertEquals(PlayerButton.STREAMS, p.buttons[p.buttonAt])
        keys(Nav.OK)
        assertEquals(1, p.sourcePanel)
        assertEquals(1, p.playingAt)
        assertEquals(Screen.PLAYER, graph.screen)
        assertTrue(engine.isPlaying)
        // Back closes it; OK on the source playing closes it too
        keys(Nav.BACK)
        assertNull(p.sourcePanel)
        keys(Nav.OK, Nav.OK)
        assertNull(p.sourcePanel)
        assertEquals(1, engine.opened.size)
        // another source plays from where this one is
        keys(Nav.OK, Nav.DOWN, Nav.OK)
        assertNull(p.sourcePanel)
        assertEquals(2, p.playingAt)
        assertEquals("https://example.invalid/sample/2.mkv" to 600_000L, engine.opened.last().first to engine.opened.last().second)
        assertEquals(Screen.PLAYER, graph.screen)
        // Up from the top goes round to All sources…: the source list on the source playing, its place kept
        assertFalse(p.buttonsOpen)
        keys(Nav.UP, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.OK)
        assertEquals(2, p.sourcePanel)
        keys(Nav.UP, Nav.UP, Nav.UP)
        assertEquals(p.sourceRows.size, p.sourcePanel)
        keys(Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals(2, graph.sources.at)
        assertEquals(600_000L, graph.progress.resumeAt(SampleSources.item.playing))
    }
    @Test
    fun aSwitchedSourceThatDoesNotPlayBringsTheOneBeforeBackAtTheSameSecond() {
        // the floating buttons (new installs start on the glass panel, Trung 21 Dec 2026)
        graph.store[PlayerModel.LAYOUT] = "floating"
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        val p = graph.player
        engine.positionMs = 600_000
        keys(Nav.UP, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.OK)
        assertEquals(1, p.sourcePanel)
        val before = engine.opened.last().first
        engine.refuseUrl = "https://example.invalid/sample/2.mkv"
        keys(Nav.DOWN, Nav.OK)
        assertEquals(Screen.PLAYER, graph.screen)
        assertEquals(1, p.playingAt)
        assertEquals(before to 600_000L, engine.opened.last())
        assertTrue(engine.isPlaying)
        assertEquals("That source didn’t play: back to the one before.", graph.notice)
    }

    @Test
    fun backWhilePlayingBrowsesHomeWithTheFilmPlayingBehind() {
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        val p = graph.player
        engine.positionMs = 600_000
        // Back hides the controls when they are up, then goes Home with the film playing on (Kodi's Back from a film)
        if (p.controls) keys(Nav.BACK)
        keys(Nav.BACK)
        assertEquals(Screen.HOME, graph.screen)
        assertTrue(graph.filmBehind)
        assertTrue(engine.isPlaying)
        assertEquals(0, engine.stopped)
        // the remote's Play / Pause is the film's from the pages
        keys(Nav.PLAY_PAUSE)
        assertFalse(engine.isPlaying)
        keys(Nav.PLAY_PAUSE)
        assertTrue(engine.isPlaying)
        // the Control Centre's Now Playing card is the film's: Back and Forward 10 seconds, OK on the picture = full screen
        graph.openControlCentre(com.prismtv.tv.cc.CcItem.NP_PREV)
        val card = graph.cc.nowPlaying!!
        assertTrue(card.film)
        assertEquals(p.item!!.heading, card.song!!.title)
        keys(Nav.OK)
        assertEquals(590_000L, engine.positionMs)
        card.open()
        assertEquals(Screen.PLAYER, graph.screen)
        assertFalse(graph.filmBehind)
        assertTrue(p.controls)
        // paused, Back still stops it and goes back to the list
        keys(Nav.PLAY_PAUSE, Nav.BACK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertNull(p.item)
        assertEquals(1, engine.stopped)
    }

    @Test
    fun stoppedBehindThePagesThePageStaysAndTheSettingTurnsItOff() {
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        val p = graph.player
        if (p.controls) keys(Nav.BACK)
        keys(Nav.BACK)
        assertTrue(graph.filmBehind)
        // another film started from the pages: the one behind stops first, its place kept
        engine.positionMs = 900_000
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        assertEquals(1, engine.stopped)
        assertEquals(900_000L, graph.progress.resumeAt(SampleSources.item.playing))
        assertEquals(Screen.PLAYER, graph.screen)
        assertFalse(graph.filmBehind)
        if (p.controls) keys(Nav.BACK)
        keys(Nav.BACK)
        assertTrue(graph.filmBehind)
        // Stop on the Control Centre's card: the film ends, Home stays
        graph.openControlCentre(com.prismtv.tv.cc.CcItem.NP_STOP)
        keys(Nav.OK)
        assertNull(p.item)
        assertFalse(graph.filmBehind)
        assertTrue(graph.screen == Screen.HOME || graph.screen == Screen.CONTROL_CENTRE)
        // Settings › Playback › Browse while playing off: Back stops, as before
        graph.store[com.prismtv.core.settings.AndroidCatalogue.BACK_BROWSE] = "false"
        graph.openSampleSources()
        keys(Nav.DOWN, Nav.OK)
        if (p.controls) keys(Nav.BACK)
        keys(Nav.BACK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertNull(p.item)
    }
}
