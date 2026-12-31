package com.prismtv.core.looks

/** A colour (0xRRGGBB) at an alpha (0..1). */
data class Tint(val rgb: Int, val alpha: Float) {
    companion object {
        val NONE = Tint(0x000000, 0f)
    }
}

/**
 * The palette a piece of glass takes from Material colour (Kodi: design.py's looks 'light', 'bal', 'dark' and the
 * Clear looks, which share one picture in the five-step set).
 */
enum class GlassLook { LIGHT, BALANCED, DARK, CLEAR }

/** What a glass control is. The five-step glass (GLASS_SET 'slider') tells only the hub bar from the rest. */
enum class GlassRole { BAR, CONTROL }

/**
 * A glass control's edge, sheen and shade, as Kodi draws it into its pictures (design.py: plate()'s edge, sheen and
 * shade; glass_trim). Widths in dp (Kodi px / 2).
 */
data class GlassTrim(
    /** The edge ring: colour, alpha at the top, alpha at the bottom, width in dp. */
    val edgeRgb: Int,
    val edgeTop: Float,
    val edgeBottom: Float,
    val edgeWidthDp: Float,
    /** A soft white highlight fading out over the top 55 %. */
    val sheen: Float,
    /** A soft darkening towards the bottom edge. */
    val shade: Float,
)

/**
 * The tints and trims of the six Material design steps, ported value for value from the Kodi skin's design system
 * (tools/design.py, GLASS_SET = 'slider', 0.99.93; LIQUID_SET 'half', 0.99.126). Do not retune these without
 * Trung's word.
 *
 *  - Clear Liquid Glass and Clear Frosted Glass: the glass up to 0.99.91, value for value ('prism').
 *  - Liquid Glass: the same glass, its tint [LIQUID_FULL] times fuller (never over 92 %).
 *  - The three Liquid steps' tints halfway toward the launcher's ([fill]), Thin Liquid between Clear and Liquid.
 *  - Frosted Glass: the Frosted colours at [FULL_FROSTED], one shade whatever the control; a 2.6 px ring.
 *  - Opaque: the same colours at [FULL_OPAQUE], a thin white rim.
 */
object GlassRecipes {
    const val LIQUID_FULL = 1.5f
    private val FULL_FROSTED = mapOf(GlassLook.LIGHT to 0.82f, GlassLook.BALANCED to 0.80f, GlassLook.DARK to 0.80f, GlassLook.CLEAR to 0.40f)
    /** The launcher's Clear stop of a glass keeps 70 % of its tint (Theme.keep): Clear Frosted in Clear Glass. */
    private const val CLEAR_FROSTED_IN_CLEAR = 0.40f * 0.7f
    private val FULL_OPAQUE = mapOf(GlassLook.LIGHT to 0.95f, GlassLook.BALANCED to 0.94f, GlassLook.DARK to 0.94f, GlassLook.CLEAR to 0.55f)

    /** design.py GLASS[look]: (bar_tint, ctl_tint, ctl_pale) as (RRGGBB, alpha of 255). */
    private data class LiquidTokens(val bar: Tint, val control: Tint, val pale: Tint)

    private fun t(rgb: Int, of255: Int) = Tint(rgb, of255 / 255f)

    private val LIQUID = mapOf(
        // (0.93.0) Light: the bar's milky grey at 104 of 255; its buttons follow the bar (pale, dark words)
        GlassLook.LIGHT to LiquidTokens(bar = t(0xC6C8CE, 104), control = t(0x4A4F66, 84), pale = t(0xC6C8CE, 104)),
        GlassLook.BALANCED to LiquidTokens(bar = t(0x2A2B5C, 70), control = t(0x2A2B5C, 76), pale = t(0x2A2B5C, 76)),
        GlassLook.DARK to LiquidTokens(bar = t(0x0C0C0F, 104), control = t(0x0C0C0F, 104), pale = t(0x0C0C0F, 104)),
        // (0.36.0) Clear glass: no smoky colour under the glass at all
        GlassLook.CLEAR to LiquidTokens(bar = t(0x0C0C0F, 0), control = t(0x0C0C0F, 0), pale = t(0x0C0C0F, 0)),
    )

    /** design.py CLASSIC[look]: (bar, ctl, ctl_pale). */
    private data class FrostedTokens(val bar: Tint, val control: Tint, val pale: Tint)

