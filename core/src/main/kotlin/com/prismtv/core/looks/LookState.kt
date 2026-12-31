package com.prismtv.core.looks

/** Settings › Appearance › Tilt size (Android only): the lean of the card the focus arrives on, in per cent. */
const val LEAN_SIZE = "lean_size"

/**
 * 150 % to start (Trung, 14 Dec 2026, on the launcher's 3 dp and 3 degrees: "Maybe the wobble is there but can't
 * really see it well"). The Kodi skin's 4.5 dp and 4 degrees over 780 ms were "too drastic" (0.99.10); this one is
 * over within 0.54 s.
 */
const val LEAN_SIZE_DEFAULT = 150

/**
 * Every look choice, resolved for drawing: what the stored settings mean right now. Built from the settings store
 * by [of]; Automatic is resolved by [AutoLook] (the app holds the last resolved appearance and changes it only at a
 * quiet moment).
 */
data class LookState(
    val system: SystemColour = SystemColour.DEFAULT,
    /** System colour as it is now (Automatic resolved). */
    val appearance: Appearance = Appearance.BALANCED,
    val material: MaterialDesign = MaterialDesign.DEFAULT,
    val materialColour: MaterialColour = MaterialColour.DEFAULT,
    val menuColour: MenuColour = MenuColour.DEFAULT,
    val settingsBackground: SettingsBackground = SettingsBackground.DEFAULT,
    val blurLevel: BlurLevel = BlurLevel.DEFAULT,
    val textSize: TextSize = TextSize.DEFAULT,
    val lite: Boolean = false,
    val cardRing: Boolean = false,
    val focusSway: Boolean = true,
    /** Settings › Appearance › Tilt size: the focused card's lean, 1 = the launcher's and the Kodi skin's (3 dp, 3 degrees). */
    val leanSize: Float = LEAN_SIZE_DEFAULT / 100f,
    val backdropMotion: Boolean = true,
    /** Where the launcher and the Kodi skin differ: which side each takes now. */
    val choices: DesignChoices = DesignChoices.DEFAULT,
    /** Settings › System › Keyboard colour: a look of its own for the on-screen keyboard; null follows the glass. */
    val keyboard: Appearance? = null,
) {
    /** The keyboard's colours: Keyboard colour when one is chosen, else the glass's (the skin's PTKbLook). */
    val keyboardGlass: GlassLook get() = keyboard?.glassLook() ?: glassLook

    /** Balanced counts as dark everywhere (white words). */
    val isDark: Boolean get() = appearance != Appearance.LIGHT

    /** The palette Material colour gives the glass. */
    val glassLook: GlassLook
        get() = when (materialColour) {
            MaterialColour.SYSTEM -> appearance.glassLook()
            MaterialColour.LIGHT -> GlassLook.LIGHT
            MaterialColour.BALANCED -> GlassLook.BALANCED
            MaterialColour.DARK -> GlassLook.DARK
            MaterialColour.CLEAR -> GlassLook.CLEAR
        }

    /**
     * Light glass carries dark words (pale); every other look, Clear included, white words; (Kodi 0.99.155) so does
     * Light's Clear Frosted grey ([GlassRecipes.lightClearGrey]), but on Settings-type pages (the design module's
     * LocalPalePage).
     */
    val glassPale: Boolean get() = glassLook == GlassLook.LIGHT && !lightClearGrey

    /** Light's Clear Frosted is a see-through grey under white words ([GlassRecipes.LIGHT_CLEAR_GREY]). */
    val lightClearGrey: Boolean get() = GlassRecipes.lightClearGrey(glassLook, material, choices)

    /** The glass, given what it is and whether it is over a film (then Light's glass is smoky, under white words). */
    fun glassFill(role: GlassRole, overVideo: Boolean = false): Tint =
        GlassRecipes.fill(glassLook, material, role, pale = !overVideo || role == GlassRole.BAR, choices = choices, system = appearance)

    fun glassTrim(role: GlassRole, overVideo: Boolean = false): GlassTrim =
        GlassRecipes.trim(glassLook, material, smoky = GlassRecipes.isSmoky(glassLook, role, pale = !overVideo))

    /** The long-press menu's cell (tools/looks.py menu_cells). */
    fun menuCell(blurredUnder: Boolean = true): MenuCell {
        val column = if (material.liquid) MenuGlass.Column.LIQUID else MenuGlass.Column.FROSTED
        return when (menuColour) {
            MenuColour.MATERIAL -> when (materialColour) {
                MaterialColour.CLEAR -> MenuGlass.cell(appearance, MenuGlass.Column.CLEAR, blurredUnder)
                MaterialColour.SYSTEM -> MenuGlass.cell(appearance, column, blurredUnder)
                MaterialColour.LIGHT -> MenuGlass.cell(Appearance.LIGHT, column, blurredUnder)
                MaterialColour.BALANCED -> MenuGlass.cell(Appearance.BALANCED, column, blurredUnder)
                MaterialColour.DARK -> MenuGlass.cell(Appearance.DARK, column, blurredUnder)
            }
            MenuColour.CLEAR -> MenuGlass.cell(appearance, MenuGlass.Column.CLEAR, blurredUnder)
            MenuColour.SYSTEM -> MenuGlass.cell(appearance, column, blurredUnder)
            MenuColour.LIGHT -> MenuGlass.cell(Appearance.LIGHT, column, blurredUnder)
            MenuColour.BALANCED -> MenuGlass.cell(Appearance.BALANCED, column, blurredUnder)
            MenuColour.DARK -> MenuGlass.cell(Appearance.DARK, column, blurredUnder)
        }
    }

    companion object {
        /** Resolves the stored settings ([value] = a setting's stored text, or its default). */
        fun of(value: (String) -> String, appearanceNow: (SystemColour) -> Appearance): LookState {
            val system = SystemColour.of(value(SystemColour.ID))
            val background = SettingsBackground.of(value(SettingsBackground.ID))
            return LookState(
                system = system,
                appearance = appearanceNow(system),
                material = MaterialDesign.of(value(MaterialDesign.ID)),
                materialColour = MaterialColour.of(value(MaterialColour.ID)),
                menuColour = MenuColour.of(value(MenuColour.ID)),
                settingsBackground = background,
                // the glass's blur follows the blur level (kept in step with the Settings background, merged.py)
                blurLevel = background.blurLevel ?: BlurLevel.of(value(BlurLevel.ID)),
                textSize = TextSize.of(value(TextSize.ID)),
                lite = value("lite_mode") == "true",
                cardRing = value("card_ring") == "true",
                focusSway = value("focus_sway") == "true",
                leanSize = (value(LEAN_SIZE).toIntOrNull() ?: LEAN_SIZE_DEFAULT).coerceIn(50, 300) / 100f,
                backdropMotion = value("backdrop_motion") == "true",
                choices = DesignChoices.of(value),
                keyboard = when (value("keyboard_colour")) {
                    "light" -> Appearance.LIGHT
                    "bal" -> Appearance.BALANCED
                    "dark" -> Appearance.DARK
                    else -> null
                },
            )
        }
    }
}

fun Appearance.glassLook(): GlassLook = when (this) {
    Appearance.LIGHT -> GlassLook.LIGHT
    Appearance.BALANCED -> GlassLook.BALANCED
    Appearance.DARK -> GlassLook.DARK
}

/** The fixed System colours as an [Appearance]; null for Automatic. */
fun SystemColour.fixed(): Appearance? = when (this) {
    SystemColour.LIGHT -> Appearance.LIGHT
    SystemColour.BALANCED -> Appearance.BALANCED
    SystemColour.DARK -> Appearance.DARK
    SystemColour.AUTOMATIC -> null
}
