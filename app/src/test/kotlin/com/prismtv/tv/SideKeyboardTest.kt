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

    @Test
    fun `Keyboard suggestions - completions in the chips for a search or a name, never for a link or a password`() {
        val asked = ArrayList<String>()
        kb.online = { true }
        kb.side.askOnline = { asked += it }
        kb.open(TextAsk("Search Music") {})
        kb.side.typeKeys("daft")
        assertEquals("daft", asked.last())
        // an answer for text that has moved on is dropped
        kb.side.heardOnline("daf", listOf("daf one"))
        assertTrue(kb.side.chips.isEmpty())
        kb.side.heardOnline("daft", listOf("daft punk", "Daft", "daft punk get lucky", "daft punk one more time", "daft punk discovery"))
        assertEquals(listOf("daft punk", "daft punk get lucky", "daft punk one more time"), kb.side.chips.map { it.text })
        // a link and a password never ask
        asked.clear()
        kb.open(TextAsk("Eclipse Music add-on link", hint = "https://…/manifest.json") {})
        kb.side.typeKeys("abc")
        kb.open(TextAsk("Jellyfin password (not kept)", secret = true) {})
        kb.side.typeKeys("abc")
        assertTrue(asked.isEmpty())
        // switched off
        kb.online = { false }
        kb.open(TextAsk("Row name") {})
        kb.side.typeKeys("abc")
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `Compact keyboard outside Search - every ask but a search on the card, only with ABC`() {
        kb.cardWanted = { true }
        kb.open(TextAsk("Row name") {})
        assertTrue(kb.sideOn && kb.card)
        kb.open(TextAsk("Jellyfin password (not kept)", secret = true) {})
        assertTrue(kb.card)
        kb.open(TextAsk("Search Music") {})
        assertTrue(kb.sideOn && !kb.card)
        // switched off, or Android's keyboard (no side keyboard): never the card
        kb.cardWanted = { false }
        kb.open(TextAsk("Row name") {})
        assertTrue(!kb.card)
        kb.cardWanted = { true }
        kb.sideWanted = { false }
        kb.open(TextAsk("Row name") {})
        assertTrue(!kb.card)
        kb.sideWanted = { true }
    }
}
