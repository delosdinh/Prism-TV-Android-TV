package com.prismtv.core.looks

import com.prismtv.core.settings.AndroidCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignChoicesTest {
    private fun assertTint(rgb: Int, alpha: Float, t: Tint) {
        assertEquals("colour", rgb, t.rgb)
        assertEquals("alpha", alpha, t.alpha, 0.0005f)
    }

    @Test
    fun theSkinsSideUntilHeChooses() {
        val d = DesignChoices.DEFAULT
        // the skin's, but for his card ("Use the launcher's rim") and the Liquid rim the app has drawn from the start
        DesignChoice.entries.forEach { c ->
            val expected = if (c == DesignChoice.FROSTED_RIM || c == DesignChoice.LIQUID_RIM) Side.LAUNCHER else Side.SKIN
            assertEquals(c.name, expected, d.side(c))
        }
    }

    @Test
    fun storedSidesAreRead() {
        val stored = mapOf("ds_liquid_tint" to "launcher", "ds_frosted_rim" to "skin", "ds_switch" to "nonsense")
        val d = DesignChoices.of { stored[it] ?: "" }
        assertEquals(Side.LAUNCHER, d.side(DesignChoice.LIQUID_TINT))
        assertEquals(Side.SKIN, d.side(DesignChoice.FROSTED_RIM))
        assertEquals(Side.SKIN, d.side(DesignChoice.SWITCH))
    }

    @Test
    fun everyChoiceIsASettingInTheMenu() {
        val menu = AndroidCatalogue.subMenus.getValue(AndroidCatalogue.DESIGN_CHOICES)
        assertEquals(DesignChoice.entries.size, menu.items.size)
        DesignChoice.entries.forEach { c -> assertEquals(c.default.stored, AndroidCatalogue.defaults[c.id]) }
        assertTrue(AndroidCatalogue.tabs.first { it.name == "System" }.groups.any { g ->
            g.rows.any { it is com.prismtv.core.settings.Row.SubMenu && it.menu == AndroidCatalogue.DESIGN_CHOICES }
        })
    }

    @Test
    fun theLaunchersLiquidTint() {
        val a = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.LAUNCHER)
        // Balanced: the dock's 22 % of 8F8FB5; Clear Liquid keeps 60 %
        assertTint(0x8F8FB5, 0.22f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.LIQUID, GlassRole.BAR, choices = a))
        assertTint(0x8F8FB5, 0.132f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR, choices = a))
        // Clear Glass takes the System colour's palette, and 60 % again: the two Liquid steps differ
        assertTint(0x8F8FB5, 0.132f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR, choices = a, system = Appearance.BALANCED))
        assertTint(0x8F8FB5, 0.0792f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_LIQUID, GlassRole.BAR, choices = a, system = Appearance.BALANCED))
        assertTint(0xF4F6FF, 0.096f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR, choices = a, system = Appearance.LIGHT))
        // buttons: a pill's 40 %
        assertTint(0x8F8FB5, 0.40f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.LIQUID, GlassRole.CONTROL, choices = a))
        // the skin's, B: no tint in Clear Glass for either step
        assertTint(0x0C0C0F, 0f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR))
    }

    @Test
    fun theLaunchersFrostAndOpaque() {
        val a = DesignChoices.DEFAULT.with(DesignChoice.FROSTED_TINT, Side.LAUNCHER).with(DesignChoice.OPAQUE, Side.LAUNCHER)
        assertTint(0x777BA5, 0.55f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.FROSTED, GlassRole.BAR, choices = a))
        assertTint(0x777BA5, 0.385f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = a))
        assertTint(0x777BA5, 0.2772f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = a, system = Appearance.BALANCED))
        assertTint(0xE4E7EF, 0.72f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.FROSTED, GlassRole.CONTROL, choices = a))
        assertTint(0x30343D, 1f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.OPAQUE, GlassRole.BAR, choices = a, system = Appearance.DARK))
        // B keeps his pick for Clear Frosted in Clear Glass
        assertTint(0x30343D, 0.28f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR))
    }
}
