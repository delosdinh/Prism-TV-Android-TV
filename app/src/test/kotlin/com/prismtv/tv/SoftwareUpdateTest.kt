package com.prismtv.tv

import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings › System › Software update: the version shown, the automatic look, and "not now". */
class SoftwareUpdateTest {
    private class FakePlatform(override val play: Boolean = false) : Platform {
        val looks = mutableListOf<Boolean>()
        var installs = 0
        override val versionName = "0.1.40"
        override fun checkForUpdate(automatic: Boolean): Boolean {
            if (play) return false
            looks += automatic
            return true
        }
        override fun installUpdate() {
            installs++
        }
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
    }

    private val store = SettingsStore(MemoryBackend())
    private var now = 1_000_000L
    private val platform = FakePlatform()
    private val graph = AppGraph(store, platform, minutesNow = { 12 * 60 }, clockMs = { now })
    private val ready = UpdateOffer("0.1.41", "", 41)

    private fun status() = graph.settings.valueOf(
        AndroidCatalogue.tabs.first { it.name == "System" }.groups.first().rows.first(),
    )

    @Test
    fun theRowShowsTheVersionThenWhatALookFound() {
        assertEquals("Version 0.1.40", status())
        graph.autoCheck()
        assertEquals(listOf(true), platform.looks)
        assertEquals("Checking…", status())
        graph.updateFound(null, current = "0.1.40")
        assertEquals("Up to date", status())
        assertNull(graph.notice)            // the automatic look says nothing when there is nothing
    }

    @Test
    fun theAutomaticLookRunsAtMostEverySixHours() {
        graph.autoCheck()
        graph.updateFound(null)
        now += 5L * 60 * 60 * 1000
        graph.autoCheck()
        assertEquals(1, platform.looks.size)
        now += 2L * 60 * 60 * 1000
        graph.autoCheck()
        assertEquals(2, platform.looks.size)
    }

    @Test
    fun checkAutomaticallyOffLooksOnlyWhenAsked() {
        store.set(AndroidCatalogue.UPDATE_AUTO, false)
        graph.autoCheck()
        assertEquals(emptyList<Boolean>(), platform.looks)
    }

    @Test
    fun anUpdateFoundOnItsOwnWaitsForHomeAndNotNowIsRemembered() {
        graph.openSettings("System")
        graph.autoCheck()
        graph.updateFound(ready)
        assertNull(graph.offer)             // never over Settings
        assertEquals("0.1.41 ready", status())
        graph.goHome()
        graph.tick()
        assertEquals(ready, graph.offer)
        graph.onKey(Nav.BACK)               // not now
        assertNull(graph.offer)
        assertEquals("41", store[AndroidCatalogue.UPDATE_SKIPPED])
        // found again on its own: not offered again
        now += 7L * 60 * 60 * 1000
        graph.autoCheck()
        graph.updateFound(ready)
        graph.tick()
        assertNull(graph.offer)
    }

    @Test
    fun checkForUpdatesOffersAFoundVersionAndOkInstalls() {
        graph.autoCheck()
        graph.updateFound(ready)
        graph.onKey(Nav.BACK)
        graph.openSettings("System")        // System's page, its first row focused: Check for updates
        graph.onKey(Nav.OK)
        assertEquals(ready, graph.offer)    // offered again without looking
        assertEquals(1, platform.looks.size)
        graph.onKey(Nav.OK)
        assertEquals(1, platform.installs)
    }

    @Test
    fun thePopUpHasInstallNowAndNotNowButtons() {
        graph.autoCheck()
        graph.updateFound(ready)
        graph.tick()
        assertEquals(ready, graph.offer)
        assertEquals(0, graph.offerAt)      // Install now in focus
        graph.onKey(Nav.DOWN)
        assertEquals(1, graph.offerAt)
        graph.onKey(Nav.DOWN)               // round, as the action sheet
        assertEquals(0, graph.offerAt)
        graph.onKey(Nav.UP)
        graph.onKey(Nav.OK)                 // Not now
        assertNull(graph.offer)
        assertEquals(0, platform.installs)
        assertEquals("41", store[AndroidCatalogue.UPDATE_SKIPPED])
        assertEquals(listOf("Install now", "Not now"), UpdateOffer.WORDS)
    }

    @Test
    fun afterAnUpdatePrismTvSaysOnceWhichVersionItIs() {
        assertNull(graph.notice)            // the first start says nothing
        assertEquals("0.1.40", store[AndroidCatalogue.VERSION_SEEN])
        store[AndroidCatalogue.VERSION_SEEN] = "0.1.39"
        val updated = AppGraph(store, platform, clockMs = { now })
        assertEquals("Prism TV is now version 0.1.40.", updated.notice)
        assertNull(AppGraph(store, platform, clockMs = { now }).notice)
    }

    @Test
    fun thePlayEditionHasNoUpdateRowsAndNeverLooks() {
        val play = FakePlatform(play = true)
        val g = AppGraph(store, play, clockMs = { now })
        g.autoCheck()
        assertEquals(emptyList<Boolean>(), play.looks)
        val system = g.settings.tabs.indexOfFirst { it.name == "System" }
        assertEquals(false, g.settings.entries(system).any { it.group.label == "Software update" })
    }

    @Test
    fun thePopUpShowsWholeChangesThatFitNotACutOffList() {
        val long = "Kodi 0.99.122: the next episode plays as an episode runs out, the banner on the bar's glass"
        val offer = UpdateOffer("1.0.0", "$long; Dolby Vision: Prism TV orders the decoders itself; A third change that is long enough to go past the budget for sure, it really is", 1300)
        val lines = offer.shortNotes().split("\n")
        assertEquals(listOf(long, "Dolby Vision: Prism TV orders the decoders itself"), lines)
        // one change longer than the budget is shortened at a word
        val one = UpdateOffer("1.0.0", "word ".repeat(80).trim()).shortNotes(50)
        assertEquals(true, one.endsWith("…") && one.length <= 50 && !one.contains("wor…"))
        assertEquals("", UpdateOffer("1.0.0", "").shortNotes())
    }
}
