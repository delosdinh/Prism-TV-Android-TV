package com.prismtv.tv

import com.prismtv.core.profiles.Profiles
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.profiles.MemoryProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who is watching: the profiles from the Control Centre, adding one, changing it, switching, the question at start. */
class ProfilesAppTest {
    private class FakePlatform : Platform {
        override val play = false
        override val versionName = "0.1.0"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
        override val profiles = MemoryProfiles()
    }

    private val platform = FakePlatform()
    private val store = SettingsStore(MemoryBackend(mapOf("appearance" to "dark", "trakt_token" to "{}")))
    private val graph = AppGraph(store, platform, minutesNow = { 12 * 60 }, clockMs = { 1_000_000L })
    private val host get() = platform.profiles

    private fun words() = graph.pop.rows.map { it.words + if (it.note.isNotEmpty()) " (${it.note})" else "" }

    private fun pick(words: String) {
        val at = graph.pop.rows.indexOfFirst { it.words == words }
        assertTrue("no row $words in ${words()}", at >= 0)
        graph.pop.rows[at].run()
    }

    @Test
    fun aProfileIsAddedChangedAndSwitchedTo() {
        // the Control Centre's picture opens who is watching
        graph.openControlCentre()
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.UP)
        assertEquals(CcItem.PROFILE, graph.cc.focus)
        graph.onKey(Nav.OK)
        assertTrue(graph.pop.isOpen)
        assertEquals("Profile", graph.pop.heading)
        assertEquals(listOf("Main (Current)", "Restrict this profile…", "Add a profile…", "Change profiles…"), words())
        assertEquals("", graph.pop.rows.first().avatar)

        // a new profile: its name, then it starts with this one's look but none of its sign-ins
        pick("Add a profile…")
        assertTrue(graph.keyboard.isOpen)
        graph.keyboard.type("  Alex ")
        graph.keyboard.submit()
        val alex = host.book.all.last()
        assertEquals("Alex", alex.name)
        assertEquals(mapOf("appearance" to "dark", "version_seen" to "0.1.0"), host.seeded[alex.id])
        assertEquals("Alex is ready", graph.pop.heading)
        assertEquals(listOf("Switch to Alex", "Stay as Main"), words())
        pick("Stay as Main")
        assertFalse(graph.pop.isOpen)
        assertNull(host.switched)

        // its picture and name changed
        graph.profiles.open()
        pick("Change profiles…")
        assertEquals(listOf("Main (Current)", "Alex"), words())
        pick("Alex")
        assertEquals(listOf("Rename…", "Picture…", "Remove Alex…"), words())
        pick("Picture…")
        assertEquals("Picture for Alex", graph.pop.heading)
        assertEquals(13, graph.pop.rows.size)
        pick("Cinema")
        assertEquals("preset:6", host.book.all.last().avatar)
        graph.profiles.change()
        pick("Alex")
        pick("Rename…")
        assertEquals("Alex", graph.keyboard.text)
        graph.keyboard.replace("Alexandra")
        graph.keyboard.submit()
        assertEquals("Alexandra", host.book.all.last().name)

        // the first profile and the one in use cannot be removed
        graph.profiles.change()
        pick("Main")
        assertEquals(listOf("Rename…", "Picture…"), words())

