package com.prismtv.tv

import com.prismtv.core.music.MusicSaver
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.NetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSaverTest {
    private class FakePlatform : Platform {
        var minutes: Int? = 5
        var awake = false
        var boxSavers = 0
        override val play = false
        override val versionName = "0.1.0"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver(): Boolean {
            boxSavers++
            return true
        }
        override fun sleep() = true
        override fun screensaverMinutes() = minutes
        override fun keepAwake(on: Boolean) {
            awake = on
        }
    }

    private var now = 1_000_000L
    private val platform = FakePlatform()
    private val store = SettingsStore(MemoryBackend())
    // pause: the music waits take no time here
    private val graph = AppGraph(store, platform, minutesNow = { 12 * 60 }, clockMs = { now }, pause = {})

    @Test
    fun whileMusicPlaysTheScreenStaysOnAndTheMusicScreensaverOpensAfterTheBoxsTime() {
        graph.openSampleMusic("nowplaying")
        graph.onKey(Nav.BACK)                       // a key: the idle time starts here
        graph.saverTick()
        assertTrue(platform.awake)
        assertFalse(graph.musicSaver.open)
        now += 5 * 60_000L - 1
        graph.saverTick()
        assertFalse(graph.musicSaver.open)
        now += 1
        graph.saverTick()
        assertTrue(graph.musicSaver.open)
        // the album: no photo
        assertNull(graph.musicSaver.photo)
        // a key closes it and does nothing else
        val screen = graph.screen
        graph.onKey(Nav.BACK)
        assertFalse(graph.musicSaver.open)
        assertEquals(screen, graph.screen)
        // the music stops: the screen is let go, and an open screensaver goes after four quiet seconds
        graph.openMusicSaver()
        assertTrue(graph.musicSaver.open)
        graph.music.player.stop()
        graph.saverTick()
        assertFalse(platform.awake)
        assertTrue(graph.musicSaver.open)
        now += MusicSaver.QUIET_MS
        graph.saverTick()
        assertFalse(graph.musicSaver.open)
    }

    @Test
    fun withoutAScreensaverOnTheBoxNothingIsKeptOnOrOpened() {
        platform.minutes = null
        graph.openSampleMusic("nowplaying")
        graph.saverTick()
        now += 60 * 60_000L
        graph.saverTick()
        assertFalse(platform.awake)
        assertFalse(graph.musicSaver.open)
    }

    /** The Control Centre's screensaver circle: down to the row of circles, along to the third, OK. */
    private fun pressCcScreensaver() {
        graph.openControlCentre()
        val circles = setOf(CcItem.REFRESH, CcItem.SOUNDS, CcItem.SAVER, CcItem.ANDROID)
        var guard = 0
        while (graph.cc.focus !in circles && guard++ < 10) graph.onKey(Nav.DOWN)
        while (graph.cc.focus != CcItem.SAVER && guard++ < 20) graph.onKey(Nav.RIGHT)
        assertEquals(CcItem.SAVER, graph.cc.focus)
        graph.onKey(Nav.OK)
    }

    @Test
    fun theControlCentresScreensaverIsTheMusicOneWhileMusicPlaysElseTheBoxs() {
        pressCcScreensaver()
        assertEquals(1, platform.boxSavers)
        assertFalse(graph.musicSaver.open)
        graph.openSampleMusic("nowplaying")
        pressCcScreensaver()
        assertEquals(1, platform.boxSavers)
        assertTrue(graph.musicSaver.open)
    }

    @Test
    fun photosChangeEveryTwelveSeconds() {
        graph.openSampleMusic("saver-photos")
        assertTrue(graph.musicSaver.open)
        val first = graph.musicSaver.photo
        assertNotNull(first)
        now += MusicSaver.PHOTO_MS
        graph.saverTick()
        assertNotNull(graph.musicSaver.photo)
        assertTrue(graph.musicSaver.photo != first)
    }
}
