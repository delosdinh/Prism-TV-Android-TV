package com.prismtv.core.looks

import com.prismtv.core.settings.AndroidCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignChoicesTest {
    private fun assertTint(rgb: Int, alpha: Float, t: Tint) {
        assertEquals("colour", rgb, t.rgb)
        assertEquals("alpha", alpha, t.alpha, 0.0005f)
    }

    @Test
    fun hisAnswerOf9December() {
        // 1 A (B since his pick of 27 Dec 2026, "Match Kodi: three steps"), 2 Liquid blurred (Clear Liquid always
        // sharp), 3 A, 4 A, 5 B (A since his word of 31 Dec 2026: the launcher's frost), 6 A, 7 A, 8 B, 9 B (A since 31 Dec)
        val launcher = setOf(
            DesignChoice.LIQUID_LENS, DesignChoice.LIQUID_RIM, DesignChoice.FROSTED_TINT, DesignChoice.FROSTED_RIM,
            DesignChoice.OPAQUE,
            // his word of 31 Dec 2026: "I think the settings colours [are better in the launcher]"
            DesignChoice.ROW_IDLE,
            // his word of 13 Dec 2026: "Make like the launchers (blurriness)"
            DesignChoice.SETTINGS_BACKDROP,
        )
        val d = DesignChoices.DEFAULT
        DesignChoice.entries.forEach { c ->
            assertEquals(c.name, if (c in launcher) Side.LAUNCHER else Side.SKIN, d.side(c))
        }
        assertEquals(SettingsBackground.MEDIUM, SettingsBackground.DEFAULT)   // "B medium by default"
        assertEquals(MaterialDesign.LIQUID, MaterialDesign.DEFAULT)           // item 15: B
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
        // the skin's, B (the default since 27 Dec 2026): in Clear Glass half the launcher's, its older tint having none
        val b = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.SKIN)
        assertTint(0x8F8FB5, 0.066f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR, choices = b, system = Appearance.BALANCED))
        // the launcher has no Thin Liquid Glass: halfway between its two
        assertTint(0x8F8FB5, 0.176f, GlassRecipes.fill(GlassLook.BALANCED, MaterialDesign.THIN_LIQUID, GlassRole.BAR, choices = a))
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
        val b = DesignChoices.DEFAULT.with(DesignChoice.FROSTED_TINT, Side.SKIN)
        assertTint(0x30343D, 0.28f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = b))
    }

    @Test
    fun theLaunchersFrostIsTheDefaultForTheLooksOwnGlass() {
        // his word of 31 Dec 2026: "Both clear frosted glass and frosted glass in every colour mode"
        val d = DesignChoices.DEFAULT
        assertTint(0x30343D, 0.55f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.FROSTED, GlassRole.BAR, choices = d))
        assertTint(0x30343D, 0.385f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = d))
        assertTint(0xE4E7EF, 0.504f, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.CLEAR_FROSTED, GlassRole.CONTROL, choices = d))
        assertTint(0x30343D, 0.2772f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.CLEAR_FROSTED, GlassRole.BAR, choices = d, system = Appearance.DARK))
        assertTint(0xE4E7EF, 0.3960f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.FROSTED, GlassRole.BAR, choices = d, system = Appearance.LIGHT))
        // pop-ups and side panels (always frosted) keep the denser frost
        assertTint(0x30343D, 0.80f, GlassRecipes.fill(GlassLook.DARK, MaterialDesign.FROSTED, GlassRole.BAR, choices = d, overlay = true))
        // and its blur: the Frosted steps only
        assertTrue(GlassRecipes.launcherFrost(MaterialDesign.FROSTED, d))
        assertTrue(GlassRecipes.launcherFrost(MaterialDesign.CLEAR_FROSTED, d))
        assertFalse(GlassRecipes.launcherFrost(MaterialDesign.OPAQUE, d))
        assertFalse(GlassRecipes.launcherFrost(MaterialDesign.LIQUID, d))
        assertFalse(GlassRecipes.launcherFrost(MaterialDesign.FROSTED, d.with(DesignChoice.FROSTED_TINT, Side.SKIN)))
    }

    @Test
    fun theLauncherBlursBehindSettingsLessThanTheSkinAtEachStep() {
        // its uiBlurRadius 18 / 28 / 40 dp handed to Android's blur (sigma 0.57735 r + 0.5 in pixels, 2 px a dp)
        assertEquals(10.64f, BlurLevel.HIGH.launcherSigmaDp, 0.01f)
        assertEquals(16.42f, BlurLevel.MEDIUM.launcherSigmaDp, 0.01f)
        assertEquals(23.34f, BlurLevel.LOW.launcherSigmaDp, 0.01f)
        BlurLevel.entries.forEach { assertTrue(it.name, it.launcherSigmaDp < it.sigmaDp) }
    }
}
