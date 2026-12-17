package com.prismtv.tv

import com.prismtv.core.sync.SampleStats
import com.prismtv.core.sync.StatsPage
import com.prismtv.core.sync.ViewingStats
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.stats.StatsModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsModelTest {
    private var closed = 0
    private var asked = 0
    private var now = 0L

    private fun model(stats: () -> ViewingStats?) = StatsModel(
        FocusMotion(),
        compute = { asked++; stats() },
        close = { closed++ },
        background = { f -> runBlocking { f() } },
        clock = { now },
    )

    @Test
    fun pagesTurnAndStopAtTheEnds() {
        val m = model { SampleStats.stats() }
        m.open()
        assertEquals("", m.message)
        assertEquals(listOf(0, 1, 2), m.pages)
        assertEquals("Overview", m.pageName)
        assertEquals("1 of 3   ›", m.pageNumber)
        m.onKey(Nav.LEFT)
        assertEquals(0, m.at)
        repeat(3) { m.onKey(Nav.RIGHT) }
        assertEquals(2, m.at)
        assertEquals("People and records", m.pageName)
        assertEquals("‹   3 of 3", m.pageNumber)
        m.onKey(Nav.BACK)
        assertEquals(1, closed)
        // kept for an hour: opened again on the first page without asking again
        m.open()
        assertEquals(0, m.page)
        assertEquals(1, asked)
        now += StatsModel.KEEP_MS
        m.open()
        assertEquals(2, asked)
    }

    @Test
    fun noHistory() {
        val m = model { null }
        m.open()
        assertNull(m.lines)
        assertEquals(StatsPage.NO_HISTORY, m.message)
        assertEquals("", m.pageName)
        m.onKey(Nav.RIGHT)
        assertEquals(0, m.at)
    }
}
