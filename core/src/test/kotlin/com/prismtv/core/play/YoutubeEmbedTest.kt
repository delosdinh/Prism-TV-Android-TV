package com.prismtv.core.play

import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Row
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class YoutubeEmbedTest {
    @Test
    fun `the page names the app as its address and plays the video`() {
        val page = YoutubeEmbed.page("M7lc1UVf-VE", "com.prismtv.tv")!!
        assertTrue("videoId:'M7lc1UVf-VE'" in page)
        assertTrue("widget_referrer:'https://com.prismtv.tv'" in page)
        assertTrue("origin:'https://com.prismtv.tv'" in page)
        assertTrue("https://www.youtube.com/iframe_api" in page)
        assertTrue("youtube-nocookie.com" in page)
        assertFalse("{" + "KEY}" in page || "{" + "BRIDGE}" in page)
        assertEquals("https://com.prismtv.tv/", YoutubeEmbed.baseUrl("com.prismtv.tv"))
    }

    @Test
    fun `subtitles tracks are read from the page and only language codes reach its script`() {
        val c = YoutubeEmbed.Captions.parse(
            """{"list":[{"code":"en","name":"English","kind":""},{"code":"pt-BR","name":"Portuguese (Brazil)","kind":"asr"},""" +
                """{"code":"x');alert(1);('","name":"bad","kind":""}],"now":"pt-BR"}""",
        )
        assertEquals(listOf("en", "pt-BR"), c.tracks.map { it.code })
        assertTrue(c.tracks[1].auto)
        assertEquals("Portuguese (Brazil)", c.words)
        assertEquals("", c.next())                           // after the last track: off
        assertEquals("en", c.copy(on = "").next())
        assertEquals("Off", c.copy(on = "").words)
        assertEquals(YoutubeEmbed.Captions.NONE, YoutubeEmbed.Captions.parse("not json"))
        assertEquals("captionsOn('zh-Hans')", YoutubeEmbed.captions("zh-Hans"))
        assertEquals("captionsOff()", YoutubeEmbed.captions(""))
        assertNull(YoutubeEmbed.captions("en');x('"))
        assertTrue(YoutubeEmbed.page("M7lc1UVf-VE", "com.prismtv.tv")!!.contains("onApiChange"))
    }

    @Test
    fun `only a YouTube id makes a page`() {
        assertNull(YoutubeEmbed.page("abc'; alert(1); '", "com.prismtv.tv"))
        assertNull(YoutubeEmbed.page("", "com.prismtv.tv"))
    }

    @Test
    fun `errors say what happened and which may still play in the YouTube app`() {
        assertFalse(YoutubeEmbed.failure(100).tryApp)
        assertTrue(YoutubeEmbed.failure(150).tryApp)
        assertTrue(YoutubeEmbed.failure(153).tryApp)
        assertTrue("YouTube itself" in YoutubeEmbed.failure(101).words)
    }

    @Test
    fun `Trailers from offers YouTube inside the app and the YouTube app`() {
        val row = AndroidCatalogue.rows.getValue("trailer_from") as Row.Pick
        assertEquals(listOf("imdb1080", "imdb720", "imdb480", "youtube", "youtube_app"), row.choices.map { it.value })
        assertTrue(Trailers.fromYoutube("youtube") && Trailers.fromYoutube("youtube_app") && !Trailers.fromYoutube("imdb720"))
        val shown = AndroidCatalogue.tabs.flatMap { t -> t.groups.flatMap { it.rows } }.filterIsInstance<Row.Pick>().first { it.id == "trailer_from" }
        assertEquals(row, shown)
        assertFalse("Kodi" in shown.help)
    }
}