    private val FROSTED = mapOf(
        GlassLook.LIGHT to FrostedTokens(bar = Tint(0xE8EAF6, 0.62f), control = Tint(0x6E7488, 0.62f), pale = Tint(0xE8EAF6, 0.62f)),
        GlassLook.BALANCED to FrostedTokens(bar = Tint(0x666D94, 0.60f), control = Tint(0x666D94, 0.60f), pale = Tint(0x666D94, 0.60f)),
        GlassLook.DARK to FrostedTokens(bar = Tint(0x30343D, 0.62f), control = Tint(0x30343D, 0.62f), pale = Tint(0x30343D, 0.62f)),
        // Clear glass in Clear Frosted follows the launcher (Trung, 9 Dec 2026, on a card: "Follow the launcher"):
        // Frosted's own dark frost with 30 % less of it (the launcher's keep(0.7, ...)): 30343D at 28 %, so the steps
        // read clear to opaque. The skin has white at 15 % here.
        GlassLook.CLEAR to FrostedTokens(bar = Tint(0x30343D, CLEAR_FROSTED_IN_CLEAR), control = Tint(0x30343D, CLEAR_FROSTED_IN_CLEAR),
            pale = Tint(0x30343D, CLEAR_FROSTED_IN_CLEAR)),
    )

    /** design.py GLASS[look]['edge']: the Liquid edge colour, also the Frosted ring's. */
    private val EDGE = mapOf(GlassLook.LIGHT to 0xFFFFFF, GlassLook.BALANCED to 0xD8D9F5, GlassLook.DARK to 0xA5AEC8, GlassLook.CLEAR to 0xA5AEC8)

    /**
     * Light's smoky glass: under white text (over video, on pages that stay dark), never the hub bar.
     * [pale] = Light's pale glass with dark words (the hub bar always is).
     */
    fun isSmoky(look: GlassLook, role: GlassRole, pale: Boolean): Boolean = look == GlassLook.LIGHT && !pale && role != GlassRole.BAR

    /**
     * The fill of a glass control (Frosted, Opaque), or the tint under its glass (Liquid). design.py slider_fill.
     * Where [choices] take the launcher's side for this step, Prism TV Launcher's tint instead ([LauncherGlass];
     * [system] is the System colour as it is now, whose palette the launcher's Clear glass takes).
     *
     * The skin's Liquid steps (its 0.99.126, LIQUID_SET 'half'; Trung's pick of 27 Dec 2026, "Match Kodi: three
     * steps"): Clear Liquid and Liquid Glass each [LIQUID_MIX] of the way from the skin's older tint ([olderLiquid])
     * to the launcher's, Thin Liquid Glass [VEIL_MIX] of the way from Clear Liquid's to Liquid's (veil_fill). Light's
     * smoky glass under white words keeps the older tint.
     */
    fun fill(
        look: GlassLook,
        step: MaterialDesign,
        role: GlassRole,
        pale: Boolean = true,
        choices: DesignChoices = DesignChoices.DEFAULT,
        system: Appearance = Appearance.BALANCED,
        /**
         * A pop-up or side panel that is always frosted, whatever the look's Material design: it keeps the skin's
         * denser frost ([DesignChoice.FROSTED_TINT] is about the look's own glass; the launcher's pop-ups are as dense).
         */
        overlay: Boolean = false,
    ): Tint {
        // design.py veil_fill: in every look and on every control, so it always stands between the other two
        if (step == MaterialDesign.THIN_LIQUID) {
            return mix(fill(look, MaterialDesign.CLEAR_LIQUID, role, pale, choices, system), fill(look, MaterialDesign.LIQUID, role, pale, choices, system), VEIL_MIX)
        }
        val launcher = when {
            step.liquid -> choices.launcher(DesignChoice.LIQUID_TINT)
            step == MaterialDesign.OPAQUE -> choices.launcher(DesignChoice.OPAQUE)
            else -> choices.launcher(DesignChoice.FROSTED_TINT) && !overlay
        }
        // Light's smoky glass under white words over a film is the skin's in every case: the launcher has no such
        // glass, and its pale veil would leave white words unreadable there
        val smoky = isSmoky(look, role, pale)
        if (step.liquid) {
            if (smoky) return olderLiquid(look, step, role, pale)
            val own = LauncherGlass.fill(look, system, step, role)
            return if (launcher) own else mix(olderLiquid(look, step, role, pale), own, LIQUID_MIX)
        }
        // (Kodi 0.99.155, his pick "Grey glass 40 %, white words") Light's Clear Frosted as Apple's clear glass: a
        // see-through grey under white words on the bar and every control, over a film too
        if (launcher && look == GlassLook.LIGHT && step == MaterialDesign.CLEAR_FROSTED) return LIGHT_CLEAR_GREY
        if (launcher && !smoky) return LauncherGlass.fill(look, system, step, role)
        val tk = FROSTED.getValue(look)
        val base = when {
            role == GlassRole.BAR -> tk.bar
            pale -> tk.pale
            else -> tk.control
        }
        if (step == MaterialDesign.CLEAR_FROSTED) return base
        val full = (if (step == MaterialDesign.OPAQUE) FULL_OPAQUE else FULL_FROSTED).getValue(look)
        // Clear glass stays a thin dark glass in Frosted Glass and Opaque, under its white words
        return if (look == GlassLook.CLEAR) Tint(0x30343D, full) else base.copy(alpha = full)
    }

