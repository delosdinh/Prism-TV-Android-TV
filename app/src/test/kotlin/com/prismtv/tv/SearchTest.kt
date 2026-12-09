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
    private val opened = mutableListOf<String>()
    private var closed = 0
    private val model = SearchModel(FocusMotion(), { SampleFeed }, { opened += it.title }, { closed++ })

    @Test
    fun resultsComeAsYouTypeAndSearchOrUpGoesToThem() {
        model.open()
        model.keys.type("or")
        runBlocking { model.search("or") }
        assertEquals(listOf("Northern Lights", "The Orchard"), model.results.map { it.title })
        assertFalse(model.inResults)
        // Search, the blue key
        while (model.keys.row < 4) model.onKey(Nav.DOWN)
        while (model.keys.focused.label != "Done") model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertTrue(model.inResults)
        assertTrue(model.keys.isOpen)
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.OK)
        assertEquals(listOf("The Orchard"), opened)
        model.onKey(Nav.BACK)
        assertFalse(model.inResults)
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
        // a title's suggestion searches for it, and its results take the focus
        model.onKey(Nav.UP)
        model.onKey(Nav.OK)
        assertEquals("The Orchard", model.keys.text)
        runBlocking { model.search("The Orchard") }
        assertTrue(model.inResults)
        assertEquals(-1, model.suggestAt)
        // Back from the results goes to the keys; Up from the top suggestion goes to the results
        model.onKey(Nav.BACK)
        model.onKey(Nav.UP)
        assertEquals(0, model.suggestAt)
        model.onKey(Nav.UP)
        assertTrue(model.inResults)
    }
}
