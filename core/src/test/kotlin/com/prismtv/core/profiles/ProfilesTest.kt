package com.prismtv.core.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {
    @Test
    fun aBoxStartsWithOneProfileAndAddsMore() {
        val shelf = MemoryShelf()
        var now = 1_000_000L
        val book = ProfileBook(shelf) { now }
        assertEquals(listOf(Profile(Profiles.MAIN, "")), book.all)
        assertEquals("Main", book.active.shownName)
        assertFalse(book.many)

        val alex = book.add("   Alex \n Smith  ")!!
        assertEquals("Alex Smith", alex.name)
        assertEquals("the first avatar nobody has", "preset:0", alex.avatar)
        now += 1
        val kids = book.add("Kids")!!
        assertEquals("preset:1", kids.avatar)
        assertNull("no name, no profile", book.add("   "))
        assertTrue(book.many)
        assertEquals("adding does not switch", Profiles.MAIN, book.activeId)

        book.use(alex.id)
        assertEquals(alex.id, book.activeId)
        book.use("nobody")
        assertEquals(alex.id, book.activeId)

        assertTrue(book.rename(Profiles.MAIN, "Trung"))
        assertTrue(book.setAvatar(Profiles.MAIN, "preset:6"))
        assertEquals(Profile(Profiles.MAIN, "Trung", "preset:6"), book.all.first())

        assertFalse("the first profile stays", book.remove(Profiles.MAIN))
        assertFalse("nor the one in use", book.remove(alex.id))
        assertTrue(book.remove(kids.id))
        assertEquals(listOf(Profiles.MAIN, alex.id), book.all.map { it.id })

        // kept on the shelf: another book reads the same
        assertEquals(book.all, ProfileBook(shelf).all)
        assertEquals(alex.id, ProfileBook(shelf).activeId)
        // a removed profile in use falls back to the first
        shelf[ProfileBook.ACTIVE] = kids.id
        assertEquals(Profiles.MAIN, book.activeId)
    }

    @Test
    fun theListReadsTheLaunchersLinesAndEachProfileHasItsOwnFiles() {
        // the launcher's line: id, name, avatar, passcode hash, blocked, limit, downtime, kids, allowed
        val list = Profiles.decode("main\tSam\tpreset:0\t\t\t0\t\t\t\np-kids\tKids\tpreset:2\tabc\tdemo:x\t60\t\tkids\tapp/a\nmain\tAgain\t")
        assertEquals(listOf(Profile("main", "Sam", "preset:0"), Profile("p-kids", "Kids", "preset:2")), list)
        assertEquals(list, Profiles.decode(Profiles.encode(list)))
        assertEquals("Pet", Profiles.preset("preset:3")?.name)
        assertNull(Profiles.preset(""))
        assertNull(Profiles.preset("photo:content://x"))

        assertEquals("the first profile keeps the settings kept before", "prismtv_settings", Profiles.settingsFile(Profiles.MAIN))
        assertEquals("prismtv_settings_p-kids", Profiles.settingsFile("p-kids"))
        assertEquals("answers", Profiles.answersFolder(Profiles.MAIN))
        assertEquals("answers-p1x", Profiles.answersFolder("p1/../x"))
        assertEquals("p" + 1_765_000_000_000L.toString(36), Profiles.newId(1_765_000_000_000L))
        assertEquals(24, Profiles.cleanName("x".repeat(40)).length)
    }

    @Test
    fun aNewProfileStartsWithTheBoxsLookAndPlaybackButNoSignIns() {
        val stored = mapOf(
            "appearance" to "dark", "control_style" to "clear", "osd_hide_secs" to "3", "phone_key" to "k",
            "trakt_token" to "{}", "tmdb_api_key" to "x", "jellyfin_login" to "{}", "bar_order" to "home,music",
            "music_library" to "{}", "m3u_url" to "u", "status_trakt" to "ok",
        )
        assertEquals(
            mapOf("appearance" to "dark", "control_style" to "clear", "osd_hide_secs" to "3", "phone_key" to "k"),
            Profiles.startWith(stored),
        )
    }
}
