package com.prismtv.design.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.prismtv.core.looks.Appearance

/**
 * The colours of one System colour (Light, Balanced, Dark): Settings, pop-ups, keyboards, the source list. Values
 * from the Kodi skin's design system (tools/design.py APPEARANCE, CLASSIC, GLASS; 0.99.112), which match the
 * launcher's palettes where both have the token. Balanced counts as dark (white words).
 */
@Immutable
data class PrismPalette(
    val appearance: Appearance,
    /** The page's own colour and the accent of its soft splashes. */
    val background: Color,
    val accent: Color,
    /** A pop-up's panel: top and bottom of its faint gradient, at [panelAlpha]. */
    val panelTop: Color,
    val panelBottom: Color,
    val panelAlpha: Float,
    /** How much the screen behind a pop-up is dimmed. */
    val dim: Float,
    val text: Color,
    /**
     * Second words (help, values, headings: the skin's ds_text2). (Kodi 0.99.147) a step stronger in Light and Balanced
     * on the see-through pages; (0.99.153, his card pick "See-through, darker grey words") Light's nearly black.
     */
    val textSecondary: Color,
    /** The open hub and a selection only; never a focus colour. Apple's system blue ([AppleBlue]). */
    val selection: Color,
    /** A Settings row at rest (with its alpha). */
    val rowIdle: Color,
    /** The focused surface (top to bottom) and its words. */
    val focusTop: Color,
    val focusBottom: Color,
    val focusText: Color,
    /** A selected pill that is not focused, and its words. */
    val selected: Color,
    val selectedText: Color,
    /** A switch: on (top to bottom), off, and off on a focused row. */
    val switchOnTop: Color,
    val switchOnBottom: Color,
    val switchOff: Color,
    val switchOffFocused: Color,
    /** The edge light of glass in this look (the launcher's liquidEdge). */
    val edge: Color,
    /** The sliders' tracks and steps: the launcher's second text colour (the skin's ds_track, ds_step). */
    val track: Color = textSecondary,
) {
    val isDark: Boolean get() = appearance != Appearance.LIGHT
}

private fun c(rgb: Long, alpha: Float = 1f): Color = Color(0xFF000000L or rgb).copy(alpha = alpha)

/**
 * Apple's system blue as the 26 releases set it and tvOS 27 kept it (HIG Color, updated 9 June 2025): 0088FF in
 * light, 0091FF in dark. Trung, 9 Dec 2026, on the launcher's 007AFF against the skin's 0A84FF: "Whichever is
 * closest to tvOS 27 or iOS 27", so neither: these, in the app, the launcher and the Kodi skin. Balanced has
 * white words, so it takes the dark one.
 */
object AppleBlue {
    val Light = Color(0xFF0088FF)
    val Dark = Color(0xFF0091FF)
}

/**
 * Settings' colours (Trung, 31 Dec 2026, shown both side by side: "I think I like b for dark and a for light. Again keep
 * the front colours that Kodi recently fixed"):
 *  - Dark: Kodi 0.99.153's iPhone greys: backdrop black (its veil and plain page; was the navy 101319) with a neutral
 *    glow 2C2C2E, rows 48484A, the switch's off trough iOS's 39393D, 7C7C80 on a focused row;
 *  - Light: as before Kodi 0.99.153 (the picture he chose): the launcher's backdrop and glow D6D9E8 / B8C5E3, the skin's
 *    rows F5F6FA and switch 8E96AC (the skin's switch, his pick of 9 Dec; the launcher's own is 787880 at 24 %);
 *    Kodi 0.99.153's E5E5EA / white / 8E8E93 not taken;
 *  - Balanced as it was (only its grey words differed);
 *  - the second words Kodi's in every look (0.99.147 / 0.99.153, his card pick "See-through, darker grey words"):
 *    Light 222226, Balanced F2F2FC (Kodi 0.99.154, his "Regarding the balanced text sure make it stronger": E0E1F6
 *    read 3.2 : 1 over a bright film at Transparency High on his box; F2F2FC 3.7 : 1, a hint of its lilac kept), Dark
 *    A1A1A6.
 */