    /**
     * The skin's Liquid tint up to its 0.99.124 (design.py prism_fill): the GLASS tokens, Liquid Glass's
     * [LIQUID_FULL] times fuller. Thin Liquid Glass halfway between the two.
     */
    fun olderLiquid(look: GlassLook, step: MaterialDesign, role: GlassRole, pale: Boolean = true): Tint {
        if (step == MaterialDesign.THIN_LIQUID) {
            return mix(olderLiquid(look, MaterialDesign.CLEAR_LIQUID, role, pale), olderLiquid(look, MaterialDesign.LIQUID, role, pale), VEIL_MIX)
        }
        val tk = LIQUID.getValue(look)
        val base = when {
            role == GlassRole.BAR -> tk.bar
            pale -> tk.pale
            else -> tk.control
        }
        return if (step == MaterialDesign.LIQUID) base.copy(alpha = minOf(0.92f, base.alpha * LIQUID_FULL)) else base
    }

    /**
     * (Kodi 0.99.155, his pick on the card: "Grey glass 40 %, white words") Light's Clear Frosted with the launcher's frost
     * ([DesignChoice.FROSTED_TINT] A): the grey of Light's Clear Glass long-press menu (0.99.154) at 40 %, white words on
     * it, the launcher's 1 dp edge; Settings-type pages keep dark words over their pale page. Light's Frosted Glass keeps
     * its pale glass and dark words.
     */
    val LIGHT_CLEAR_GREY = Tint(0x8E8E96, 0.40f)

    /** Light's Clear Frosted is the see-through grey with white words ([LIGHT_CLEAR_GREY]). */
    fun lightClearGrey(look: GlassLook, step: MaterialDesign, choices: DesignChoices = DesignChoices.DEFAULT): Boolean =
        look == GlassLook.LIGHT && step == MaterialDesign.CLEAR_FROSTED && choices.launcher(DesignChoice.FROSTED_TINT)

    /**
     * (Kodi 0.99.147, his pick of 30 Dec 2026: "Dim it over bright pictures"; 0.99.155) Glass with no tint of its own to
     * keep white words readable gets a black layer over a bright picture under it: Clear glass (but in Opaque) and
     * Light's Clear Frosted grey ([lightClearGrey]). Never under the other glass (their tint does that work).
     */
    fun brightDim(look: GlassLook, step: MaterialDesign, choices: DesignChoices = DesignChoices.DEFAULT): Boolean =
        (look == GlassLook.CLEAR && step != MaterialDesign.OPAQUE) || lightClearGrey(look, step, choices)

    /** Relative luminance (0..1) of the lightest part from which white words read under 3 : 1, then under 2 : 1 (blur.py LIT_LEVELS). */
    const val LIT = 0.30f
    const val LIT2 = 0.475f

    /** How much of the picture a bright part keeps: black 30 %, then 25 % more (backglass.LIT_DIMS; 47.5 % in all). */
    const val LIT_KEEP = 0.70f
    const val LIT2_KEEP = 0.75f

