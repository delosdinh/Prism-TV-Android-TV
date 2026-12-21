package com.prismtv.core.play

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HDR10+ as Dolby Vision 8.1: only where the box and the TV can, in Auto, and switched on (off by default since 21 Dec 2026). */
class Hdr10PlusPlanTest {
    private val shieldOnDolbyTv = BoxCaps(dvProfiles = setOf(5, 8), tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10), dovi = true)

    private fun setup(caps: BoxCaps, vararg set: Pair<String, String>): PlayerSetup {
        val values = set.toMap()
        return PlayerSetup.from({ values[it].orEmpty() }, caps)
    }

    @Test
    fun offByDefaultAndOnlyInAutoOnADolbyVisionTvWithoutHdr10Plus() {
        assertTrue(shieldOnDolbyTv.hdr10pAsDv)
        assertFalse("off by default", setup(shieldOnDolbyTv).hdr10pToDv)
        assertFalse("off by default", PlayerSetup.from({ com.prismtv.core.settings.AndroidCatalogue.defaults[it].orEmpty() }, shieldOnDolbyTv).hdr10pToDv)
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

    @Test
    fun dolbyVisionAsHdr10PlusOnATvWithHdr10PlusAndNoDolbyVision() {
        val samsung = BoxCaps(dvProfiles = setOf(5, 8), tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HDR10_PLUS), dovi = true)
        assertTrue(samsung.dvAsHdr10p)
        assertTrue(samsung.answer(BoxCaps.DV_HDR10P_CONVERT) == "true")
        assertFalse("off by default", setup(samsung).dvToHdr10p)
        assertTrue("switched on", setup(samsung, DvPlan.DV_TO_HDR10P to "true").dvToHdr10p)
        assertFalse("switched off", setup(samsung, DvPlan.DV_TO_HDR10P to "false").dvToHdr10p)
        assertFalse("Dolby Vision as it is", setup(samsung, DvMode.ID to DvMode.NATIVE.stored).dvToHdr10p)
        // a TV with Dolby Vision gets Dolby Vision; one that doesn't say, or has no HDR10+, gets HDR10; no library, nothing
        assertFalse(samsung.copy(tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10_PLUS)).dvAsHdr10p)
        assertFalse(samsung.copy(tvHdr = null).dvAsHdr10p)
        assertFalse(samsung.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)).dvAsHdr10p)
        assertFalse(samsung.copy(dovi = false).dvAsHdr10p)
        // the two conversions never both
        assertFalse(setup(samsung).hdr10pToDv)
        assertFalse(setup(shieldOnDolbyTv).dvToHdr10p)
    }
}
