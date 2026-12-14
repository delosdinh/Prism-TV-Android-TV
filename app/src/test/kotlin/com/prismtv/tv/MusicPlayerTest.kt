package com.prismtv.tv

import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicEvent
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.SampleMusic
import com.prismtv.core.music.SilentEngine
import com.prismtv.tv.music.MusicPlayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The music that plays: a source or the box's player failing skips the song and is said, never stops the app. */
class MusicPlayerTest {
    private val said = mutableListOf<String>()
    private val kept = mutableListOf<Throwable?>()
    private val songs = (0 until 3).map { SampleMusic.song(it, 1, it) }

    private fun player(engine: MusicEngine, stream: suspend (com.prismtv.core.music.MusicItem) -> MusicStream) = MusicPlayer(
        engine = { engine },
        stream = stream,
        moreLike = { emptyList() },
        played = {},
        autoplay = { false },
        say = { said += it },
        background = { f -> runBlocking { f() } },
        trouble = { kept += it },
    )

    @Test
    fun aSourceThatFailsSkipsTheSong() {
        val engine = SilentEngine()
        var asked = 0
        val p = player(engine) { t ->
            asked++
            if (t.key == songs[0].key) error("a source answered in a way of its own") else MusicStream("https://example.invalid/${t.key}")
        }
        assertTrue(p.play(songs))
        assertEquals("the song, the next one, and the one after got ready", 3, asked)
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.single().contains("no stream"))
    }

    @Test
    fun aPlayerThatRefusesIsSaidAndTheNextSongTried() {
        val refusing = object : MusicEngine {
            override var listener: ((MusicEvent) -> Unit)? = null
            override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) = throw IllegalStateException("refused")
            override fun volume(level: Float) = Unit
            override fun pause() = Unit
            override fun resume() = Unit
            override fun seekTo(ms: Long) = Unit
            override fun stop() = Unit
            override val positionMs = 0L
            override val durationMs = 0L
            override val playing = false
            override val codec = ""
        }
        val p = player(refusing) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        assertFalse(p.playing)
        assertNull(p.now)
        assertEquals(3, kept.size)
        assertTrue(said.first().contains("stopped"))
    }
}