    /** What the picture under [brightDim] glass keeps, given the relative luminance of its lightest part (null: not read). */
    fun brightKeep(lightest: Float?): Float = when {
        lightest == null -> 1f
        lightest > LIT2 -> LIT_KEEP * LIT2_KEEP
        lightest > LIT -> LIT_KEEP
        else -> 1f
    }

    /** sRGB relative luminance (WCAG) of 0..255 channels, 0..1 (blur.py luminance). */
    fun relativeLuminance(r: Float, g: Float, b: Float): Float {
        fun lin(c: Float): Double {
            val v = c.coerceIn(0f, 255f) / 255.0
            return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return (0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)).toFloat()
    }

    /** The skin's LIQUID_MIX: how far each Liquid step's tint goes from its older one toward the launcher's. */
    const val LIQUID_MIX = 0.5f

    /** The skin's VEIL_MIX: how far Thin Liquid Glass's tint goes from Clear Liquid's toward Liquid's. */
    const val VEIL_MIX = 0.5f

    /**
     * Two tints [part] of the way from [old] to [new], as the eye sees them: the strengths mixed, the colours mixed
     * by how much each one covers (design.py mix_fill).
     */
    fun mix(old: Tint, new: Tint, part: Float): Tint {
        val alpha = old.alpha * (1 - part) + new.alpha * part
        if (alpha <= 0f) return Tint(old.rgb, 0f)
        val wo = old.alpha * (1 - part) / alpha
        val wn = new.alpha * part / alpha
        fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
        fun one(shift: Int) = Math.round(ch(old.rgb, shift) * wo + ch(new.rgb, shift) * wn).coerceIn(0, 255)
        return Tint((one(16) shl 16) or (one(8) shl 8) or one(0), Math.round(alpha * 10000f) / 10000f)
    }

    /** design.py _lit: a Frosted surface's hairline edge light, brightest along the top. */
    private fun lit(look: GlassLook, k: Float): GlassTrim {
        val top = 0.30f * (if (look == GlassLook.LIGHT) 1.8f else 1.0f) * k
        return GlassTrim(0xFFFFFF, minOf(top, 0.95f), top * 0.18f, 1.1f / 2f, sheen = 0.13f, shade = 0.06f)
    }

    /**
     * Whether [step] draws the launcher's rim ([DesignChoice.LIQUID_RIM], [DesignChoice.FROSTED_RIM]) or the
     * skin's ([trim]). Clear Frosted and Frosted take the launcher's frosted rim by default (Trung, 9 Dec 2026, on a
     * card: "Use the launcher's rim"): a 1 dp white edge fading from 16 % at the top left to 6 % at the bottom
     * right, as Prism TV Launcher's Glass.kt draws it on its frost, with no sheen (the sheen over the top 35 % is its
     * Liquid Glass's; 31 Dec 2026, his "replicate that": the frost had carried it here by mistake); Liquid steps its
     * Liquid edge light and that sheen. Opaque keeps the skin's thin white rim.
     * The Kodi skin keeps its own rims.
     */
    fun launcherRim(step: MaterialDesign, choices: DesignChoices = DesignChoices.DEFAULT): Boolean = when {
        step.liquid -> choices.launcher(DesignChoice.LIQUID_RIM)
        step == MaterialDesign.CLEAR_FROSTED || step == MaterialDesign.FROSTED -> choices.launcher(DesignChoice.FROSTED_RIM)
        else -> false
    }

    /**
     * Whether Liquid Glass in [step] is sharp inside: Clear Liquid Glass and Thin Liquid Glass always (Apple's clear
     * glass; Thin as on the samples Trung picked from, 27 Dec 2026), Liquid Glass where [DesignChoice.LIQUID_INSIDE]
     * takes the launcher's side (else blurred, Apple's regular glass).
     */
    fun liquidInside(step: MaterialDesign, choices: DesignChoices = DesignChoices.DEFAULT): Boolean =
        step == MaterialDesign.CLEAR_LIQUID || step == MaterialDesign.THIN_LIQUID || choices.launcher(DesignChoice.LIQUID_INSIDE)

    /** The launcher's frosted edge: (alpha at the top left, alpha at the bottom right, width in dp). */
    const val LAUNCHER_EDGE_START = 0.16f
    const val LAUNCHER_EDGE_END = 0.06f
    const val LAUNCHER_EDGE_DP = 1f

