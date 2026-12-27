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
    fun hisAnswerOf9December() {
        // 1 A, 2 Liquid blurred (Clear Liquid always sharp), 3 A, 4 A, 5 B, 6 A, 7 A, 8 B, 9 B
        val launcher = setOf(
            DesignChoice.LIQUID_TINT, DesignChoice.LIQUID_LENS, DesignChoice.LIQUID_RIM, DesignChoice.FROSTED_RIM,
            DesignChoice.OPAQUE,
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
        // the skin's, B: no tint in Clear Glass for either step
        val b = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.SKIN)
        assertTint(0x0C0C0F, 0f, GlassRecipes.fill(GlassLook.CLEAR, MaterialDesign.LIQUID, GlassRole.BAR, choices = b))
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

    @Test
    fun theLauncherBlursBehindSettingsLessThanTheSkinAtEachStep() {
        // its uiBlurRadius 18 / 28 / 40 dp handed to Android's blur (sigma 0.57735 r + 0.5 in pixels, 2 px a dp)
        assertEquals(10.64f, BlurLevel.HIGH.launcherSigmaDp, 0.01f)
        assertEquals(16.42f, BlurLevel.MEDIUM.launcherSigmaDp, 0.01f)
        assertEquals(23.34f, BlurLevel.LOW.launcherSigmaDp, 0.01f)
        BlurLevel.entries.forEach { assertTrue(it.name, it.launcherSigmaDp < it.sigmaDp) }
    }

    @Test
    fun theHalfwayLiquidGlassIsOnlyForSamplesAndLiesBetweenTheTwoTints() {
        // off unless the hidden setting says so: the app's glass is unchanged
        assertEquals(LiquidHalf.OFF, DesignChoices.of { "" }.liquidHalf)
        assertEquals(LiquidHalf.OFF, DesignChoices.of { if (it == LiquidHalf.ID) "off" else "" }.liquidHalf)
        val half = DesignChoices.DEFAULT.copy(liquidHalf = LiquidHalf.HALF)
        val thin = DesignChoices.DEFAULT.copy(liquidHalf = LiquidHalf.THIN)
        for (look in listOf(GlassLook.LIGHT, GlassLook.BALANCED, GlassLook.DARK)) {
            for (step in listOf(MaterialDesign.CLEAR_LIQUID, MaterialDesign.LIQUID)) {
                val skin = GlassRecipes.fill(look, step, GlassRole.BAR, choices = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.SKIN))
                val launcher = GlassRecipes.fill(look, step, GlassRole.BAR, choices = DesignChoices.DEFAULT.with(DesignChoice.LIQUID_TINT, Side.LAUNCHER))
                val mid = GlassRecipes.fill(look, step, GlassRole.BAR, choices = half)
                assertEquals((skin.alpha + launcher.alpha) / 2, mid.alpha, 0.0001f)
            }
            // Thin Liquid stands between Clear Liquid's halfway tint and Liquid's
            val k = GlassRecipes.fill(look, MaterialDesign.CLEAR_LIQUID, GlassRole.CONTROL, choices = half).alpha
            val g = GlassRecipes.fill(look, MaterialDesign.LIQUID, GlassRole.CONTROL, choices = half).alpha
            val v = GlassRecipes.fill(look, MaterialDesign.LIQUID, GlassRole.CONTROL, choices = thin).alpha
            assertTrue("$look: $k < $v < $g", v > minOf(k, g) && v < maxOf(k, g))
        }
        assertTrue(GlassRecipes.liquidInside(MaterialDesign.LIQUID, thin))
        // Light's smoky glass under white words over a film stays as it is
        val smoky = GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.CONTROL, pale = false)
        assertEquals(smoky, GlassRecipes.fill(GlassLook.LIGHT, MaterialDesign.LIQUID, GlassRole.CONTROL, pale = false, choices = half))
        // the mix as the skin makes it: equal strengths give the colours' middle
        assertEquals(Tint(0x808080, 0.5f), GlassRecipes.mix(Tint(0x000000, 0.5f), Tint(0xFFFFFF, 0.5f), 0.5f))
    }
}

