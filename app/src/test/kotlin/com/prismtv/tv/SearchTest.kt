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
}