    /**
     * How far the launcher blurs what is behind its frosted glass on Home (its glass/Glass.kt blurRadiusFor(false)):
     * a radius as Android's blur takes it, with no colour lift.
     */
    const val LAUNCHER_FROST_RADIUS_DP = 34f

    /**
     * Whether the look's own frosted glass ([step]: Frosted Glass or Clear Frosted Glass) is the launcher's
     * ([DesignChoice.FROSTED_TINT]): its tint and its blur ([LAUNCHER_FROST_RADIUS_DP]).
     */
    fun launcherFrost(step: MaterialDesign, choices: DesignChoices = DesignChoices.DEFAULT): Boolean =
        (step == MaterialDesign.FROSTED || step == MaterialDesign.CLEAR_FROSTED) && choices.launcher(DesignChoice.FROSTED_TINT)

    /**
     * The skin's trim of a glass surface (design.py glass_trim): for Liquid steps the older Liquid Glass border.
     * Where [launcherRim] holds, the design module's glass draws the launcher's rim instead.
     */
    fun trim(look: GlassLook, step: MaterialDesign, smoky: Boolean = false): GlassTrim = when {
        smoky || step.liquid || step == MaterialDesign.CLEAR_FROSTED -> lit(look, 0.9f)
        step == MaterialDesign.OPAQUE -> GlassTrim(0xFFFFFF, 0.20f, 0.11f, 1.8f / 2f, sheen = 0.04f, shade = 0f)
        else -> GlassTrim(EDGE.getValue(look), 0.47f, 0.16f, 2.6f / 2f, sheen = 0.10f, shade = 0f)
    }

    /** The Liquid edge colour of a look (the launcher's liquidEdge). */
    fun edge(look: GlassLook): Int = EDGE.getValue(look)
}

/**
 * One cell of the long-press menu's table: its glass, words, and focused row (colours 0xAARRGGBB); the table's [row]
 * (the appearance whose words go on it: the side bar takes that appearance's text colours, looks.py bar_variables) and
 * whether it is the [clear] column.
 */
data class MenuCell(
    val glass: Tint, val ink: Int, val focus: Long, val focusInk: Long,
    val row: Appearance = Appearance.DARK, val clear: Boolean = false,
    /** The table's own alpha (Kodi 0.99.146: Light's glass over a picture takes it, [MenuGlass.lightMatrix]). */
    val tableAlpha: Float = glass.alpha,
) {
    /** Dark words on pale glass. */
    val darkInk: Boolean get() = ink == 0x111114

    /**
     * The menu's glass over a picture whose mean brightness (0..255, Rec. 601 luma, as Pillow's "L") under it is
     * [under] (menus.glaze): the picture dimmed by [MenuGlass.DIM], the cell's tint over it, and with white words on
     * Clear glass, everything dimmed evenly so its mean is at most [MenuGlass.WHITE_INK_MOST] (readable_under_white).
     * Returns that last dimming, 0..1 (0: none).
     */
    fun readableDim(under: Float): Float {
        if (darkInk || !clear || under <= 0f) return 0f
        val tint = MenuGlass.luma(glass.rgb)
        val mean = under * (1f - MenuGlass.DIM) * (1f - glass.alpha) + tint * glass.alpha
        return if (mean <= MenuGlass.WHITE_INK_MOST) 0f else 1f - MenuGlass.WHITE_INK_MOST / mean
    }
}

/**
 * The long-press menu by Material design and colour (tools/looks.py MENU_TABLE, 0.99.78; Clear in Dark 0.99.112).
 * Rows are Light, Balanced, Dark; columns Liquid, Clear, Frosted. The Material design stays the menu's glass (Liquid
 * steps take the Liquid column, the others Frosted); Clear glass takes the Clear column on the System colour's row.
 */
object MenuGlass {
    enum class Column { LIQUID, CLEAR, FROSTED }

