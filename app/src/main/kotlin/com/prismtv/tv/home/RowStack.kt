package com.prismtv.tv.home

/**
 * Where Home's More rows layout (Settings › Home › Home layout) puts its rows, and which names the row guide shows.
 * Plain numbers (dp), so the tests can check them without drawing.
 */
object RowStack {
    /**
     * The rows drawn and each one's top: the focused row ([at]) at [top], the rows after it one under another, each
     * [heights] tall, down to [foot] and one past it (off the screen, so it slides in rather than appears when the focus
     * moves down), and the row before the focused one just above it (it slides up and fades away under the title's
     * words as the focus moves down, and comes back from there as it moves up).
     */
    fun places(heights: List<Float>, at: Int, top: Float, foot: Float): List<Pair<Int, Float>> {
        if (heights.isEmpty()) return emptyList()
        val a = at.coerceIn(0, heights.size - 1)
        val out = ArrayList<Pair<Int, Float>>()
        if (a > 0) out += (a - 1) to (top - heights[a - 1])
        var y = top
        for (i in a until heights.size) {
            out += i to y
            if (y >= foot) break
            y += heights[i]
        }
        return out
    }

    /** How many row names the row guide shows at most; a longer list scrolls with the focus. */
    const val GUIDE_ROWS = 9

    /** The first of the [size] names the row guide shows of [count], the focused one ([at]) in the middle where it can be. */
    fun guideStart(count: Int, at: Int, size: Int = GUIDE_ROWS): Int =
        if (count <= size) 0 else (at - size / 2).coerceIn(0, count - size)

    /** Rows only: the focused card's words on its row's heading line, its name, year, length and rating ("Dune  ·  2021  ·  2h 35m  ·  ★ 7.8"). */
    fun facts(t: com.prismtv.core.browse.Title): String {
        val length = when {
            t.runtime >= 60 -> "${t.runtime / 60}h" + if (t.runtime % 60 > 0) " ${t.runtime % 60}m" else ""
            t.runtime > 0 -> "${t.runtime}m"
            else -> ""
        }
        val name = if (t.kind == com.prismtv.core.browse.Kind.EPISODE && t.showTitle.isNotEmpty()) t.showTitle else t.title
        val rating = if (t.rating > 0) "★ " + String.format(java.util.Locale.ROOT, "%.1f", t.rating) else ""
        return listOf(name, t.year?.toString().orEmpty(), length, rating).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }
}
