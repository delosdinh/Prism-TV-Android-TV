package com.prismtv.core.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGridTest {
    private val start = 1_800_000_000L - 1_800_000_000L % 1800

    @Test
    fun blocksStandByTheirTimes() {
        assertEquals(6300L, LiveGrid.span(LiveGrid.W))           // 105 minutes across 770 px
        val progs = listOf(
            Programme(start - 600, start + 1800, "Began before"),  // cut at the left edge
            Programme(start + 1800, start + 1900, "Too short"),    // 12 px: not drawn
            Programme(start + 1900, start + 3600, "Next"),
            Programme(start + 2000, start + 2600, "Inside the one before"),
            Programme(start + 3600, start + 9000, "Past the edge"), // cut at the right edge
        )
        val cells = LiveGrid.cells(progs, start, LiveGrid.span(LiveGrid.W), LiveGrid.W)
        assertEquals(listOf("Began before", "Next", "Past the edge"), cells.map { it.title })
        assertEquals(0, cells[0].x)
        assertEquals(220, cells[0].w)
        assertEquals(440, cells[2].x)
        assertEquals(LiveGrid.W - 440, cells[2].w)
        // narrower than 84 px: drawn without its title
        val small = LiveGrid.cells(listOf(Programme(start, start + 600, "Ten minutes")), start, 6300, LiveGrid.W)
        assertEquals("", small.single().title)
        // a channel the guide doesn't know: one block across the row
        assertEquals(LiveGrid.NO_GUIDE, LiveGrid.row(emptyList(), start, LiveGrid.W).single().title)
    }

    @Test
    fun theCellUnderAPlace() {
        val cells = listOf(Cell(0, 200, "a", null), Cell(300, 100, "b", null))
        assertEquals(0, LiveGrid.cellAt(cells, 250))              // a gap: the one before it
        assertEquals(1, LiveGrid.cellAt(cells, 300))
        assertEquals(0, LiveGrid.cellAt(listOf(Cell(50, 100, "c", null)), 10))
        assertEquals(-1, LiveGrid.cellAt(emptyList(), 10))
        assertEquals(LiveGrid.W - 1, LiveGrid.xOf(start + 99_999, start, LiveGrid.W))
    }

    @Test
    fun favouritesAndRecentlyWatched() {
        assertEquals(listOf("a", "b"), LiveTv.ids(" a,b,, "))
        assertEquals(listOf("a", "b", "c"), LiveTv.toggled(listOf("a", "b"), "c"))
        assertEquals(listOf("b"), LiveTv.toggled(listOf("a", "b"), "a"))
        assertEquals(listOf("c", "a", "b"), LiveTv.remembered(listOf("a", "c", "b"), "c"))
        assertEquals(LiveTv.RECENT_MOST, LiveTv.remembered((1..40).map { "$it" }, "x").size)
    }

    @Test
    fun madeUpChannelsHaveAGuideForMostOfThem() {
        val now = start + 600
        val chans = SampleLive.channels()
        val guide = SampleLive.guide(now)
        val guided = chans.filter { guide.nowNext(it.tvgId, now).first != null }
        assertEquals(10, guided.size)
        assertEquals(14, chans.size)
        assertTrue(guide.of("sample.0").last().stop >= now + 8 * 3600)
    }
}
