package com.prismtv.core.play

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A video's frame rate read from the times of the frames it shows, for a video whose file doesn't say it (the AM9
 * Pro's Dolby Vision film, 24 Dec 2026: a Matroska file with no frame length, -1 fps from Media3, so Match frame rate
 * never asked the TV for 24 Hz). Matroska keeps times to the millisecond, so a 23.976 film's frames come 41 or 42 ms
 * apart and one gap can't tell it from 24: the frames' whole span is used, each gap counted as the frames it holds (a
 * frame not shown leaves a gap of two), and the result put on the common rate it falls within [CLOSE] of.
 */
object FrameRate {
    /** The rates a video is made at. */
    val COMMON = doubleArrayOf(23.976, 24.0, 25.0, 29.97, 30.0, 47.952, 48.0, 50.0, 59.94, 60.0)

    /** How near (as a share) a measured rate must be to a common one. */
    const val CLOSE = 0.002

    /** How many frames' times [fromTimes] wants: about four seconds of a film, enough to part 23.976 from 24. */
    const val FRAMES = 96

    /** The rate of frames shown at [times] (microseconds, any order), or null when it can't be told. */
    fun fromTimes(times: LongArray): Float? {
        val t = times.distinct().sorted()
        if (t.size < 8) return null
        val gaps = t.zipWithNext { a, b -> b - a }
        val usual = gaps.sorted()[gaps.size / 2]
        if (usual <= 0) return null
        val frames = gaps.sumOf { (it.toDouble() / usual).roundToLong().coerceAtLeast(1) }
        val span = t.last() - t.first()
        if (span <= 0) return null
        val fps = frames * 1_000_000.0 / span
        val near = COMMON.minByOrNull { abs(it - fps) } ?: return null
        return if (abs(near - fps) / near <= CLOSE) near.toFloat() else null
    }
}
