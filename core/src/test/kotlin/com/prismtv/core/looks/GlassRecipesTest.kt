package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The five Material design steps' tints, against the handover's table (its numbers are the Kodi skin's
 * tools/design.py, GLASS_SET 'slider'): they must never drift.
 */
class GlassRecipesTest {
    private fun assertTint(rgb: Int, alpha: Float, t: Tint) {
        assertEquals("colour", "%06X".format(rgb), "%06X".format(t.rgb))
        assertEquals("alpha", alpha, t.alpha, 0.005f)
    }

    @Test
    fun clearLiquidGlassIsTheThinTint() {
        // "Thin tint (Balanced 2A2B5C 27 %, Dark 0C0C0F 41 %, Light C6C8CE 41 %)"
        assertTint(0x2A2B5C, 70 / 255f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        assertTint(0x0C0C0F, 104 / 255f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
        assertTint(0xC6C8CE, 104 / 255f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR))
    }

    @Test
    fun liquidGlassIsOneAndAHalfTimesFullerNeverOver92() {
        // "The same with the tint 1.5 times fuller (41 / 61 / 61 %, never over 92 %)"
        assertTint(0x2A2B5C, 0.41f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.LIQUID, GlassRole.BAR))
        assertTint(0x0C0C0F, 0.61f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.LIQUID, GlassRole.BAR))
        assertTint(0xC6C8CE, 0.61f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.BAR))
        for (look in GlassLook.entries) for (role in GlassRole.entries) {
            assert(GlassRecipes.fill(look, MaterialDesign.LIQUID, role).alpha <= 0.92f)
        }
    }

    @Test
    fun clearFrostedFrostedAndOpaque() {
        // "666D94 60 % (Balanced), 30343D 62 % (Dark), E8EAF6 62 % (Light)"
        assertTint(0x666D94, 0.60f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.62f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0xE8EAF6, 0.62f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        // "The same colours at 80 % (Light 82 %)"
        assertTint(0x666D94, 0.80f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.FROSTED, GlassRole.CONTROL))
        assertTint(0xE8EAF6, 0.82f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.FROSTED, GlassRole.CONTROL))
        // "The same colours at 94 % (Light 95 %)"
        assertTint(0x30343D, 0.94f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.OPAQUE, GlassRole.BAR))
        assertTint(0xE8EAF6, 0.95f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.OPAQUE, GlassRole.BAR))
    }

    @Test
    fun materialColourClear() {
        // nothing under Liquid's rim; 30343D at 28 % in Clear Frosted (the launcher's 70 % of Frosted, his choice of
        // 9 Dec 2026; the skin: white 15 %), 40 % in Frosted and 55 % in Opaque
        assertEquals(0f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR).alpha, 0f)
        assertEquals(0f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_LIQUID, GlassRole.CONTROL).alpha, 0f)
        assertTint(0x30343D, 0.28f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.28f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.CONTROL, pale = false))
        assertTint(0x30343D, 0.40f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.FROSTED, GlassRole.BAR))
        assertTint(0x30343D, 0.55f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.OPAQUE, GlassRole.CONTROL))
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
        val skin = DesignChoices.DEFAULT.with(DesignChoice.FROSTED_RIM, Side.SKIN).with(DesignChoice.LIQUID_RIM, Side.SKIN)
        assertFalse(GlassRecipes.launcherRim(MaterialDesign.FROSTED, skin))
        assertFalse(GlassRecipes.launcherRim(MaterialDesign.CLEAR_LIQUID, skin))
        assertEquals(0.16f, GlassRecipes.LAUNCHER_EDGE_START, 0f)
        assertEquals(0.06f, GlassRecipes.LAUNCHER_EDGE_END, 0f)
        assertEquals(1f, GlassRecipes.LAUNCHER_EDGE_DP, 0f)
    }

    @Test
    fun lightGlassIsPaleExceptOverAFilm() {
        val looks = LookState(appearance = Appearance.LIGHT, materialColour = MaterialColour.SYSTEM, material = MaterialDesign.CLEAR_LIQUID)
        assertTint(0xC6C8CE, 104 / 255f, looks.glassFill(GlassRole.CONTROL))
        assertTint(0x4A4F66, 84 / 255f, looks.glassFill(GlassRole.CONTROL, overVideo = true))
        assertTint(0xC6C8CE, 104 / 255f, looks.glassFill(GlassRole.BAR, overVideo = true))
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
}
