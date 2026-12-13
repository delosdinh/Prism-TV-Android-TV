package com.prismtv.core.sync

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class AlertsTest {
    private val today = LocalDate.parse("2026-12-13")

    private fun ep(show: String, id: Int, s: Int, e: Int, air: String) =
        Title(Kind.EPISODE, id, "Ep", showTitle = show, season = s, episode = e, airDate = air)

    @Test
    fun onlyTheWeekEitherSideIsShownWithTheAddOnsWords() {
        val next = listOf(
            ep("Old", 1, 1, 2, "2026-11-01"), ep("Out", 2, 3, 4, "2026-12-08"), ep("Now", 3, 1, 1, "2026-12-13"),
            ep("Soon", 4, 2, 5, "2026-12-19"), ep("Later", 5, 1, 9, "2026-12-30"), ep("None", 6, 1, 1, ""),
        )
        val picked = Alerts.pick(next, today)
        assertEquals(listOf("Out", "Now", "Soon"), picked.map { it.showTitle })
        assertEquals(listOf("Out now", "Today", "Sat 19 Dec"), picked.map { Alerts.whenWords(it, today) })
        assertEquals("Soon  ·  S2 E5", Alerts.title(picked[2]))
        assertEquals("4:2:5", Alerts.key(picked[2]))
    }

    @Test
    fun aClearedOneStaysAwayAndTheFocusKeepsItsRow() {
        val list = listOf(ep("A", 1, 1, 1, "2026-12-13"), ep("B", 2, 1, 1, "2026-12-13"), ep("C", 3, 1, 1, "2026-12-13"))
        var stored = Alerts.dismiss("", listOf(list[1]))
        assertEquals(listOf("A", "C"), Alerts.shown(list, stored).map { it.showTitle })
        stored = Alerts.dismiss(stored, list)
        assertEquals(listOf("2:1:1", "1:1:1", "3:1:1"), Alerts.dismissed(stored))
        assertEquals(emptyList<String>(), Alerts.shown(list, stored).map { it.showTitle })
        // only the last 400 are remembered
        val many = (1..450).map { ep("S$it", it, 1, 1, "2026-12-13") }
        assertEquals(400, Alerts.dismissed(Alerts.dismiss("", many)).size)
        assertEquals(emptyList<String>(), Alerts.dismissed("not json"))
        // the same row holds the next one; the last row when the last went; none left: Power
        assertEquals(1, Alerts.focusAfter(1, 2))
        assertEquals(1, Alerts.focusAfter(2, 2))
        assertEquals(-1, Alerts.focusAfter(0, 0))
        assertEquals(8, Alerts.focusAfter(8, 20))
    }
}
