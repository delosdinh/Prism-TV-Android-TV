package com.prismtv.core.looks

/** Which way a difference between Prism TV Launcher (A) and the Kodi skin (B) goes. */
enum class Side(val stored: String, val title: String) {
    LAUNCHER("launcher", "A: Prism TV Launcher"),
    SKIN("skin", "B: Kodi skin"),
}

/**
 * The places where Prism TV Launcher and the Kodi skin draw the same thing differently, and that the app can draw
 * either way. Each is a setting (Settings › System › Design choices), so the build machine can picture both sides
 * and Trung can flip them on his TV.
 *
 * [default] is his answer to the list (9 Dec 2026). For the glass and the settings rows his rule was "Which ever is
 * closest to actual tvOS 27, you pick or do one better", with a leaning on some; Claude picked on that rule and told
 * him (tvOS 27 kept tvOS 26's Liquid Glass; Apple's guide has a clear and a regular Liquid Glass). The same choices
 * go to the launcher and the Kodi skin as one design language (his two documents of 9 Dec 2026).
 */
enum class DesignChoice(val id: String, val title: String, val launcher: String, val skin: String, val default: Side) {
    LIQUID_TINT(
        "ds_liquid_tint", "Liquid Glass tint",
        "A light veil of the colour (the bar 16 to 22 %). Clear Liquid keeps 60 % of it, so the steps always differ.",
        "The skin's tint: halfway between its older smoky tint and the launcher's veil. Thin Liquid halfway between Clear and Liquid.",
        // Trung's pick of 27 Dec 2026 on a card, "Match Kodi: three steps" (and "Yeah match I think"): the skin's
        // halfway tint (its 0.99.126, LIQUID_SET 'half'). Was A, Claude on his rule of 9 Dec.
        Side.SKIN,
    ),
    /**
     * Inside the fuller Liquid step (Liquid Glass). Clear Liquid Glass is always sharp: Claude's "one better" on his
     * rule, Apple's two Liquid Glasses (clear: sharp, for glass over pictures and video; regular: blurred, so words
     * read), which also keeps the two steps apart.
     */
    LIQUID_INSIDE(
        "ds_liquid_inside", "Inside Liquid Glass",
        "Sharp, as in Clear Liquid Glass: what is behind stays clear, bent only at the rim.",
        "Blurred, as Apple's regular glass: what is behind is softened, and bent at the rim. Clear Liquid stays sharp.",
        Side.SKIN,
    ),
    LIQUID_LENS(
        "ds_liquid_lens", "How far Liquid Glass bends",
        "A deep lens: the bend runs up to 16 dp into the glass and pulls in what lies up to 22 dp outside; colours 45 % livelier.",
        "A shallow lens: the bend runs a fifth of the glass's height in; colours 22 % livelier.",
        // Claude, on his rule (his leaning A): closer to Apple's lens
        Side.LAUNCHER,
    ),
    /** Claude, on his rule: tvOS 27 still lights glass edges brightest at the top left and the bottom right. */
    LIQUID_RIM(
        "ds_liquid_rim", "Liquid Glass rim",
        "An edge light all round, brightest at the top left and the bottom right, and a sheen over the top.",
        "The skin's older border: a thin light line, brightest along the top, a soft sheen and a slight shade at the foot.",
        Side.LAUNCHER,
    ),
    /**
     * Frosted Glass and Clear Frosted Glass as the look's Material design draws them (the bar, buttons, cards); pop-ups
     * and side panels keep their denser frost either way (the launcher's own are about as dense as the skin's 80 %).
     */
    FROSTED_TINT(
        "ds_frosted_tint", "Frosted Glass",
        "The launcher's frost: its glass colour at 55 %, the bar's strength, on the bar and every control alike; Clear " +
            "Frosted 70 % of that (Clear Glass: the System colour's, 72 % again; Light: a see-through grey, 40 %, with " +
            "white words); what is behind blurred 34 dp, its colours as they are.",
        "The skin's frost: our colours at 80 %; Clear Frosted at about 60 % (with Clear Glass, a dark 28 %); blurred as " +
            "the Settings background's step says, its colours a little livelier.",
        // Trung, 31 Dec 2026: "The frosted glass and I suppose frosted glass in general looks better on the launcher
        // app, especially in clear. Can we replicate that?", then "Both clear frosted glass and frosted glass in every
        // colour mode". Was B (Claude on his rule of 9 Dec, his leaning B). (Kodi 0.99.155, his picks there: one shade,
        // "B but why can't we match the right capsule and everything else to match?", and Light's Clear Frosted "Grey
        // glass 40 %, white words".)
        Side.LAUNCHER,
    ),
    /** Trung, 9 Dec 2026, on a card: "Use the launcher's rim". */
    FROSTED_RIM(
        "ds_frosted_rim", "Frosted Glass rim",
        "A 1 dp white edge, 16 % at the top left fading to 6 %, as the launcher draws it (no sheen on its frost).",
        "The skin's ring: a firmer edge in the glass's edge colour, brightest along the top, and a soft sheen.",
        Side.LAUNCHER,
    ),
    OPAQUE(
        "ds_opaque", "Opaque",
        "Fully solid, in the System colour's glass colour (with Clear Glass too).",
        "Nearly solid (94 to 95 %); with Clear Glass a dark glass at 55 %.",
        // Trung: "More A"
        Side.LAUNCHER,
    ),
    SWITCH(
        "ds_switch", "Switches",
        "Larger switch (46 x 28 dp), blue when on (violet in Balanced).",
        "Small switch (34 x 16 dp), green when on, as on Apple TV.",
        // Claude, on his rule (his leaning B)
        Side.SKIN,
    ),
    ROW_IDLE(
        "ds_row_idle", "Settings rows at rest",
        "A fuller fill (62 % in Light, 46 % in Balanced and Dark) with a white rim.",
        "A lighter fill (50 % Light, 42 % Balanced, 50 % Dark), a faint rim in Dark only.",
        // Claude, on his rule: the lighter of the two (31 Dec 2026 his Settings colours pick was made on pictures of
        // these rows: B for Dark's greys, the launcher's colours for Light)
        Side.SKIN,
    ),
    /** Trung, 13 Dec 2026, of the app on his TV: "The settings background is not like the launchers. Make like the launchers (blurriness)." */
    SETTINGS_BACKDROP(
        "ds_settings_bg", "Settings background",
        "The whole Home screen behind it frosted, its rows too, as the launcher's Settings: blurred 18, 28 or 40 dp by the step, under its veil.",
        "Only Home's picture, blurred as the Kodi skin's (a Gaussian of 18, 24 or 40 dp by the step), under the skin's veil.",
        Side.LAUNCHER,
    );

