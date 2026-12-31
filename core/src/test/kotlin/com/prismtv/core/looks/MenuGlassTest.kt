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
    fun clearMenuInLightIsDarksSeeThroughGreyWithWhiteWords() {
        // (Kodi 0.99.154, his "The row guide seems better than the context menu here" and his pick on the sample)
        val cell = LookState(appearance = Appearance.LIGHT, menuColour = MenuColour.CLEAR).menuCell()
        assertEquals(0x8E8E96, cell.glass.rgb)
        assertEquals(0.40f, cell.glass.alpha, 0.001f)
        assertEquals(0xFFFFFF, cell.ink)
        assertFalse(cell.darkInk)
        assertEquals(0x2EFFFFFFL, cell.focus)     // Dark's see-through white focused row
        assertEquals(0xFFFFFFFFL, cell.focusInk)
        assertEquals(Appearance.DARK, cell.row)   // Dark's words on it (looks.py ink_row)
        assertTrue(cell.clear)
        // the flat tint (over a film) keeps the table's 40 % lifted (looks.py menu_cell)
        assertEquals(1f - 0.60f * 0.6f, MenuGlass.cell(Appearance.LIGHT, MenuGlass.Column.CLEAR, blurredUnder = false).glass.alpha, 0.001f)
        // Light's Liquid and Frosted cells keep their pale glass, dark words and Light's darkened focused row
        val liquid = MenuGlass.cell(Appearance.LIGHT, MenuGlass.Column.LIQUID)
        assertTrue(liquid.darkInk)
        assertEquals(0x38000000L, liquid.focus)
        assertEquals(Appearance.LIGHT, liquid.row)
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
        assertEquals(0f, MenuGlass.cell(Appearance.LIGHT, MenuGlass.Column.LIQUID).readableDim(250f), 0f)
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
        // (Kodi 0.99.148) following the Material colour is a step of its own, the first, and says what it gives now
        assertEquals(MenuColour.MATERIAL, MenuColour.STEPS.first())
        assertEquals("Dark", MaterialColour.DARK.now(Appearance.LIGHT))
        assertEquals("Light", MaterialColour.SYSTEM.now(Appearance.LIGHT))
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
        // the dark words' green and red are clearly darker than the system ones (30D158, FF453A); Kodi 0.99.152's softer
        // picks (his) still read about 5 : 1 on white glass
        assertTrue(MenuGlass.luma((MenuGlass.GREEN_ON_LIGHT and 0xFFFFFF).toInt()) < MenuGlass.luma(0x30D158) - 20f)
        assertTrue(MenuGlass.luma((MenuGlass.RED_ON_LIGHT and 0xFFFFFF).toInt()) < MenuGlass.luma(0xFF453A) - 20f)
    }

    @Test
    fun underWhiteWordsADarkPictureIsBrightenedAndBlackBecomesGrey() {
        // (Kodi 0.99.148, menus.lift) bright: as it is; mid-dark: up to 150 by gain alone; very dark: gain 3, then grey
        val bright = MenuGlass.lift(200f)
        assertEquals(1f, bright.gain, 0f)
        assertEquals(0f, bright.grey, 0f)
        val mid = MenuGlass.lift(60f)
        assertEquals(2.5f, mid.gain, 0.0001f)
        assertEquals(0f, mid.grey, 0f)
        val dark = MenuGlass.lift(40f)
        assertEquals(3f, dark.gain, 0f)
        assertEquals(150f, dark.of(40f), 0.01f)
        // over black the Dark menu is a neutral grey, about #37373B as in Kodi (iOS's dark menu over black, never black)
        val cell = MenuGlass.cell(Appearance.DARK, MenuGlass.Column.LIQUID, blurredUnder = true)
        val m = MenuGlass.whiteMatrix(cell.glass.rgb, cell.glass.alpha, MenuGlass.lift(0f).grey, 1f)
        val black = m.on(0f, 0f, 0f)
        assertEquals(0x37.toFloat(), black[0], 1f)
        assertEquals(0x37.toFloat(), black[1], 1f)
        assertEquals(0x3B.toFloat(), black[2], 1f)
        // with no lift it is the screen's dim and the tint exactly, as the veil and the fill drew it
        val plain = MenuGlass.whiteMatrix(cell.glass.rgb, cell.glass.alpha, 0f, 1f).on(200f, 100f, 50f)
        assertEquals(200f * (1f - MenuGlass.DIM) * (1f - cell.glass.alpha) + 0x1C * cell.glass.alpha, plain[0], 0.01f)
        assertEquals(3f, MenuGlass.gainMatrix(3f)[12], 0f)
        // (Kodi 0.99.152, his picks) Dark's and Balanced's rows, Clear Glass's pastel ones, Light's darker ones
        assertEquals(0xFF7B7D, (MenuGlass.RED_ON_GLASS and 0xFFFFFF).toInt())
        assertEquals(0x70DF8C, (MenuGlass.GREEN_ON_GLASS and 0xFFFFFF).toInt())
        assertEquals(0xFFB8BE, (MenuGlass.RED_ON_CLEAR and 0xFFFFFF).toInt())
        assertEquals(0xA8F3C4, (MenuGlass.GREEN_ON_CLEAR and 0xFFFFFF).toInt())
        assertEquals(0xC23D3B, (MenuGlass.RED_ON_LIGHT and 0xFFFFFF).toInt())
        assertEquals(0x207C38, (MenuGlass.GREEN_ON_LIGHT and 0xFFFFFF).toInt())
    }

    @Test
    fun clearGlassWithWhiteWordsIsSmokyGrey() {
        // (Kodi 0.99.151, menus.clear_lift) 60 % of the colour (Pillow's ImageEnhance.Color), the luma kept
        val m = MenuGlass.clearLiftMatrix(200f)
        val px = m.on(200f, 100f, 50f)
        val grey = 200f * 0.299f + 100f * 0.587f + 50f * 0.114f
        assertEquals(grey + 0.6f * (200f - grey), px[0], 0.01f)
        assertEquals(grey + 0.6f * (100f - grey), px[1], 0.01f)
        assertEquals(grey + 0.6f * (50f - grey), px[2], 0.01f)
        assertEquals(grey, px[0] * 0.299f + px[1] * 0.587f + px[2] * 0.114f, 0.01f)
        // a dark picture raised to 150 by the same amount on each colour, rounded as Kodi's; a bright one not at all
        assertEquals(110f, MenuGlass.clearAdd(40f), 0f)
        assertEquals(103f, MenuGlass.clearAdd(46.6f), 0f)
        assertEquals(0f, MenuGlass.clearAdd(150f), 0f)
        val black = MenuGlass.clearLiftMatrix(0f).on(0f, 0f, 0f)
        assertEquals(150f, black[0], 0f)
        assertEquals(black[0], black[2], 0f)
        // Clear Glass is the only white-words cell marked so: its rows take the pastel colours
        assertTrue(MenuGlass.cell(Appearance.DARK, MenuGlass.Column.CLEAR).clear)
        assertFalse(MenuGlass.cell(Appearance.DARK, MenuGlass.Column.LIQUID).clear)
    }
}