        // switching: Prism TV opens again as that profile
        graph.profiles.open()
        pick("Alexandra")
        assertEquals(alex.id, host.switched)
        assertEquals(alex.id, host.book.activeId)
        assertEquals("preset:6", graph.profiles.avatar)
        assertEquals("preset:6", graph.cc.face)
    }

    @Test
    fun aRemovedProfileTakesItsSettingsWithIt() {
        val kids = host.book.add("Kids")!!
        graph.profiles.change()
        pick("Kids")
        pick("Remove Kids…")
        assertEquals("Remove Kids?", graph.pop.heading)
        pick("Remove Kids")
        assertEquals(listOf(kids.id), host.forgotten)
        assertEquals(listOf(Profiles.MAIN), host.book.all.map { it.id })
    }

    @Test
    fun withMoreThanOneProfileItAsksWhoIsWatchingOnceHomeIsUp() {
        // one profile: no question
        assertFalse(graph.profiles.askAtStart())
        val second = AppGraph(store, platform, minutesNow = { 12 * 60 }, clockMs = { 1_000_000L })
        host.book.add("Alex")
        assertTrue(second.profiles.askAtStart())
        assertEquals("Who’s watching?", second.pop.heading)
        assertEquals(listOf("Main (Current)", "Alex"), second.pop.rows.map { it.words + if (it.note.isNotEmpty()) " (${it.note})" else "" })
        assertFalse("once a start", second.profiles.askAtStart())
        // Ask who's watching off: no question
        store.set("profile_ask", false)
        val third = AppGraph(store, platform, minutesNow = { 12 * 60 }, clockMs = { 1_000_000L })
        assertFalse(third.profiles.askAtStart())
    }

    @Test
    fun aRestrictedProfileHidesWhatItShouldAndAsksForItsPin() {
        host.book.add("Alex")
        graph.profiles.open()
        pick("Restrict this profile…")
        pick("Set it up")
        // the PIN, twice (four digits or more)
        graph.keyboard.type("12")
        graph.keyboard.submit()
        assertEquals("The PIN needs at least 4 digits, and digits only", graph.notice)
        graph.profiles.open()
        pick("Restrict this profile…")
        pick("Set it up")
        graph.keyboard.type("2468")
        graph.keyboard.submit()
        graph.keyboard.type("2468")
        graph.keyboard.submit()
        assertEquals("Titles shown in this profile", graph.pop.heading)
        pick("Older kids: also PG, TV-Y7, TV-PG")
        assertEquals("Also hidden in this profile", graph.pop.heading)
        // Music starts shown; ticked here, it goes too
        pick("Music")
        pick("Done")
        val limits = graph.lock.limits
        assertTrue(limits.active)
        assertEquals(7, limits.maxAge)
        assertTrue(limits.hides("search"))
        assertTrue(limits.hides("music"))
        assertFalse(limits.hides("photos"))
        assertEquals("the PIN itself is kept nowhere", false, store[com.prismtv.core.profiles.Restrictions.ID].contains("2468"))
        assertFalse(graph.home.hubs.any { it.id == "music" })

        // pages it hides say so; a person's page and an unrated title do not open
        graph.openSearch()
        assertEquals(Screen.HOME, graph.screen)
        assertEquals("Search is off in this profile", graph.notice)
        graph.openUpcoming()
        assertEquals(Screen.HOME, graph.screen)
        graph.openTitle(com.prismtv.core.browse.Title(com.prismtv.core.browse.Kind.PERSON, 5, "Someone"))
        assertEquals("Not in this profile", graph.notice)
        assertEquals(Screen.HOME, graph.screen)

        // settings: the PIN first; a wrong one keeps them shut, a right one opens them for ten minutes
        graph.openSettings()
        assertTrue(graph.keyboard.isOpen)
        graph.keyboard.type("1111")
        graph.keyboard.submit()
        assertEquals("Wrong PIN", graph.notice)
        assertEquals(Screen.HOME, graph.screen)
        graph.openSettings()
        graph.keyboard.type("2468")
        graph.keyboard.submit()
        assertEquals(Screen.SETTINGS, graph.screen)
        graph.goHome()
        graph.openSettings()
        assertFalse(graph.keyboard.isOpen)
        assertEquals(Screen.SETTINGS, graph.screen)
        graph.goHome()

        // leaving the profile asks for its PIN, and the row says so
        graph.profiles.open()
        assertEquals(listOf("Main (Current)", "Alex (Asks for this profile’s PIN)", "Restrictions: on… (Older kids · Asks for the PIN)", "Add a profile…", "Change profiles…"), words())
        pick("Alex")
        assertTrue(graph.keyboard.isOpen)
        assertNull(host.switched)
        graph.keyboard.type("2468")
        graph.keyboard.submit()
        assertEquals(host.book.all.last().id, host.switched)
    }

    @Test
    fun restrictionsAreTurnedOffAndRemovedWithThePin() {
        store.set(com.prismtv.core.profiles.Restrictions.ID, com.prismtv.core.profiles.Restrictions.write(
            com.prismtv.core.profiles.Restrictions.withPin(com.prismtv.core.profiles.Limits(on = true, maxAge = 0), "0000"),
        ))
        graph.profiles.open()
        pick("Restrictions: on…")
        graph.keyboard.type("0000")
        graph.keyboard.submit()
        assertEquals("Restrictions", graph.pop.heading)
        pick("Turn restrictions off")
        assertFalse(graph.lock.limits.active)
        assertTrue(graph.lock.limits.isSet)
        graph.profiles.open()
        pick("Restrictions: off…")
        graph.keyboard.type("0000")
        graph.keyboard.submit()
        pick("Remove the restrictions and the PIN")
        pick("Remove them")
        assertFalse(graph.lock.limits.isSet)
        assertEquals("", store[com.prismtv.core.profiles.Restrictions.ID])
    }
}
