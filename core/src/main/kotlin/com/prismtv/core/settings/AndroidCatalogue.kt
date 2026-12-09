package com.prismtv.core.settings

import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.looks.Side
import com.prismtv.core.looks.TextSize

/**
 * Settings as the Android app shows them: the Kodi add-on's catalogue ([Catalogue], generated) with what differs on
 * Android. The handover's "Android changes to the list": Kodi's settings, add-on browser, weather location and Aerial
 * set-up become the system settings, an in-app weather location and the launcher's own screensaver.
 */
object AndroidCatalogue {
    /** Rows that only mean something inside Kodi (their action names). */
    private val KODI_ONLY = setOf(
        "tmdbhelper_player",            // TMDb Helper is a Kodi add-on
        "art_4k",                       // Kodi's image cache
        "aerial_setup",                 // the launcher has its own Aerial screensaver
        "kodi:ActivateWindow(settings)",
        "kodi:ActivateWindow(addonbrowser)",
        "kodi:ActivateWindow(Weather)",
    )

    /** Groups left out on Android. */
    private val LEFT_OUT_GROUPS = setOf(
        "YouTube",                      // no YouTube hub in the app (Trung, 9 Dec 2026)
    )

    /**
     * Hubs left out on Android: YouTube (Trung, 9 Dec 2026: "i don't think youtube is necessary") and Add-ons (rows
     * from other Kodi add-ons; Kodi only).
     */
    private val LEFT_OUT_SWITCHES = setOf("hub_youtube", "more_youtube", "hub_addons", "more_addons")

    /** Settings left out for now: Inter is the only font until the owner's own font files can be loaded. */
    private val LATER_SETTINGS = setOf("font_family")

    /**
     * The TMDb key, as the add-on keeps it (the token or the short key). Each person adds their own (Trung, 9 Dec
     * 2026); with profiles (build step 7) each profile keeps its own, as every account's keys and sign-ins.
     */
    const val TMDB_TOKEN = "tmdb_token"
    const val TMDB_KEY = "tmdb_api_key"

    /** Android-only settings, with their defaults. */
    val TEXT_SIZE = Row.Pick(
        TextSize.ID, "Text size", "How large the words are everywhere in Prism TV.", TextSize.DEFAULT.stored,
        TextSize.entries.map { Choice(it.stored, it.title) }, visible = null, listed = false,
    )

    /** Help lines that say something else on Android (Kodi reloads its skin for these; Android does not). */
    private val ANDROID_HELP = mapOf(
        "textsize" to "Makes the text in Prism TV smaller or larger, like Text Size on Apple TV.",
    )

    /** Kodi's "Profile name and picture (Kodi: Profiles)" opens Prism TV's own profile editor here. */
    private fun adapt(row: Row): Row? = when (row) {
        is Row.Action -> when {
            row.action in KODI_ONLY -> null
            row.action == "kodi:ActivateWindow(profiles)" -> row.copy(action = "profiles", label = "Profile name and picture")
            row.action in ANDROID_HELP -> row.copy(help = ANDROID_HELP.getValue(row.action))
            else -> row
        }
        is Row.Stored -> if (row.id in LATER_SETTINGS) null else row
        else -> row
    }

    /**
     * The GitHub edition's own updates, first on the System tab (Trung, 9 Dec 2026: "Add an update setting in the app
     * settings"; it was the last row of System). The Play edition hides the group: Google Play updates it.
     */
    const val SOFTWARE_UPDATE = "software_update"

    /** Software update › Check automatically: look when Prism TV starts and every six hours, and offer what is found. */
    const val UPDATE_AUTO = "update_auto"

    /** The version (its code) answered "not now" when offered: not offered on its own again. */
    const val UPDATE_SKIPPED = "update_skipped"

    /** The version Prism TV last started as: a newer one says once that it has updated. */
    const val VERSION_SEEN = "version_seen"

    val UPDATE_AUTO_ROW = Row.Toggle(
        UPDATE_AUTO, "Check automatically",
        "Looks for a newer Prism TV when it starts and every six hours, and asks before installing it.", true, null, true,
    )

