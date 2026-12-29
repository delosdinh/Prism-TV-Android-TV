package com.prismtv.tv

import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.tv.trailer.YoutubeModel
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class YoutubeModelTest {
    private val said = ArrayList<String>()
    private val apps = ArrayList<String>()
    private var closed = 0
    private var appTakes = true
    private val js = ArrayList<String>()

    private fun model() = YoutubeModel("com.prismtv.tv", say = { said += it }, openApp = { apps += it; appTakes }, close = { closed++ })
        .also { it.run = { s -> js += s } }

    @Test
    fun `keys drive YouTube's player and Back closes`() {
        val m = model()
        assertTrue(m.open("M7lc1UVf-VE", "A film"))
        m.run = { s -> js += s }
        m.onReady()
        m.onState(YoutubeEmbed.State.PLAYING.code)
        m.onKey(Nav.OK)
        assertEquals(YoutubeEmbed.PAUSE, js.last())
        m.onState(YoutubeEmbed.State.PAUSED.code)
        m.onKey(Nav.PLAY_PAUSE)
        assertEquals(YoutubeEmbed.PLAY, js.last())
        m.onTime(30.0, 120.0)
        m.onKey(Nav.RIGHT)
        assertEquals(YoutubeEmbed.seekBy(10), js.last())
        assertEquals(40.0, m.position, 0.001)
        m.onKey(Nav.BACK)
        assertNull(m.key)
        assertEquals(1, closed)
    }

    @Test
    fun `the subtitles button asks for the tracks, shows the first, then goes through them and off`() {
        // Trung, 29 Dec 2026: "I can't seem to navigate to the cc ... here": YouTube's own CC button takes no remote
        val m = model()
        m.open("M7lc1UVf-VE", "A song")
        assertEquals("Subtitles", m.captionsWords)
        m.nextCaptions()                                     // not ready yet: nothing asked
        assertTrue(js.isEmpty())
        m.onReady()
        m.nextCaptions()
        assertEquals(YoutubeEmbed.CAPTIONS_ASK, js.last())
        assertEquals("Subtitles…", m.captionsWords)
        m.onTracks("""{"list":[{"code":"en","name":"English","kind":""},{"code":"fr","name":"French","kind":"asr"}],"now":""}""")
        assertEquals("captionsOn('en')", js.last())         // asked by the button: the first track goes on
        m.onTracks("""{"list":[{"code":"en","name":"English","kind":""},{"code":"fr","name":"French","kind":"asr"}],"now":"en"}""")
        assertEquals("Subtitles · English", m.captionsWords)
        m.nextCaptions()
        assertEquals("captionsOn('fr')", js.last())
        m.onTracks("""{"list":[],"now":"fr"}""")             // an empty list told later keeps the tracks known
        assertEquals("Subtitles · French", m.captionsWords)
        m.nextCaptions()
        assertEquals("captionsOff()", js.last())
        m.onTracks("""{"list":[],"now":""}""")
        assertEquals("Subtitles · Off", m.captionsWords)
        // a new video starts knowing nothing; one with no tracks says so
        m.open("dQw4w9WgXcQ", "Another")
        assertEquals("Subtitles", m.captionsWords)
        m.onTracks("""{"list":[],"now":""}""")
        assertEquals("No subtitles", m.captionsWords)
    }

    @Test
    fun `the end closes the page`() {
        val m = model()
        m.open("M7lc1UVf-VE", "A film")
        m.onState(YoutubeEmbed.State.ENDED.code)
        assertNull(m.key)
        assertEquals(1, closed)
    }

    @Test
    fun `a trailer that plays only on YouTube goes to the YouTube app, else says why`() {
        val m = model()
        m.open("M7lc1UVf-VE", "A film")
        m.onError(150)
        assertEquals(listOf("M7lc1UVf-VE"), apps)
        assertTrue(said.isEmpty())
        appTakes = false
        m.open("M7lc1UVf-VE", "A film")
        m.onError(150)
        assertTrue("YouTube itself" in said.last())
        m.open("M7lc1UVf-VE", "A film")
        m.onError(100)
        assertEquals(2, apps.size)
        assertTrue("no longer" in said.last())
    }

    @Test
    fun `no answer from YouTube closes the page, but a late timeout from an earlier trailer does nothing`() {
        val m = model()
        m.open("M7lc1UVf-VE", "A film")
        val first = m.opened
        m.open("aqz-KE-bpKQ", "Another")
        m.timedOut(first)
        assertEquals("aqz-KE-bpKQ", m.key)
        m.timedOut(m.opened)
        assertNull(m.key)
        assertTrue("didn’t answer" in said.last())
        assertFalse(m.open("not a key!", "x"))
    }
}