    private val TABLE: Map<Pair<Appearance, Column>, Triple<Int, Float, Int>> = mapOf(
        (Appearance.DARK to Column.LIQUID) to Triple(0x1C1C22, 0.58f, 0xFFFFFF),
        // (0.99.112, Trung: "it looks more like light mode") grey see-through glass with white words
        (Appearance.DARK to Column.CLEAR) to Triple(0x8E8E96, 0.40f, 0xFFFFFF),
        (Appearance.DARK to Column.FROSTED) to Triple(0x30343D, 0.765f, 0xFFFFFF),
        (Appearance.BALANCED to Column.LIQUID) to Triple(0x3E4370, 0.64f, 0xFFFFFF),
        (Appearance.BALANCED to Column.CLEAR) to Triple(0x8F8FB5, 0.40f, 0xFFFFFF),
        (Appearance.BALANCED to Column.FROSTED) to Triple(0x5C6192, 0.88f, 0xFFFFFF),
        (Appearance.LIGHT to Column.LIQUID) to Triple(0xFFFFFF, 0.62f, 0x111114),
        // (Kodi 0.99.154, his "The row guide seems better than the context menu here" and his pick on the sample) Clear
        // Glass in Light as in Dark: the see-through grey with white words (it was white at 42 % with dark words)
        (Appearance.LIGHT to Column.CLEAR) to Triple(0x8E8E96, 0.40f, 0xFFFFFF),
        (Appearance.LIGHT to Column.FROSTED) to Triple(0xE4E7EF, 0.765f, 0x111114),
    )

    /**
     * (0.99.98) The focused row is see-through, as iOS's: white 18 % over the dark glass (Balanced: its pale
     * lavender), black 22 % over the light, the words keeping their colour. tools/looks.py MENU_FOCUS.
     */
    private val FOCUS: Map<Appearance, Pair<Long, Long>> = mapOf(
        Appearance.DARK to (0x2EFFFFFFL to 0xFFFFFFFFL),
        Appearance.BALANCED to (0x2EE6E7FFL to 0xFFFFFFFFL),
        Appearance.LIGHT to (0x38000000L to 0xFF111114L),
    )

    /**
     * Kodi lifts each alpha (keeps 60 % of the see-through) because it cannot blur behind a flat-tinted menu
     * (looks.py MENU_LIFT). Here it applies only where the menu has no blurred picture under it (over a film).
     */
    const val FLAT_LIFT = 0.6f

    /** DialogContextMenu.xml: the screen dims 38 % under the menu (0x61), and its glass sees the screen so (menus.DIM). */
    const val DIM = 0x61 / 255f

    /**
     * Dark words need pale glass: over a blurred picture white glass under dark words is never less than Light
     * Liquid's 62 % (menus.DARK_INK_GLASS: Clear's white at 42 % over a dimmed picture was a mid grey).
     */
    const val DARK_INK_GLASS = 0.62f

    /**
     * (0.99.113) White words need the glass at most this bright where they stand (menus.WHITE_INK_MOST: the mean, 0..255;
     * about 6:1 for white words against it).
     */
    const val WHITE_INK_MOST = 96f

    /** Rec. 601 luma of 0xRRGGBB, 0..255 (Pillow's "L"). */
    fun luma(rgb: Int): Float = ((rgb shr 16 and 0xFF) * 299 + (rgb shr 8 and 0xFF) * 587 + (rgb and 0xFF) * 114) / 1000f

    fun cell(row: Appearance, column: Column, blurredUnder: Boolean = true): MenuCell {
        val (rgb, alpha, ink) = TABLE.getValue(row to column)
        val a = if (blurredUnder) {
            if (ink == 0x111114) maxOf(alpha, DARK_INK_GLASS) else alpha
        } else 1f - (1f - alpha) * FLAT_LIFT
        // dark words on white glass take Light's darkened focused row: a white one would not show; (Kodi 0.99.154) white
        // words on Light's row (Clear Glass) take Dark's see-through white one, and Dark's words (looks.py ink_row)
        val words = if (ink == 0x111114) Appearance.LIGHT else if (row == Appearance.LIGHT) Appearance.DARK else row
        val (focus, focusInk) = FOCUS.getValue(words)
        return MenuCell(Tint(rgb, a), ink, focus, focusInk, if (ink == 0x111114) row else words, column == Column.CLEAR, alpha)
    }

