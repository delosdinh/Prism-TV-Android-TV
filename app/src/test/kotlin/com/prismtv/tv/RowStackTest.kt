package com.prismtv.tv

import com.prismtv.tv.home.RowStack
import org.junit.Assert.assertEquals
import org.junit.Test

class RowStackTest {
    private val posters = List(6) { 179f }

    @Test
    fun theFocusedRowStandsAtTheTopWithTheRowsAfterItBelowAndOnePastTheFoot() {
        // the first row focused: rows 0 and 1 on the screen, row 2 just past the foot (540), nothing above
        assertEquals(listOf(0 to 199f, 1 to 378f, 2 to 557f), RowStack.places(posters, 0, 199f, 540f))
    }

    @Test
    fun theRowBeforeTheFocusedOneWaitsJustAboveIt() {
        assertEquals(listOf(1 to 20f, 2 to 199f, 3 to 378f, 4 to 557f), RowStack.places(posters, 2, 199f, 540f))
    }

    @Test
    fun rowsOfDifferentHeightsStackByTheirOwnHeights() {
        val mixed = listOf(143.5f, 179f, 389f, 143.5f)
        // row 2 starts before the foot, so the row after it is drawn too (off the screen)
        assertEquals(listOf(0 to 199f, 1 to 342.5f, 2 to 521.5f, 3 to 910.5f), RowStack.places(mixed, 0, 199f, 540f))
        assertEquals(listOf(1 to 114f - 179f, 2 to 114f, 3 to 503f), RowStack.places(mixed, 2, 114f, 540f))
    }

    @Test
    fun theLastRowFocusedAndNoRows() {
        assertEquals(listOf(4 to 20f, 5 to 199f), RowStack.places(posters, 5, 199f, 540f))
        assertEquals(listOf(4 to 20f, 5 to 199f), RowStack.places(posters, 9, 199f, 540f))
        assertEquals(emptyList<Pair<Int, Float>>(), RowStack.places(emptyList(), 0, 199f, 540f))
    }

    @Test
    fun theGuideKeepsTheFocusedRowInTheMiddleOfItsNineNames() {
        assertEquals(0, RowStack.guideStart(5, 4))
        assertEquals(0, RowStack.guideStart(20, 3))
        assertEquals(1, RowStack.guideStart(20, 5))
        assertEquals(11, RowStack.guideStart(20, 15))
        assertEquals(11, RowStack.guideStart(20, 19))
    }
}
