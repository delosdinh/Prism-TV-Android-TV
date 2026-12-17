package com.prismtv.core.keyboard

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Keyboard suggestions, as the add-on's suggest.py. */
class SuggestTest {
    @Test
    fun `only plain words leave the box`() {
        assertTrue(Suggest.allowed("breaking bad"))
        assertTrue(Suggest.allowed("rock & roll"))
        assertTrue(Suggest.allowed("phở"))
        assertFalse(Suggest.allowed("a"))
        assertFalse(Suggest.allowed("blade runner 2049"))
        assertFalse(Suggest.allowed("me@example"))
        assertFalse(Suggest.allowed("https://example"))
        assertFalse(Suggest.allowed("example.com"))
        assertFalse(Suggest.allowed("eyJhbGciOi"))
        assertFalse(Suggest.allowed("supercalifragilisticexpialidocious"))
        assertFalse(Suggest.allowed("**"))
    }

    @Test
    fun `the service's answer read, the text itself left out, kept a day`() {
        var asked = 0
        var link = ""
        val http = object : Http {
            override fun get(url: String, headers: Map<String, String>): HttpAnswer {
                asked++
                link = url
                return HttpAnswer(200, """["daft",["daft punk","Daft","daft punk get lucky"]]""")
            }
        }
        var now = 0L
        val s = Suggest(http) { now }
        assertEquals(listOf("daft punk", "daft punk get lucky"), s.words("daft "))
        assertTrue(link.startsWith(Suggest.URL + "?"))
        assertTrue(link.contains("q=daft"))
        assertEquals(listOf("daft punk", "daft punk get lucky"), s.words("Daft"))
        assertEquals(1, asked)
        now += 25L * 3600 * 1000
        s.words("daft")
        assertEquals(2, asked)
        // a code is never asked about
        assertTrue(s.words("abc123").isEmpty())
        assertEquals(2, asked)
    }
}
