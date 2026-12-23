package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** His 14 Dec 2026: "Music still not playing from the eclipse addons. Remember some sources are Atmos." */
class EclipseStreamTest {
    /** Answers /stream with [answers] in turn; notes how long each ask was let take. */
    private class Slow(private val answers: List<HttpAnswer>) : Http {
        val waits = ArrayList<Int>()
        // (the manifest, for the add-on's name)
        override fun get(url: String, headers: Map<String, String>): HttpAnswer = HttpAnswer(404, "")
        override fun get(url: String, headers: Map<String, String>, readMs: Int): HttpAnswer {
            waits += readMs
            return answers[minOf(waits.size - 1, answers.size - 1)]
        }
    }

    private val song = """{"url":"https://cdn.example/a/b?sig=1","codec":"eac3","quality":"ATMOS"}"""

    @Test
    fun `a song's link is waited for half a minute and asked again when the add-on is busy`() {
        val web = Slow(listOf(HttpAnswer(503, ""), HttpAnswer(0, ""), HttpAnswer(200, song)))
        val slept = ArrayList<Long>()
        val s = EclipseAddon("https://addon.example/x/manifest.json", web) { slept += it }.streamId("42")
        assertEquals("https://cdn.example/a/b?sig=1", s.url)
        assertEquals(listOf(MusicWords.DOLBY_ATMOS), s.quality)
        assertEquals(listOf(30_000, 30_000, 30_000), web.waits)
        assertEquals(listOf(1_500L, 3_000L), slept)
    }

    @Test
    fun `asked once when another add-on is asked at the same time`() {
        val web = Slow(listOf(HttpAnswer(503, "")))
        val a = EclipseAddon("https://addon.example/x/manifest.json", web) { }
        val trouble = runCatching { a.streamId("42", quick = true) }.exceptionOrNull() as MusicTrouble
        assertEquals(503, trouble.status)
        assertEquals(1, web.waits.size)
    }

    @Test
    fun `a link that is a playlist of parts is known by what the add-on said or by its ending`() {
        fun said(k: String, v: String) = JsonObject(mapOf(k to JsonPrimitive(v)))
        assertEquals(MusicStream.HLS, MusicStream.kindOf("https://x/y", said("mimeType", "application/vnd.apple.mpegurl")))
        assertEquals(MusicStream.DASH, MusicStream.kindOf("https://x/y", said("type", "application/dash+xml")))
        assertEquals(MusicStream.HLS, MusicStream.kindOf("https://x/master.m3u8?token=1"))
        assertEquals(MusicStream.DASH, MusicStream.kindOf("https://x/manifest.MPD"))
        assertEquals("", MusicStream.kindOf("https://x/song.flac", said("codec", "flac")))
        assertEquals("", MusicStream.kindOf("https://x/stream/123?q=hls"))
    }

    @Test
    fun `when Atmos would not play, another add-on's plain copy is chosen`() {
        val atmos = MusicStream("https://a/1", quality = listOf(MusicWords.DOLBY_ATMOS), via = "Tido")
        val otherAtmos = MusicStream("https://b/1", quality = listOf(MusicWords.DOLBY_ATMOS), via = "Nebula")
        val flac = MusicStream("https://b/2", quality = listOf("Lossless"), via = "Other")
        assertEquals(flac, MusicStream.insteadOf(atmos, listOf(atmos, otherAtmos, flac)))
        assertEquals(otherAtmos, MusicStream.insteadOf(flac, listOf(flac, otherAtmos)))
        assertNull(MusicStream.insteadOf(atmos, listOf(atmos.copy(url = "https://a/2"))))
    }

    @Test
    fun `what an add-on sends, in words, as the add-on's music source page writes it`() {
        fun w(json: String) = MusicWords.codecWords(com.prismtv.core.net.parseJson(json) as JsonObject)
        assertEquals("FLAC  ·  24-bit  ·  96 kHz", w("""{"codec":"flac","bitDepth":24,"sampleRate":96000}"""))
        assertEquals("E-AC-3 JOC", w("""{"format":"eac3_joc"}"""))
        assertEquals("XYZ  ·  44.1 kHz", w("""{"codec":"xyz","sampleRate":44.1}"""))
        assertEquals("AAC  ·  44.1 kHz", w("""{"container":"mp4a","sampleRate":44100}"""))
        assertEquals("ALAC", w("""{"codec":"alac","bitDepth":"16","sampleRate":"bad"}"""))
        assertEquals("FLAC  ·  48 kHz", w("""{"codec":" FLAC ","sampleRate":48000.0}"""))
        assertEquals("", w("{}"))
        assertEquals("", MusicWords.codecWords(null))
        val s = EclipseAddon("https://addon.example/x/manifest.json", Slow(listOf(HttpAnswer(200, song)))) {}.streamId("42")
        assertEquals("E-AC-3", s.detail)
    }
}
