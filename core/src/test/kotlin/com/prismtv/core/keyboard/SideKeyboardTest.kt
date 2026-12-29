package com.prismtv.core.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SideKeyboardTest {
    private val predictor = WordPredictor.bundled(WordPredictor.MemoryStore())

    private fun typing(known: Set<String> = emptySet()) = Typing(predictor, known = { it.lowercase() in known })

    private fun Typing.typeAll(s: String) = s.forEach { if (it == ' ') space() else type(it.toString()) }

    @Test
    fun theLauncherListsAreBundled() {
        assertTrue(predictor.isWord("the"))
        assertFalse(predictor.isWord("qzxv"))
        assertEquals("the", predictor.autoCorrection("rhe"))
        assertEquals("the", predictor.autoCorrection("teh"))
        assertNull(predictor.autoCorrection("watch"))
        assertNull(predictor.autoCorrection("café"))
        assertEquals("the", predictor.nextWords(null, "of", 3).first())
        assertEquals("York", predictor.nextWords(null, "new", 3).first())
        assertEquals("I'm", predictor.autoCorrection("im"))
    }

    @Test
    fun aSlipIsFixedAtASpaceAndDeletePutsItBack() {
        val t = typing()
        t.typeAll("teh ")
        assertEquals("the ", t.text)
        assertTrue(t.delete())
        assertEquals("teh", t.text)
        t.space()                       // left alone now, and learnt
        assertEquals("teh ", t.text)
        val again = typing()
        again.typeAll("teh ")
        assertEquals("teh ", again.text)
    }

    @Test
    fun aTitleWordIsNotCorrectedUnlessTheFixIsCommon() {
        val t = typing(known = setOf("bluey", "teh"))
        t.typeAll("bluey ")
        assertEquals("bluey ", t.text)
        t.clear()
        t.typeAll("teh ")               // "the" is among the commonest 300: fixed all the same (the skin's 0.99.22)
        assertEquals("the ", t.text)
    }

    @Test
    fun clearThenDeleteGivesTheTextBack() {
        val t = typing()
        t.typeAll("star wars")
        assertTrue(t.clear())
        assertEquals("", t.text)
        assertTrue(t.delete())
        assertEquals("star wars", t.text)
        assertFalse(typing().delete())
    }

    @Test
    fun chipsOfferTheWordTheFixAndCompletions() {
        val t = typing()
        t.typeAll("brea")
        val chips = t.chips
        assertEquals(Chip.Kind.TYPED, chips.first().kind)
        assertEquals("“brea”", chips.first().shown)
        assertTrue(chips.drop(1).any { it.text.startsWith("brea") })
        assertTrue(t.pick(1))
        assertTrue(t.text.endsWith(" "))
        assertTrue(t.text.startsWith("brea"))
        t.setText("")
        t.typeAll("of ")
        assertEquals(Chip.Kind.PREDICTION, t.chips.first().kind)
    }

    @Test
    fun doubleSpaceIsAFullStopAndVoiceIsTyped() {
        val t = typing()
        t.typeAll("hi  ")
        assertEquals("hi. ", t.text)
        val v = typing()
        v.typeAll("the")
        v.insertDictated(" dark knight ")
        assertEquals("the dark knight ", v.text)
    }

    @Test
    fun theCursorKeysMoveThroughTheTextAndTypingGoesInWhereItStands() {
        val v = typing()
        v.typeAll("batman")
        assertEquals(false, v.move(1))
        repeat(3) { assertEquals(true, v.move(-1)) }
        assertEquals("bat", v.text)
        assertEquals("man", v.after)
        assertEquals("batman", v.field)
        v.typeAll("s")
        assertEquals("batsman", v.field)
        assertEquals("man", v.after)
        v.delete()
        assertEquals("batman", v.field)
        repeat(9) { v.move(-1) }
        assertEquals("", v.text)
        assertEquals(false, v.move(-1))
        repeat(9) { v.move(1) }
        assertEquals("batman", v.text)
        assertEquals("", v.after)
    }

    @Test
    fun clearAndANewTextPutTheCursorBackAtTheEnd() {
        val v = typing()
        v.typeAll("dune")
        v.move(-1)
        v.move(-1)
        assertEquals(true, v.clear())
        assertEquals("", v.field)
        // Delete straight after Clear brings the whole text back, the cursor at its end
        v.delete()
        assertEquals("dune", v.text)
        assertEquals("", v.after)
        v.move(-1)
        v.setText("alien")
        assertEquals("alien", v.text)
        assertEquals("", v.after)
    }

    @Test
    fun anEmojiIsOneStepForTheCursor() {
        val v = typing()
        v.setText("a\uD83D\uDE00b")
        v.move(-1)
        v.move(-1)
        assertEquals("a", v.text)
        assertEquals("\uD83D\uDE00b", v.after)
        v.move(1)
        assertEquals("a\uD83D\uDE00", v.text)
    }

    @Test
    fun theGridHasTheSkinsShape() {
        for (layer in 0..2) {
            val rows = SideGrid.rows(layer)
            assertEquals(6, rows.size)
            assertEquals(26, rows.flatten().count { it.kind == SideKind.CHAR })
            rows.forEach { row -> assertEquals(6, row.sumOf { it.span }) }
        }
        assertEquals("a", SideGrid.rows(SideGrid.LETTERS)[1][0].label)
        assertEquals(SideKind.SEARCH, SideGrid.rows(0)[0].last().kind)
        // the top row as the Kodi skin's 0.99.141: abc, 123 (#+= among the numbers), the cursor keys, the microphone, Search
        assertEquals(listOf("abc", "123", "‹", "›", "mic", "Search"), SideGrid.rows(SideGrid.LETTERS)[0].map { it.label })
        assertEquals("#+=", SideGrid.rows(SideGrid.NUMBERS)[0][1].label)
        assertEquals("123", SideGrid.rows(SideGrid.SYMBOLS)[0][1].label)
        // Search is one wide now, over the last column
        assertEquals(5, SideGrid.nearest(0, 1, SideGrid.rows(0)[0][5].centre))
        assertEquals(listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā"), Accents.of("a", false))
        assertEquals("É", Accents.of("e", true)!![1])
        assertNull(Accents.of("b", false))
    }
}
