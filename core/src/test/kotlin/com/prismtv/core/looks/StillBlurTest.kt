package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StillBlurTest {
    private fun rgb(p: Int) = Triple((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)

    @Test
    fun aFlatColourStaysFlat() {
        val px = IntArray(40 * 20) { 0xFF336699.toInt() }
        val out = StillBlur.blur(px, 40, 20, BlurLevel.MEDIUM.sigmaAt480, 1f)
        assertTrue(out.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun greyStaysGreyWhateverTheSaturation() {
        val px = IntArray(10 * 10) { 0xFF808080.toInt() }
        val out = StillBlur.blur(px, 10, 10, 0f, BlurLevel.HIGH.saturation)
        assertEquals(Triple(128, 128, 128), rgb(out[0]))
    }

    @Test
    fun saturationLiftsAsPillowDoes() {
        // Pillow: L = 0.299 R + 0.587 G + 0.114 B; out = L + (c - L) * 1.18
        val px = intArrayOf(0xFFC86432.toInt())          // 200, 100, 50
        val l = 200 * 0.299f + 100 * 0.587f + 50 * 0.114f
        val out = rgb(StillBlur.blur(px, 1, 1, 0f, 1.18f)[0])
        assertEquals(Math.round(l + (200 - l) * 1.18f), out.first)
        assertEquals(Math.round(l + (100 - l) * 1.18f), out.second)
        assertEquals(Math.round(l + (50 - l) * 1.18f), out.third)
    }

    @Test
    fun aHardEdgeBecomesSoftAndKeepsItsMiddle() {
        val w = 60
        val px = IntArray(w * 4) { i -> if (i % w < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val out = StillBlur.blur(px, w, 4, 6f, 1f)
        val row = (0 until w).map { rgb(out[it]).first }
        assertEquals(0, row.first())
        assertEquals(255, row.last())
        assertTrue(row[w / 2 - 1] in 100..155 && row[w / 2] in 100..155)
        assertTrue(row.zipWithNext().all { (a, b) -> b >= a })      // a smooth ramp, never a step back
    }

    @Test
    fun theKernelAddsUpToOne() {
        assertEquals(1f, StillBlur.kernel(12f).sum(), 1e-4f)
    }
}
