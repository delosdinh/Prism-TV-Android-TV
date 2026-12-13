package com.prismtv.core.music

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverTintTest {
    @Test
    fun `a grey cover keeps its grey, lifted to be seen and darkened for white words`() {
        val (main, dark) = CoverTint.of(IntArray(16) { 0xFF808080.toInt() })
        // colorsys: grey has no hue; s = 0.08 after the lift, v kept between 0.35 and 0.58
        assertEquals(0xFF, (main ushr 24) and 0xFF)
        assertEquals(0xE6, (dark ushr 24) and 0xFF)
        val v = maxOf((main shr 16) and 0xFF, (main shr 8) and 0xFF, main and 0xFF)
        assertEquals((0.502 * 255).toInt().toDouble(), v.toDouble(), 2.0)
    }

    @Test
    fun `a red cover gives a red page`() {
        val (main, _) = CoverTint.of(IntArray(16) { 0xFFE01010.toInt() })
        val r = (main shr 16) and 0xFF
        val g = (main shr 8) and 0xFF
        assertEquals(true, r > 120 && g < 20)
        // v is held at 0.58 at most
        assertEquals((0.58 * 255).toInt().toDouble(), r.toDouble(), 1.0)
    }

    @Test
    fun `no picture gives the add-on's own colours`() {
        assertEquals(CoverTint.MAIN to CoverTint.DARK, CoverTint.of(IntArray(0)))
    }

    @Test
    fun `hsv matches Python's colorsys`() {
        val (h, s, v) = CoverTint.hsv(0.2, 0.4, 0.6)
        assertEquals(0.5833, h, 0.001)
        assertEquals(0.6667, s, 0.001)
        assertEquals(0.6, v, 0.001)
        val c = CoverTint.rgb(h, s, v, 0xFF)
        // Python truncates as int() does: 0.2 x 255 can come out as 50 or 51
        assertEquals(0x33.toDouble(), ((c shr 16) and 0xFF).toDouble(), 1.0)
        assertEquals(0x66.toDouble(), ((c shr 8) and 0xFF).toDouble(), 1.0)
        assertEquals(0x99.toDouble(), (c and 0xFF).toDouble(), 1.0)
    }
}
