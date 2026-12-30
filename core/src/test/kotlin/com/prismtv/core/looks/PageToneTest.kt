package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Test

/** (Kodi 0.99.146) The second veil behind Settings-type pages, only where Home's picture needs it. */
class PageToneTest {
    private fun cells(vararg v: Int) = FloatArray(v.size) { v[it].toFloat() }

    @Test
    fun lightGetsWhiteOverADarkPartBalancedItsColourOverABrightPartDarkNone() {
        // a picture between the two: no part under 150 (Light) and none over 140 (Balanced) needs none
        val forLight = FloatArray(12) { 150f }
        val forBalanced = FloatArray(12) { 140f }
        val dark = cells(200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 90)
        val bright = cells(60, 60, 60, 60, 60, 60, 60, 60, 60, 60, 60, 180)
        assertEquals(0f, PageTone.moreVeil(Appearance.LIGHT, forLight), 0f)
        assertEquals(PageTone.LIGHT_MORE, PageTone.moreVeil(Appearance.LIGHT, dark), 0f)
        assertEquals(0f, PageTone.moreVeil(Appearance.LIGHT, bright.copyOf().also { it.fill(160f) }), 0f)
        assertEquals(0f, PageTone.moreVeil(Appearance.BALANCED, forBalanced), 0f)
        assertEquals(PageTone.BALANCED_MORE, PageTone.moreVeil(Appearance.BALANCED, bright), 0f)
        for (c in listOf(forLight, dark, bright)) assertEquals(0f, PageTone.moreVeil(Appearance.DARK, c), 0f)
        // not read yet: none
        assertEquals(0f, PageTone.moreVeil(Appearance.LIGHT, null), 0f)
        assertEquals(0f, PageTone.moreVeil(Appearance.BALANCED, FloatArray(0)), 0f)
    }
}