    companion object {
        fun byId(id: String): DesignChoice? = entries.firstOrNull { it.id == id }
    }
}

/** The side each [DesignChoice] takes now. */
data class DesignChoices(val sides: Map<DesignChoice, Side> = emptyMap()) {
    fun side(c: DesignChoice): Side = sides[c] ?: c.default
    fun launcher(c: DesignChoice): Boolean = side(c) == Side.LAUNCHER

    fun with(c: DesignChoice, s: Side): DesignChoices = copy(sides = sides + (c to s))

    companion object {
        val DEFAULT = DesignChoices()

        /** From the stored settings ([value]: a setting's stored text; anything else is the choice's default). */
        fun of(value: (String) -> String): DesignChoices = DesignChoices(
            DesignChoice.entries.associateWith { c -> Side.entries.firstOrNull { it.stored == value(c.id) } ?: c.default },
        )
    }
}

/**
 * Prism TV Launcher's glass tints (its ui/theme/Theme.kt and data/LauncherPrefs.kt, main at 38e983c, 0.2.489), for
 * the A side of [DesignChoice.LIQUID_TINT], [DesignChoice.FROSTED_TINT] and [DesignChoice.OPAQUE]:
 *
 *  - Liquid: the palette's liquidTint at the dock's (bar) or a pill's (buttons) strength, times keep(0.6, 0.6);
 *  - Frosted: the palette's panelGlass at 55 %, its bar's strength, on the bar and every control (Kodi 0.99.155, his
 *    "why can't we match the right capsule and everything else to match?"; the launcher's buttons are 72 %), times
 *    keep(0.7, 0.72);
 *  - Opaque (its old Reduce Transparency): the frosted tint drawn solid.
 *
 * keep(glass, tint) takes away some of a tint for Material's Clear stops (glass) and for Material colour › Clear
 * (tint); with Clear, the palette is the System colour's.
 */
object LauncherGlass {
    private val LIQUID_TINT = mapOf(Appearance.LIGHT to 0xF4F6FF, Appearance.BALANCED to 0x8F8FB5, Appearance.DARK to 0x30343D)
    private val PANEL_GLASS = mapOf(Appearance.LIGHT to 0xE4E7EF, Appearance.BALANCED to 0x777BA5, Appearance.DARK to 0x30343D)

    /** trayFill (the dock: the hub bar here) and pillFill (time pill, hero buttons): Light, Balanced, Dark. */
    private val TRAY = Triple(0.16f, 0.22f, 0.20f)
    private val PILL = Triple(0.30f, 0.40f, 0.42f)
    private const val FROST_TRAY = 0.55f

    fun palette(look: GlassLook, system: Appearance): Appearance = when (look) {
        GlassLook.LIGHT -> Appearance.LIGHT
        GlassLook.BALANCED -> Appearance.BALANCED
        GlassLook.DARK -> Appearance.DARK
        GlassLook.CLEAR -> system
    }

    fun fill(look: GlassLook, system: Appearance, step: MaterialDesign, role: GlassRole): Tint {
        // the launcher has no Thin Liquid Glass: halfway between its two, as the skin's (GlassRecipes.VEIL_MIX)
        if (step == MaterialDesign.THIN_LIQUID) {
            return GlassRecipes.mix(fill(look, system, MaterialDesign.CLEAR_LIQUID, role), fill(look, system, MaterialDesign.LIQUID, role), GlassRecipes.VEIL_MIX)
        }
        val pal = palette(look, system)
        val clear = look == GlassLook.CLEAR
        fun keep(glass: Float, tint: Float) = (if (step.clearStep) glass else 1f) * (if (clear) tint else 1f)
        if (step.liquid) {
            val t = if (role == GlassRole.BAR) TRAY else PILL
            val a = when (pal) {
                Appearance.LIGHT -> t.first
                Appearance.BALANCED -> t.second
                Appearance.DARK -> t.third
            }
            return Tint(LIQUID_TINT.getValue(pal), a * keep(0.6f, 0.6f))
        }
        if (step == MaterialDesign.OPAQUE) return Tint(PANEL_GLASS.getValue(pal), 1f)
        val a = FROST_TRAY * keep(0.7f, 0.72f)
        return Tint(PANEL_GLASS.getValue(pal), a)
    }
}
