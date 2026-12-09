package com.prismtv.tv

import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.cc.CcItem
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
    fun sleepTimerStepsAndEnds() {
        model.open()
        keys(Nav.RIGHT, Nav.DOWN, Nav.DOWN)
        assertEquals(CcItem.SLEEP, model.focus)
        keys(Nav.OK)
        assertEquals(15, model.sleepMinutes)
        assertEquals(15, model.sleepLeft(model.sleepEnds - 14 * 60_000L - 1))
        keys(Nav.OK)
        assertEquals(30, model.sleepMinutes)
        model.tick(model.sleepEnds + 1)
        assertEquals(0, model.sleepMinutes)
        assertEquals(listOf("sleep"), asked)
        repeat(ControlCentreModel.SLEEP_STEPS.size) { keys(Nav.OK) }
        assertEquals(0, model.sleepMinutes)
        assertEquals(0L, model.sleepEnds)
    }
}
