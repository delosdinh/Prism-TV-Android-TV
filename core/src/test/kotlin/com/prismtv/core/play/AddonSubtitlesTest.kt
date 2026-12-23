package com.prismtv.core.play

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.stremio.Addon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonSubtitlesTest {
    private val manifest = """{"id":"subs","name":"Subtitles","resources":["subtitles"],"types":["movie","series"],"idPrefixes":["tt"]}"""
    private val streamsOnly = """{"id":"src","name":"Streams","resources":["stream"],"types":["movie","series"]}"""

    private val http = object : Http {
        val asked = mutableListOf<String>()
        override fun get(url: String, headers: Map<String, String>): HttpAnswer {
            asked += url
            return when {
                url == "https://subs.example/manifest.json" -> HttpAnswer(200, manifest)
                url == "https://src.example/manifest.json" -> HttpAnswer(200, streamsOnly)
                url.startsWith("https://subs.example/subtitles/series/tt0000001%3A1%3A2") -> HttpAnswer(
                    200,
                    """{"subtitles":[{"id":"1","url":"https://s/1.srt","lang":"eng"},{"id":"2","url":"https://s/2.srt","lang":"vie"},{"id":"3","url":"https://s/3.srt","lang":"eng"},{"id":"4","lang":"fre"}]}""",
                )
                else -> HttpAnswer(404, "")
            }
        }
    }

    @Test
    fun theBestInEachOfYourLanguagesFromTheAddonsThatOfferSubtitles() {
        val (type, id) = AddonSubtitles.stremioId("tt0000001", 1, 2)!!
        val offers = AddonSubtitles.find(http, listOf("https://subs.example/manifest.json", "https://src.example/manifest.json"), type, id, mutableMapOf<String, Addon>())
        // the one without a link is left out; the streams-only add-on isn't asked for subtitles
        assertEquals(listOf("en", "vi", "en"), offers.map { it.language })
        assertEquals(0, http.asked.count { it.startsWith("https://src.example/subtitles") })
        val picked = AddonSubtitles.pick(offers, listOf("vi", "en", "fr"))
        assertEquals(listOf("https://s/2.srt", "https://s/1.srt"), picked.map { it.url })
        assertNull(AddonSubtitles.stremioId("", 1, 2))
        assertEquals("movie" to "tt9", AddonSubtitles.stremioId("tt9", null, null))
    }

    @Test
    fun withOnlyMyLanguagesOffTheOtherLanguagesComeAfterMineOneEach() {
        val o = { u: String, l: String -> AddonSubtitles.Offer("https://s/$u.srt", l, "Subs") }
        val offers = listOf(o("1", "fr"), o("2", "en"), o("3", "fr"), o("4", "de"), o("5", "vi"), o("6", ""))
        assertEquals(listOf("en", "vi", "fr", "de"), AddonSubtitles.pickAll(offers, listOf("en", "vi")).map { it.language })
        assertEquals(listOf("en", "fr"), AddonSubtitles.pickAll(offers, listOf("en"), more = 1).map { it.language })
    }

    @Test
    fun onlyRealSubtitlesAreKept() {
        assertNull(AddonSubtitles.asText("<html>Too many requests</html>"))
        assertNull(AddonSubtitles.asText("""{"error":"x"}"""))
        assertNull(AddonSubtitles.asText(""))
        val srt = "﻿1\n00:00:01,000 --> 00:00:02,000\nHello\n"
        assertEquals("srt", AddonSubtitles.kind(AddonSubtitles.asText(srt)!!))
        assertEquals("vtt", AddonSubtitles.kind("WEBVTT\n\n00:01.000 --> 00:02.000\nHi"))
        assertEquals("ass", AddonSubtitles.kind("[Script Info]\nTitle: x"))
    }
}
