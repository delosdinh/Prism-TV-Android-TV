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
}
