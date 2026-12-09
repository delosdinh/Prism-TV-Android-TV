package com.prismtv.core.looks

/** Which way a difference between Prism TV Launcher (A) and the Kodi skin (B) goes. */
enum class Side(val stored: String, val title: String) {
    LAUNCHER("launcher", "A: Prism TV Launcher"),
    SKIN("skin", "B: Kodi skin"),
}

/**
 * The places where Prism TV Launcher and the Kodi skin draw the same thing differently, and that the app can draw
 * either way (Trung, 9 Dec 2026: "if there is any disparity, prompt me with sample and let me chose which one to go
 * ahead"; then "I'll wait for the list of differences first": one list, answered in one go). Each is a setting
 * (Settings › System › Design choices), so the build machine can picture both sides and he can flip them on his TV.
 *
 * [default]: the Kodi skin's until he chooses, except where he has already chosen or the app has drawn the
 * launcher's from the start (said on each).
 */
enum class DesignChoice(val id: String, val title: String, val launcher: String, val skin: String, val default: Side) {
    LIQUID_TINT(
        "ds_liquid_tint", "Liquid Glass tint",
        "A light veil of the colour (the bar 16 to 22 %). Clear Liquid keeps 60 % of it, so the two steps always differ.",
        "The skin's smoky tint (the bar 27 to 41 %), Liquid 1.5 times Clear Liquid. With Clear Glass both have none.",
        Side.SKIN,
    ),
    LIQUID_INSIDE(
        "ds_liquid_inside", "Inside Liquid Glass",
        "Sharp: what is behind stays clear, bent only at the rim, like a lens.",
        "Blurred: what is behind is softened, and bent at the rim.",
        Side.SKIN,
    ),
    LIQUID_LENS(
        "ds_liquid_lens", "How far Liquid Glass bends",
        "A deep lens: the bend runs up to 16 dp into the glass and pulls in what lies up to 22 dp outside; colours 45 % livelier.",
        "A shallow lens: the bend runs a fifth of the glass's height in; colours 22 % livelier.",
        Side.SKIN,
    ),
    /** The app has drawn the launcher's Liquid rim from the start (build step 1). */
    LIQUID_RIM(
        "ds_liquid_rim", "Liquid Glass rim",
        "An edge light all round, brightest at the top left and the bottom right, and a sheen over the top.",
        "The skin's older border: a thin light line, brightest along the top, a soft sheen and a slight shade at the foot.",
        Side.LAUNCHER,
    ),
    FROSTED_TINT(
        "ds_frosted_tint", "Frosted Glass tint",
        "The launcher's frost: its glass colour at 55 % on the bar and 72 % on buttons; Clear Frosted keeps 70 % of it.",
        "The skin's frost: our colours at 80 %; Clear Frosted at about 60 % (with Clear Glass, the dark 28 % you chose).",
        Side.SKIN,
    ),
    /** Trung, 9 Dec 2026, on a card: "Use the launcher's rim". */
    FROSTED_RIM(
        "ds_frosted_rim", "Frosted Glass rim",
        "A 1 dp white edge, 16 % at the top left fading to 6 %, and a sheen over the top.",
        "The skin's ring: a firmer edge in the glass's edge colour, brightest along the top, and a soft sheen.",
        Side.LAUNCHER,
    ),
    OPAQUE(
        "ds_opaque", "Opaque",
        "Fully solid, in the System colour's glass colour (with Clear Glass too).",
        "Nearly solid (94 to 95 %); with Clear Glass a dark glass at 55 %.",
        Side.SKIN,
    ),
    SWITCH(
        "ds_switch", "Switches",
        "Larger switch (46 x 28 dp), blue when on (violet in Balanced).",
        "Small switch (34 x 16 dp), green when on, as on Apple TV.",
        Side.SKIN,
    ),
    ROW_IDLE(
        "ds_row_idle", "Settings rows at rest",
        "A fuller fill (62 % in Light, 46 % in Balanced and Dark) with a white rim.",
        "A lighter fill (50 % Light, 42 % Balanced, 50 % Dark), a faint rim in Dark only.",
        Side.SKIN,
    );

    companion object {
        fun byId(id: String): DesignChoice? = entries.firstOrNull { it.id == id }
    }
}

/** The side each [DesignChoice] takes now. */
data class DesignChoices(val sides: Map<DesignChoice, Side> = emptyMap()) {
    fun side(c: DesignChoice): Side = sides[c] ?: c.default
    fun launcher(c: DesignChoice): Boolean = side(c) == Side.LAUNCHER

    fun with(c: DesignChoice, s: Side): DesignChoices = DesignChoices(sides + (c to s))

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
 *  - Frosted: the palette's panelGlass at 55 % (bar) or 72 % (buttons), times keep(0.7, 0.72);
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
    private const val FROST_PILL = 0.72f

    fun palette(look: GlassLook, system: Appearance): Appearance = when (look) {
        GlassLook.LIGHT -> Appearance.LIGHT
        GlassLook.BALANCED -> Appearance.BALANCED
        GlassLook.DARK -> Appearance.DARK
        GlassLook.CLEAR -> system
    }

    fun fill(look: GlassLook, system: Appearance, step: MaterialDesign, role: GlassRole): Tint {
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
        val a = (if (role == GlassRole.BAR) FROST_TRAY else FROST_PILL) * keep(0.7f, 0.72f)
        return Tint(PANEL_GLASS.getValue(pal), a)
    }
}
