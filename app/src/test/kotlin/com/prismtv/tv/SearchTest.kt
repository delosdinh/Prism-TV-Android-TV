package com.prismtv.tv

import com.prismtv.core.browse.SampleFeed
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.search.SearchModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val KEYS_START = com.prismtv.tv.keyboard.KeyboardModel.START_ROW to com.prismtv.tv.keyboard.KeyboardModel.START_COL
    private val opened = mutableListOf<String>()
    private val pages = mutableListOf<String>()
    private var closed = 0
    private val model = SearchModel(FocusMotion(), { SampleFeed }, { opened += it.title }, { closed++ }, { text, found ->
        pages += "$text: ${found.movies.size} ${found.shows.size} ${found.people.size}"
    })

    @Test
    fun resultsComeAsYouTypeAndSearchOpensTheResultsPage() {
        model.open()
        model.keys.type("or")
        runBlocking { model.search("or") }
        assertEquals(listOf("Northern Lights", "The Orchard"), model.results.map { it.title })
        assertFalse(model.inResults)
        // Search, the blue key: the results page (two films, no shows, two people)
        while (model.keys.row < 4) model.onKey(Nav.DOWN)
        while (model.keys.focused.label != "Done") model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertEquals(listOf("or: 2 0 2"), pages)
        assertTrue(model.keys.isOpen)
        // the top results from the keys: Up to the digits, the suggestions, then the results
        while (model.keys.row > 0) model.onKey(Nav.UP)
        repeat(model.suggestions.size + 1) { model.onKey(Nav.UP) }
        assertTrue(model.inResults)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertEquals(listOf("The Orchard"), opened)
        model.onKey(Nav.BACK)
        assertFalse(model.inResults)
        model.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun withAndroidsKeyboardBackPutsItAwayForTheSuggestionsThenLeaves() {
        model.keys.system = true
        model.open()
        // Android's keyboard has the arrows: one that reaches the page moves nothing; OK asks for the keyboard again
        model.onKey(Nav.RIGHT)
        assertEquals(KEYS_START, model.keys.row to model.keys.col)
        model.onKey(Nav.OK)
        assertEquals(1, model.keys.showAgain)
        model.keys.replace("or")
        runBlocking { model.search("or") }
        // Back puts the keyboard away: the suggestions (the person nearest), Up through them to the results
        model.onKey(Nav.BACK)
        assertEquals(2, model.suggestAt)
        assertEquals(0, closed)
        repeat(3) { model.onKey(Nav.UP) }
        assertTrue(model.inResults)
        // Down brings the keyboard back; with it Search's key opens the results page
        model.onKey(Nav.DOWN)
        assertFalse(model.inResults)
        assertEquals(-1, model.suggestAt)
        model.keys.submit()
        assertEquals(listOf("or: 2 0 2"), pages)
        // Back puts it away again, and Back from there leaves Search
        model.onKey(Nav.BACK)
        model.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun withAndroidsKeyboardBackWithNothingFoundLeavesAtOnce() {
        model.keys.system = true
        model.open()
        model.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun suggestionsOverTheTextSearchForATitleOrOpenAPerson() {
        model.open()
        model.keys.type("or")
        runBlocking { model.search("or") }
        assertEquals(listOf("Northern Lights", "The Orchard", "Ada North"), model.suggestions.map { it.label })
        assertEquals(listOf("Movie · 2020", "Movie · 2022", "Person"), model.suggestions.map { it.extra })
        // Up from the digits: the nearest suggestion (the person)
        while (model.keys.row > 0) model.onKey(Nav.UP)
        model.onKey(Nav.UP)
        assertEquals(2, model.suggestAt)
        model.onKey(Nav.OK)
        assertEquals(listOf("Ada North"), opened)
        // a title's suggestion searches for it and opens its results page when they come
        model.onKey(Nav.UP)
        model.onKey(Nav.OK)
        assertEquals("The Orchard", model.keys.text)
        assertTrue(pages.isEmpty())
        runBlocking { model.search("The Orchard") }
        assertEquals(listOf("The Orchard: 1 0 0"), pages)
        assertEquals(-1, model.suggestAt)
        // Up from the top suggestion goes to the results
        model.onKey(Nav.UP)
        assertEquals(0, model.suggestAt)
        model.onKey(Nav.UP)
        assertTrue(model.inResults)
    }

    /** The side keyboard (Trung, 13 Dec 2026): keys down the left, chips, results three across to the right. */
    @Test
    fun theSideKeyboardTypesCorrectsAndReachesTheResults() {
        val words = com.prismtv.core.keyboard.WordPredictor.bundled(com.prismtv.core.keyboard.WordPredictor.MemoryStore())
        val side = SearchModel(FocusMotion(), { SampleFeed }, { opened += it.title }, { closed++ }, { text, found ->
            pages += "$text: ${found.movies.size} ${found.shows.size} ${found.people.size}"
        }, predictor = { words })
        side.sideMode = true
        side.open()
        val kb = side.side
        fun press(label: String) {
            // walk to the key by its place in the grid, as the remote would
            val target = kb.rows.flatten().first { it.label == label }
            while (kb.row != target.row) side.onKey(if (kb.row < target.row) Nav.DOWN else Nav.UP)
            while (kb.rows[kb.row][kb.col] != target) side.onKey(Nav.RIGHT)
            side.onKey(Nav.OK)
        }
        // "a" first in focus, as on Apple TV
        assertEquals("a", kb.focusedKey?.label)
        "teh".forEach { press(it.toString()) }
        assertEquals("teh", side.text)
        assertTrue(kb.chips.size >= 2)
        press("space")
        assertEquals("the ", side.text)        // fixed at the space
        press("delete")
        assertEquals("teh", side.text)         // Delete straight after puts it back
        press("clear")
        assertEquals("", side.text)
        "or".forEach { press(it.toString()) }
        runBlocking { side.search("or") }
        assertEquals(2, side.results.size)
        // Right from a row's last key goes across to the results; Left from their first column comes back
        while (kb.col < kb.rows[kb.row].size - 1) side.onKey(Nav.RIGHT)
        side.onKey(Nav.RIGHT)
        assertTrue(side.inResults)
        side.onKey(Nav.RIGHT)
        side.onKey(Nav.OK)
        assertEquals(listOf("The Orchard"), opened)
        side.onKey(Nav.LEFT)
        side.onKey(Nav.LEFT)
        assertFalse(side.inResults)
        // the blue Search key opens the results page; held, a letter offers its accents
        press("Search")
        assertEquals(listOf("or: 2 0 2"), pages)
        press("e")
        side.onKey(Nav.BACK)                    // nothing open: Back leaves
        assertEquals(1, closed)
    }

    @Test
    fun aHeldLetterOffersItsAccents() {
        val side = SearchModel(FocusMotion(), { SampleFeed }, { }, { closed++ })
        side.sideMode = true
        side.open()
        val kb = side.side
        assertTrue(side.hold())                 // "a" in focus
        assertEquals(8, kb.accents?.size)
        side.onKey(Nav.RIGHT)
        side.onKey(Nav.OK)
        assertEquals("á", side.text)
        assertTrue(side.hold())
        side.onKey(Nav.BACK)                    // Back closes the strip, not Search
        assertEquals(null, kb.accents)
        assertEquals(0, closed)
    }
}
