package com.prismtv.tv

import com.prismtv.core.browse.MenuPlace
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.menu.CardSpot
import com.prismtv.tv.menu.PopMenuModel
import com.prismtv.tv.menu.PopRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prism TV's own menu: keys, a row that opens another menu, and where it opens. */
class PopMenuTest {
    @Test fun okRunsTheRowAfterClosing() {
        val pop = PopMenuModel(FocusMotion())
        val ran = mutableListOf<String>()
        pop.show(listOf(PopRow.of("Play") { ran += "play" }, PopRow.of("Rate…") { pop.show(listOf(PopRow("10 · Masterpiece") { ran += "10" }), heading = "Rate") }))
        assertTrue(pop.isOpen)
        pop.onKey(Nav.DOWN)
        pop.onKey(Nav.DOWN)      // past the last row: round to the first
        assertEquals(0, pop.at)
        pop.onKey(Nav.UP)        // and Up on the first goes round to the last
        assertEquals(1, pop.at)
        pop.onKey(Nav.OK)
        assertTrue(pop.isOpen)   // the rating list, opened by the row
        assertEquals("Rate", pop.heading)
        pop.onKey(Nav.OK)
        assertFalse(pop.isOpen)
        assertEquals(listOf("10"), ran)
    }

    @Test fun aShortPlainListInTheMiddleIsAnActionSheet() {
        val pop = PopMenuModel(FocusMotion())
        pop.show(listOf(PopRow("Open") {}, PopRow("Later") {}), heading = "Prism TV", note = "Choose where your watch history comes from.")
        assertTrue(pop.sheet)
        // more than six, a symbol, a red row, a card's place, a long note or a wide list: the menu as before
        pop.show((1..7).map { PopRow("$it") {} }, heading = "Seven")
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow.of("Play") {}, PopRow("Later") {}), heading = "Symbols")
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow("Remove", red = true) {}), heading = "Red")
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow("A") {}), place = MenuPlace(MenuPlace.Mode.BELOW, 10f, 10f), heading = "Placed")
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow("A") {}), heading = "Long", note = "x".repeat(PopMenuModel.SHEET_NOTE + 1))
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow("A") {}), heading = "Wide", wide = true)
        assertFalse(pop.sheet)
        pop.show(listOf(PopRow("A") {}))
        assertFalse(pop.sheet)
    }

    @Test fun backCloses() {
        val pop = PopMenuModel(FocusMotion())
        pop.show(listOf(PopRow.of("Remove from Watchlist") {}))
        assertTrue(pop.rows.single().red)
        assertEquals("do_not_disturb_on", pop.rows.single().symbol)
        pop.onKey(Nav.BACK)
        assertFalse(pop.isOpen)
    }

    @Test fun opensByTheCard() {
        val spot = CardSpot()
        assertNull(spot.place(4))
        spot.set(40f, 300f, 90f, 135f)
        assertEquals(MenuPlace.Mode.ABOVE, spot.place(4)?.mode)
        val pop = PopMenuModel(FocusMotion())
        pop.show(listOf(PopRow("Done") {}), place = spot.place(1), note = "A long synopsis")
        assertNull(pop.place)    // a synopsis is in the middle
    }
}
