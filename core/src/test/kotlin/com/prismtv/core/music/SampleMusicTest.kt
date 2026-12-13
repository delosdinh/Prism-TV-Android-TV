package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleMusicTest {
    private object NoWeb : Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }

    @Test
    fun `the made-up music fills the hub without the web`() {
        var kept = ""
        val hub = MusicHub(NoWeb, MemoryCache(), { id -> if (id.startsWith("music_") && id != "music_catalog") "false" else "" }, { null },
            MusicLibrary({ kept }, { kept = it }), standIns = mapOf("catalog" to SampleMusic))
        val rows = hub.homeRows()
        assertEquals("Top Songs in Australia", rows.first().title)
        assertTrue(rows.any { r -> r.items.any { it.kind == MusicKind.MOOD } })
        assertEquals(11, hub.tracksOf(SampleMusic.album(1)).size)
        val s = hub.stream(SampleMusic.song(0))
        assertEquals(SilentEngine.URL, s.url)
        assertEquals(9, SampleMusic.lyrics(SampleMusic.song(0)).lines.size)
    }

    @Test
    fun `the silent player keeps time, pauses and seeks`() {
        var now = 0L
        val e = SilentEngine { now }
        val heard = ArrayList<MusicEvent>()
        e.listener = { heard += it }
        e.play(SilentEngine.URL, emptyMap(), "t", "a", "")
        now = 5_000
        assertEquals(5_000L, e.positionMs)
        e.pause()
        now = 9_000
        assertEquals(5_000L, e.positionMs)
        assertFalse(e.playing)
        e.resume()
        now = 10_000
        assertEquals(6_000L, e.positionMs)
        e.seekTo(1_000)
        assertEquals(1_000L, e.positionMs)
        e.stop()
        assertEquals(0L, e.positionMs)
        assertEquals(listOf(MusicEvent.Started, MusicEvent.Playing(false), MusicEvent.Playing(true)), heard)
    }
}