object Palettes {
    val Light = PrismPalette(
        appearance = Appearance.LIGHT,
        background = c(0xD6D9E8), accent = c(0xB8C5E3),
        panelTop = c(0xE9ECF3), panelBottom = c(0xDFE2EB), panelAlpha = 0.925f, dim = 0.30f,
        text = c(0x161923), textSecondary = c(0x222226), selection = AppleBlue.Light,
        rowIdle = c(0xF5F6FA, 0.50f),
        focusTop = c(0xFFFFFF), focusBottom = c(0xF5F6FA), focusText = c(0x11131A),
        selected = c(0xFFFFFF, 0.62f), selectedText = c(0x161923),
        switchOnTop = c(0x4CD964), switchOnBottom = c(0x34C759), switchOff = c(0x8E96AC, 0.46f), switchOffFocused = c(0x7C8296, 0.42f),
        edge = c(0xFFFFFF), track = c(0x626879),
    )

    val Balanced = PrismPalette(
        appearance = Appearance.BALANCED,
        background = c(0x454B76), accent = c(0x71628E),
        panelTop = c(0x7E82AC), panelBottom = c(0x70749E), panelAlpha = 0.925f, dim = 0.35f,
        text = c(0xF4F4FA), textSecondary = c(0xF2F2FC), selection = AppleBlue.Dark,
        rowIdle = c(0x8A90BC, 0.42f),
        focusTop = c(0xF2F2F7), focusBottom = c(0xDADCF0), focusText = c(0x181B30),
        selected = c(0xDADCF0, 0.34f), selectedText = c(0xF4F4FA),
        switchOnTop = c(0x4CD964), switchOnBottom = c(0x34C759), switchOff = c(0x4E5378, 0.70f), switchOffFocused = c(0x7C8296, 0.42f),
        edge = c(0xD8D9F5), track = c(0xC4C7DE),
    )

    val Dark = PrismPalette(
        appearance = Appearance.DARK,
        background = c(0x000000), accent = c(0x2C2C2E),
        panelTop = c(0x353942), panelBottom = c(0x2B2F38), panelAlpha = 0.925f, dim = 0.45f,
        text = c(0xF5F5F7), textSecondary = c(0xA1A1A6), selection = AppleBlue.Dark,
        rowIdle = c(0x48484A, 0.50f),
        focusTop = c(0xF2F2F7), focusBottom = c(0xE4E5E9), focusText = c(0x111318),
        selected = c(0xE4E5E9, 0.26f), selectedText = c(0xF5F5F7),
        switchOnTop = c(0x4CD964), switchOnBottom = c(0x34C759), switchOff = c(0x39393D, 0.85f), switchOffFocused = c(0x7C7C80, 0.42f),
        edge = c(0xA5AEC8),
    )

    fun of(a: Appearance): PrismPalette = when (a) {
        Appearance.LIGHT -> Light
        Appearance.BALANCED -> Balanced
        Appearance.DARK -> Dark
    }
}

/**
 * (Kodi 0.99.153, looks.light_alpha; his card pick "See-through, darker grey words") Light's faded words on the
 * see-through Settings-type pages: from 50 % up each keeps 30 % of its distance to solid (60 % -> 88 %, 80 % -> 94 %),
 * so the order stays and each reads near the main words over his see-through page; under 50 % (shapes, disabled
 * words) as they are. (Kodi 0.99.154, looks.bal_alpha, his "Regarding the balanced text sure make it stronger")
 * Balanced's the same way. Dark as they are.
 */
fun PrismPalette.wordsAlpha(alpha: Float): Float =
    if (appearance != Appearance.DARK && alpha >= 0x80 / 255f) 1f - (1f - alpha) * 0.3f else alpha

/** [c] at [alpha] as faded words on a Settings-type page ([wordsAlpha]). */
fun PrismPalette.words(c: Color, alpha: Float): Color = c.copy(alpha = wordsAlpha(alpha))

/** A colour from the core's 0xRRGGBB and alpha. */
fun tint(rgb: Int, alpha: Float): Color = Color(0xFF000000.toInt() or rgb).copy(alpha = alpha.coerceIn(0f, 1f))

fun com.prismtv.core.looks.Tint.color(): Color = tint(rgb, alpha)
