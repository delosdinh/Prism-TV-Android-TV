package com.prismtv.core.play

import com.prismtv.core.settings.AndroidCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Playback › Profile 7 as 8.1: when the player converts, and when the row shows. */
class DvConvertTest {
    private val shield = BoxCaps(dvProfiles = setOf(5, 8), dovi = true)

    @Test
    fun profile7GoesAs81OnABoxWhoseDecoderTakes8ButNot7() {
        assertTrue(shield.dv7As81)
        assertEquals("true", shield.answer(BoxCaps.DV_CONVERT))
        assertTrue(DvPlan.convert7(DvMode.AUTO, shield, allowed = true))
        val values = AndroidCatalogue.defaults
        assertEquals("true", values[DvPlan.CONVERT_7])
        assertTrue(PlayerSetup.from({ values[it] ?: "" }, shield).convert7)
    }

    @Test
    fun otherwiseProfile7PlaysAsBefore() {
        assertFalse(DvPlan.convert7(DvMode.AUTO, shield, allowed = false))
        assertFalse(DvPlan.convert7(DvMode.HDR10, shield, allowed = true))
        assertFalse(DvPlan.convert7(DvMode.NATIVE, shield, allowed = true))
        // a TV that says it shows no Dolby Vision gets the HDR10 picture
        assertFalse(DvPlan.convert7(DvMode.AUTO, shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)), allowed = true))
        // a decoder that takes profile 7 itself, no library, or no profile 8 decoder
        assertFalse(shield.copy(dvProfiles = setOf(5, 7, 8)).dv7As81)
        assertFalse(shield.copy(dovi = false).dv7As81)
        assertFalse(shield.copy(dvProfiles = setOf(5)).dv7As81)
        assertEquals("false", BoxCaps().answer(BoxCaps.DV_CONVERT))
    }
}
