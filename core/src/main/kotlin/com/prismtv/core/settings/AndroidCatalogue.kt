package com.prismtv.core.settings

import com.prismtv.core.music.LyricsTranslation
import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.LEAN_SIZE
import com.prismtv.core.looks.LEAN_SIZE_DEFAULT
import com.prismtv.core.looks.OwnFonts
import com.prismtv.core.looks.SystemColour
import com.prismtv.core.looks.MenuColour
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.MaterialColour
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.looks.Side
import com.prismtv.core.looks.TextSize
import com.prismtv.core.words.WordLanguage
import com.prismtv.core.play.AudioConvert
import com.prismtv.core.play.BoxCaps
import com.prismtv.core.play.CapsCheck
import com.prismtv.core.play.DvMode
import com.prismtv.core.play.EngineMode
import com.prismtv.core.play.DiskCache
import com.prismtv.core.play.DvPlan
import com.prismtv.core.play.NetworkSetup
import com.prismtv.core.play.PlayerSetup
import com.prismtv.core.sources.SourceFilters
import com.prismtv.core.sources.SourceFit
import com.prismtv.core.play.ToneMap
import com.prismtv.core.play.TvDolby
import com.prismtv.core.play.RateMatch
import com.prismtv.core.play.ResolutionMatch
import com.prismtv.core.play.SubtitleStyle
import com.prismtv.core.play.Surround
import com.prismtv.core.play.Trailers
import com.prismtv.core.weather.WeatherWords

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
        "sound_set",                    // other sound sets are Kodi add-ons: the app has Prism TV's own (or none)
        "kodi_playback",                // Kodi's own sound and picture settings: here they are Playback's Sound, Picture, Network and buffer
        "games_folders",                // Kodi's game sources
        "aerial_cert",                  // CoreELEC's certificate store for the Aerial add-on: the launcher has its own screensaver
        "homelayout_page",              // Kodi's preview page of the layouts: here Home layout is a row of its own ([HOME_LAYOUT_ROW])
        RECENT_SEARCHES_CLEAR,          // the app's own, placed by [tabs] with its switch
    )

    /**
     * Stored settings of Kodi's list that the app keeps as its own rows (its words, its defaults, placed by [tabs]):
     * Kodi's copy of each is left out everywhere, its default and its checks too. "home_layout" above all: the app
     * keeps Edit Home's rows under that key ([com.prismtv.core.browse.HomeLayout.ID]); Kodi's Home layout is
     * [HOME_LAYOUT] here, and a Kodi backup's is moved there ([Backup.unpack]).
     */
    private val APP_OWN_SETTINGS = setOf(
        com.prismtv.core.keyboard.KeyboardLanguage.SETTING,
        "home_layout", "bar_hide_spotlight", "bar_hide_peek", "bar_hide_more", "bar_hide_rows", ROW_GUIDE,
        com.prismtv.core.keyboard.RecentSearches.SETTING, LYRICS_TIMING, LyricsTranslation.ID, MUSIC_YOUTUBE,
    )

    /** [row] is one of Kodi's stored settings that the app takes from its list. */
    private fun fromKodi(row: Row.Stored): Boolean = row.id !in APP_OWN_SETTINGS

    /** Stored settings that only mean something inside Kodi. */
    private val KODI_ONLY_SETTINGS = setOf(
        "saver",                        // Aerial or Black: the screensaver is Prism TV Launcher's (it has both)
    )

    /** Groups left out on Android. */
    private val LEFT_OUT_GROUPS = setOf(
        "YouTube",                      // no YouTube hub in the app (Trung, 9 Dec 2026)
        "Games",                        // the Games page reads Kodi's game folders and emulators
    )

    /**
     * Hubs left out on Android: YouTube (Trung, 9 Dec 2026: "i don't think youtube is necessary") and Add-ons (rows
     * from other Kodi add-ons; Kodi only). Kodi's own music library and picture folders are Kodi's too.
     */
    private val LEFT_OUT_SWITCHES = setOf("hub_youtube", "more_youtube", "hub_addons", "more_addons", "music_kodi", "snd_shot", "photos_kodi", "hub_games", "more_games")

    /**
     * Settings left out for now: none. (More Like This at the end came 27 Dec 2026 with the end screens. The compact keyboard came 20 Dec 2026: ui/CompactKeyboard. Google's
     * suggestions 17 Dec 2026: the side keyboard's chips, [com.prismtv.core.keyboard.Suggest]. YouTube suggestions came
     * back 15 Dec 2026: the app asks YouTube Music itself, [com.prismtv.core.music.YouTubeUpNext].)
     */
    private val LATER_SETTINGS = emptySet<String>()

    /**
     * Kodi-list settings that start otherwise on Android: Trung's answers on the default settings page (21 Dec 2026).
     * The Android-only rows below carry his answers in their own definitions. Only changed values are stored, so a new
     * default also reaches every box where nobody changed that setting.
     */
    private val HIS_DEFAULTS: Map<String, String> = mapOf(
        "hide_cam" to "false",              // cinema recordings listed
        "osd_layout" to "panel",            // the player's glass panel
        "sync_main" to "combined",          // every signed-in account read, combined (Sync.COMBINED)
        "hub_photos" to "true",             // Photos in the menu tab (more_photos is on already)
        "rating_letterboxd" to "true",      // every rating shown
        "rating_popcorn" to "true",
        "rating_tmdb" to "true",
        "rating_trakt" to "true",
    )

    /**
     * Material design's steps as the app has them ([MaterialDesign]): a step the Kodi add-on adds stays out until the app
     * draws it. Thin Liquid Glass ("glass_veil", the add-on's 0.99.126) is in since Trung's pick of 27 Dec 2026, "Match
     * Kodi: three steps".
     */
    private fun ownSteps(row: Row.Stored): Row.Stored =
        if (row is Row.Pick && row.id == MaterialDesign.ID) {
            row.copy(help = stepCount(row.help), choices = row.choices.filter { c -> MaterialDesign.entries.any { it.stored == c.value } })
        } else row

    /** The add-on's words still say "five steps" after its sixth (0.99.126): the app counts its own. */
    private fun stepCount(help: String): String {
        val n = MaterialDesign.entries.size
        val words = when (n) { 5 -> "five"; 6 -> "six"; 7 -> "seven"; else -> n.toString() }
        return help.replace(Regex("in \\w+ steps from"), "in $words steps from")
    }

    /** [row] with its default as Trung set it, where he changed it. */
    private fun hisDefault(row: Row.Stored): Row.Stored {
        val v = HIS_DEFAULTS[row.id] ?: return row
        return when (row) {
            is Row.Toggle -> row.copy(default = v == "true")
            is Row.Pick -> row.copy(default = v)
            is Row.Number -> row.copy(default = v.toInt())
            is Row.Text -> row.copy(default = v)
        }
    }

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

    /** Help and diagnostics: the app's own log, not Kodi's. */
    private const val HELP_HELP = "Test the connections, or share Prism TV’s log with private parts masked."

    /** Help lines that say something else on Android (Kodi reloads its skin for these; Android does not). */
    private val ANDROID_HELP = mapOf(
        "textsize" to "Makes the text in Prism TV smaller or larger, like Text Size on Apple TV.",
        "saver_photos" to "Which photos the screensaver shuffles: every photo of your photo sources (Plex, Jellyfin, Emby), or one of their albums.",
        "phone" to "Scan the code with your phone's camera. The phone app works on the same Wi-Fi as this box while Prism TV is open: arrange rows, browse and play on the TV, pick sources, sign in, and see your stats.",
    )

    /**
     * Stored rows that read otherwise on Android. Trailers from: YouTube trailers play in YouTube's own player inside
     * Prism TV (Trung, 10 Dec 2026: "Are we able to play trailers in the app from YouTube source?") or in the box's
     * YouTube app; there is no Kodi YouTube add-on to sign in to.
     */
    private val ANDROID_ROWS: Map<String, Row.Stored> = listOf<Row.Stored>(
        // your own font set comes from the phone app (Kodi's came in a font add-on); the box's own font, not Arial
        Row.Pick(
            OwnFonts.ID, "Font",
            "Inter is Prism TV’s font. The box’s own font has alphabets Inter does not. Your own font set: send your font files from the phone app (Settings › Appearance › Font there); they stay on this box. The text size is kept, and the new font shows at once.",
            OwnFonts.INTER, listOf(Choice(OwnFonts.INTER, "Inter"), Choice(OwnFonts.SYSTEM, "The box’s own"), Choice(OwnFonts.OWN, "Your own font set")),
            null, true,
        ),
        // Sound check sets the song's own level here (Kodi's music level there)
        Row.Pick(
            "sound_check", "Sound check",
            "Even between songs: each song’s loudness (from Deezer) sets its level before it plays, loud masters a little quieter. Match Dolby Atmos: stereo and hi-res songs are brought all the way down to the loudness Dolby Atmos music plays at, so the two play alike (turn the volume up once). Dolby Atmos itself goes to your amplifier untouched.",
            "atmos", listOf(Choice("off", "Off"), Choice("even", "Even between songs"), Choice("atmos", "Match Dolby Atmos")),
            Visible.All(listOf(Cond("hub_music", "true", false))), true,
        ),
        // Prism TV's own profiles (Kodi's are Kodi's)
        Row.Toggle(
            "profile_ask", "Ask who’s watching",
            "With more than one profile, Prism TV asks who is watching once Home is up after a start. Each profile has its own sign-ins, history and settings. Off: it starts with the profile used last.",
            true, null, true,
        ),
        // the box's own screensaver (the launcher's, or Android's) is for when no music plays
        Row.Pick(
            "music_saver", "Music screensaver",
            "While music plays in Prism TV, the screen stays on and this screensaver starts after the box’s own screensaver time: the album that plays, moving on black, or your photos one after another in a random order with the song in a corner.",
            "album", listOf(Choice("album", "The album that plays"), Choice("photos", "My photos, shuffled")), null, true,
        ),
        Row.Pick(
            "trailer_from", "Trailers from",
            "IMDb: direct links in Prism TV’s player, the quickest to start; a lower quality starts faster on a slow connection. YouTube: in YouTube’s own player inside Prism TV, which picks the quality itself. YouTube app: in the box’s YouTube app, at its quality (up to 4K there); Back comes back to Prism TV.",
            Trailers.YOUTUBE_HERE,
            listOf(
                Choice("imdb1080", "IMDb, 1080p"), Choice("imdb720", "IMDb, 720p"), Choice("imdb480", "IMDb, 480p"),
                Choice(Trailers.YOUTUBE_HERE, "YouTube"), Choice(Trailers.YOUTUBE_APP, "YouTube app"),
            ),
            null, true,
        ),
        // Search's keyboard (Trung, 13 Dec 2026: "I still prefer the side keyboard when searching"): the side keyboard
        // by default; elsewhere (names, links, passwords) Android's keyboard types as before
        Row.Pick(
            "kb_layout", "Keyboard in Search",
            "ABC: the letters in alphabetical order down the left, six across, with suggestions, auto-correction and a microphone key, and what you search for beside it; every edge wraps round. Android’s keyboard: the box’s own keyboard, as for names, links and passwords.",
            "abc", listOf(Choice("abc", "ABC, down the side"), Choice("qwerty", "Android’s keyboard")),
            null, true,
        ),
        // the sounds' volume is heard at once on Android (Kodi took it as Settings closed)
        Row.Number(
            "snd_volume", "Sound volume",
            "How loud the interface sounds are, from 10 to 100. Films, shows and music keep their own volume.",
            100, 10, 10, 100, Visible.All(listOf(Cond("snd_on", "true", false))), true,
        ),
        // the phone app runs while Prism TV is open (Kodi's ran as long as Kodi did)
        Row.Toggle(
            "phone_app", "Phone app",
            "Arrange rows, paste keys, browse and play on the TV, and see your viewing stats from your phone (on the same Wi-Fi, while Prism TV is open).",
            true, null, true,
        ),
        // the app reads no lyrics out of the song's own file (Kodi did): lyrics come from LRCLIB or not at all
        Row.Pick(
            "lyrics", "Lyrics",
            "Lyrics on Now Playing, line by line as the song plays, from LRCLIB (a free, open lyrics database).",
            "web", listOf(Choice("off", "Off"), Choice("web", "Look online")),
            Visible.All(listOf(Cond("hub_music", "true", false))), true,
        ),
        // the box has no handy place for a file: a collection and an AIOMetadata export are read from a link
        Row.Text(
            "collections_url", "Collections link",
            "Empty = Kaptain’s Mega Collection. Or a link to a collection file (Nuvio’s collection format, as kaptain.stream exports it).",
            "", false, null, false,
        ),
        Row.Pick(
            "trailer_mode", "Trailers on Home",
            "On Home: what happens when you rest on a title. In the background plays its trailer behind the rows; Full screen takes over the screen; Off never starts one. These trailers come from IMDb.",
            "off", listOf(Choice("background", "In the background"), Choice("fullscreen", "Full screen"), Choice("off", "Off")), null, true,
        ),
        Row.Toggle(
            "subs_mine_only", "Only my languages",
            "The player’s subtitle list gets what your add-ons have in your language and your second language only. Off: other languages too, yours first (each is fetched as the film starts).",
            true, Visible.All(listOf(Cond("addon_subtitles", "true", false))), true,
        ),
        Row.Pick(
            "subs_auto", "Subtitles by themselves",
            "As on Apple TV: subtitles come on while this box’s sound is muted (a TV or amplifier muted with its own remote is not something the box hears), and after you skip back up to 30 seconds, until the video is past where you were. They go off again by themselves.",
            "both", listOf(Choice("both", "Muted and skipping back"), Choice("muted", "While muted"), Choice("skipback", "After skipping back"), Choice("off", "Off")), null, true,
        ),
        Row.Text(
            "aiometa_config", "AIOMetadata config link",
            "Optional: a link to the file AIOMetadata’s export gives you; collection tabs that use its catalogues are then read straight from TMDb and Trakt.",
            "", false, null, false,
        ),
    ).associateBy { it.id }

    /** Kodi's "Profile name and picture (Kodi: Profiles)" opens Prism TV's own profile editor here. */
    private fun adapt(row: Row): Row? = when (row) {
        is Row.Action -> when {
            row.action in KODI_ONLY -> null
            row.action == "kodi:ActivateWindow(profiles)" -> row.copy(action = "profiles", label = "Profiles…", help = PROFILES_HELP)
            row.action in ANDROID_HELP -> row.copy(help = ANDROID_HELP.getValue(row.action))
            row.action == "material_page" -> row.copy(help = stepCount(row.help))
            else -> row
        }
        is Row.Stored -> if (row.id in LATER_SETTINGS || row.id in KODI_ONLY_SETTINGS || !fromKodi(row)) null else ANDROID_ROWS[row.id] ?: ownSteps(hisDefault(row))
        is Row.SwitchMenu -> if (row.menu == SourceFilters.MENU) row.copy(help = FORMATS_HELP) else row
        // a backup is kept on the phone and chosen there: the box has nowhere handy for a file
        is Row.SubMenu -> when (row.menu) {
            "backup" -> row.copy(help = BACKUP_HELP)
            "help" -> row.copy(help = HELP_HELP)
            SOURCES_MENU_ID -> row.copy(help = SOURCES_HELP)
            else -> row
        }
        else -> row
    }

    private const val PROFILES_HELP =
        "Who is watching: switch profile, add one, or change a name or a picture (yours shows at the top right). Each profile has its own sign-ins, history, Home rows and settings."

    private const val BACKUP_HELP =
        "Your settings, sign-ins, Home rows and the look in one file, kept on your phone through the phone app, and read back from it (a backup from the Kodi add-on gives its settings and Home rows)."

    private const val FORMATS_HELP =
        "Leaves out sources in a format the TV or box can’t show: Dolby Vision, or only profile 5 (no HDR10 picture underneath), HDR10+, HDR, AV1, VVC. Check this TV and box suggests the ones that fit (Settings › Playback); it never switches them on by itself."

    /** Settings › Sources and media › Sources (the Kodi add-on's 0.99.131 menu, each row only while its page is on). */
    const val SOURCES_MENU_ID = "sources"

    private const val SOURCES_HELP =
        "Where each page finds what it shows: the add-ons and collections for films and shows, Live TV’s sources, Music’s sources and Eclipse add-ons, and Photos’ servers. Each shows while its page is on."

    /** The add-on links list (Films and shows…), Live TV's sources, Eclipse Music add-ons: actions [SOURCES_MENU] opens. */
    const val LINKS_ADDONS = "linklist.addons_menu"
    const val LINKS_LIVE = "iptv.sources_menu"
    const val LINKS_ECLIPSE = "music.eclipse_menu"

    /** A menu row that opens a menu of switches: this prefix and the menu's name. */
    const val OPEN_SWITCHES = "switch_menu.open_menu:"

    private val SOURCES_MENU = SubMenu(
        "Sources", listOf(
            SubMenuItem.Action(LINKS_ADDONS, "Films and shows…", false),
            SubMenuItem.Action(LINKS_LIVE, "Live TV sources…", false, Visible.All(listOf(Cond("hub_iptv", "true")))),
            SubMenuItem.Action(OPEN_SWITCHES + "music_sources", "Music sources…", false, Visible.All(listOf(Cond("hub_music", "true")))),
            SubMenuItem.Action(LINKS_ECLIPSE, "Eclipse Music add-ons…", false, Visible.All(listOf(Cond("hub_music", "true"), Cond("music_eclipse", "false", negate = true)))),
            SubMenuItem.Action(OPEN_SWITCHES + "photo_sources", "Photo sources…", false, Visible.All(listOf(Cond("hub_photos", "true")))),
        ),
    )


    /**
     * The GitHub edition's own updates, first on the System tab (Trung, 9 Dec 2026: "Add an update setting in the app
     * settings"; it was the last row of System). The Play edition hides the group: Google Play updates it.
     */
    const val SOFTWARE_UPDATE = "software_update"

    /** Software update › Check automatically: look when Prism TV starts and every six hours, and offer what is found. */
    const val UPDATE_AUTO = "update_auto"

    /**
     * Software update › Preview builds (Trung's card, 20 Dec 2026: "Stable, previews opt-in"). Off: only the stable
     * release, built from main once a build has been tried on a box. On: the newer of stable and preview, every build
     * as soon as CI makes it.
     */
    const val UPDATE_PREVIEWS = "update_previews"

    /** The version (its code) answered "not now" when offered: not offered on its own again. */
    const val UPDATE_SKIPPED = "update_skipped"

    /** The version Prism TV last started as: a newer one says once that it has updated. */
    const val VERSION_SEEN = "version_seen"

    val UPDATE_AUTO_ROW = Row.Toggle(
        UPDATE_AUTO, "Check automatically",
        "Looks for a newer Prism TV when it starts and every six hours, and asks before installing it.", true, null, true,
    )

    val UPDATE_PREVIEWS_ROW = Row.Toggle(
        UPDATE_PREVIEWS, "Preview builds",
        "Off: only finished versions, tried on a box before they come out. On: every new build as soon as it is made, before anyone has tried it, for testing.", false, null, true,
    )

    private val UPDATE_GROUP = Group(
        "Software update", listOf(
            Row.Action(SOFTWARE_UPDATE, "Check for updates", "Looks for a newer Prism TV on its own page on GitHub and installs it after asking. On the right: the version you have, or the one that is ready.", null),
            UPDATE_AUTO_ROW,
            UPDATE_PREVIEWS_ROW,
        ),
    )

    /**
     * The player's own settings, Nuvio's set (Trung, 9 Dec 2026: "Should have the playback settings like Nuvio"),
     * each added when it works. They adapt to the box (his word, same day): a row shows only where this box and TV
     * can use it ([BoxCaps.answer] answers the "cap.*" conditions).
     */
    const val DISPLAY_CAPS = "display_caps"

    private fun shownWhen(cap: String) = Visible.All(listOf(Cond(cap, "true")))

    private val DV_ROW = Row.Pick(
        DvMode.ID, "Dolby Vision",
        "Auto: Dolby Vision when the TV shows it; when it says it doesn’t, the HDR10 picture inside the video (profiles 7 and 8), so the colours stay right. HDR10 picture: always that. As it is: always the box’s Dolby Vision decoder. Profile 5 has no HDR10 picture inside, so it always goes to the Dolby Vision decoder.",
        DvMode.AUTO.stored, DvMode.entries.map { Choice(it.stored, it.title) }, shownWhen(BoxCaps.DOLBY_DECODER), true,
    )

    /**
     * What the TV takes, said by hand (Trung, 23 Dec 2026): shown with a Dolby Vision decoder. The rows only a Dolby
     * Vision TV can use (Profile 7 as 8.1, Keep the mapping curves) hide while the TV is taken not to show it.
     */
    private val TV_DOLBY_ROW = Row.Pick(
        TvDolby.ID, "The TV takes Dolby Vision",
        "As Android says: what the TV tells the box over HDMI (Check this TV and box shows it). An HDMI switch, a soundbar or an amplifier in between, or the TV’s HDMI input setting (often Enhanced or Deep Colour), can hide Dolby Vision from the box. Yes: Prism TV sends Dolby Vision even so; if the picture turns purple and green, the TV doesn’t take it: set this back. No: Dolby Vision films always play in HDR10.",
        TvDolby.AUTO, listOf(Choice(TvDolby.AUTO, "As Android says"), Choice(TvDolby.YES, "Yes"), Choice(TvDolby.NO, "No")),
        shownWhen(BoxCaps.DOLBY_DECODER), true,
    )

    /** Shown unless the TV is taken not to show Dolby Vision (Android's word, or The TV takes Dolby Vision › No). */
    private val TV_MAY_DOLBY = Cond(BoxCaps.TV_DOLBY, "false", negate = true)

    /** Profile 7 as 8.1 (libdovi; Trung, 13 Dec 2026: "work on the playback things like ... Dolby vision"). */
    private val DV_CONVERT_ROW = Row.Toggle(
        DvPlan.CONVERT_7, "Profile 7 as 8.1",
        "This box’s Dolby Vision decoder takes profile 8 but not profile 7, the profile of UHD Blu-ray remuxes. On: they play in Dolby Vision as profile 8.1, its scene-by-scene picture data kept and the enhancement layer left out (the few discs with a full enhancement layer lose its extra detail), as Kodi does. Off: their HDR10 picture. Only with Dolby Vision on Auto.",
        true, Visible.All(listOf(Cond(BoxCaps.DV_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored), TV_MAY_DOLBY)), true,
    )

    /**
     * Nuvio's "Preserve DV mapping (DV7 to DV8.1)" (Trung's photos of Nuvio's Dolby Vision settings, 14 Dec 2026): the
     * reshaping curves of a disc with a full enhancement layer kept as made (libdovi's mode 5) rather than set to do
     * nothing (mode 2, Kodi's way). On by default (Trung, 21 Dec 2026). Under Profile 7 as 8.1, while it is on.
     */
    private val KEEP_MAPPING_ROW = Row.Toggle(
        DvPlan.KEEP_MAPPING, "Keep the mapping curves",
        "For the few UHD Blu-ray remuxes with a full enhancement layer, played as 8.1. On: their mapping curves (how the base picture is reshaped) stay as the studio made them, as Nuvio’s Preserve DV mapping does. Off: the curves are set to do nothing and the base picture plays as it is, as Kodi and dovi_tool do. Discs with a minimal enhancement layer, most of them, look the same either way. No extra work for the box.",
        true, Visible.All(listOf(Cond(BoxCaps.DV_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored), Cond(DvPlan.CONVERT_7, "false", negate = true), TV_MAY_DOLBY)), true,
    )

    /** Nuvio's "Convert DV5 to DV8.1": only on a box whose Dolby Vision decoder takes 8 but not 5. Off until tried. */
    private val DV5_ROW = Row.Toggle(
        DvPlan.CONVERT_5, "Profile 5 as 8.1",
        "This box’s Dolby Vision decoder takes profile 8 but not profile 5, the profile of streaming services’ Dolby Vision. On: profile 5 is told to the decoder as 8.1, its picture data left as it is, as Nuvio’s Convert DV5 to DV8.1 does. Off: profile 5 is stopped before its wrong colours show. New: not yet tried on a box. Only with Dolby Vision on Auto.",
        false, Visible.All(listOf(Cond(BoxCaps.DV5_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored))), true,
    )

    /** Nuvio's "Strip HDR10+ metadata": after any conversion, so HDR10+ as Dolby Vision still reads it first. */
    private val STRIP_HDR10P_ROW = Row.Toggle(
        DvPlan.STRIP_HDR10P, "Strip HDR10+",
        "On: the HDR10+ scene-by-scene data is taken out of the video before it reaches the box’s decoder, so the TV gets plain HDR10. For a TV or box that shows HDR10+ badly (too dark, or pumping brightness). With HDR10+ as Dolby Vision on, the Dolby Vision data is made first. Off: HDR10+ goes to the TV as it is.",
        false, shownWhen(BoxCaps.DOVI), true,
    )

    /** HDR to SDR on the graphics chip (Trung, 14 Dec 2026: "So can we add tone mapping?"). Off until tried on a box. */
    private val TONE_MAP_ROW = Row.Pick(
        ToneMap.ID, "HDR to SDR",
        "For a TV that shows no HDR. When the TV shows no HDR: Prism TV turns HDR10 and HLG video into SDR itself, on the box’s graphics chip, rather than leaving it to the box, which often looks dull or washed out. Always: on any TV, to see how it looks. Off: the box does it. Dolby Vision and tunnelled playback are left to the box. New: not yet tried on a box.",
        ToneMap.OFF.stored, ToneMap.entries.map { Choice(it.stored, it.title) }, null, true,
    )

    /** Nuvio's "True black bars": the bars round the picture left undrawn while a film plays full screen. On (Trung, 21 Dec 2026). */
    private val TRUE_BLACK_ROW = Row.Toggle(
        PlayerSetup.TRUE_BLACK, "True black bars",
        "On: Prism TV draws nothing in the bars round the picture (a scope film’s top and bottom), so the screen’s own black shows there and HDR keeps a true black on an OLED. Turn it off if a thin bright line shows at the edge of the picture. Off: the bars are painted black. New: not yet tried on a box.",
        true, null, true,
    )

    /**
     * HDR10+ as Dolby Vision 8.1 (libdovi and hdr10plus; Trung, 9 Dec 2026). The row shows only on a TV with Dolby Vision
     * and no HDR10+. Off by default until it has played right on such a TV (his answer on the default settings page,
     * 21 Dec 2026; on 14 Dec he had asked for it on).
     */
    private val HDR10P_ROW = Row.Toggle(
        DvPlan.HDR10P_TO_DV, "HDR10+ as Dolby Vision",
        "This TV shows Dolby Vision but not HDR10+. On: a source named HDR10+ plays in Dolby Vision (profile 8.1), its scene-by-scene HDR10+ data turned into Dolby Vision's, so the TV adjusts the picture scene by scene, as dovi_tool does to a file. Off: its HDR10 picture with the TV's own fixed adjustment. New: not yet tried on a box; turn it off if such a source plays wrongly. Only with Dolby Vision on Auto.",
        false, Visible.All(listOf(Cond(BoxCaps.HDR10P_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored))), true,
    )

    /**
     * HDR10 as Dolby Vision 8.1 (the Kodi add-on's 0.99.131: "HDR10 as Dolby Vision" and "HDR10+ as Dolby Vision" are
     * two rows; Trung's notes of 27 Dec 2026): shown on a TV with Dolby Vision. Off until it has played right on a box.
     */
    private val HDR10_ROW = Row.Toggle(
        DvPlan.HDR10_TO_DV, "HDR10 as Dolby Vision",
        "This TV shows Dolby Vision. On: a plain HDR10 source (one not named HDR10+ or Dolby Vision) plays in Dolby Vision (profile 8.1), made from the video’s own light levels, so the TV maps the picture its Dolby Vision way, as CoreELEC’s HDR10 as Dolby Vision does. Off: HDR10 as it is. New: not yet tried on a box; turn it off if such a source plays wrongly. Only with Dolby Vision on Auto.",
        false, Visible.All(listOf(Cond(BoxCaps.HDR10_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored))), true,
    )

    /** Dolby Vision as HDR10+ (Trung, 14 Dec 2026: "the reverse for TVs that can only HDR10+"); off until tried (21 Dec 2026). */
    private val DV_HDR10P_ROW = Row.Toggle(
        DvPlan.DV_TO_HDR10P, "Dolby Vision as HDR10+",
        "This TV shows HDR10+ but not Dolby Vision. On: a Dolby Vision video (profile 8.1 or 7) plays as HDR10+, its scene-by-scene Dolby Vision data turned into HDR10+'s, so the TV adjusts the picture scene by scene. Off: its HDR10 picture with the TV's own fixed adjustment. New: not yet tried on a box; turn it off if such a video plays wrongly. Only with Dolby Vision on Auto.",
        false, Visible.All(listOf(Cond(BoxCaps.DV_HDR10P_CONVERT, "true"), Cond(DvMode.ID, DvMode.AUTO.stored))), true,
    )

    private val RATE_ROW = Row.Pick(
        RateMatch.ID, "Match frame rate",
        "The TV switches to the video’s own frame rate (24 frames a second for most films), so motion is smooth, as Match Frame Rate on Apple TV. The screen goes black for a moment while it switches. When a video starts: the TV stays on that rate after. When it starts and stops: it goes back as the video ends.",
        RateMatch.START_STOP.stored, RateMatch.entries.map { Choice(it.stored, it.title) }, shownWhen(BoxCaps.RATE_SWITCHING), true,
    )

    /** Trung, 31 Dec 2026: "off if it's a cheap tv using a good box and on if using a high end tv" (CapsCheck.tvKind recommends one). */
    private val RESOLUTION_ROW = Row.Toggle(
        ResolutionMatch.ID, "Match resolution",
        "On for a high-end TV: the TV switches to the video’s own resolution (1080p, 4K) and does the upscaling itself, which a good TV does better than the box. Off for a cheaper TV with a good box: the box does the upscaling. The screen goes black for a moment while it switches. It goes back as the video ends, unless Match frame rate says to stay. Check this TV and box recommends one for your TV. Off by default.",
        false, shownWhen(BoxCaps.RESOLUTION_SWITCHING), true,
    )

    /**
     * The second player (libmpv; his 16 Dec 2026 "continue building and porting to full"): shown only where the app
     * has mpv for the box's processor.
     */
    private val ENGINE_ROW = Row.Pick(
        EngineMode.ID, "Video player",
        "Media3, then mpv: Media3 plays every video it can, with all the Dolby Vision, HDR and sound settings here; when it can’t play one (an old format, a file it reads wrong), mpv plays the same video from where it stopped. mpv for every video: mpv plays everything, with the box’s own decoders where it can. mpv turns HDR into SDR itself and doesn’t send Dolby Vision to the TV. New: not yet tried on a box.",
        EngineMode.AUTO.stored, EngineMode.entries.map { Choice(it.stored, it.title) },
        Visible.All(listOf(Cond(BoxCaps.MPV, "true"))), true,
    )

    private val TUNNEL_ROW = Row.Toggle(
        PlayerSetup.TUNNELLING, "Tunnelled playback",
        "The box’s hardware keeps the picture and the sound in step by itself. On by default on the Shield only: on many other boxes (Amlogic ones among them) the picture sticks after a pause or runs on behind it. Turn it off if a video stutters. HDR to SDR turns it off while it works.",
        false, shownWhen(BoxCaps.TUNNELLING), true,
    )

    private val PASSTHROUGH_ROW = Row.Toggle(
        PlayerSetup.PASSTHROUGH, "Surround sound as it is",
        "Dolby (Atmos included) and DTS sound go to the TV or the amplifier as they are, when it takes them. Off: the box decodes the sound itself; sound it can’t decode (often Dolby TrueHD and DTS) then plays from another of the video’s sound tracks.",
        true, Visible.All(listOf(Cond(BoxCaps.PASSTHROUGH, "true"), Cond(PlayerSetup.DOWNMIX, "true", negate = true))), true,
    )

    /**
     * On an Amlogic box only: the box decodes Dolby and DTS unless a video plays tunnelled (Trung's pick, 24 Dec 2026,
     * "Keep it until fixed"), after the AM9 Pro restarted whole three times with that sound sent as it is.
     */
    private val SOUND_GUARD_ROW = Row.Toggle(
        PlayerSetup.SOUND_GUARD, "Amlogic sound guard",
        "On this box, Dolby and DTS sound is decoded by the box unless the video plays tunnelled, and Surround AAC for soundbars sends no Dolby. Sent as it is, that sound restarted an Amlogic box mid-film more than once. Decoded, it may reach a soundbar or amplifier only as stereo (the AM9 Pro's HDMI takes no surround PCM). Turn it off only to try sending it as it is again.",
        true, Visible.All(listOf(Cond(BoxCaps.AMLOGIC, "true"), Cond(BoxCaps.PASSTHROUGH, "true"))), true,
    )

    /**
     * Which surround formats go out as they are (Kodi's passthrough switches; Trung, 13 Dec 2026: "work on the playback
     * things like pass through"): only the formats the box's HDMI takes are listed.
     */
    private val SURROUND_ROW = Row.SwitchMenu(
        Surround.MENU, "Formats sent as they are…",
        "Choose which surround formats go to the TV or amplifier as they are. A format switched off is decoded by the box instead; when the box can’t decode it (often Dolby TrueHD and DTS-HD), another of the video’s sound tracks plays. Only the formats the TV or amplifier takes are listed.",
        Visible.All(listOf(Cond(BoxCaps.PASSTHROUGH, "true"), Cond(PlayerSetup.PASSTHROUGH, "true"), Cond(PlayerSetup.DOWNMIX, "true", negate = true))),
    )

    private val SURROUND_MENU = SwitchMenu("Formats sent as they are", Surround.entries.map { MenuSwitch(it.id, it.title, true, it.cap) })

    private val DOWNMIX_ROW = Row.Toggle(
        PlayerSetup.DOWNMIX, "Stereo sound",
        "Surround sound is mixed down to two channels, for TV speakers or headphones. The sound then no longer goes to an amplifier as it is.",
        false, null, true,
    )

    private val CONVERT_ROW = Row.Pick(
        AudioConvert.ID, "Surround AAC for soundbars",
        "Surround sound that isn’t Dolby or DTS (AAC 5.1 and 7.1, found on most streams) reaches the TV as plain sound, which a soundbar on the TV’s ARC can only play as stereo. This makes it Dolby on its way out, which every soundbar plays in full. 7.1 becomes 5.1. When the TV or amplifier doesn’t take Dolby Digital Plus, Dolby Digital is used.",
        AudioConvert.EAC3.stored, AudioConvert.entries.map { Choice(it.stored, it.title) },
        Visible.All(listOf(Cond(BoxCaps.CONVERT, "true"), Cond(PlayerSetup.DOWNMIX, "true", negate = true))), true,
    )

    private val SILENCE_ROW = Row.Toggle(
        PlayerSetup.SKIP_SILENCE, "Skip silence",
        "Jumps over silent stretches. Meant for talks and podcasts more than films.",
        false, null, true,
    )

    private fun seconds(vararg s: String) = s.map { Choice(it, if (it == "0") "None" else "$it s") }

    private val BUFFER_ROWS = listOf(
        Row.Number(PlayerSetup.BUF_AHEAD, "Load ahead (s)", "How many seconds of the video are loaded ahead of the picture, as far as the memory below allows. More rides out a slow connection.", 50, 15, 5, 300, null, true),
        Row.Pick(PlayerSetup.BUF_START, "Load before starting", "How much is loaded before a video starts. Less starts sooner; more starts smoother on a slow connection.", "2.5", seconds("1", "2.5", "5", "10", "15"), null, true),
        Row.Pick(PlayerSetup.BUF_STALL, "Load after a stall", "When the video ran out of loaded picture: how much is loaded again before it goes on.", "5", seconds("2.5", "5", "10", "15", "30"), null, true),
        Row.Pick(PlayerSetup.BUF_BEHIND, "Keep behind", "How much of what has played stays loaded, so going back a little doesn’t load it again. It takes memory from the buffer.", "0", seconds("0", "10", "30", "60", "120"), null, true),
        Row.Pick(PlayerSetup.BUF_MEMORY, "Memory for the buffer", "Auto: a share of the memory the box gives Prism TV. More holds more of a large 4K file ahead; too much can make the box close Prism TV, so sizes above what the box allows are cut to it.", "auto", listOf(Choice("auto", "Auto"), Choice("64", "64 MB"), Choice("128", "128 MB"), Choice("256", "256 MB"), Choice("384", "384 MB")), null, true),
    )

    /** Nuvio's VOD disk cache and parallel connections (his ask, 9 Dec 2026: "It also has the buffer and network settings"). */
    private val NETWORK_ROWS = listOf(
        Row.Pick(
            NetworkSetup.CACHE_ID, "Disk cache",
            "Films and episodes are kept on the box’s storage as they load, so going back to a part already seen plays it from the box instead of loading it again. Auto: about a tenth of the free space. Android empties it when storage runs low. Not for live TV. From the next video.",
            DiskCache.OFF.stored, DiskCache.entries.map { Choice(it.stored, it.title) }, null, true,
        ),
        Row.Pick(
            NetworkSetup.CONNECTIONS_ID, "Connections per video",
            "How many connections load a film or episode at once. More can be faster where a server caps each connection’s speed, as some debrid services do; a server that turns several away goes back to one. Not for live TV or streams that come in pieces (HLS, DASH).",
            "1", listOf(Choice("1", "One"), Choice("2", "Two"), Choice("3", "Three"), Choice("4", "Four")), null, true,
        ),
    )

    private fun <T> picks(options: List<SubtitleStyle.Option<T>>) = options.map { Choice(it.stored, it.title) }

    /** How subtitles look: Kodi's own subtitle settings don't come across (Trung, 9 Dec 2026); Nuvio has the same set. */
    private val SUBTITLE_STYLE_ROWS = listOf(
        Row.Pick(SubtitleStyle.SIZE, "Text size", "How big subtitles are, as a share of the picture’s height.", "medium", picks(SubtitleStyle.SIZES), null, true),
        Row.Pick(SubtitleStyle.COLOUR, "Text colour", "The colour of the words.", "white", picks(SubtitleStyle.COLOURS), null, true),
        Row.Pick(SubtitleStyle.EDGE, "Edge", "What keeps the words readable on a bright picture: an outline round each letter, a shadow, or none.", "outline", SubtitleStyle.Edge.entries.map { Choice(it.stored, it.title) }, null, true),
        Row.Pick(SubtitleStyle.BACKGROUND, "Background", "A dark box behind the words: none, see-through, or solid.", "none", SubtitleStyle.Back.entries.map { Choice(it.stored, it.title) }, null, true),
        Row.Pick(SubtitleStyle.POSITION, "Position", "How far up from the foot of the picture the subtitles sit.", "normal", picks(SubtitleStyle.POSITIONS), null, true),
        Row.Toggle(SubtitleStyle.BOLD, "Bold", "Thicker letters, easier to read from across the room.", false, null, true),
        Row.Toggle(SubtitleStyle.OWN, "The subtitles’ own style", "ASS and SSA subtitles (anime’s, most often) are drawn as the file makes them, fonts, colours, places and karaoke, by libass as Kodi draws them; styled SRT keeps its colours. Off: they all look as set above. From the next video.", true, null, true),
    )

    /** This TV and box › Check this TV and box (Kodi's caps_check row stands for it). */
    private val CAPS_ROW = Row.Action(DISPLAY_CAPS, "Check this TV and box", "What the box decodes and the TV shows, as Android reports them, the network’s speed, and the Playback settings that fit them, to use or leave. The rows under Sound and Picture show only what can be used with them.", null)

    /** This TV and box › Put back what the check changed: shown once the check has changed something. */
    const val CAPS_UNDO = "caps_undo"

    private val CAPS_UNDO_ROW = Row.Action(
        CAPS_UNDO, "Put back what the check changed", "Puts the settings Check this TV and box changed back as they were before it.",
        Visible.All(listOf(Cond(CapsCheck.UNDO, "", negate = true))),
    )

    /**
     * The player's own settings, after Subtitle style, under the Kodi add-on's three headings of Sound and picture
     * (0.99.131, Trung's notes of 27 Dec 2026): Sound, Picture, Network and buffer. Here they stay on the Playback
     * page itself, as before (Kodi's page holds Kodi's own settings).
     */
    private val PLAYER_GROUPS = listOf(
        Group("Subtitle style", SUBTITLE_STYLE_ROWS),
        Group("Sound", listOf(PASSTHROUGH_ROW, SOUND_GUARD_ROW, SURROUND_ROW, CONVERT_ROW, DOWNMIX_ROW, SILENCE_ROW)),
        Group(
            "Picture", listOf(
                DV_ROW,
                TV_DOLBY_ROW,
                DV_CONVERT_ROW,
                KEEP_MAPPING_ROW,
                DV5_ROW,
                HDR10_ROW,
                HDR10P_ROW,
                DV_HDR10P_ROW,
                STRIP_HDR10P_ROW,
                TONE_MAP_ROW,
                TRUE_BLACK_ROW,
                ENGINE_ROW,
                RATE_ROW,
                RESOLUTION_ROW,
                TUNNEL_ROW,
            ),
        ),
        Group("Network and buffer", BUFFER_ROWS + NETWORK_ROWS),
    )

    /**
     * Back while a film plays (Trung, 13 Dec 2026: "browse whilst playing like hitting the back icon, it still plays in
     * the backdrop and you can browse the hub"): Home comes up with the film playing behind it. Kodi's skin did the
     * same (the film behind Home, its Now Playing card in the Control Centre).
     */
    const val BACK_BROWSE = "back_browse"

    private val BACK_ROW = Row.Toggle(
        BACK_BROWSE, "Browse while playing",
        "Back during a film or an episode goes to Home with it still playing behind the pages, its sound on. Play/Pause works from there, and Now Playing in the Control Centre brings it back to full screen. Back while it is paused stops it. Off: Back stops it.",
        true, null, true,
    )

    /**
     * A source that doesn't play hands over to the next one (Trung, 2 Jan 2027: "one feature to add as a toggle is auto
     * rotate sources so say you play a source and throws back a playback error, it will go down the list of sources until
     * one works"; the order: [com.prismtv.core.sources.Sources.inTurn]). On by default, after When you press Play.
     */
    const val SWITCH_SOURCES = "source_switch"

    val SWITCH_SOURCES_ROW = Row.Toggle(
        SWITCH_SOURCES, "Switch sources automatically",
        "When a source doesn’t play, or stops with an error, the next ones down the list are tried until one plays, from the same place. Sources that are near the top only for your second language wait their turn. Off: the source list comes back for you to choose.",
        true, null, true,
    )

    /** The player's own rows, after "Languages and subtitles" on the Playback page. */
    private val PLAYER_ROWS: List<Row.Stored> = PLAYER_GROUPS.flatMap { g -> g.rows.filterIsInstance<Row.Stored>() }

    /** Settings › Sources › Quality, after Sort sources by (Trung, 23 Dec 2026). */
    val SOURCE_FIT_ROW = Row.Pick(
        SourceFit.ID, "Fit sources to my connection",
        "Recommended order: sources too big for your connection go after those that fit, tagged TOO BIG, so a film doesn’t stop to load. As measured: the speed Check this TV and box found last (Settings › Playback), on a speed test server rather than a source, so one slow source doesn’t lower it. A source may use up to 60 % of the speed, as films run above their average in busy scenes. Or choose a speed. Off: no limit.",
        SourceFit.MEASURED, SourceFit.CHOICES.map { Choice(it.first, it.second) }, null, true,
    )

    /** Settings › Sources › Quality, after Minimum quality (24 Dec 2026). */
    val MAX_QUALITY_ROW = Row.Pick(
        SourceFilters.MAX_QUALITY, "Highest quality",
        "Sources above this resolution are left out of the list: for a 1080p TV, where 4K brings four times the data for no more detail, or a connection too slow for 4K. Sources whose resolution isn’t named stay.",
        "any", SourceFilters.MOST.map { Choice(it.first, it.second) }, null, true,
    )

    /** The launcher-or-skin samples (build step 1, until Trung has chosen). */
    const val DESIGN_SAMPLES = "design_samples"

    /** The menu of [DesignChoice]s: each difference the app can draw either way, A (launcher) or B (Kodi skin). */
    const val DESIGN_CHOICES = "design_choices"

    /** The rows for comparing the launcher's look with the Kodi skin's, left out of stable builds (Trung, 21 Dec 2026). */
    val DESIGN_ROWS = setOf(DESIGN_SAMPLES, DESIGN_CHOICES)

    private val DESIGN_CHOICES_MENU = SubMenu(
        "Design choices",
        DesignChoice.entries.map { c ->
            SubMenuItem.Pick(c.id, c.title, c.default.stored, Side.entries.map { Choice(it.stored, it.title) })
        },
    )

    /**
     * The weather on the bar and in the Control Centre. The skin read Kodi's weather add-on (Kodi's Weather… row,
     * "Change Location there"); Android has none, so Prism TV asks Open-Meteo itself, for the place the internet
     * connection says (as the launcher does) or one picked here.
     */
    const val WEATHER_PLACE = "weather_place"

    val WEATHER_UNIT_ROW = Row.Pick(
        WeatherWords.UNIT, "Temperature",
        "How temperatures show on the bar and in the Control Centre. Automatic: the unit of the weather’s place, Fahrenheit in the United States and a few others, Celsius everywhere else.",
        "auto", listOf(Choice("auto", "Automatic"), Choice("c", "Celsius"), Choice("f", "Fahrenheit")),
        Visible.All(listOf(Cond(WeatherWords.PLACE, WeatherWords.OFF, negate = true))), true,
    )

    /** How far the focused card leans (Android only: the Kodi skin's lean is fixed), after Focus tilt. */
    val LEAN_SIZE_ROW = Row.Number(
        LEAN_SIZE, "Tilt size",
        "How far the card the focus arrives on leans and turns, in per cent. 100 is the Android launcher’s and the Kodi skin’s (3 dp and 3 degrees); more is easier to see from across the room.",
        LEAN_SIZE_DEFAULT, 50, 25, 250,
        Visible.All(listOf(Cond("focus_sway", "true", false), Cond("lite_mode", "false", false))), true,
    )

    /**
     * Home layout (Android only; his friend's ask, 21 Dec 2026: "see more than one row at a time", as in Nuvio, "but
     * still keep enough space for the title art and synopsis"): Spotlight is Home as it was, one row at a time under
     * the title's words; More rows moves the words to the top while the rows have the focus and shows two or three rows
     * under them. The Spotlight's own page (the bar, Play and More Info) is the same in both.
     *
     * Kept as "home_view": up to 305 it was kept as "home_layout", the key Edit Home keeps the rows in
     * ([com.prismtv.core.browse.HomeLayout.ID]), so each overwrote the other (his friend's box, 23 Dec 2026: the rows'
     * JSON shown as the layout, Spotlight again after Edit Home, added rows gone after More rows).
     * [SettingsStore.tidy] moves a value left there.
     */
    const val HOME_LAYOUT = "home_view"
    const val HOME_SPOTLIGHT = "spotlight"
    const val HOME_MORE_ROWS = "more"

    /**
     * Peek (Trung's list of 27 Dec 2026, his name for it; its measures from a Kodi skin he showed, whose name the app
     * never uses): Spotlight's page above the rows, and in the rows the title's logo, facts and two lines of synopsis
     * at the top left, the focused row under them and the next row's name and the tops of its cards peeking in at the
     * foot of the screen.
     */
    const val HOME_PEEK = "peek"

    /**
     * Rows only (Trung's yes, 23 Dec 2026, to a third layout): the hub bar stays at the top and the rows fill the
     * screen under it, no big picture, logo or synopsis; the focused card's title, year, length and rating on its
     * row's heading line; behind, that title's picture blurred and darkened, or plain dark ([ROWS_BACKGROUND]).
     */
    const val HOME_ROWS_ONLY = "rows"

    val HOME_LAYOUT_ROW = Row.Pick(
        HOME_LAYOUT, "Home layout",
        "Spotlight: one row at a time, under the title’s logo and synopsis. Peek: the row under the title’s logo and a short synopsis, with the next row peeking in at the foot. More rows: the logo and synopsis move to the top of the screen and two or three rows show under them. Rows only: the rows fill the screen under the hub bar, the focused title’s name and facts by its row’s name.",
        HOME_SPOTLIGHT,
        listOf(Choice(HOME_SPOTLIGHT, "Spotlight"), Choice(HOME_PEEK, "Peek"), Choice(HOME_MORE_ROWS, "More rows"), Choice(HOME_ROWS_ONLY, "Rows only")),
        null, true,
    )

    /**
     * Hide the bar in the rows (Trung, 27 Dec 2026, from his Kodi project: "With the bar I think have the option to auto
     * hide upon navigating for each home layout?"): each Home layout keeps its own choice ([barHideId]); on, the hub
     * bar and the capsule slide away as the focus goes down into the rows and come back when it goes back up. Each
     * starts as that layout's bar already did, so no one's Home changes until the switch is touched: on for More rows
     * (its words have always taken the bar's place in the rows; off, they stand under the bar), off for Spotlight and
     * Rows only (their bar has always stayed) and for Peek (new; off as on Kodi). Stored as bar_hide_spotlight,
     * bar_hide_peek, bar_hide_more and bar_hide_rows, the names the Kodi skin keeps too.
     */
    fun barHideId(layout: String): String = "bar_hide_" + layout.ifEmpty { HOME_SPOTLIGHT }

    val BAR_HIDE_ROWS: List<Row.Toggle> = listOf(HOME_SPOTLIGHT, HOME_PEEK, HOME_MORE_ROWS, HOME_ROWS_ONLY).map { layout ->
        Row.Toggle(
            barHideId(layout), "Hide the bar in the rows",
            "The bar at the top slides away while you move through the rows, and comes back when you go back up. Each Home layout keeps its own choice.",
            layout == HOME_MORE_ROWS, Visible.All(listOf(Cond(HOME_LAYOUT, layout, false))), true,
        )
    }

    /** Rows only's background: the focused title's picture blurred and darkened, or plain dark. */
    const val ROWS_BACKGROUND = "rows_bg"
    const val ROWS_BG_BLURRED = "blurred"
    const val ROWS_BG_DARK = "dark"

    val ROWS_BACKGROUND_ROW = Row.Pick(
        ROWS_BACKGROUND, "Rows only background",
        "Behind the rows: the focused title’s picture, blurred and darkened so the cards stand out, or plain dark.",
        ROWS_BG_BLURRED, listOf(Choice(ROWS_BG_BLURRED, "Blurred picture"), Choice(ROWS_BG_DARK, "Plain dark")),
        Visible.All(listOf(Cond(HOME_LAYOUT, HOME_ROWS_ONLY, false))), true,
    )

    /**
     * Row guide (Android only; the same friend's ask: "a floating panel that shows the name of each row in the hub ...
     * but don't take over the screen"): the hub's rows listed on a slim glass plate at the right edge, the focused one
     * lit, while the focus moves up and down the rows; it fades away two seconds after the last move.
     */
    const val ROW_GUIDE = "row_guide"

    /**
     * YouTube as a last resort (Android only; Trung's music list, 21 Dec 2026, the fourth: songs play from your own
     * sources and, last, from YouTube): a song none of the music sources has plays in YouTube's own player, full
     * screen, while the music pages are in front; Up Next goes on when it ends. Off: the song is skipped, as before.
     */
    const val MUSIC_YOUTUBE = "music_youtube"

    val MUSIC_YOUTUBE_ROW = Row.Toggle(
        MUSIC_YOUTUBE, "YouTube as a last resort",
        "When none of your music sources has a song, it plays from YouTube in YouTube’s own player, full screen, while you are on the Music pages. Up Next goes on when it ends. Off: the song is skipped.",
        true, Visible.All(listOf(Cond("hub_music", "true", false))), true,
    )

    /**
     * Recent searches (the Kodi skin's 0.99.140, gen_settings; Trung, 29 Dec 2026: "Search history somewhere for
     * everywhere search is"), after the keyboard's rows until the catalogue is made from that release; the same ids.
     */
    val RECENT_SEARCHES_ROW = Row.Toggle(
        com.prismtv.core.keyboard.RecentSearches.SETTING, "Recent searches",
        "Your last searches, shown before you type in Search, Music, Live TV and Add a Row. Pick one to search again. Off hides them and keeps no new ones.",
        true, null, true,
    )
    const val RECENT_SEARCHES_CLEAR = "search_history_clear"
    val RECENT_SEARCHES_CLEAR_ROW = Row.Action(
        RECENT_SEARCHES_CLEAR, "Clear recent searches…", "Forgets the recent searches of every search.",
        Visible.All(listOf(Cond(com.prismtv.core.keyboard.RecentSearches.SETTING, "true", false))),
    )

    val ROW_GUIDE_ROW = Row.Toggle(
        ROW_GUIDE, "Row guide",
        "While you move up and down a hub’s rows, a slim list of their names shows at the right edge with the row you are on lit. It fades away two seconds after you stop.",
        false, null, true,
    )

    /**
     * Lyrics timing (Android only; Trung, 15 Dec 2026: "Lyrics not very in sync"): every line shown earlier or later by
     * the same time, for a sound system that delays the sound (a soundbar or an amplifier decoding Dolby Atmos) or a
     * copy timed a touch off. Milliseconds earlier; also in Now Playing's more menu.
     */
    const val LYRICS_TIMING = "lyrics_timing"

    val LYRICS_TIMING_ROW = Row.Pick(
        LYRICS_TIMING, "Lyrics timing",
        "Moves every line of the lyrics on Now Playing earlier or later by the same time. If the words light up after they are sung, show them earlier; a soundbar or an amplifier can hold the sound back a little.",
        "0",
        listOf(
            Choice("1500", "1.5 s earlier"), Choice("1000", "1 s earlier"), Choice("750", "0.75 s earlier"),
            Choice("500", "0.5 s earlier"), Choice("250", "0.25 s earlier"), Choice("0", "As timed"),
            Choice("-250", "0.25 s later"), Choice("-500", "0.5 s later"), Choice("-1000", "1 s later"),
        ),
        Visible.All(listOf(Cond("hub_music", "true", false), Cond("lyrics", "off", true))), true,
    )

    /**
     * Settings › Keyboard › Keyboard language (Trung's pick A7 of 1 Jan 2027: the launcher's five): word suggestions,
     * corrections, accents offered first, and the letters of Prism TV's own QWERTY keys (drawn only on a box with no
     * keyboard app: elsewhere QWERTY is Android's keyboard, so the help leaves them out). "Same as the menus" takes
     * Settings › Appearance › Language where the keyboard has it, else English.
     */
    val KB_LANGUAGE_ROW = Row.Pick(
        com.prismtv.core.keyboard.KeyboardLanguage.SETTING, "Keyboard language",
        "The language the keyboard suggests and corrects words in. Holding a letter offers its accents first. Same as the menus: Prism TV’s own language when the keyboard has it, else English.",
        com.prismtv.core.keyboard.KeyboardLanguage.AUTO,
        listOf(Choice(com.prismtv.core.keyboard.KeyboardLanguage.AUTO, "Same as the menus")) +
            com.prismtv.core.keyboard.KeyboardLanguage.entries.map { Choice(it.tag, it.label) },
        null, true,
    )

    /** Translate lyrics (the Kodi add-on's lyrics_translate, 0.99.141; [LyricsTranslation]); also in Now Playing's more menu. */
    val LYRICS_TRANSLATE_ROW = Row.Pick(
        LyricsTranslation.ID, "Translate lyrics",
        "Choose the language you want to read: its translation shows under each line of the lyrics on Now Playing. The song’s own language is found by itself. Translated on the box itself and sent to no one; each new language downloads once (up to 70 MB). Also in Now Playing’s More menu.",
        LyricsTranslation.OFF, LyricsTranslation.CHOICES,
        Visible.All(listOf(Cond("hub_music", "true", false), Cond("lyrics", "off", true))), true,
    )

    /**
     * Accounts › Phone app › Keep it on behind other apps (Android only: the Kodi add-on dropped the row in 0.99.131;
     * its phone page runs as long as Kodi does).
     */
    const val PHONE_BEHIND = "phone_behind"

    val PHONE_BEHIND_ROW = Row.Toggle(
        PHONE_BEHIND, "Keep it on behind other apps",
        "Your phone keeps working while the screensaver or another app is on the TV. Prism TV stays running for it, and Prism TV Launcher brings it back and ends the screensaver when your phone needs the TV.",
        true, Visible.All(listOf(Cond("phone_app", "true", false))), true,
    )

    /** The language of the app's own words (his ask of 29 Dec 2026), before Text size. */
    val LANGUAGE_ROW = Row.Pick(
        WordLanguage.ID, "Language",
        "The language of Prism TV’s own words: menus, buttons, settings and messages. Automatic: this box’s language when Prism TV has it, else English. Titles and descriptions of films and shows come from TMDb in the same language where TMDb has them, else in English.",
        WordLanguage.AUTO, listOf(Choice(WordLanguage.AUTO, "Automatic")) + WordLanguage.entries.map { Choice(it.code, it.own) }, null, true,
    )

    /** The Android TV group that takes the place of the add-on's Kodi group under System. */
    private val ANDROID_GROUP = Group(
        "Android TV", listOf(
            Row.Action("android_settings", "Android TV settings", "Opens the box’s own settings: display, sound, network and apps.", null),
            Row.Action(WEATHER_PLACE, "Weather…", "Where the weather on the bar and in the Control Centre is for: the place your internet connection gives (Automatic, the nearest town), a place you pick by its name, or no weather. It comes from Open-Meteo, a free weather service.", null),
            WEATHER_UNIT_ROW,
            Row.Action(DESIGN_SAMPLES, "Design samples…", "Where Prism TV Launcher and the Kodi skin look different: both versions side by side, to choose one.", null),
            Row.SubMenu(DESIGN_CHOICES, "Design choices…", "Where Prism TV Launcher (A) and the Kodi skin (B) draw the same thing differently: pick a side for each and see it at once.", null),
        ),
    )

    val tabs: List<Tab> = Catalogue.tabs.map { tab ->
        val groups = tab.groups.filter { it.label !in LEFT_OUT_GROUPS }.mapNotNull { g ->
            if (tab.name == "System" && g.label == "Kodi") return@mapNotNull ANDROID_GROUP
            val rows = g.rows.mapNotNull(::adapt).flatMap {
                when {
                    it is Row.Stored && it.id == "focus_sway" -> listOf(it, LEAN_SIZE_ROW)
                    it is Row.Stored && it.id == "playback_method" -> listOf(it, SWITCH_SOURCES_ROW)
                    it is Row.Stored && it.id == "lyrics" -> listOf(it, LYRICS_TIMING_ROW, LYRICS_TRANSLATE_ROW)
                    it is Row.Stored && it.id == "yt_suggest" -> listOf(it, MUSIC_YOUTUBE_ROW)
                    // the app's own (the Kodi add-on took them from here)
                    it is Row.Stored && it.id == SourceFit.ID -> listOf(SOURCE_FIT_ROW)
                    it is Row.Stored && it.id == SourceFilters.MAX_QUALITY -> listOf(MAX_QUALITY_ROW)
                    it is Row.Action && it.action == "caps_check" -> listOf(CAPS_ROW)
                    it is Row.Action && it.action == "textsize" -> listOf(LANGUAGE_ROW, it)
                    it is Row.Action && it.action == CAPS_UNDO -> listOf(CAPS_UNDO_ROW)
                    // the phone app's own (the Kodi add-on's runs while Kodi does)
                    it is Row.Stored && it.id == "phone_app" -> listOf(it, PHONE_BEHIND_ROW)
                    it is Row.Action && it.action == "edit_home" -> listOf(it, HOME_LAYOUT_ROW) + BAR_HIDE_ROWS + listOf(ROWS_BACKGROUND_ROW, ROW_GUIDE_ROW)
                    it is Row.Stored && it.id == "kb_card" -> listOf(it, RECENT_SEARCHES_ROW, RECENT_SEARCHES_CLEAR_ROW)
                    it is Row.Stored && it.id == "kb_layout" -> listOf(it, KB_LANGUAGE_ROW)
                    else -> listOf(it)
                }
            } + if (tab.name == "Playback" && g.label == "Player") listOf(BACK_ROW) else emptyList()
            if (rows.isEmpty()) null else g.copy(rows = rows)
        }
        val placed = when (tab.name) {
            "System" -> listOf(UPDATE_GROUP) + groups
            "Playback" -> groups.indexOfFirst { it.label == "Languages and subtitles" }.let { at ->
                if (at < 0) groups + PLAYER_GROUPS else groups.take(at + 1) + PLAYER_GROUPS + groups.drop(at + 1)
            }
            else -> groups
        }
        tab.copy(groups = placed)
    }

    /**
     * The box's own files and its USB drives as a music and a photo source (pick E4, 2 Jan 2027; network shares come
     * later), in the place of Kodi's own library and picture folders.
     */
    const val FILES_MUSIC = "music_files"
    const val FILES_PHOTOS = "photos_files"
    private val FILES_SWITCHES = mapOf(
        "music_sources" to ("music_catalog" to MenuSwitch(FILES_MUSIC, "Music on this box and USB drives", true, null)),
        "photo_sources" to (null to MenuSwitch(FILES_PHOTOS, "Photos on this box and USB drives", true, null)),
    )

    /** [switches] with the box's files switch of [menu] after the one it follows (null: first). */
    private fun withFiles(menu: String, switches: List<MenuSwitch>): List<MenuSwitch> {
        val (after, sw) = FILES_SWITCHES[menu] ?: return switches
        val at = if (after == null) 0 else switches.indexOfFirst { it.id == after } + 1
        return switches.take(at) + sw + switches.drop(at)
    }

    /** The menus of switches (the hubs' menu without the hubs left out). */
    val switchMenus: Map<String, SwitchMenu> = Catalogue.switchMenus.mapValues { (id, m) ->
        m.copy(switches = withFiles(id, m.switches.filter { it.id !in LEFT_OUT_SWITCHES }.map { sw -> HIS_DEFAULTS[sw.id]?.let { sw.copy(default = it == "true") } ?: sw }))
    } + (Surround.MENU to SURROUND_MENU)

    /** The menus of rows. */
    val subMenus: Map<String, SubMenu> = Catalogue.subMenus - "youtube" + (DESIGN_CHOICES to DESIGN_CHOICES_MENU) + (SOURCES_MENU_ID to SOURCES_MENU)

    /** Every stored setting: id -> default, the menus' switches and rows included. */
    val defaults: Map<String, String> = buildMap {
        Catalogue.tabs.forEach { t -> t.groups.forEach { g -> g.rows.filterIsInstance<Row.Stored>().filter(::fromKodi).forEach { put(it.id, it.defaultText) } } }
        Catalogue.switchMenus.values.forEach { m -> m.switches.forEach { put(it.id, it.default.toString()) } }
        FILES_SWITCHES.values.forEach { (_, sw) -> put(sw.id, sw.default.toString()) }
        Catalogue.subMenus.values.forEach { m ->
            m.items.forEach {
                when (it) {
                    is SubMenuItem.Pick -> put(it.id, it.default)
                    is SubMenuItem.Switch -> put(it.id, it.default.toString())
                    is SubMenuItem.Action -> Unit
                }
            }
        }
        ANDROID_ROWS.values.forEach { put(it.id, it.defaultText) }
        put(TEXT_SIZE.id, TEXT_SIZE.default)
        put(WordLanguage.ID, LANGUAGE_ROW.default)
        put(UPDATE_AUTO, UPDATE_AUTO_ROW.defaultText)
        put(UPDATE_PREVIEWS, UPDATE_PREVIEWS_ROW.defaultText)
        put(WeatherWords.PLACE, "")
        put(WeatherWords.UNIT, WEATHER_UNIT_ROW.default)
        PLAYER_ROWS.forEach { put(it.id, it.defaultText) }
        put(BACK_BROWSE, BACK_ROW.defaultText)
        put(SWITCH_SOURCES, SWITCH_SOURCES_ROW.defaultText)
        put(LEAN_SIZE, LEAN_SIZE_ROW.defaultText)
        put(LYRICS_TIMING, LYRICS_TIMING_ROW.defaultText)
        put(LYRICS_TRANSLATE_ROW.id, LYRICS_TRANSLATE_ROW.defaultText)
        put(KB_LANGUAGE_ROW.id, KB_LANGUAGE_ROW.defaultText)
        put(HOME_LAYOUT, HOME_LAYOUT_ROW.defaultText)
        BAR_HIDE_ROWS.forEach { put(it.id, it.defaultText) }
        put(ROWS_BACKGROUND, ROWS_BACKGROUND_ROW.defaultText)
        put(ROW_GUIDE, ROW_GUIDE_ROW.defaultText)
        put(MUSIC_YOUTUBE, MUSIC_YOUTUBE_ROW.defaultText)
        put(SourceFit.ID, SOURCE_FIT_ROW.defaultText)
        put(SourceFit.SPEED, "")
        put(SourceFilters.MAX_QUALITY, MAX_QUALITY_ROW.defaultText)
        put(PHONE_BEHIND, PHONE_BEHIND_ROW.defaultText)
        SURROUND_MENU.switches.forEach { put(it.id, it.default.toString()) }
        put(UPDATE_SKIPPED, "0")
        put(VERSION_SEEN, "")
        DesignChoice.entries.forEach { put(it.id, it.default.stored) }
        // Trung, 9 Dec 2026: Settings background starts Blurred on Android (Kodi's starts Plain); the older two
        // settings kept in step as SettingsStore.setSettingsBackground keeps them
        put(SettingsBackground.ID, SettingsBackground.DEFAULT.stored)
        put("glass_blur", "true")
        put(BlurLevel.ID, SettingsBackground.DEFAULT.stored)
        putAll(HIS_DEFAULTS)
    }

    /**
     * The defaults for a box made by [maker] (Android's Build.MANUFACTURER). Tunnelled playback is on by default only
     * on NVIDIA's Shield (Trung's pick, 23 Dec 2026): on the AM9 Pro and the Xiaomi TV Box S (both Amlogic) the
     * firmware takes the player's pause in tunnelled mode but drops the resume, so the picture stuck after a stall.
     */
    fun defaultsFor(maker: String): Map<String, String> =
        if (maker.trim().equals("NVIDIA", ignoreCase = true)) defaults + (PlayerSetup.TUNNELLING to "true") else defaults

    /** The key under which a profile remembers that [onceFor] turned tunnelled playback off on a Xiaomi box. */
    const val ONCE_TUNNEL_OFF = "once.tunnelling_off"

    /**
     * One-time changes for a box made by [maker], made once in each profile ([SettingsStore.once]). Tunnelled
     * playback goes off once on Xiaomi's boxes (Trung, 27 Dec 2026, of his friend's TV Box S on previews: "disable
     * his tunnelled playback but keep my settings"): it has been off by default there since 1.0.0 ([defaultsFor]),
     * so this only undoes a switch turned on by hand, which can be turned on again afterwards. Other makers' boxes
     * (his Shield and AM9 Pro among them) keep what they have.
     */
    fun onceFor(maker: String): List<Once> =
        if (maker.trim().equals("Xiaomi", ignoreCase = true)) listOf(Once(ONCE_TUNNEL_OFF, PlayerSetup.TUNNELLING, "false")) else emptyList()

    /** Every stored setting's row (for its choices and range), by id. */
    val rows: Map<String, Row.Stored> = buildMap {
        Catalogue.tabs.forEach { t -> t.groups.forEach { g -> g.rows.filterIsInstance<Row.Stored>().filter(::fromKodi).forEach { put(it.id, ownSteps(hisDefault(it))) } } }
        putAll(ANDROID_ROWS)
        put(TEXT_SIZE.id, TEXT_SIZE)
        put(WordLanguage.ID, LANGUAGE_ROW)
        put(UPDATE_AUTO, UPDATE_AUTO_ROW)
        put(UPDATE_PREVIEWS, UPDATE_PREVIEWS_ROW)
        put(WeatherWords.UNIT, WEATHER_UNIT_ROW)
        PLAYER_ROWS.forEach { put(it.id, it) }
        put(BACK_BROWSE, BACK_ROW)
        put(SWITCH_SOURCES, SWITCH_SOURCES_ROW)
        put(LEAN_SIZE, LEAN_SIZE_ROW)
        put(LYRICS_TIMING, LYRICS_TIMING_ROW)
        put(LYRICS_TRANSLATE_ROW.id, LYRICS_TRANSLATE_ROW)
        put(KB_LANGUAGE_ROW.id, KB_LANGUAGE_ROW)
        put(HOME_LAYOUT, HOME_LAYOUT_ROW)
        BAR_HIDE_ROWS.forEach { put(it.id, it) }
        put(ROWS_BACKGROUND, ROWS_BACKGROUND_ROW)
        put(SourceFit.ID, SOURCE_FIT_ROW)
        put(SourceFilters.MAX_QUALITY, MAX_QUALITY_ROW)
        put(PHONE_BEHIND, PHONE_BEHIND_ROW)
        put(ROW_GUIDE, ROW_GUIDE_ROW)
        put(MUSIC_YOUTUBE, MUSIC_YOUTUBE_ROW)
        if (!containsKey(RECENT_SEARCHES_ROW.id)) put(RECENT_SEARCHES_ROW.id, RECENT_SEARCHES_ROW)
    }

    /** Tiles for the rows that exist only on Android. */
    private val ANDROID_GLYPHS = mapOf(
        SourceFilters.MAX_QUALITY to Glyph("high_quality", 0x64D2FF, 0x0A84FF),
        "action:android_settings" to Glyph("settings", 0x9C9CA3, 0x5E5E64),
        "action:$WEATHER_PLACE" to Glyph("wb_sunny", 0x5AB8FF, 0x2B7BE4),
        WeatherWords.UNIT to Glyph("thermostat", 0x5AB8FF, 0x2B7BE4),
        "action:$SOFTWARE_UPDATE" to Glyph("system_update", 0x3D9BFF, 0x0A5FE0),
        UPDATE_AUTO to Glyph("sync", 0x9C9CA3, 0x5E5E64),
        UPDATE_PREVIEWS to Glyph("bug_report", 0xFF9F0A, 0xE06A00),
        BACK_BROWSE to Glyph("picture_in_picture", 0x5AC8FA, 0x0A84FF),
        SWITCH_SOURCES to Glyph("sync", 0x4CD964, 0x239B3E),
        LEAN_SIZE to Glyph("animation", 0x8E8BFF, 0x5E5BDA),
        LYRICS_TIMING to Glyph("timer", 0x7D7AFF, 0x5856D6),
        LyricsTranslation.ID to Glyph("translate", 0x7D7AFF, 0x5856D6),
        com.prismtv.core.keyboard.KeyboardLanguage.SETTING to Glyph("language", 0x3D9BFF, 0x0A5FE0),
        HOME_LAYOUT to Glyph("view_agenda", 0xFF9F0A, 0xE06A00),
        ROWS_BACKGROUND to Glyph("blur_on", 0xFF9F0A, 0xE06A00),
        ROW_GUIDE to Glyph("toc", 0xFF9F0A, 0xE06A00),
        com.prismtv.core.keyboard.RecentSearches.SETTING to Glyph("history", 0x5AC8FA, 0x0A84FF),
        "action:$RECENT_SEARCHES_CLEAR" to Glyph("delete_sweep", 0xFF6961, 0xD63A31),
        *BAR_HIDE_ROWS.map { it.id to Glyph("vertical_align_top", 0xFF9F0A, 0xE06A00) }.toTypedArray(),
        SourceFit.ID to Glyph("speed", 0x9C9CA3, 0x5E5E64),
        MUSIC_YOUTUBE to Glyph("smart_display", 0xFF6961, 0xD63A31),
        "action:$DESIGN_SAMPLES" to Glyph("palette", 0xFF9F0A, 0xE0700A),
        "menu:$DESIGN_CHOICES" to Glyph("palette", 0xFF9F0A, 0xE0700A),
        "action:profiles" to Glyph("badge", 0x3D9BFF, 0x0A5FE0),
        WordLanguage.ID to Glyph("translate", 0x3D9BFF, 0x0A5FE0),
        "action:textsize" to Glyph("format_size", 0x3D9BFF, 0x0A5FE0),
        TextSize.ID to Glyph("format_size", 0x3D9BFF, 0x0A5FE0),
        "action:$DISPLAY_CAPS" to Glyph("tv", 0x5AC8FA, 0x0A6CFF),
        "action:$CAPS_UNDO" to Glyph("settings_backup_restore", 0xFF6961, 0xD63A31),
        PHONE_BEHIND to Glyph("sync", 0xB66CFF, 0x7B2FD6),
        "menu:${Surround.MENU}" to Glyph("surround_sound", 0xFF9F0A, 0xE06A00),
        DvMode.ID to Glyph("hdr_on", 0xBF5AF2, 0x8E2DC4),
        TvDolby.ID to Glyph("tv", 0xBF5AF2, 0x8E2DC4),
        DvPlan.CONVERT_7 to Glyph("hdr_on", 0xBF5AF2, 0x8E2DC4),
        DvPlan.HDR10_TO_DV to Glyph("hdr_on", 0xFF9F0A, 0xC77700),
        DvPlan.HDR10P_TO_DV to Glyph("hdr_plus", 0xFF9F0A, 0xC77700),
        DvPlan.DV_TO_HDR10P to Glyph("hdr_plus", 0xFF9F0A, 0xC77700),
        DvPlan.KEEP_MAPPING to Glyph("gradient", 0xBF5AF2, 0x8E2DC4),
        DvPlan.CONVERT_5 to Glyph("hdr_on", 0x5E5CE6, 0x3634A3),
        DvPlan.STRIP_HDR10P to Glyph("visibility_off", 0xFF9F0A, 0xC77700),
        PlayerSetup.TRUE_BLACK to Glyph("crop_square", 0x8E8E93, 0x48484A),
        ToneMap.ID to Glyph("wb_sunny", 0xFFD60A, 0xC7A600),
        RateMatch.ID to Glyph("slow_motion_video", 0x5AC8FA, 0x0A84FF),
        ResolutionMatch.ID to Glyph("hd", 0x5AC8FA, 0x0A84FF),
        SubtitleStyle.SIZE to Glyph("format_size", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.COLOUR to Glyph("format_color_fill", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.EDGE to Glyph("gradient", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.BACKGROUND to Glyph("opacity", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.POSITION to Glyph("swap_vert", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.BOLD to Glyph("text_fields", 0x5AC8FA, 0x0A6CFF),
        SubtitleStyle.OWN to Glyph("palette", 0x5AC8FA, 0x0A6CFF),
        PlayerSetup.TUNNELLING to Glyph("settings_input_hdmi", 0x9C9CA3, 0x5E5E64),
        PlayerSetup.PASSTHROUGH to Glyph("surround_sound", 0xFF9F0A, 0xE06A00),
        PlayerSetup.DOWNMIX to Glyph("speaker", 0xFF9F0A, 0xE06A00),
        PlayerSetup.SOUND_GUARD to Glyph("settings_input_hdmi", 0xFF9F0A, 0xE06A00),
        AudioConvert.ID to Glyph("speaker_group", 0xFF9F0A, 0xE06A00),
        PlayerSetup.SKIP_SILENCE to Glyph("fast_forward", 0x4CD964, 0x239B3E),
        PlayerSetup.BUF_AHEAD to Glyph("cloud_download", 0x3D9BFF, 0x0A5FE0),
        PlayerSetup.BUF_START to Glyph("hourglass_bottom", 0x3D9BFF, 0x0A5FE0),
        PlayerSetup.BUF_STALL to Glyph("timelapse", 0x3D9BFF, 0x0A5FE0),
        PlayerSetup.BUF_BEHIND to Glyph("history", 0x3D9BFF, 0x0A5FE0),
        PlayerSetup.BUF_MEMORY to Glyph("memory", 0x9C9CA3, 0x5E5E64),
        NetworkSetup.CACHE_ID to Glyph("save", 0x3D9BFF, 0x0A5FE0),
        NetworkSetup.CONNECTIONS_ID to Glyph("lan", 0x4CD964, 0x239B3E),
    )

    /**
     * Settings' first page, the launcher's way (Trung, 9 Dec 2026, item 14 A): one row per section, each with its
     * tile and a line on what it holds. The tiles take the launcher's and the skin's glyph pairs.
     */
    private val SECTIONS: Map<String, Pair<Glyph, String>> = mapOf(
        "Home" to (Glyph("dashboard", 0x3D9BFF, 0x0A5FE0) to "The hub bar, rows and cards, the featured banner and spoilers."),
        "Appearance" to (Glyph("palette", 0x7D7AFF, 0x4B48D6) to "Colour and material, focus and motion, text, the keyboard and sounds."),
        "Playback" to (Glyph("play_circle", 0x5AC8FA, 0x0A84FF) to "This TV and box, starting a title, the player, the next episode, languages and subtitles, sound, picture, the buffer and trailers."),
        // (the Kodi add-on's 0.99.131, Trung's notes of 27 Dec 2026) Sources and Media as one section
        "Sources and media" to (Glyph("dns", 0xFF9F0A, 0xE06A00) to "Add-ons, the sources of each page, info and artwork, video quality, Live TV, music and photos."),
        "Accounts" to (Glyph("manage_accounts", 0x5AC8FA, 0x0A6CFF) to "Accounts and sync, profiles, the phone app, your viewing stats and Watch Party."),
        "System" to (Glyph("settings", 0x9C9CA3, 0x5E5E64) to "Updates, performance, the screensaver, your data and Android TV."),
    )

    /** Reset to Defaults, the last row of Settings' first page: its tile and what it does. */
    val RESET_GLYPH = Glyph("settings_backup_restore", 0xFF6961, 0xD63A31)
    const val RESET_HELP =
        "Puts every switch, slider and list in Settings back as Prism TV starts, the looks on Appearance’s slider pages too. Your links, keys, sign-ins, profiles and Home’s rows stay as they are."

    /**
     * What Reset to Defaults puts back (the Kodi add-on's resetall.py): every switch, list and slider row of the
     * sections, shown now or not, and the slider pages' settings. Typed rows (links, keys, names), the menus of
     * switches (pages on the bar, ratings, sounds, formats), sign-ins and Home's rows stay.
     */
    val resetIds: Set<String> by lazy {
        tabs.flatMap { t -> t.groups.flatMap { g -> g.rows } }
            .filterIsInstance<Row.Stored>()
            .filter { it.listed && it !is Row.Text }
            .map { it.id }
            .toSet() + setOf(
            SystemColour.ID, MaterialDesign.ID, MaterialColour.ID, MenuColour.ID, TextSize.ID,
            SettingsBackground.ID, "glass_blur", BlurLevel.ID,
        )
    }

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
