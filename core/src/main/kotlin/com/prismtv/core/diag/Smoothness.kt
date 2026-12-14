package com.prismtv.core.diag

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * How smoothly the screen follows the remote, measured on the box (Settings › System › Help and diagnostics ›
 * Diagnostics). Trung, 14 Dec 2026: the launcher's lean as the focus moves "is still not present" in the app, though
 * the app runs the launcher's own code with its numbers. The lean peaks about 80 ms after a press and is over in about
 * a third of a second, so a box that skips frames just then, or a screen left on a low refresh rate, hides it.
 *
 * For each arrow press ([moved]) the frames drawn after it ([frame], their vsync times) are looked at: how long until
 * the first one (the lean is left out when that takes [GATE_MS] or more, as in the launcher), and over the next
 * [WATCH_MS], while the grow and the lean are moving and a frame is due at every vsync, how many vsyncs went by
 * without one. The last [KEEP] presses are kept. Safe to call from two threads (the frame watcher has its own).
 */
class Smoothness(private val keep: Int = KEEP) {
    private class Move(val firstMs: Long, val due: Int, val skipped: Int, val worstGapMs: Long)

    private val moves = ArrayDeque<Move>()
    private var pressedAt = 0L
    private var firstAt = 0L
    private var lastAt = 0L
    private var frames = 0
    private var due = 0
    private var skipped = 0
    private var worstGap = 0L
    private var watching = false

    /** An arrow press at [atNs] (System.nanoTime()). */
    @Synchronized
    fun moved(atNs: Long) {
        close()
        pressedAt = atNs
        firstAt = 0L
        lastAt = 0L
        frames = 0
        due = 0
        skipped = 0
        worstGap = 0L
        watching = true
    }

    /** A frame drawn at the vsync [vsyncNs], the screen refreshing every [intervalNs]. */
    @Synchronized
    fun frame(vsyncNs: Long, intervalNs: Long) {
        if (!watching || vsyncNs < pressedAt || intervalNs <= 0L) return
        if (firstAt == 0L) {
            firstAt = vsyncNs
            lastAt = vsyncNs
            frames = 1
            return
        }
        if (vsyncNs - firstAt > WATCH_MS * MS) {
            close()
            return
        }
        val gap = vsyncNs - lastAt
        if (gap <= 0L) return
        val steps = (gap.toDouble() / intervalNs).roundToLong().coerceAtLeast(1L).toInt()
        due += steps
        skipped += steps - 1
        if (gap > worstGap) worstGap = gap
        lastAt = vsyncNs
        frames++
    }

    private fun close() {
        if (!watching) return
        watching = false
        if (firstAt == 0L) return
        moves.addLast(Move((firstAt - pressedAt) / MS, due, skipped, worstGap / MS))
        while (moves.size > keep) moves.removeFirst()
    }

    /** Presses measured so far. */
    @Synchronized
    fun count(): Int = moves.size

    /**
     * The diagnostics line, with the screen's refresh rate [hz] and the box's animation speed [animationScale]
     * (Developer options' Animator duration scale: 1 normally; 0 turns every animation off). Null before any press.
     */
    @Synchronized
    fun line(hz: Float, animationScale: Float = 1f): String? {
        if (moves.isEmpty()) return null
        val due = moves.sumOf { it.due }
        val skipped = moves.sumOf { it.skipped }
        val share = if (due == 0) 0 else (skipped * 100f / due).roundToInt()
        val firsts = moves.map { it.firstMs }
        val average = firsts.average().roundToInt()
        val late = firsts.count { it >= GATE_MS }
        val worst = moves.maxOf { it.worstGapMs }
        val speed = when {
            animationScale <= 0f -> " Animations are turned off in the box's Developer options."
            animationScale != 1f -> " The box's animation speed is set to ${trim(animationScale)}x in Developer options."
            else -> ""
        }
        return "Smoothness (last ${moves.size} presses): screen at ${trim(hz)} Hz; $share % of frames skipped while the " +
            "focus moved (longest gap $worst ms); first frame after a press $average ms on average" +
            (if (late > 0) ", $late too late for the tilt" else "") + ".$speed"
    }

    companion object {
        const val KEEP = 40
        /** The launcher's own gate: a lean starts only if the focused thing shows within this of the press. */
        const val GATE_MS = 300L
        /** The grow and the lean are moving for at least this long after a press. */
        const val WATCH_MS = 300L
        private const val MS = 1_000_000L

        private fun trim(f: Float): String {
            val r = (f * 100).roundToInt() / 100f
            return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        }
    }
}