    private val UPDATE_GROUP = Group(
        "Software update", listOf(
            Row.Action(SOFTWARE_UPDATE, "Check for updates", "Looks for a newer Prism TV on its own page on GitHub and installs it after asking. On the right: the version you have, or the one that is ready.", null),
            UPDATE_AUTO_ROW,
        ),
    )

    /** The launcher-or-skin samples (build step 1, until Trung has chosen). */
    const val DESIGN_SAMPLES = "design_samples"

    /** The menu of [DesignChoice]s: each difference the app can draw either way, A (launcher) or B (Kodi skin). */
    const val DESIGN_CHOICES = "design_choices"

    private val DESIGN_CHOICES_MENU = SubMenu(
        "Design choices",
        DesignChoice.entries.map { c ->
            SubMenuItem.Pick(c.id, c.title, c.default.stored, Side.entries.map { Choice(it.stored, it.title) })
        },
    )

    /** The Android TV group that takes the place of the add-on's Kodi group under System. */
    private val ANDROID_GROUP = Group(
        "Android TV", listOf(
            Row.Action("android_settings", "Android TV settings", "Opens the box’s own settings: display, sound, network and apps.", null),
            Row.Action(DESIGN_SAMPLES, "Design samples…", "Where Prism TV Launcher and the Kodi skin look different: both versions side by side, to choose one.", null),
            Row.SubMenu(DESIGN_CHOICES, "Design choices…", "Where Prism TV Launcher (A) and the Kodi skin (B) draw the same thing differently: pick a side for each and see it at once.", null),
        ),
    )

    val tabs: List<Tab> = Catalogue.tabs.map { tab ->
        val groups = tab.groups.filter { it.label !in LEFT_OUT_GROUPS }.mapNotNull { g ->
            if (tab.name == "System" && g.label == "Kodi") return@mapNotNull ANDROID_GROUP
            val rows = g.rows.mapNotNull(::adapt)
            if (rows.isEmpty()) null else g.copy(rows = rows)
        }
        tab.copy(groups = if (tab.name == "System") listOf(UPDATE_GROUP) + groups else groups)
    }

    /** The menus of switches (the hubs' menu without the hubs left out). */
    val switchMenus: Map<String, SwitchMenu> = Catalogue.switchMenus.mapValues { (_, m) ->
        m.copy(switches = m.switches.filter { it.id !in LEFT_OUT_SWITCHES })
    }

    /** The menus of rows. */
    val subMenus: Map<String, SubMenu> = Catalogue.subMenus - "youtube" + (DESIGN_CHOICES to DESIGN_CHOICES_MENU)

    /** Every stored setting: id -> default, the menus' switches and rows included. */
    val defaults: Map<String, String> = buildMap {
        Catalogue.tabs.forEach { t -> t.groups.forEach { g -> g.rows.filterIsInstance<Row.Stored>().forEach { put(it.id, it.defaultText) } } }
        Catalogue.switchMenus.values.forEach { m -> m.switches.forEach { put(it.id, it.default.toString()) } }
        Catalogue.subMenus.values.forEach { m ->
            m.items.forEach {
                when (it) {
                    is SubMenuItem.Pick -> put(it.id, it.default)
                    is SubMenuItem.Switch -> put(it.id, it.default.toString())
                    is SubMenuItem.Action -> Unit
                }
            }
        }
        put(TEXT_SIZE.id, TEXT_SIZE.default)
        put(UPDATE_AUTO, UPDATE_AUTO_ROW.defaultText)
        put(UPDATE_SKIPPED, "0")
        put(VERSION_SEEN, "")
        DesignChoice.entries.forEach { put(it.id, it.default.stored) }
        // Trung, 9 Dec 2026: Settings background starts Blurred on Android (Kodi's starts Plain); the older two
        // settings kept in step as SettingsStore.setSettingsBackground keeps them
        put(SettingsBackground.ID, SettingsBackground.DEFAULT.stored)
        put("glass_blur", "true")
        put(BlurLevel.ID, SettingsBackground.DEFAULT.stored)
    }

