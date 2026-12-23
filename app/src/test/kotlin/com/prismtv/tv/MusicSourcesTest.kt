package com.prismtv.tv

import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicWords
import com.prismtv.tv.music.MusicSourcesModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The music's "Play from…" page (the add-on's 0.99.111 SourcesPage, prismtv-musicsources.xml). */
class MusicSourcesTest {
    private val song = MusicItem(src = "eclipse", kind = com.prismtv.core.music.MusicKind.TRACK, id = "eclipse|1", title = "Song", artist = "Artist", album = "Album")

    private fun row(via: String, quality: List<String> = emptyList(), detail: String = "", playing: Boolean = false) =
        MusicSourcesModel.Row(MusicStream("https://x.example/$via", quality = quality, via = via, detail = detail), playing)

    @Test
    fun `opens on the source that plays, OK picks the focused one, Back none`() {
        val m = MusicSourcesModel()
        val rows = listOf(row("Nebula", listOf(MusicWords.HI_RES)), row("Tidal", playing = true), row("Deezer"))
        var picked: MusicStream? = null
        m.open(song, rows) { picked = it }
        assertTrue(m.isOpen)
        assertEquals(1, m.at)
        assertEquals("2 of 3", m.counter)
        assertEquals("3 sources have this song", m.summary)
        assertEquals("Artist — Album", m.line)
        m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertEquals(0, m.at)
        m.onKey(Nav.OK)
        assertFalse(m.isOpen)
        assertSame(rows[0].stream, picked)
        assertEquals("Song", m.shown?.title)
        // Back: nothing picked
        picked = null
        m.open(song, rows) { picked = it }
        m.onKey(Nav.DOWN)
        m.onKey(Nav.BACK)
        assertFalse(m.isOpen)
        assertNull(picked)
    }

    @Test
    fun `tags, lines and the count read as the add-on's`() {
        val one = row("Nebula", listOf(MusicWords.DOLBY_ATMOS, MusicWords.LOSSLESS_WORD), "FLAC  ·  24-bit  ·  96 kHz", playing = true)
        assertEquals(listOf("DOLBY ATMOS" to 0xFF22A9A6, "LOSSLESS" to 0xFF5864D6), one.tags)
        assertEquals("Dolby Atmos · Lossless\nFLAC  ·  24-bit  ·  96 kHz\nPlaying now", one.details)
        val plain = row("Deezer")
        assertEquals(listOf("STANDARD" to 0xFF4B5563), plain.tags)
        assertEquals("Standard quality", plain.details)
        assertEquals("HI-RES LOSSLESS" to 0xFFE8862A, MusicSourcesModel.tag(MusicWords.HI_RES))
        val m = MusicSourcesModel()
        m.open(song, listOf(plain)) {}
        assertEquals("1 source has this song", m.summary)
    }

    @Test
    fun `a long list scrolls a row at a time and starts with the playing one in view`() {
        val m = MusicSourcesModel()
        val rows = (0 until 10).map { row("A$it", playing = it == 9) }
        m.open(song, rows) {}
        assertEquals(9, m.at)
        assertEquals(3, m.first)
        repeat(7) { m.onKey(Nav.UP) }
        assertEquals(2, m.at)
        assertEquals(2, m.first)
        repeat(20) { m.onKey(Nav.DOWN) }
        assertEquals(9, m.at)
        assertEquals(3, m.first)
    }
}
