package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGlassTest {
    @Test
    fun clearMenuInDarkIsGreySeeThroughGlassWithWhiteWords() {
        // (0.99.112, Trung: "it looks more like light mode") 8E8E96 at Balanced's Clear 40 %, white words
        val looks = LookState(appearance = Appearance.DARK, menuColour = MenuColour.CLEAR)
        val cell = looks.menuCell()
        assertEquals(0x8E8E96, cell.glass.rgb)
        assertEquals(0.40f, cell.glass.alpha, 0.001f)
        assertEquals(0xFFFFFF, cell.ink)
        assertFalse(cell.darkInk)
    }

    @Test
    fun clearMenuInLightKeepsWhiteGlassWithDarkWords() {
        val cell = LookState(appearance = Appearance.LIGHT, menuColour = MenuColour.CLEAR).menuCell()
        assertEquals(0xFFFFFF, cell.glass.rgb)
        // over a blurred picture white glass under dark words is never less than 62 % (menus.DARK_INK_GLASS)
        assertEquals(0.62f, cell.glass.alpha, 0.001f)
        assertTrue(cell.darkInk)
        assertEquals(0x38000000L, cell.focus)     // black 22 % over the light glass
        assertEquals(Appearance.LIGHT, cell.row)
        assertTrue(cell.clear)
        // the flat tint (over a film) keeps the table's 42 % lifted (looks.py menu_cell)
        assertEquals(1f - 0.58f * 0.6f, MenuGlass.cell(Appearance.LIGHT, MenuGlass.Column.CLEAR, blurredUnder = false).glass.alpha, 0.001f)
    }

    @Test
    fun clearGlassUnderWhiteWordsIsDimmedOnABrightPictureOnly() {
        // menus.glaze + readable_under_white: picture x (1 - 0x61/255), then 8E8E96 at 40 %; mean above 96 dimmed to 96
        val cell = LookState(appearance = Appearance.DARK, menuColour = MenuColour.CLEAR).menuCell()
        assertEquals(0f, cell.readableDim(70f), 0.0001f)            // a dark film's picture: 70 -> 43 -> 83, left alone
        val bright = 200f
        val mean = bright * (1f - MenuGlass.DIM) * 0.6f + MenuGlass.luma(0x8E8E96) * 0.4f
        assertEquals(1f - 96f / mean, cell.readableDim(bright), 0.0001f)
        // dark words, or a cell that is not Clear: never
        assertEquals(0f, LookState(appearance = Appearance.LIGHT, menuColour = MenuColour.CLEAR).menuCell().readableDim(250f), 0f)
        assertEquals(0f, LookState(appearance = Appearance.DARK, menuColour = MenuColour.DARK).menuCell().readableDim(250f), 0f)
        assertEquals(142.912f, MenuGlass.luma(0x8E8E96), 0.01f)
    }

    @Test
    fun untilMovedTheMenuFollowsTheMaterialColourAndTheMaterialDesignIsItsGlass() {
        val liquid = LookState(appearance = Appearance.BALANCED, materialColour = MaterialColour.DARK, material = MaterialDesign.LIQUID)
        assertEquals(0x1C1C22, liquid.menuCell().glass.rgb)        // Dark row, Liquid column
        val frosted = liquid.copy(material = MaterialDesign.OPAQUE)
        assertEquals(0x30343D, frosted.menuCell().glass.rgb)       // Dark row, Frosted column
        val clear = liquid.copy(materialColour = MaterialColour.CLEAR)
        assertEquals(0x8F8FB5, clear.menuCell().glass.rgb)         // Clear column on the System colour's row
        val own = liquid.copy(menuColour = MenuColour.LIGHT)
        assertEquals(0xFFFFFF, own.menuCell().glass.rgb)           // its own colour once the knob moved
        assertEquals(MenuColour.DARK, MenuColour.stepFor(MenuColour.MATERIAL, MaterialColour.DARK))
        assertEquals(MenuColour.CLEAR, MenuColour.stepFor(MenuColour.CLEAR, MaterialColour.DARK))
    }

    @Test
    fun withNoBlurUnderItTheMenuKeepsKodisLift() {
        // a' = 1 - (1 - a) x 0.6: Liquid Dark 58 % becomes about 75 % ("B was Liquid Dark at 75 %")
        val cell = MenuGlass.cell(Appearance.DARK, MenuGlass.Column.LIQUID, blurredUnder = false)
        assertEquals(0.748f, cell.glass.alpha, 0.001f)
    }

    private fun FloatArray.on(r: Float, g: Float, b: Float) = FloatArray(3) { this[it * 5] * r + this[it * 5 + 1] * g + this[it * 5 + 2] * b + this[it * 5 + 4] }

    @Test
    fun lightGlassIsTheBlurLiftedAndWhitenedNotAFlatGrey() {
        // (Kodi 0.99.146) a dark picture (mean 60): brightened 1.6 times at most, white at 62 % over it, then whitened
        // evenly until its mean is 195
        val dark = MenuGlass.lightMatrix(0xFFFFFF, 0.62f, 60f)
        assertEquals(195f, dark.on(60f, 60f, 60f)[0], 0.05f)
        // a bright one (mean 200): not brightened, not whitened: 200 x 0.38 + 255 x 0.62
        val bright = MenuGlass.lightMatrix(0xFFFFFF, 0.62f, 200f)
        assertEquals(234.1f, bright.on(200f, 200f, 200f)[0], 0.05f)
        // its colours lifted, not washed flat: a blue part stays bluer than a grey one of the same brightness
        val blue = dark.on(40f, 60f, 140f)
        assertTrue(blue[2] - blue[0] > (140f - 40f) * 0.38f * 1.6f * 0.99f * 1.2f)
        assertEquals(1f, dark[18], 0f)
        // the dark words' green and red are darker than the system ones
        assertTrue(MenuGlass.luma((MenuGlass.GREEN_ON_LIGHT and 0xFFFFFF).toInt()) < 80f)
        assertTrue(MenuGlass.luma((MenuGlass.RED_ON_LIGHT and 0xFFFFFF).toInt()) < 80f)
    }
}
