package com.prismtv.core.music

import com.prismtv.core.photos.Photo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSaverTest {
    @Test
    fun `it opens after the box's screensaver time with no key while music plays, once a minute at most`() {
        val five = 5 * 60_000L
        assertTrue(MusicSaver.due(musicOn = true, minutes = 5, idleMs = five, open = false, sinceAskedMs = Long.MAX_VALUE))
        assertFalse(MusicSaver.due(true, 5, five - 1, false, Long.MAX_VALUE))
        assertFalse(MusicSaver.due(false, 5, five, false, Long.MAX_VALUE))
        assertFalse(MusicSaver.due(true, null, five, false, Long.MAX_VALUE))
        assertFalse(MusicSaver.due(true, 5, five, true, Long.MAX_VALUE))
        assertFalse(MusicSaver.due(true, 5, five, false, 30_000))
    }

    @Test
    fun `the box's time-out in whole minutes, none when there is no screensaver or it never starts`() {
        assertEquals(5, MusicSaver.minutesOf(300_000, true))
        assertEquals(1, MusicSaver.minutesOf(30_000, true))
        assertEquals(2, MusicSaver.minutesOf(90_000, true))
        assertNull(MusicSaver.minutesOf(300_000, false))
        assertNull(MusicSaver.minutesOf(Int.MAX_VALUE.toLong(), true))
        assertNull(MusicSaver.minutesOf(-1, true))
    }

    @Test
    fun `the album chosen is kept in the add-on's shape, a Kodi folder means every photo`() {
        val c = MusicSaver.Choice("plex", "42", "Holidays")
        val stored = MusicSaver.store(c)
        assertEquals(c, MusicSaver.choice(stored))
        assertTrue(stored.contains("\"kind\":\"album\""))
        assertEquals("Holidays", MusicSaver.name(stored))
        assertEquals("", MusicSaver.store(null))
        assertNull(MusicSaver.choice(""))
        assertEquals(MusicSaver.ALL_PHOTOS, MusicSaver.name(""))
        assertNull(MusicSaver.choice("""{"kind": "folder", "id": "smb://somewhere/photos", "title": "photos"}"""))
        assertEquals("An album", MusicSaver.name("""{"src": "emby", "kind": "album", "id": "7", "title": ""}"""))
    }

    @Test
    fun `the pictures are the photos' whole pictures, albums left out, at most five hundred`() {
        fun photo(i: Int, full: String = "full$i") = Photo("jellyfin", false, "$i", "thumb$i", full, "", "")
        val found = listOf(photo(1), photo(2, full = ""), Photo("jellyfin", true, "a", "t", "f", "", "Album"), photo(3, full = ""))
            .let { it.take(3) + Photo("jellyfin", false, "4", "", "", "", "") }
        assertEquals(listOf("full1", "thumb2"), MusicSaver.pictures(found) { })
        val many = (0 until 600).map { photo(it) }
        assertEquals(MusicSaver.MOST, MusicSaver.pictures(many) { it.reverse() }.size)
        assertEquals("full599", MusicSaver.pictures(many) { it.reverse() }.first())
    }
}
