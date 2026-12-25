package com.prismtv.core.play

import kotlin.math.roundToLong
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class FrameRateTest {
    /** [n] frames of a video at [fps] starting at [from] µs, kept to the millisecond as Matroska keeps them. */
    private fun frames(fps: Double, n: Int = FrameRate.FRAMES, from: Long = 1_061_000_000L, skip: Set<Int> = emptySet()) =
        (0 until n).filter { it !in skip }.map { from + ((it * 1000.0 / fps).roundToLong() * 1000) }.toLongArray()

    @Test
    fun aMatroskaFilmsMillisecondTimesTellItsRate() {
        assertEquals(23.976f, FrameRate.fromTimes(frames(24000.0 / 1001))!!, 0.0001f)
        assertEquals(24f, FrameRate.fromTimes(frames(24.0))!!, 0.0001f)
        assertEquals(25f, FrameRate.fromTimes(frames(25.0))!!, 0.0001f)
        assertEquals(29.97f, FrameRate.fromTimes(frames(30000.0 / 1001))!!, 0.0001f)
        assertEquals(59.94f, FrameRate.fromTimes(frames(60000.0 / 1001))!!, 0.0001f)
        assertEquals(50f, FrameRate.fromTimes(frames(50.0))!!, 0.0001f)
    }

    @Test
    fun framesNotShownAndTheOrderDoNotChangeIt() {
        assertEquals(23.976f, FrameRate.fromTimes(frames(24000.0 / 1001, skip = setOf(10, 11, 40, 77)))!!, 0.0001f)
        assertEquals(24f, FrameRate.fromTimes(frames(24.0).reversedArray())!!, 0.0001f)
    }

    @Test
    fun tooFewOrOddTimesTellNothing() {
        assertNull(FrameRate.fromTimes(LongArray(3) { it * 41_708L }))
        assertNull(FrameRate.fromTimes(frames(17.3)))
        assertNull(FrameRate.fromTimes(LongArray(20) { 5L }))
    }
}
