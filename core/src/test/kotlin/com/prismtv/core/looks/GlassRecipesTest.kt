package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The six Material design steps' tints, against the handover's table (its numbers are the Kodi skin's
 * tools/design.py, GLASS_SET 'slider'; LIQUID_SET 'half' since its 0.99.126): they must never drift.
 */
class GlassRecipesTest {
    /** The skin's side of every design choice: these tests hold the Kodi skin's values. */
    private val skin = DesignChoices(DesignChoice.entries.associateWith { Side.SKIN })

    private fun skinFill(look: GlassLook, step: MaterialDesign, role: GlassRole, pale: Boolean = true) =
        GlassRecipes.fill(look, step, role, pale, skin)

    private fun assertTint(rgb: Int, alpha: Float, t: Tint) {
        assertEquals("colour", "%06X".format(rgb), "%06X".format(t.rgb))
        assertEquals("alpha", alpha, t.alpha, 0.005f)
    }

    private fun older(look: GlassLook, step: MaterialDesign, role: GlassRole, pale: Boolean = true) =
        GlassRecipes.olderLiquid(look, step, role, pale)

    @Test
    fun theSkinsOlderClearLiquidTint() {
        // "Thin tint (Balanced 2A2B5C 27 %, Dark 0C0C0F 41 %, Light C6C8CE 41 %)"
        assertTint(0x2A2B5C, 70 / 255f, older(GlassLook.BALANCED, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        assertTint(0x0C0C0F, 104 / 255f, older(GlassLook.DARK, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        assertTint(0xC6C8CE, 104 / 255f, older(GlassLook.LIGHT, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
    }

    @Test
    fun theSkinsOlderLiquidGlassIsOneAndAHalfTimesFullerNeverOver92() {
        // "The same with the tint 1.5 times fuller (41 / 61 / 61 %, never over 92 %)"
        assertTint(0x2A2B5C, 0.41f, older(GlassLook.BALANCED, MaterialDesign.LIQUID, GlassRole.BAR))
        assertTint(0x0C0C0F, 0.61f, older(GlassLook.DARK, MaterialDesign.LIQUID, GlassRole.BAR))
        assertTint(0xC6C8CE, 0.61f, older(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.BAR))
        for (look in GlassLook.entries) for (role in GlassRole.entries) {
            assert(skinFill(look, MaterialDesign.LIQUID, role).alpha <= 0.92f)
        }
    }

    @Test
    fun theSkinsLiquidStepsAreHalfwayToTheLaunchersAndThinStandsBetween() {
        // design.py LIQUID_SET 'half' (0.99.126): Balanced's bar, 2A2B5C at 27 % and the launcher's 8F8FB5 at 13.2 %
        assertTint(0x4B4B79, 0.2033f, skinFill(GlassLook.BALANCED, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        for (look in GlassLook.entries) for (role in GlassRole.entries) for (pale in listOf(true, false)) {
            val k = skinFill(look, MaterialDesign.CLEAR_LIQUID, role, pale)
            val v = skinFill(look, MaterialDesign.THIN_LIQUID, role, pale)
            val g = skinFill(look, MaterialDesign.LIQUID, role, pale)
            assertEquals("$look $role", GlassRecipes.mix(k, g, GlassRecipes.VEIL_MIX), v)
            if (k.alpha != g.alpha) assertTrue("$look $role: ${k.alpha} < ${v.alpha} < ${g.alpha}", v.alpha > minOf(k.alpha, g.alpha) && v.alpha < maxOf(k.alpha, g.alpha))
        }
        for (look in listOf(GlassLook.LIGHT, GlassLook.BALANCED, GlassLook.DARK)) for (step in listOf(MaterialDesign.CLEAR_LIQUID, MaterialDesign.LIQUID)) {
            val launcher = LauncherGlass.fill(look, Appearance.BALANCED, step, GlassRole.BAR)
            assertEquals((older(look, step, GlassRole.BAR).alpha + launcher.alpha) / 2, skinFill(look, step, GlassRole.BAR).alpha, 0.0001f)
        }
        // Light's smoky glass under white words over a film keeps the older tint
        assertEquals(older(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.CONTROL, pale = false),
            skinFill(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.CONTROL, pale = false))
        // the mix as the skin makes it: equal strengths give the colours' middle
        assertEquals(Tint(0x808080, 0.5f), GlassRecipes.mix(Tint(0x000000, 0.5f), Tint(0xFFFFFF, 0.5f), 0.5f))
    }

    @Test
    fun clearFrostedFrostedAndOpaque() {
        // "666D94 60 % (Balanced), 30343D 62 % (Dark), E8EAF6 62 % (Light)"
        assertTint(0x666D94, 0.60f, skinFill(GlassLook.BALANCED, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.62f, skinFill(GlassLook.DARK, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0xE8EAF6, 0.62f, skinFill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        // "The same colours at 80 % (Light 82 %)"
        assertTint(0x666D94, 0.80f, skinFill(GlassLook.BALANCED, MaterialDesign.FROSTED, GlassRole.CONTROL))
        assertTint(0xE8EAF6, 0.82f, skinFill(GlassLook.LIGHT, MaterialDesign.FROSTED, GlassRole.CONTROL))
        // "The same colours at 94 % (Light 95 %)"
        assertTint(0x30343D, 0.94f, skinFill(GlassLook.DARK, MaterialDesign.OPAQUE, GlassRole.BAR))
        assertTint(0xE8EAF6, 0.95f, skinFill(GlassLook.LIGHT, MaterialDesign.OPAQUE, GlassRole.BAR))
    }

    @Test
    fun materialColourClear() {
        // Liquid: half the launcher's veil of the System colour (the skin's older tint had none there); 30343D at
        // 28 % in Clear Frosted (the launcher's 70 % of Frosted, his choice of 9 Dec 2026; the skin: white 15 %), 40 %
        // in Frosted and 55 % in Opaque
        assertEquals(0f, older(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR).alpha, 0f)
        assertTint(0x8F8FB5, 0.066f, skinFill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR))
        assertTint(0x8F8FB5, 0.0396f, skinFill(GlassLook.CLEAR, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        assertTint(0x30343D, 0.28f, skinFill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.28f, skinFill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.CONTROL, pale = false))
        assertTint(0x30343D, 0.40f, skinFill(GlassLook.CLEAR, MaterialDesign.FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.55f, skinFill(GlassLook.CLEAR, MaterialDesign.OPAQUE, GlassRole.CONTROL))
    }

    @Test
    fun theFrostedStepsTakeTheLaunchersRim() {
        // his card, 9 Dec 2026: "Use the launcher's rim" (Opaque keeps the skin's; the Liquid steps have drawn the
        // launcher's Liquid rim from the start)
        assertTrue(GlassRecipes.launcherRim(MaterialDesign.CLEAR_FROSTED))
        assertTrue(GlassRecipes.launcherRim(MaterialDesign.FROSTED))
        assertFalse(GlassRecipes.launcherRim(MaterialDesign.OPAQUE))
        assertTrue(GlassRecipes.launcherRim(MaterialDesign.LIQUID))
        // the B side: the skin's rims
        assertFalse(GlassRecipes.launcherRim(MaterialDesign.FROSTED, skin))
        assertFalse(GlassRecipes.launcherRim(MaterialDesign.CLEAR_LIQUID, skin))
        assertEquals(0.16f, GlassRecipes.LAUNCHER_EDGE_START, 0f)
        assertEquals(0.06f, GlassRecipes.LAUNCHER_EDGE_END, 0f)
        assertEquals(1f, GlassRecipes.LAUNCHER_EDGE_DP, 0f)
    }

    @Test
    fun lightGlassIsPaleExceptOverAFilm() {
        // the skin's tint (the default since 27 Dec 2026): pale glass halfway between its older milky grey and the
        // launcher's veil, but its smoky glass over a film
        val looks = LookState(appearance = Appearance.LIGHT, materialColour = MaterialColour.SYSTEM, material = MaterialDesign.CLEAR_LIQUID, choices = skin)
        assertEquals(GlassRecipes.mix(Tint(0xC6C8CE, 104 / 255f), Tint(0xF4F6FF, 0.18f), 0.5f), looks.glassFill(GlassRole.CONTROL))
        assertTint(0xD4D6DD, 0.294f, looks.glassFill(GlassRole.CONTROL))
        assertTint(0x4A4F66, 84 / 255f, looks.glassFill(GlassRole.CONTROL, overVideo = true))
        // the bar stays pale over a film
        assertEquals(GlassRecipes.mix(Tint(0xC6C8CE, 104 / 255f), Tint(0xF4F6FF, 0.096f), 0.5f), looks.glassFill(GlassRole.BAR, overVideo = true))
        assertEquals(DesignChoices.DEFAULT.side(DesignChoice.LIQUID_TINT), Side.SKIN)
        // the launcher's tint (the default from 9 to 27 Dec 2026): pale veil, but the skin's smoky glass over a film
        val launcher = looks.copy(choices = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.LAUNCHER))
        assertTint(0xF4F6FF, 0.18f, launcher.glassFill(GlassRole.CONTROL))
        assertTint(0x4A4F66, 84 / 255f, launcher.glassFill(GlassRole.CONTROL, overVideo = true))
        assertTint(0xF4F6FF, 0.096f, launcher.glassFill(GlassRole.BAR, overVideo = true))
    }

    @Test
    fun trims() {
        val frosted = GlassRecipes.trim(GlassLook.BALANCED, MaterialDesign.FROSTED)
        assertEquals(0xD8D9F5, frosted.edgeRgb)
        assertEquals(1.3f, frosted.edgeWidthDp, 0.001f)                   // "a 2.6 px ring in the look's edge colour"
        assertEquals(0.10f, frosted.sheen, 0.001f)                        // "sheen 10 %"
        val opaque = GlassRecipes.trim(GlassLook.DARK, MaterialDesign.OPAQUE)
        assertEquals(0xFFFFFF, opaque.edgeRgb)
        assertEquals(0.9f, opaque.edgeWidthDp, 0.001f)                    // "1.8 px white rim"
        assertEquals(0.04f, opaque.sheen, 0.001f)                         // "sheen 4 %"
    }

    @Test
    fun clearLiquidIsSharpInsideLiquidBlurredUnlessChosen() {
        // Apple's clear glass (sharp) and regular glass (blurred): Claude's "one better" on his rule, 9 Dec 2026
        assertTrue(GlassRecipes.liquidInside(MaterialDesign.CLEAR_LIQUID))
        // Thin Liquid Glass sharp too, as on the samples he picked from (27 Dec 2026)
        assertTrue(GlassRecipes.liquidInside(MaterialDesign.THIN_LIQUID))
        assertFalse(GlassRecipes.liquidInside(MaterialDesign.LIQUID))
        assertTrue(GlassRecipes.liquidInside(MaterialDesign.CLEAR_LIQUID, skin))
        assertTrue(GlassRecipes.liquidInside(MaterialDesign.LIQUID, DesignChoices.DEFAULT.with(DesignChoice.LIQUID_INSIDE, Side.LAUNCHER)))
    }
}