    /**
     * (Kodi 0.99.146, his look check: "Hmm should still have some of the background blur in the context menu in light
     * mode") Light's glass (dark words) was the blurred picture dimmed as the screen round the menu is, then white at 62 %
     * or more: over Home's usual dark picture a flat mid grey. iOS's light menu is the blur itself, its colour lifted,
     * washed with white. So under dark words (menus.glaze: lighten, the tint, readable_under_dark): the picture not
     * dimmed, its colour lifted [LIGHT_SATURATE] times, a dark one brightened towards [LIGHT_MID] (at most [LIGHT_GAIN]
     * times), the cell's tint at the table's alpha over it, then everything whitened evenly until its mean is at least
     * [LIGHT_LEAST] (dark words at 9:1 or more). As one colour matrix over the picture ([mean]: its mean brightness under
     * the glass, 0..255, Rec. 601 luma): row-major 4 x 5, offsets 0..255 (Compose's ColorMatrix).
     */
    fun lightMatrix(tintRgb: Int, alpha: Float, mean: Float): FloatArray {
        val m0 = mean.coerceIn(0f, 255f)
        val gain = if (m0 < LIGHT_MID) minOf(LIGHT_GAIN, LIGHT_MID / maxOf(m0, 1f)) else 1f
        val m1 = minOf(255f, m0 * gain)
        val m2 = m1 * (1f - alpha) + luma(tintRgb) * alpha
        val white = if (m2 < LIGHT_LEAST) (LIGHT_LEAST - m2) / (255f - m2) else 0f
        val k = gain * (1f - alpha) * (1f - white)
        val w = floatArrayOf(0.299f, 0.587f, 0.114f)
        val t = floatArrayOf((tintRgb shr 16 and 0xFF).toFloat(), (tintRgb shr 8 and 0xFF).toFloat(), (tintRgb and 0xFF).toFloat())
        val out = FloatArray(20)
        for (i in 0..2) {
            // Pillow's ImageEnhance.Color: grey + s x (colour - grey), the grey its luma
            for (j in 0..2) out[i * 5 + j] = k * ((if (i == j) LIGHT_SATURATE else 0f) + (1f - LIGHT_SATURATE) * w[j])
            out[i * 5 + 4] = alpha * t[i] * (1f - white) + 255f * white
        }
        out[18] = 1f
        return out
    }

    /**
     * (Kodi 0.99.148, menus.lift; his pick on the Kodi project's card of 31 Dec 2026, "0.99.148 as built", over iOS 27's
     * exact recipe; his words before it: "Even still the preview pics are better than actual") The Menu colour page's
     * previews lie over a bright sunset, his films are dark: under white words the real menu came out far darker than
     * its preview (Dark #241D17 against #4D3831). So a dark picture under the glass is first brightened towards
     * [LIFT_MID], at most [LIFT_GAIN] times, each colour at most 255, its colours kept; one still darker than that (a
     * very dark film) is filled the rest of the way with neutral grey [LIFT_GREY], as iOS's dark menu over black is a
     * grey, never black (his iPhone's menus). A bright picture is left as it is. Then the dim and the tint as before.
     */
    const val LIFT_MID = 150f
    const val LIFT_GAIN = 3f
    const val LIFT_GREY = 200f

    /** How a picture is lifted under white words: [gain] times (each colour at most 255), then [grey] of the way to [LIFT_GREY]. */
    class Lift(val gain: Float, val grey: Float) {
        /** A mean brightness after the lift (colours clipped at 255 left aside). */
        fun of(mean: Float): Float = minOf(255f, mean.coerceAtLeast(0f) * gain) * (1f - grey) + LIFT_GREY * grey
    }

    /** The lift for a picture whose mean brightness under the glass is [mean] (0..255, Rec. 601 luma). */
    fun lift(mean: Float): Lift {
        val m0 = mean.coerceIn(0f, 255f)
        if (m0 >= LIFT_MID) return Lift(1f, 0f)
        val gain = minOf(LIFT_GAIN, LIFT_MID / maxOf(m0, 1f))
        val m1 = minOf(255f, m0 * gain)
        if (m1 >= LIFT_MID - 1f) return Lift(gain, 0f)
        return Lift(gain, (LIFT_MID - m1) / (LIFT_GREY - m1))
    }

    /** The lift's first step as a colour matrix (row-major 4 x 5): each colour [gain] times; clipped as its layer is drawn. */
    fun gainMatrix(gain: Float): FloatArray = FloatArray(20).also {
        for (i in 0..2) it[i * 6] = gain
        it[18] = 1f
    }

