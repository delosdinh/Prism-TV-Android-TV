package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kodi 0.99.154 / 0.99.155 in the app: one frosted shade, Light's Clear Frosted grey, the dark layer over bright pictures. */
class Kodi155Test {
    private fun assertTint(rgb: Int, alpha: Float, t: Tint) {
        assertEquals("colour", rgb, t.rgb)
        assertEquals("alpha", alpha, t.alpha, 0.0005f)
    }

    @Test
    fun theLaunchersFrostIsOneShadeForTheBarAndEveryControl() {
        // his "why can't we match the right capsule and everything else to match?": 55 %, Clear Frosted 70 % of that
        val d = DesignChoices.DEFAULT
        for (role in GlassRole.entries) {
            assertTint(0x30343D, 0.55f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.FROSTED, role, choices = d))
            assertTint(0x777BA5, 0.385f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.CLEAR_FROSTED, role, choices = d))
            assertTint(0xE4E7EF, 0.55f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.FROSTED, role, choices = d))
        }
    }

    @Test
    fun lightsClearFrostedIsASeeThroughGreyUnderWhiteWords() {
        // his pick "Grey glass 40 %, white words": the bar and every control, over a film too
        val d = DesignChoices.DEFAULT
        for (role in GlassRole.entries) for (pale in listOf(true, false)) {
            assertTint(0x8E8E96, 0.40f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, role, pale, choices = d))
        }
        assertTrue(GlassRecipes.lightClearGrey(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, d))
        assertFalse(GlassRecipes.lightClearGrey(GlassLook.LIGHT, MaterialDesign.FROSTED, d))
        assertFalse(GlassRecipes.lightClearGrey(GlassLook.DARK, MaterialDesign.CLEAR_FROSTED, d))
        // the skin's frost (B) keeps Light's pale Clear Frosted; pop-ups and side panels keep their denser frost
        val b = d.with(DesignChoice.FROSTED_TINT, Side.SKIN)
        assertFalse(GlassRecipes.lightClearGrey(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, b))
        assertFalse(GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = b).rgb == 0x8E8E96)
        assertFalse(GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = d, overlay = true).rgb == 0x8E8E96)
        // so the look's glass carries white words there; Light's Frosted keeps its dark ones
        val light = LookState(appearance = Appearance.LIGHT, materialColour = MaterialColour.SYSTEM, material = MaterialDesign.CLEAR_FROSTED)
        assertTrue(light.lightClearGrey)
        assertFalse(light.glassPale)
        assertTrue(light.copy(material = MaterialDesign.FROSTED).glassPale)
        assertTrue(light.copy(material = MaterialDesign.LIQUID).glassPale)
    }

    @Test
    fun aBrightPictureIsDimmedUnderClearGlassAndLightsGrey() {
        val d = DesignChoices.DEFAULT
        assertTrue(GlassRecipes.brightDim(GlassLook.CLEAR, MaterialDesign.LIQUID, d))
        assertTrue(GlassRecipes.brightDim(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, d))
        assertFalse(GlassRecipes.brightDim(GlassLook.CLEAR, MaterialDesign.OPAQUE, d))
        assertTrue(GlassRecipes.brightDim(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, d))
        assertFalse(GlassRecipes.brightDim(GlassLook.LIGHT, MaterialDesign.FROSTED, d))
        assertFalse(GlassRecipes.brightDim(GlassLook.DARK, MaterialDesign.CLEAR_FROSTED, d))
        // backglass.LIT_DIMS: black 30 % from a lightest part of 0.30, 25 % more from 0.475 (blur.LIT_LEVELS)
        assertEquals(1f, GlassRecipes.brightKeep(null), 0f)
        assertEquals(1f, GlassRecipes.brightKeep(0.30f), 0f)
        assertEquals(0.70f, GlassRecipes.brightKeep(0.31f), 0.0001f)
        assertEquals(0.70f, GlassRecipes.brightKeep(0.475f), 0.0001f)
        assertEquals(0.525f, GlassRecipes.brightKeep(0.9f), 0.0001f)
        // WCAG relative luminance
        assertEquals(1f, GlassRecipes.relativeLuminance(255f, 255f, 255f), 0.0001f)
        assertEquals(0f, GlassRecipes.relativeLuminance(0f, 0f, 0f), 0.0001f)
        assertEquals(0.2159f, GlassRecipes.relativeLuminance(128f, 128f, 128f), 0.001f)
    }
}
