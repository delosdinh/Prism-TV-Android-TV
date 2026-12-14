package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nuvio's Dolby Vision options (Trung's photos, 14 Dec 2026): Keep the mapping curves, Profile 5 as 8.1, Strip HDR10+, True black bars. */
class NuvioDvOptionsTest {
    private val shield = BoxCaps(dvProfiles = setOf(5, 8), tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10), dovi = true)
    private val noP5 = shield.copy(dvProfiles = setOf(8))

    private fun setup(caps: BoxCaps, vararg set: Pair<String, String>): PlayerSetup {
        val values = set.toMap()
        return PlayerSetup.from({ values[it] ?: "" }, caps)
    }

    @Test
    fun profile5As81OnlyWhereTheDecoderLacksFive() {
        assertFalse(shield.dv5As81)
        assertTrue(noP5.dv5As81)
        assertFalse(noP5.copy(dovi = false).dv5As81)
        assertEquals("true", noP5.answer(BoxCaps.DV5_CONVERT))
        assertFalse(setup(shield, DvPlan.CONVERT_5 to "true").convert5)
        assertTrue(setup(noP5, DvPlan.CONVERT_5 to "true").convert5)
        assertFalse(setup(noP5, DvPlan.CONVERT_5 to "true", DvMode.ID to DvMode.HDR10.stored).convert5)
        assertFalse(setup(noP5).convert5)
    }

    @Test
    fun theOtherThreeFollowTheirSwitches() {
        assertFalse(setup(shield).keepMapping)
        assertTrue(setup(shield, DvPlan.KEEP_MAPPING to "true").keepMapping)
        assertTrue(setup(shield, DvPlan.STRIP_HDR10P to "true").stripHdr10p)
        // stripping needs the library
        assertFalse(setup(shield.copy(dovi = false), DvPlan.STRIP_HDR10P to "true").stripHdr10p)
        assertEquals("false", shield.copy(dovi = false).answer(BoxCaps.DOVI))
        assertFalse(setup(shield).trueBlack)
        assertTrue(setup(shield, PlayerSetup.TRUE_BLACK to "true").trueBlack)
    }
}
