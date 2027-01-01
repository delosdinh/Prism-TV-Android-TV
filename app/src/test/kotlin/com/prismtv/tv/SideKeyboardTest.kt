package com.prismtv.tv

import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.keyboard.KeyKind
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
    fun `the side keys' top row moves the cursor, and 123 turns to #+= and back`() {
        kb.open(TextAsk("Name of the new playlist") {})
        kb.type("dune")
        val side = kb.side
        fun goTo(kind: com.prismtv.core.keyboard.SideKind) {
            val target = side.rows.flatten().first { it.kind == kind }
            while (side.row != target.row) side.onKey(if (side.row < target.row) Nav.DOWN else Nav.UP)
            while (side.focusedKey?.kind != kind) side.onKey(Nav.RIGHT)
        }
        // the Kodi skin's 0.99.141 (Trung, 30 Dec 2026: "keyboard missing a move cursor right and left")
        goTo(com.prismtv.core.keyboard.SideKind.LEFT)
        side.onKey(Nav.OK)
        side.onKey(Nav.OK)
        assertEquals(2, side.back)
        kb.type("x")
        assertEquals("duxne", kb.current)
        // Delete rubs out the letter before the cursor
        goTo(com.prismtv.core.keyboard.SideKind.DELETE)
        side.onKey(Nav.OK)
        assertEquals("dune", kb.current)
        assertEquals(2, side.back)
        goTo(com.prismtv.core.keyboard.SideKind.RIGHT)
        repeat(4) { side.onKey(Nav.OK) }
        assertEquals(0, side.back)
        // one switch for numbers and symbols: 123, then #+= and 123 by turns; abc back to the letters
        goTo(com.prismtv.core.keyboard.SideKind.NUMBERS)
        assertEquals("123", side.focusedKey?.label)
        side.onKey(Nav.OK)
        assertEquals(com.prismtv.core.keyboard.SideGrid.NUMBERS, side.layer)
        assertEquals("#+=", side.focusedKey?.label)
        side.onKey(Nav.OK)
        assertEquals(com.prismtv.core.keyboard.SideGrid.SYMBOLS, side.layer)
        assertEquals("123", side.focusedKey?.label)
        side.onKey(Nav.OK)
        assertEquals(com.prismtv.core.keyboard.SideGrid.NUMBERS, side.layer)
        goTo(com.prismtv.core.keyboard.SideKind.ABC)
        side.onKey(Nav.OK)
        assertEquals(com.prismtv.core.keyboard.SideGrid.LETTERS, side.layer)
    }

    @Test
    fun `the bottom keys have the cursor keys either side of space`() {
        val k = KeyboardModel(FocusMotion()).apply { sideWanted = { false } }
        k.open(TextAsk("Name of the new playlist") {})
        assertEquals(
            listOf(KeyKind.LAYER, KeyKind.LEFT, KeyKind.SPACE, KeyKind.RIGHT, KeyKind.CLEAR, KeyKind.DONE),
            k.rows.last().map { it.kind },
        )
        assertEquals(10f, k.rows.last().sumOf { it.units.toDouble() }.toFloat())
        k.type("dune")
        while (k.row < k.rows.size - 1) k.onKey(Nav.DOWN)
        while (k.focused.kind != KeyKind.LEFT) k.onKey(Nav.RIGHT)
        k.onKey(Nav.OK)
        k.onKey(Nav.OK)
        assertEquals(2, k.back)
        k.type("x")
        assertEquals("duxne", k.text)
        k.onKey(Nav.RIGHT)
        k.onKey(Nav.OK)
        assertEquals("dux ne", k.text)
        k.onKey(Nav.PLAY_PAUSE)
        k.onKey(Nav.PLAY_PAUSE)
        assertEquals("dune", k.text)
        k.onKey(Nav.RIGHT)
        repeat(5) { k.onKey(Nav.OK) }
        assertEquals(0, k.back)
        // a whole new text puts the cursor at its end
        k.onKey(Nav.LEFT)
        k.onKey(Nav.LEFT)
        k.onKey(Nav.OK)
        assertEquals(1, k.back)
        k.replace("alien")
        assertEquals(0, k.back)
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
    fun `a search offers whole names first - what it found, then the service's - and one of the keyboard's own words`() {
        val words = com.prismtv.core.keyboard.WordPredictor.bundled(com.prismtv.core.keyboard.WordPredictor.MemoryStore())
        val k = KeyboardModel(FocusMotion(), predictor = { words }).apply { sideWanted = { true }; online = { true } }
        k.open(TextAsk("Search Music") {})
        k.side.typeKeys("birds of a fea")
        val own = k.side.chips
        assertTrue("the keyboard's own words for fea", own.size > 1)
        k.side.heardOnline("birds of a fea", listOf("birds of a feather", "birds of a feather lyrics"))
        assertEquals(listOf("birds of a feather", "birds of a feather lyrics", own.first().text), k.side.chips.map { it.text })
        // the page's own find comes before the service's, written as found
        k.side.heardFound("birds of a fea", listOf("BIRDS OF A FEATHER", "Feathers"))
        assertEquals(listOf("BIRDS OF A FEATHER", "birds of a feather lyrics"), k.side.chips.take(2).map { it.text })
        // OK on a whole name puts it in; on the keyboard's own word, that word
        k.side.onKey(com.prismtv.tv.Nav.UP)
        while (k.side.row != -1) k.side.onKey(com.prismtv.tv.Nav.UP)
        while (k.side.col != 0) k.side.onKey(com.prismtv.tv.Nav.LEFT)
        k.side.onKey(com.prismtv.tv.Nav.OK)
        assertEquals("BIRDS OF A FEATHER ", k.side.text)
    }

    @Test
    fun `a search's results as typed sit beside the keys - Right from the last column, OK picks with the keyboard closed`() = kotlinx.coroutines.runBlocking {
        var picked: String? = null
        val k = KeyboardModel(FocusMotion()).apply { sideWanted = { true } }
        k.open(TextAsk("Search channels", doneLabel = "Search", preview = { q ->
            listOf("BBC One", "BBC Two", "CNN").filter { com.prismtv.core.keyboard.Matching.matches(q, it) }.map { com.prismtv.tv.keyboard.PreviewCard(it) }
        }, pick = { card, text -> picked = "${card.title} for $text" }) {})
        k.side.typeKeys("bbc")
        k.lookAhead("bbc")
        assertEquals(listOf("BBC One", "BBC Two"), k.previewCards.map { it.title })
        // Right along the keys' row to its end, then over to the results
        repeat(6) { if (!k.inPreview) k.onKey(com.prismtv.tv.Nav.RIGHT) }
        assertTrue(k.inPreview)
        k.onKey(com.prismtv.tv.Nav.RIGHT)
        assertEquals(1, k.previewAt)
        k.onKey(com.prismtv.tv.Nav.BACK)
        assertFalse(k.inPreview)
        assertTrue(k.isOpen)
        repeat(6) { if (!k.inPreview) k.onKey(com.prismtv.tv.Nav.RIGHT) }
        k.onKey(com.prismtv.tv.Nav.OK)
        assertFalse(k.isOpen)
        assertEquals("BBC One for bbc", picked)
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
    @Test
    fun `QWERTY follows the keyboard's language - ñ, ç, AZERTY, QWERTZ, every row ten keys wide`() {
        val k = KeyboardModel(FocusMotion()).apply { sideWanted = { false } }
        fun letters(l: com.prismtv.core.keyboard.KeyboardLanguage): List<String> {
            k.language = { l }
            k.open(TextAsk("Search") {})
            return k.rows.drop(1).take(3).map { row -> row.filter { it.kind == KeyKind.CHAR }.joinToString("") { it.label } }
        }
        assertEquals(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), letters(com.prismtv.core.keyboard.KeyboardLanguage.English))
        assertEquals("asdfghjklñ", letters(com.prismtv.core.keyboard.KeyboardLanguage.Spanish)[1])
        assertEquals("asdfghjklç", letters(com.prismtv.core.keyboard.KeyboardLanguage.Portuguese)[1])
        assertEquals(listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), letters(com.prismtv.core.keyboard.KeyboardLanguage.French))
        assertEquals(listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), letters(com.prismtv.core.keyboard.KeyboardLanguage.German))
        com.prismtv.core.keyboard.KeyboardLanguage.entries.forEach { l ->
            // an indented row is indented on both sides
            KeyboardModel.lettersOf(l).forEach { row -> assertEquals(10f, row.sumOf { (2 * it.inset + it.units).toDouble() }.toFloat(), 0.01f) }
        }
        assertEquals(KeyboardModel.LETTERS, KeyboardModel.lettersOf(com.prismtv.core.keyboard.KeyboardLanguage.English))
    }
}
