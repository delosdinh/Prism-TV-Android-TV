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