    /** Every stored setting's row (for its choices and range), by id. */
    val rows: Map<String, Row.Stored> = buildMap {
        Catalogue.tabs.forEach { t -> t.groups.forEach { g -> g.rows.filterIsInstance<Row.Stored>().forEach { put(it.id, it) } } }
        put(TEXT_SIZE.id, TEXT_SIZE)
        put(UPDATE_AUTO, UPDATE_AUTO_ROW)
    }

    /** Tiles for the rows that exist only on Android. */
    private val ANDROID_GLYPHS = mapOf(
        "action:android_settings" to Glyph("settings", 0x9C9CA3, 0x5E5E64),
        "action:$SOFTWARE_UPDATE" to Glyph("system_update", 0x3D9BFF, 0x0A5FE0),
        UPDATE_AUTO to Glyph("sync", 0x9C9CA3, 0x5E5E64),
        "action:$DESIGN_SAMPLES" to Glyph("palette", 0xFF9F0A, 0xE0700A),
        "menu:$DESIGN_CHOICES" to Glyph("palette", 0xFF9F0A, 0xE0700A),
        "action:profiles" to Glyph("badge", 0x3D9BFF, 0x0A5FE0),
        "action:textsize" to Glyph("format_size", 0x3D9BFF, 0x0A5FE0),
        TextSize.ID to Glyph("format_size", 0x3D9BFF, 0x0A5FE0),
    )

    /**
     * Settings' first page, the launcher's way (Trung, 9 Dec 2026, item 14 A): one row per section, each with its
     * tile and a line on what it holds. The tiles take the launcher's and the skin's glyph pairs.
     */
    private val SECTIONS: Map<String, Pair<Glyph, String>> = mapOf(
        "Home" to (Glyph("dashboard", 0x3D9BFF, 0x0A5FE0) to "The hub bar, rows and cards, the featured banner and spoilers."),
        "Appearance" to (Glyph("palette", 0x7D7AFF, 0x4B48D6) to "Colour and material, focus and motion, text, the keyboard and sounds."),
        "Playback" to (Glyph("play_circle", 0x5AC8FA, 0x0A84FF) to "Starting a title, the player, the next episode, languages and subtitles, and trailers."),
        "Sources" to (Glyph("extension", 0xFF9F0A, 0xE06A00) to "Add-ons, quality, and the info and artwork titles show."),
        "Media" to (Glyph("live_tv", 0xFF6961, 0xD63A31) to "Live TV, music and photos."),
        "Accounts" to (Glyph("manage_accounts", 0x5AC8FA, 0x0A6CFF) to "Accounts and sync, profiles, the phone app, your viewing stats and Watch Party."),
        "System" to (Glyph("settings", 0x9C9CA3, 0x5E5E64) to "Updates, performance, the screensaver, your data and Android TV."),
    )

    /** A section's tile on Settings' first page. */
    fun sectionGlyph(tab: Tab): Glyph = SECTIONS[tab.name]?.first ?: Catalogue.defaultGlyph

    /** What a section holds, under its tile on Settings' first page. */
    fun sectionHelp(tab: Tab): String? = SECTIONS[tab.name]?.second

    /** A row's tile: its own, else its group's, else the default (Kodi: setting_icons.icon_for). */
    fun glyph(row: Row, group: String?): Glyph =
        row.key?.let { ANDROID_GLYPHS[it] ?: Catalogue.glyphs[it] }
            ?: group?.let { Catalogue.groupGlyphs[it] } ?: Catalogue.defaultGlyph

    /** The rows of a tab that show now: listed, and whose "shown only when" holds. */
    fun shown(tab: Tab, values: (String) -> String): List<Pair<Group, List<Row>>> = tab.groups.map { g ->
        g to g.rows.filter { row ->
            val listed = row !is Row.Status && (row !is Row.Stored || row.listed)
            listed && (row.visible?.holds(values) ?: true)
        }
    }.filter { it.second.isNotEmpty() }
}
