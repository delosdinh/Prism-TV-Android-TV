package com.prismtv.tv

import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.keyboard.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every ask for text on the side keyboard with ABC (Trung, 15 Dec 2026), as the Kodi skin's keyboard. */
class SideKeyboardTest {
    private val said = ArrayList<Boolean>()
    private val kb = KeyboardModel(FocusMotion(), dictate = { said += it }).apply { sideWanted = { true } }

    @Test
    fun `an ask opens on the side keys, types with them and hands the text over with the tick`() {
        var got: String? = null
        kb.open(TextAsk("Name of the new playlist") { got = it })
        assertTrue(kb.isSide)
        // a, then right to b
        kb.onKey(Nav.OK)
        kb.onKey(Nav.RIGHT)
        kb.onKey(Nav.OK)
        assertEquals("ab", kb.current)
        kb.type(" mix")
        kb.submit()
        assertEquals("ab mix", got)
        assertFalse(kb.isOpen)
    }

    @Test
    fun `Back leaves without the text, and the phone types into it`() {
        var got: String? = null
        kb.open(TextAsk("Search Music") { got = it })
        kb.replace("daft punk")
        assertEquals("daft punk", kb.current)
        kb.onKey(Nav.BACK)
        assertFalse(kb.isOpen)
        assertNull(got)
    }

    @Test
    fun `what each ask wants - searches corrected, links letter for letter, passwords never said`() {
        assertEquals(Words.SEARCH, TextAsk("Search Music") {}.words)
        assertEquals(Words.SEARCH, TextAsk("Weather place", doneLabel = "Search") {}.words)
        assertEquals(Words.PLAIN, TextAsk("Eclipse Music add-on link", hint = "https://…/manifest.json") {}.words)
        assertEquals(Words.PLAIN, TextAsk("Jellyfin server address", hint = "For example 192.168.1.10:8096") {}.words)
        assertEquals(Words.PLAIN, TextAsk("Jellyfin user name") {}.words)
        assertEquals(Words.TEXT, TextAsk("Row name") {}.words)
        assertEquals(Words.SECRET, TextAsk("Jellyfin password (not kept)", secret = true) {}.words)
        kb.open(TextAsk("Jellyfin password (not kept)", secret = true) {})
        // the microphone key does nothing for a password
        kb.side.onKey(Nav.UP)
        repeat(3) { kb.side.onKey(Nav.RIGHT) }
        kb.side.onKey(Nav.OK)
        assertTrue(said.isEmpty())
    }

    @Test
    fun `with Android's keyboard chosen the ask stays off the side keys`() {
        kb.sideWanted = { false }
        kb.open(TextAsk("Row name") {})
        assertFalse(kb.isSide)
        kb.type("x")
        assertEquals("x", kb.current)
    }
}