    /**
     * White words' glass over the picture brightened by [gainMatrix], as one colour matrix: [grey] of the way to
     * [LIFT_GREY], dimmed as the screen round the menu is ([DIM]), the cell's tint at [alpha] over it, then everything
     * kept at [keep] (readable_under_white). With no lift (grey 0) it is the veil and the tint exactly as before.
     */
    fun whiteMatrix(tintRgb: Int, alpha: Float, grey: Float, keep: Float): FloatArray {
        val k = (1f - grey) * (1f - DIM) * (1f - alpha) * keep
        val t = floatArrayOf((tintRgb shr 16 and 0xFF).toFloat(), (tintRgb shr 8 and 0xFF).toFloat(), (tintRgb and 0xFF).toFloat())
        val out = FloatArray(20)
        for (i in 0..2) {
            out[i * 6] = k
            out[i * 5 + 4] = (LIFT_GREY * grey * (1f - DIM) * (1f - alpha) + alpha * t[i]) * keep
        }
        out[18] = 1f
        return out
    }

    /**
     * The removing row's red and the marking-watched row's green on Dark's and Balanced's glass (white words). (Kodi
     * 0.99.152, his picks: menus.RED, GREEN) a clear red and green, brighter than the system ones on the brightened glass.
     */
    const val RED_ON_GLASS = 0xFFFF7B7DL
    const val GREEN_ON_GLASS = 0xFF70DF8CL

    /**
     * The same rows on Clear Glass with white words. (Kodi 0.99.150, his pick C on its card: "Pinker red I think and
     * maybe a lighter green too like more towards pastel but still clear?"; 0.99.152 keeps them for Clear Glass alone:
     * menus.RED_ON_CLEAR, GREEN_ON_CLEAR) Pastel pink and mint: on his box's Clear Glass 3.4 and 4.3 : 1.
     */
    const val RED_ON_CLEAR = 0xFFFFB8BEL
    const val GREEN_ON_CLEAR = 0xFFA8F3C4L

    /**
     * (Kodi 0.99.151, his pick "smoky grey") Clear Glass with white words keeps this much of the picture's colour under
     * it (menus.CLEAR_COLOUR), as Pillow's ImageEnhance.Color: grey (the luma) plus this much of the colour's distance.
     */
    const val CLEAR_COLOUR = 0.6f

    /**
     * Clear Glass with white words (menus.clear_lift): the picture keeps [CLEAR_COLOUR] of its colour, and when its
     * mean brightness ([mean], 0..255, Rec. 601 luma: the lessening of colour keeps it) is under [LIFT_MID], it is
     * brightened up to it by the same amount on red, green and blue, each at most 255 (the layer it is drawn in clips
     * there). Compose's ColorMatrix: row-major 4 x 5, offsets 0..255. Then the screen's dim and the tint
     * ([whiteMatrix] with no grey), as before.
     */
    fun clearLiftMatrix(mean: Float): FloatArray {
        val s = CLEAR_COLOUR
        val w = floatArrayOf(0.299f, 0.587f, 0.114f)
        val add = clearAdd(mean)
        val out = FloatArray(20)
        for (i in 0..2) {
            for (j in 0..2) out[i * 5 + j] = (if (i == j) s else 0f) + (1f - s) * w[j]
            out[i * 5 + 4] = add
        }
        out[18] = 1f
        return out
    }

    /** What [clearLiftMatrix] adds to each colour: the picture's way up to [LIFT_MID], rounded as Kodi's. */
    fun clearAdd(mean: Float): Float = if (mean >= LIFT_MID) 0f else Math.round(LIFT_MID - mean.coerceAtLeast(0f)).toFloat()

    /** (Kodi 0.99.146, menus.py) Light's glass: the picture's colour lift, the brightness it is raised to, the gain at most, the least mean. */
    const val LIGHT_SATURATE = 1.3f
    const val LIGHT_MID = 128f
    const val LIGHT_GAIN = 1.6f
    const val LIGHT_LEAST = 195f

    /**
     * The green and red rows (mark watched, remove) on Light's pale glass (dark words): the system ones read at 1.1:1
     * and 1.5:1 there on his box (Kodi 0.99.146). (Kodi 0.99.152, his picks: menus.GREEN_ON_LIGHT / RED_ON_LIGHT) a
     * softer red and green that still read on the palest Light glass.
     */
    const val GREEN_ON_LIGHT = 0xFF207C38L
    const val RED_ON_LIGHT = 0xFFC23D3BL
}
