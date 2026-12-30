package com.prismtv.core.looks

/**
 * Prism TV's looks, as the Kodi add-on has them (prismtv/steps.py, tools/design.py, tools/looks.py): three
 * independent choices, System colour, Material design and Material colour, plus Menu colour for the long-press menu,
 * the Settings background and the text size. Each step keeps the add-on's stored value, name and line about it.
 */
enum class Appearance { LIGHT, BALANCED, DARK }

/** Settings › Appearance › System colour (stored in `appearance`). Colours Settings, pop-ups and the keyboards. */
enum class SystemColour(val stored: String, val title: String, val note: String) {
    LIGHT("light", "Light", "Pale pages with dark words."),
    BALANCED("middle", "Balanced", "Indigo pages with white words."),
    DARK("dark", "Dark", "Near-black pages with white words."),

    // (0.99.99) "Automatic as a 4th colour option": Light at sunrise, Dark at sunset (AutoLook).
    AUTOMATIC("auto", "Automatic", "Light at sunrise, Dark at sunset.");

    companion object {
        const val ID = "appearance"
        val DEFAULT = BALANCED
        fun of(stored: String?): SystemColour = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/**
 * Settings › Appearance › Material design (stored in `control_style`): the glass of the bar, buttons, pills and
 * player controls, six steps from clear to opaque (the skin's 0.99.93; Thin Liquid Glass second since its 0.99.126,
 * Trung's pick of 27 Dec 2026, "Match Kodi: three steps"). Liquid steps bend what is behind at the rim; Frosted
 * steps are flat. Every step but Opaque shows the picture of what is behind it.
 */
enum class MaterialDesign(val stored: String, val title: String, val note: String, val liquid: Boolean, val clearStep: Boolean) {
    CLEAR_LIQUID("glass_clear", "Clear Liquid Glass", "The clearest glass: the picture behind shows through almost untouched.", true, true),
    /** The Kodi skin's 0.99.126 step: its tint halfway between Clear Liquid's and Liquid's, sharp inside. */
    THIN_LIQUID("glass_veil", "Thin Liquid Glass", "A light veil, between Clear and Liquid. What is behind stays sharp, bent at the rim.", true, false),
    LIQUID("glass", "Liquid Glass", "Clear glass with more tint. On Home the bar softens the picture behind it.", true, false),
    CLEAR_FROSTED("classic_clear", "Clear Frosted Glass", "A light frost in the Material colour.", false, true),
    FROSTED("classic", "Frosted Glass", "A fuller frost: words stay easy to read over any picture.", false, false),
    OPAQUE("solid", "Opaque", "Nearly solid, with a thin rim.", false, false);

    /** Every step but Opaque shows the blurred picture of what lies behind the glass. */
    val seeThrough: Boolean get() = this != OPAQUE

    companion object {
        const val ID = "control_style"
        val DEFAULT = LIQUID
        fun of(stored: String?): MaterialDesign = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/** Settings › Appearance › Material colour (stored in `nav_classic_bar`): the colour of that glass. */
enum class MaterialColour(val stored: String, val title: String, val note: String) {
    SYSTEM("look", "Same as System Colour", "The bar and the buttons take the System colour."),
    LIGHT("light", "Light", "Pale glass with dark words."),
    BALANCED("bal", "Balanced", "Indigo glass with white words."),
    DARK("dark", "Dark", "Dark glass with white words."),
    CLEAR("clear", "Clear Glass", "The least colour: mostly the picture behind it.");

    /** (Kodi 0.99.148) The colour this gives now: its own, or for [SYSTEM] the System colour's ([appearance]). */
    fun now(appearance: Appearance): String = if (this == SYSTEM) appearance.colourName() else title

    companion object {
        const val ID = "nav_classic_bar"
        val DEFAULT = CLEAR
        fun of(stored: String?): MaterialColour = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/**
 * Settings › Appearance › Menu colour (stored in `menu_colour`, 0.99.111): the long-press menu's own colour. Stored
 * "bar" (the default) = the menu takes the Material colour. Material design stays the menu's glass. (Kodi 0.99.148, his
 * questions of 30 Dec 2026: "If I change the system colours in settings, that also seems to change the values of the
 * menu colour"; "Ahh okay yeah just clarify that in the settings") "bar" was never a step: the page opened on the step
 * the Material colour was, so a menu that followed it looked like one of its own. Now it is the first step, and the
 * first two steps name the colour they give now ("Same as Material Colour (Clear Glass)").
 */
enum class MenuColour(val stored: String, val title: String, val note: String) {
    MATERIAL("bar", "Same as Material Colour", "The menu takes the Material colour."),
    SYSTEM("look", "Same as System Colour", "The menu takes the System colour."),
    LIGHT("light", "Light", "Pale glass with dark words."),
    BALANCED("bal", "Balanced", "Indigo glass with white words."),
    DARK("dark", "Dark", "Dark glass with white words."),
    CLEAR("clear", "Clear Glass", "The least colour: mostly the picture behind it.");

    companion object {
        const val ID = "menu_colour"
        val DEFAULT = MATERIAL

        /** The slider's steps: every one, Same as Material Colour first (Kodi 0.99.148). */
        val STEPS = entries.toList()
        fun of(stored: String?): MenuColour = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/** The name of an appearance's colour, as the colour pages name it (Light, Balanced, Dark). */
fun Appearance.colourName(): String = when (this) {
    Appearance.LIGHT -> "Light"
    Appearance.BALANCED -> "Balanced"
    Appearance.DARK -> "Dark"
}

/**
 * How see-through the blurred picture is (stored in `blur_level`; Kodi: blur.py LEVELS). The blur is made as Kodi
 * makes it: the picture shrunk to 480 x 270 and blurred with a Gaussian of [sigmaAt480] (so about 48 px on a 1920
 * screen at Medium), its colour lifted by [saturation].
 */
enum class BlurLevel(val stored: String, val sigmaAt480: Float, val saturation: Float) {
    HIGH("high", 9f, 1.38f),
    MEDIUM("medium", 12f, 1.18f),
    LOW("low", 20f, 1.0f);

    /** The Gaussian's spread in dp on Android TV's 960 x 540 dp screen (480 px = a quarter of 1920 px = half of 960 dp). */
    val sigmaDp: Float get() = sigmaAt480 * 2f

    /**
     * Prism TV Launcher's blur behind Settings for the same step (its uiBlurRadius: High 18, Medium 28, Low 40 dp), a
     * radius as Android's blur takes it ([DesignChoice.SETTINGS_BACKDROP]'s launcher side).
     */
    val launcherRadiusDp: Float get() = when (this) {
        HIGH -> 18f
        MEDIUM -> 28f
        LOW -> 40f
    }

    /** That radius as a Gaussian's spread in dp (Skia: sigma = 0.57735 r + 0.5, in pixels; 2 px a dp at 1080p). */
    val launcherSigmaDp: Float get() = (0.57735f * launcherRadiusDp * 2f + 0.5f) / 2f

    companion object {
        const val ID = "blur_level"
        val DEFAULT = MEDIUM
        fun of(stored: String?): BlurLevel = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/**
 * Settings › Appearance › Settings background (stored in `settings_bg`, 0.99.94): what Settings-type pages stand on.
 * The add-on keeps the older two settings in step (prismtv/merged.py): Plain = `glass_blur` off; any other =
 * `glass_blur` on and `blur_level` = this value.
 */
enum class SettingsBackground(val stored: String, val title: String, val note: String) {
    PLAIN("plain", "Plain", "The page’s own colour."),
    LOW("low", "Blurred, Less See-Through", "The picture you were on at Home, blurred, mostly under the page’s colour."),
    MEDIUM("medium", "Blurred", "The picture you were on at Home, blurred and tinted."),
    HIGH("high", "Blurred, More See-Through", "The picture you were on at Home at its clearest: lightly blurred and tinted.");

    val blurLevel: BlurLevel? get() = if (this == PLAIN) null else BlurLevel.of(stored)

    companion object {
        const val ID = "settings_bg"
        /** Trung, 9 Dec 2026: "B medium by default" (the Kodi skin's steps, Blurred to start; Kodi's own is Plain). */
        val DEFAULT = MEDIUM
        fun of(stored: String?): SettingsBackground = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/**
 * Settings › Appearance › Text size: five steps, as the Kodi skin's font sets (tools/gen_fonts.py STEPS). On Kodi
 * it is Kodi's own setting (lookandfeel.font); here it is the app's (`text_size`).
 */
enum class TextSize(val stored: String, val title: String, val scale: Float) {
    SMALLER("smaller", "Smaller", 0.84f),
    SMALL("small", "Small", 0.92f),
    DEFAULT("default", "Default", 1.0f),
    LARGE("large", "Large", 1.08f),
    LARGER("larger", "Larger", 1.16f);

    companion object {
        const val ID = "text_size"
        fun of(stored: String?): TextSize = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}
