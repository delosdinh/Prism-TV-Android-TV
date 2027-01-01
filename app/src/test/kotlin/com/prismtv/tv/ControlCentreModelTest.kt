package com.prismtv.tv

import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.CcNowPlaying
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.cc.NetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCentreModelTest {
    private val store = SettingsStore(MemoryBackend())
    private val said = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var closed = 0
    private var settings = 0
    private var launcherPower = false

    private val asks = object : ControlCentreModel.Asks {
        override fun network() = NetState(NetState.Kind.WIFI, 2)
        override fun openNetworkSettings() = true.also { asked += "network" }
        override fun openAndroidSettings() = true.also { asked += "android" }
        override fun powerMenu() = launcherPower.also { asked += "power" }
        override fun startScreensaver() = true.also { asked += "saver" }
        override fun sleep() = true.also { asked += "sleep" }
    }
    private val model = ControlCentreModel(store, FocusMotion(), asks, { said += it }, { closed++ }, { settings++ })

    private fun keys(vararg k: Nav) = k.forEach { model.onKey(it) }

    @Test
    fun theNetworkPillOpensTheLaunchersPanelWithItsSpeedTest() {
        val wifi = com.prismtv.core.net.NetDetails(connected = true, ethernet = false, name = "Home", rssi = -60, band = "5 GHz · Channel 36")
        var tests = 0
        val worker = object : com.prismtv.tv.accounts.Worker {
            override fun launch(block: suspend com.prismtv.tv.accounts.Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
            override suspend fun <T> io(job: () -> T): T = job()
            override suspend fun pause(ms: Long) = Unit
        }
        val panel = com.prismtv.tv.cc.NetPanel(
            store, worker, read = { wifi },
            internetCheck = { com.prismtv.core.net.InternetState.Online(12, 2) },
            speedTest = { _, progress ->
                tests++
                progress(false, 80.0, 0.5f, 10_000_000)
                com.prismtv.core.net.SpeedResult(95.5, 11, 1, 30_000_000, 1_000L)
            },
        )
        val readable = object : ControlCentreModel.Asks by asks {
            override fun canReadNetwork() = true
        }
        val m = ControlCentreModel(store, FocusMotion(), readable, { said += it }, { closed++ }, { settings++ }, netPanel = panel)
        m.open(CcItem.NETWORK)
        m.onKey(Nav.OK)
        assertTrue(m.netOpen)
        assertEquals(wifi, panel.details)
        assertEquals(com.prismtv.core.net.InternetState.Online(12, 2), panel.internet)
        assertEquals("Test Speed", panel.testLabel)
        m.onKey(Nav.OK)                 // Test Speed
        assertEquals(1, tests)
        assertEquals(95.5, (panel.speed as com.prismtv.core.net.SpeedState.Done).result.mbps, 0.01)
        assertEquals("Test Again", panel.testLabel)
        assertTrue(store[com.prismtv.tv.cc.NetPanel.LAST_ID].startsWith("95.5|"))
        assertTrue(com.prismtv.core.settings.Backup.deviceOnly(com.prismtv.tv.cc.NetPanel.LAST_ID))
        m.onKey(Nav.DOWN)               // nothing below the buttons
        assertEquals(0, m.netButton)
        m.onKey(Nav.RIGHT)
        m.onKey(Nav.OK)                 // Network Settings: Android's
        assertEquals(listOf("network"), asked)
        m.onKey(Nav.BACK)               // folds into the pill, the Control Centre stays
        assertFalse(m.netOpen)
        assertEquals(0, closed)
        assertEquals(CcItem.NETWORK, m.focus)
        // a box that cannot read its network: Android's network settings as before
        model.open(CcItem.NETWORK)
        model.onKey(Nav.OK)
        assertFalse(model.netOpen)
        assertEquals(listOf("network", "network"), asked)
    }

    @Test
    fun opensOnPowerWithTheNetworkLookedAt() {
        model.open()
        assertEquals(CcItem.POWER, model.focus)
        assertEquals(NetState(NetState.Kind.WIFI, 2), model.net)
        assertEquals("Wi-Fi", model.net.title)
    }

    @Test
    fun keysFollowTheSkin() {
        model.open()
        keys(Nav.RIGHT)
        assertEquals(CcItem.NETWORK, model.focus)
        keys(Nav.RIGHT)                 // the row goes round
        assertEquals(CcItem.POWER, model.focus)
        keys(Nav.DOWN)
        assertEquals(CcItem.PHONE, model.focus)
        keys(Nav.DOWN)
        assertEquals(CcItem.REFRESH, model.focus)
        keys(Nav.LEFT)                  // the circles go round
        assertEquals(CcItem.ANDROID, model.focus)
        keys(Nav.UP)                    // a right-hand circle: up to Sleep Timer
        assertEquals(CcItem.SLEEP, model.focus)
        keys(Nav.DOWN)                  // Sleep Timer: down to the screensaver (the third circle)
        assertEquals(CcItem.SAVER, model.focus)
        keys(Nav.UP, Nav.UP, Nav.UP, Nav.UP)
        assertEquals(CcItem.PROFILE, model.focus)
        keys(Nav.LEFT)
        assertEquals(CcItem.SETTINGS, model.focus)
        keys(Nav.DOWN)
        assertEquals(CcItem.NETWORK, model.focus)
    }

    @Test
    fun backCloses() {
        model.open()
        keys(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun settingsButtonOpensPrismTvSettings() {
        model.open()
        keys(Nav.UP, Nav.OK)
        assertEquals(CcItem.SETTINGS, model.focus)
        assertEquals(1, settings)
    }

    @Test
    fun doNotDisturbAndSoundsAreSettings() {
        model.open()
        assertFalse(model.dnd)
        assertTrue(model.sounds)
        keys(Nav.RIGHT, Nav.DOWN, Nav.OK)
        assertEquals(CcItem.DND, model.focus)
        assertTrue(model.dnd)
        assertEquals("true", store[ControlCentreModel.DND_ID])
        keys(Nav.LEFT, Nav.DOWN, Nav.DOWN, Nav.RIGHT, Nav.OK)
        assertEquals(CcItem.SOUNDS, model.focus)
        assertFalse(model.sounds)
        assertEquals("Interface sounds: Off", model.hint)
    }

    @Test
    fun powerSaysSoWhenTheLauncherCannot() {
        model.open()
        keys(Nav.OK)
        assertEquals(listOf("power"), asked)
        assertEquals(1, said.size)
        launcherPower = true
        keys(Nav.OK)
        assertEquals(1, said.size)
    }

    @Test
    fun sleepTimerAsksForATimeCancelsAndEnds() {
        var menus = 0
        val m = ControlCentreModel(store, FocusMotion(), asks, { said += it }, { closed++ }, { settings++ }, sleepMenu = { menus++ })
        m.open()
        m.onKey(Nav.RIGHT); m.onKey(Nav.DOWN); m.onKey(Nav.DOWN)
        assertEquals(CcItem.SLEEP, m.focus)
        m.onKey(Nav.OK)                         // off: the list of times
        assertEquals(1, menus)
        m.startSleep(15)
        assertEquals("Sleep in 15 minutes", said.last())
        assertEquals(15, m.sleepLeft(m.sleepEnds - 14 * 60_000L - 1))
        m.onKey(Nav.OK)                         // running: OK cancels it
        assertEquals(0L, m.sleepEnds)
        assertEquals(1, menus)
        m.startSleep(30)
        m.tick(m.sleepEnds + 1)
        assertEquals(0, m.sleepMinutes)
        assertEquals(listOf("sleep"), asked)
        assertEquals(listOf("5 minutes", "1 hour", "1.5 hours", "2 hours"), listOf(5, 60, 90, 120).map(ControlCentreModel::sleepLabel))
    }

    private class FakeMusic : CcNowPlaying {
        override var song: MusicItem? = MusicItem("catalog", MusicKind.TRACK, "1", title = "Song", artist = "Artist")
        override var playing = true
        override val positionMs = 30_000L
        override val durationMs = 200_000L
        val did = mutableListOf<String>()
        override fun previous() { did += "previous" }
        override fun toggle() { did += "toggle"; playing = !playing }
        override fun stop() { did += "stop"; song = null }
        override fun next() { did += "next" }
        override fun open() { did += "open" }
    }

    @Test
    fun nowPlayingCardStandsBetweenTheCirclesAndWatchParty() {
        val music = FakeMusic()
        val m = ControlCentreModel(store, FocusMotion(), asks, { said += it }, { closed++ }, { settings++ }, music = music)
        fun k(vararg ks: Nav) = ks.forEach { m.onKey(it) }
        m.open()
        k(Nav.DOWN, Nav.DOWN)               // Power, Phone, the first circle
        assertEquals(CcItem.REFRESH, m.focus)
        k(Nav.DOWN)                         // the whole card first (the Kodi add-on's 0.99.124): OK opens Now Playing
        assertEquals(CcItem.NP_ART, m.focus)
        k(Nav.LEFT)                         // a card of one: it stays
        assertEquals(CcItem.NP_ART, m.focus)
        k(Nav.OK)
        assertEquals(listOf("open"), music.did)
        k(Nav.DOWN)                         // Down: the first control
        assertEquals(CcItem.NP_PREV, m.focus)
        k(Nav.LEFT)                         // the controls go round, without the card
        assertEquals(CcItem.NP_NEXT, m.focus)
        k(Nav.RIGHT, Nav.RIGHT)
        assertEquals(CcItem.NP_PLAY, m.focus)
        k(Nav.OK)
        assertEquals("toggle", music.did.last())
        k(Nav.DOWN)                         // Down from any control: the next card; Up comes back to the control
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.NP_PLAY, m.focus)
        k(Nav.UP)                           // Up from a control: the card, then the circles
        assertEquals(CcItem.NP_ART, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.REFRESH, m.focus)
        k(Nav.DOWN, Nav.DOWN, Nav.RIGHT)    // the card, its first control, Play / Pause
        k(Nav.RIGHT)                        // Stop: the card goes, the first circle takes the focus
        assertEquals(CcItem.NP_STOP, m.focus)
        k(Nav.OK)
        assertEquals("stop", music.did.last())
        assertEquals(CcItem.REFRESH, m.focus)
        k(Nav.DOWN)                         // no card: straight to Watch Party, and Up to the first circle
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.REFRESH, m.focus)
    }

    @Test
    fun theWeathersCardStandsOverWatchPartyAndOpensTheWeathersChoices() {
        val music = FakeMusic()
        var shown = true
        var opened = 0
        val m = ControlCentreModel(
            store, FocusMotion(), asks, { said += it }, { closed++ }, { settings++ }, music = music,
            weatherShown = { shown }, openWeather = { opened++ }, weatherNow = { com.prismtv.core.weather.SampleWeather.weather },
        )
        fun k(vararg ks: Nav) = ks.forEach { m.onKey(it) }
        m.open()
        assertTrue(m.weatherCard)
        assertEquals("Cupertino", m.weather?.place)
        k(Nav.DOWN, Nav.DOWN, Nav.DOWN)     // the first circle, then Now Playing's card and its first control
        assertEquals(CcItem.NP_ART, m.focus)
        k(Nav.DOWN)
        assertEquals(CcItem.NP_PREV, m.focus)
        k(Nav.DOWN)                         // the weather under the card (the skin's TO_WEATHER)
        assertEquals(CcItem.WEATHER, m.focus)
        k(Nav.LEFT)                         // a row of one: it stays
        assertEquals(CcItem.WEATHER, m.focus)
        k(Nav.DOWN)                         // Watch Party under it, and Up back to it
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.WEATHER, m.focus)
        k(Nav.UP)                           // up to the card's button last in focus (ABOVE_WEATHER)
        assertEquals(CcItem.NP_PREV, m.focus)
        k(Nav.DOWN, Nav.OK)
        assertEquals(1, opened)
        // no music: from the circles straight to the weather, and back up to the first circle
        music.song = null
        k(Nav.UP)
        assertEquals(CcItem.REFRESH, m.focus)
        k(Nav.DOWN)
        assertEquals(CcItem.WEATHER, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.REFRESH, m.focus)
        // the weather switched off: no card, Watch Party under the circles again
        k(Nav.DOWN)
        shown = false
        k(Nav.DOWN)
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.UP, Nav.DOWN)
        assertEquals(CcItem.PARTY, m.focus)
    }

    @Test
    fun theNotificationsStandUnderWatchPartyAndSlideAsideToClear() {
        val notes = (1..3).map { com.prismtv.tv.cc.CcNote("k$it", "Show $it  ·  S1 E$it", "Today", "") }.toMutableList()
        val opened = ArrayList<String>()
        var cleared = 0
        val m = ControlCentreModel(
            store, FocusMotion(), asks, { said += it }, { closed++ }, { settings++ },
            notesNow = { notes }, openNote = { opened += it.key }, clearNote = { n -> notes.removeAll { it.key == n.key } },
            clearAll = { cleared++; notes.clear() },
        )
        fun k(vararg ks: Nav) = ks.forEach { m.onKey(it) }
        m.open()
        k(Nav.DOWN, Nav.DOWN, Nav.DOWN)         // Phone, the first circle, Watch Party
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.DOWN)                             // the first notification
        assertEquals(CcItem.NOTE to 0, m.focus to m.noteAt)
        k(Nav.UP)                               // Clear All above it, Watch Party above that
        assertEquals(CcItem.CLEAR_ALL, m.focus)
        k(Nav.UP)
        assertEquals(CcItem.PARTY, m.focus)
        k(Nav.DOWN, Nav.DOWN, Nav.DOWN)         // down the rows; the last stays
        assertEquals(CcItem.NOTE to 2, m.focus to m.noteAt)
        k(Nav.DOWN)
        assertEquals(CcItem.NOTE to 2, m.focus to m.noteAt)
        k(Nav.UP, Nav.OK)                       // OK opens its show
        assertEquals(listOf("k2"), opened)
        k(Nav.LEFT)                             // its Clear box; Back or Right slides it back
        assertEquals(CcItem.NOTE_CLEAR to 1, m.focus to m.noteAt)
        k(Nav.BACK)
        assertEquals(CcItem.NOTE to 1, m.focus to m.noteAt)
        assertEquals(0, closed)
        k(Nav.RIGHT, Nav.OK)                    // cleared: the same row holds the next one
        assertEquals(listOf("k1", "k3"), notes.map { it.key })
        assertEquals(CcItem.NOTE to 1, m.focus to m.noteAt)
        k(Nav.LEFT, Nav.OK)                     // the last one went: the row above
        assertEquals(CcItem.NOTE to 0, m.focus to m.noteAt)
        k(Nav.UP, Nav.OK)                       // Clear All: every one, and Power takes the focus
        assertEquals(1, cleared)
        assertEquals(CcItem.POWER, m.focus)
        // none: Down from Watch Party stays
        k(Nav.DOWN, Nav.DOWN, Nav.DOWN, Nav.DOWN)
        assertEquals(CcItem.PARTY, m.focus)
    }
}
