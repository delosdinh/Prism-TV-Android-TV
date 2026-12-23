package com.prismtv.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothnessTest {
    private val ms = 1_000_000L
    private val v60 = 16_666_667L

    @Test
    fun everyVsyncDrawnSkipsNothing() {
        val s = Smoothness()
        assertNull(s.line(60f))
        s.moved(0L)
        // first frame 20 ms after the press, then a frame at every vsync for 400 ms
        var t = 20 * ms
        while (t < 420 * ms) {
            s.frame(t, v60)
            t += v60
        }
        s.moved(1_000 * ms)
        assertEquals(1, s.count())
        val line = s.line(59.94f)!!
        assertTrue(line, line.startsWith("Smoothness (last 1 presses): screen at 59.94 Hz; 0 % of frames skipped"))
        assertTrue(line, "first frame after a press 20 ms on average." in line)
    }

    @Test
    fun aStallIsCountedAndALateFirstFrameIsNamed() {
        val s = Smoothness()
        s.moved(0L)
        // the first frame comes 350 ms late (no tilt), then two vsyncs in three are missed
        var t = 350 * ms
        repeat(10) {
            s.frame(t, v60)
            t += 3 * v60
        }
        s.moved(2_000 * ms)
        val line = s.line(60f, animationScale = 0.5f)!!
        assertTrue(line, "67 % of frames skipped" in line)
        assertTrue(line, "longest gap 50 ms" in line)
        assertTrue(line, "1 too late for the tilt" in line)
        assertTrue(line, "animation speed is set to 0.5x" in line)
    }

    @Test
    fun framesBeforeThePressOrAfterTheWatchAreLeftOut() {
        val s = Smoothness(keep = 2)
        repeat(3) { i ->
            val at = i * 1_000 * ms
            s.frame(at - 5 * ms, v60)
            s.moved(at)
            s.frame(at + 10 * ms, v60)
            s.frame(at + 10 * ms + v60, v60)
            s.frame(at + 900 * ms, v60)
        }
        assertEquals(2, s.count())
        assertTrue(s.line(60f)!!, "0 % of frames skipped" in s.line(60f)!!)
    }
}
