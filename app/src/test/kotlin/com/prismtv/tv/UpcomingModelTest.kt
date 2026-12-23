package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.sync.UpcomingCard
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.upcoming.UpcomingModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class UpcomingModelTest {
    private val today = LocalDate.parse("2026-12-09")

    private fun card(name: String, gap: Long) = UpcomingCard(Title(Kind.TV, name.hashCode(), name), today.plusDays(gap).toString(), "S1 E1")

    @Test
    fun daysKeysTitlesAndTheWholeDay() {
        val opened = ArrayList<String>()
        var listed: Pair<String, Int>? = null
        var asked = 0
        val model = UpcomingModel(
            FocusMotion(),
            gather = { asked++; listOf(card("A", 0), card("B", 1), card("C", 1), card("D", 1), card("E", 1), card("F", 8)) },
            openTitle = { opened += it.title },
            dayList = { heading, rows -> listed = heading to rows.size },
            close = {},
            background = { f -> runBlocking { f() } },
            clock = { 1_000L },
            today = { today },
        )
        model.open()
        assertFalse(model.loading)
        assertEquals(listOf("Today", "Tomorrow", "Next Week"), model.days.map { it.stretch })
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
        assertEquals(listOf("C"), opened)
        repeat(5) { model.onKey(Nav.DOWN) }
        assertEquals(4, model.slot)                       // "+1 more"
        model.onKey(Nav.OK)
        assertEquals("Thu 10 Dec" to 4, listed)
        model.onKey(Nav.RIGHT)
        assertEquals(1, model.slot)
        model.open()                                      // fresh: shown again without asking
        assertEquals(1, asked)
        assertEquals(2, model.at)
    }
}
