package com.prismtv.core.live

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A programme's block in a channel's row of the grid: its place and width (skin px), its words, its programme. */
data class Cell(val x: Int, val w: Int, val title: String, val prog: Programme?)

/**
 * The programme grid of the Live TV page (guide.py's grid_cells, cell_at and its constants): under the time ruler,
 * each channel's programmes as blocks whose place and width are their times, 220 px a half hour, from the half hour
 * that runs. Sizes are the skin's 1080p px (halved into dp when drawn); times are seconds since 1970.
 */
object LiveGrid {
    /** px a half hour. */
    const val SLOT = 220

    /** px the programmes have in a row; while the categories are folded away, 420 more. */
    const val W = 770
    const val W_WIDE = W + 420

    /** A block narrower than this is not drawn; one narrower than [WORDS] has no title. */
    const val NARROW = 44
    const val WORDS = 84

    /** Blocks in a row at most, rows in view, a row's height (px). */
    const val MOST = 8
    const val ROWS = 8
    const val ROW = 76

    /** px between two blocks; px of a block its title does not use. */
    const val GAP = 6
    const val PAD = 26

    const val HALF_HOUR = 1800L

    /** A row of a channel no guide knows, in a list that has the grid. */
    const val NO_GUIDE = "No guide information"

    /** Seconds across [width] px. */
    fun span(width: Int): Long = (width / SLOT.toDouble() * HALF_HOUR).roundToLong()

    /** The half hour [now] is in: the grid's left edge before it is moved on. */
    fun halfHour(now: Long): Long = now - now % HALF_HOUR

    /**
     * One channel's blocks in the window that opens at [start], left to right. A programme that began before the
     * window starts at 0, one that runs past it ends at the edge; one too narrow to draw is left out, and never two
     * in one place (a programme listed twice, or one that starts inside the block before it).
     */
    fun cells(progs: List<Programme>, start: Long, span: Long, width: Int, most: Int = MOST): List<Cell> {
        val out = ArrayList<Cell>()
        val end = start + span
        for (e in progs.sortedWith(compareBy({ it.start }, { it.stop }, { it.title }))) {
            if (e.stop <= start || e.start >= end) continue
            val x0 = maxOf(0, ((e.start - start) / span.toDouble() * width).roundToInt())
            val x1 = minOf(width, ((e.stop - start) / span.toDouble() * width).roundToInt())
            if (x1 - x0 < NARROW) continue
            val last = out.lastOrNull()
            if (last != null && x0 < last.x + last.w - 2) continue
            out += Cell(x0, x1 - x0, if (x1 - x0 >= WORDS) e.title.ifEmpty { "Programme" } else "", e)
            if (out.size == most) break
        }
        return out
    }

    /** A row's blocks, or one block across it saying the guide has nothing for the channel. */
    fun row(progs: List<Programme>, start: Long, width: Int): List<Cell> =
        cells(progs, start, span(width), width).ifEmpty { listOf(Cell(0, width, NO_GUIDE, null)) }

    /** Which cell is under [x]: the one that holds it, else the last that starts before it, else the first; -1 for none. */
    fun cellAt(cells: List<Cell>, x: Int): Int {
        var found = -1
        cells.forEachIndexed { k, c -> if (c.x <= x) found = k }
        return if (found >= 0) found else if (cells.isNotEmpty()) 0 else -1
    }

    /** A guide entry's place on [width] px from [start] (the "now" line, the cursor), kept inside the grid. */
    fun xOf(time: Long, start: Long, width: Int): Int =
        ((time - start) / span(width).toDouble() * width).toInt().coerceIn(0, width - 1)
}
