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

    @Test fun aSubMenuOpensOverItsListAndBackShowsTheListAgain() {
        // a list asked again after every pick (the Kodi skin's 0.99.139 menus.Staying): what a pick opens stands over it
        val pop = PopMenuModel(FocusMotion())
        val moved = mutableListOf<String>()
        fun list(at: Int = 0) {
            pop.show(
                listOf("1.  one", "2.  two").mapIndexed { n, words ->
                    PopRow(words, "link") {
                        pop.show(
                            listOf(PopRow("Move up") { moved += words; list(n) }, PopRow("Remove", red = true) {}),
                            heading = words, back = { list(n) }, over = true,
                        )
                    }
                },
                heading = "Links", at = at, wide = true,
            )
        }
        list()
        assertNull(pop.beneath)
        pop.onKey(Nav.DOWN)
        pop.onKey(Nav.OK)
        // the moves over the list, the list under them as it stood (its second row in focus)
        assertTrue(pop.isOpen)
        assertEquals("2.  two", pop.heading)
        assertEquals("Links", pop.beneath?.heading)
        assertEquals(1, pop.beneath?.at)
        // Back: the list again in its place, nothing under it
        pop.onKey(Nav.BACK)
        assertTrue(pop.isOpen)
        assertEquals("Links", pop.heading)
        assertEquals(1, pop.at)
        assertNull(pop.beneath)
        // a pick there: the list again as well
        pop.onKey(Nav.OK)
        assertEquals("Links", pop.beneath?.heading)
        pop.onKey(Nav.OK)
        assertEquals(listOf("2.  two"), moved)
        assertEquals("Links", pop.heading)
        assertNull(pop.beneath)
        // a menu a row opens without over takes the first one's place (Rate from a card's menu)
        pop.show(listOf(PopRow("Rate…") { pop.show(listOf(PopRow("10") {}), heading = "Rate") }))
        pop.onKey(Nav.OK)
        assertEquals("Rate", pop.heading)
        assertNull(pop.beneath)
        pop.close()
        assertFalse(pop.isOpen)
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
