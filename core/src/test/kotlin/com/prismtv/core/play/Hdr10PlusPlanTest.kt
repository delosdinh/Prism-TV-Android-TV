package com.prismtv.core.play

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HDR10+ as Dolby Vision 8.1: only where the box and the TV can, in Auto, and not switched off (on by default). */
class Hdr10PlusPlanTest {
    private val shieldOnDolbyTv = BoxCaps(dvProfiles = setOf(5, 8), tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10), dovi = true)

    private fun setup(caps: BoxCaps, vararg set: Pair<String, String>): PlayerSetup {
        val values = set.toMap()
        return PlayerSetup.from({ values[it].orEmpty() }, caps)
    }

    @Test
    fun onByDefaultInAutoOnADolbyVisionTvWithoutHdr10Plus() {
        assertTrue(shieldOnDolbyTv.hdr10pAsDv)
        assertTrue("on by default", setup(shieldOnDolbyTv).hdr10pToDv)
        assertFalse("switched off", setup(shieldOnDolbyTv, DvPlan.HDR10P_TO_DV to "false").hdr10pToDv)
        assertTrue(setup(shieldOnDolbyTv, DvPlan.HDR10P_TO_DV to "true").hdr10pToDv)
        assertFalse(setup(shieldOnDolbyTv, DvPlan.HDR10P_TO_DV to "true", DvMode.ID to DvMode.NATIVE.stored).hdr10pToDv)
        // a TV that shows HDR10+ gets it as it is; a TV that doesn't say, or shows no Dolby Vision, gets HDR10
        assertFalse(shieldOnDolbyTv.copy(tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10_PLUS)).hdr10pAsDv)
        assertFalse(shieldOnDolbyTv.copy(tvHdr = null).hdr10pAsDv)
        assertFalse(shieldOnDolbyTv.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)).hdr10pAsDv)
        // no decoder for profile 8, or no library
        assertFalse(shieldOnDolbyTv.copy(dvProfiles = setOf(5)).hdr10pAsDv)
        assertFalse(shieldOnDolbyTv.copy(dovi = false).hdr10pAsDv)
        assertTrue(shieldOnDolbyTv.answer(BoxCaps.HDR10P_CONVERT) == "true")
    }
}
