package com.prismtv.tv

import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.sound.Cue
import com.prismtv.core.sound.Sounds
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.home.HomeArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Interface sounds: which cue a key makes (the launcher's way), and Settings › Sounds. */
class InterfaceSoundsTest {
    private class Ears : Platform {
        val heard = mutableListOf<Cue>()
        val hellos = mutableListOf<String>()
        override val play = false
        override val versionName = "0.1.40"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
        override fun sound(cue: Cue, volume: Float) {
            heard += cue
        }
        override fun hello(file: String, volume: Float) {
            hellos += file
        }
    }

    private val store = SettingsStore(MemoryBackend())
    private val ears = Ears()
    private val graph = AppGraph(store, ears, minutesNow = { 12 * 60 })

    /** Presses [k] and gives what it sounded like (after the focus tick's 45 ms gap). */
    private fun press(k: Nav): Cue? {
        Thread.sleep(Sounds.FOCUS_GAP_MS + 15)
        ears.heard.clear()
        graph.onKey(k)
        return ears.heard.lastOrNull()
    }

    @Test
    fun theBarTicksAsAppsAndTheControlCentreUnfoldsAndFolds() {
        assertEquals(Screen.HOME, graph.screen)
        assertEquals(HomeArea.BAR, graph.home.area)
        assertEquals(Cue.FocusApp, press(Nav.RIGHT))
        assertEquals(Cue.RevealRight, press(Nav.BACK))
        assertEquals(Screen.CONTROL_CENTRE, graph.screen)
        assertEquals(Cue.FocusSmall, press(Nav.RIGHT))
        assertEquals(Cue.HideRight, press(Nav.BACK))
        assertEquals(Screen.HOME, graph.screen)
    }

    @Test
    fun settingsOpenClickAndAToggleIsHeard() {
        graph.openSettings()
        assertEquals(Cue.FocusSmall, press(Nav.DOWN))
        assertEquals(Cue.Back, press(Nav.BACK))
    }

    @Test
    fun interfaceSoundsOffAndOneKindOff() {
        store[Sounds.NAV] = "false"
        assertEquals(null, press(Nav.RIGHT))
        store[Sounds.ON] = "false"
        assertEquals(null, press(Nav.BACK))
        assertTrue(ears.heard.isEmpty())
    }

    @Test
    fun aNoticeChimesAndTheStartUpPieceFollowsItsSetting() {
        graph.show("Hello")
        assertEquals(Cue.Notify, ears.heard.last())
        graph.hello()
        store[Sounds.HELLO] = "crystal"
        graph.hello()
        store[Sounds.HELLO] = "off"
        graph.hello()
        assertEquals(listOf("ui_startup", "ui_startup_crystal"), ears.hellos)
    }

    @Test
    fun theSideKeyboardTypesWithItsOwnSounds() {
        graph.openSearch()
        assertTrue(graph.search.sideMode)
        assertEquals(Cue.FocusKey, press(Nav.RIGHT))
        assertEquals(Cue.Key, press(Nav.OK))
        assertEquals(Cue.FocusKey, press(Nav.DOWN))
        assertEquals(Cue.Back, press(Nav.BACK))
    }
}
