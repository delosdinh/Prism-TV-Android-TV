package com.prismtv.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Browse
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.profiles.Restrictions
import com.prismtv.core.profiles.RestrictedFeed
import com.prismtv.core.profiles.TitleCerts
import com.prismtv.core.browse.StartUp
import com.prismtv.core.browse.Tmdb
import com.prismtv.core.browse.TmdbFeed
import com.prismtv.core.browse.TmdbKey
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.servers.MediaServers
import com.prismtv.core.sound.Cue
import com.prismtv.core.sound.Sounds
import com.prismtv.design.motion.FocusMotion
import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.KeyCheck
import com.prismtv.core.keyboard.Suggest
import com.prismtv.core.sync.Alerts
import com.prismtv.core.sync.MdblistSource
import com.prismtv.core.sync.NuvioSource
import com.prismtv.core.sync.SimklSource
import com.prismtv.core.sync.StremioSource
import com.prismtv.core.sync.TraktSource
import com.prismtv.core.sync.WatchData
import com.prismtv.core.sync.WatchRows
import com.prismtv.core.net.HttpAnswer
import com.prismtv.tv.accounts.AccountsModel
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.title.TitleActions
import com.prismtv.tv.title.TitleModel
import com.prismtv.core.sync.LibraryCard
import com.prismtv.core.sync.SyncWrites
import com.prismtv.core.sync.WriteRef
import com.prismtv.core.play.AddonSubtitles
import com.prismtv.core.play.BoxCaps
import com.prismtv.core.play.CreditsGuess
import com.prismtv.core.play.Engine
import com.prismtv.core.play.PlayerSetup
import com.prismtv.core.play.RateMatch
import com.prismtv.core.play.ResolutionMatch
import com.prismtv.core.play.Segments
import com.prismtv.core.play.Progress
import com.prismtv.core.sources.AddonLinks
import com.prismtv.core.browse.SourceRows
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.core.stremio.Addon
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.player.SampleEngine
import com.prismtv.party.Local
import com.prismtv.party.PartyTitle
import com.prismtv.tv.party.PartyModel
import com.prismtv.tv.party.PartyPage
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SampleSources
import com.prismtv.tv.sources.SourcesModel
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.CardMenus
import com.prismtv.core.browse.CardState
import com.prismtv.core.browse.MenuDo
import com.prismtv.core.browse.MenuRow
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.sync.HiddenRows
import com.prismtv.core.sync.MediaRef
import com.prismtv.tv.menu.CardSpot
import com.prismtv.tv.menu.PopMenuModel
import com.prismtv.tv.menu.PopRow
import com.prismtv.core.browse.Link
import com.prismtv.core.net.str
import com.prismtv.core.net.int
import com.prismtv.tv.home.HomeArea
import com.prismtv.tv.home.HomeModel
import com.prismtv.tv.music.MusicModel
import com.prismtv.tv.title.TitlePart
import com.prismtv.tv.looks.LooksModel
import com.prismtv.tv.samples.SamplesModel
import com.prismtv.tv.settings.SettingsModel
import com.prismtv.tv.settings.StepsKind
import java.time.LocalTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

/** What Prism TV asks of the box (the activity gives it; tests give a stand-in). */
interface Platform : ControlCentreModel.Asks {
    /** The Play edition: no Software update. */
    val play: Boolean

    /**
     * A stable release (built from main, not a preview or a debug build): Settings › System leaves out the design rows
     * (Trung, 21 Dec 2026: "hide the design rows in stable builds").
     */
    val stableBuild: Boolean get() = false

    /** The box shows the time in 24 hours (its own setting). */
    val h24: Boolean get() = false

    /** Android's list of the music and photos on the box and its USB drives (pick E4); null where there is none. */
    val boxFiles: com.prismtv.core.files.BoxFiles? get() = null

    /**
     * Asks Android for leave to read the box's music ([music]) or its photos (its own question on the screen, once);
     * [done] hears, on the main thread, whether it was given.
     */
    fun askFiles(music: Boolean, done: (Boolean) -> Unit) = done(false)

    /** Something Prism TV got over, written down for Settings › Help › Share the log (the last one kept). */
    fun noteTrouble(e: Throwable) = Unit

    /** A line for the box's log (Share the log carries it): never a link, a key or a name. */
    fun logLine(line: String) = Unit

    /** Diagnostics' smoothness line (frames skipped as the focus moves, the screen's refresh rate); null when unknown. */
    fun smoothness(): String? = null

    /** This app's own lines in the box's log (Android lets an app read only its own); blocking. Null when unreadable. */
    fun appLog(): String? = null

    /** The crash of the run before (its kinds and places, no messages), once; null when there was none. */
    fun takeCrash(): String? = null

    /** The crash and the trouble got over that were written down last (for the shared log). */
    fun keptNotes(): String = ""

    /**
     * The box's own file picker for a text file (Accounts › Import keys from a file): [answer] gets its text, or null
     * when none was chosen or it could not be read. False when the box has no picker (many Android TV boxes don't).
     */
    fun pickTextFile(answer: (String?) -> Unit): Boolean = false

    /** The version installed (Settings › System › Check for updates shows it). */
    val versionName: String

    /** The box's own language ("vi", "pt-BR"): Prism TV's with Language on Automatic. */
    val deviceLanguage: String get() = "en"

    /**
     * Looks for a newer Prism TV (GitHub edition); the answer comes back through [AppGraph.updateFound]. False when it
     * does not look: the Play edition, or [automatic] on a test emulator (an offer would cover CI's pictures).
     */
    fun checkForUpdate(automatic: Boolean = false): Boolean

    /** Installs the update just offered. */
    fun installUpdate()

    /** Leaves Prism TV (to the box's home). */
    fun leave()

    /** The box's video player (none in tests: nothing plays). */
    val engine: Engine? get() = null

    /** What this box and its TV can do (Settings › Playback adapts to it; the player's Auto choices follow it). */
    val caps: BoxCaps get() = BoxCaps()

    /** [caps] read again now (Check this TV and box: the TV may have come or gone since). */
    fun capsNow(): BoxCaps = caps

    /**
     * Match frame rate and Match resolution: asks the TV for the mode that suits the video ([rate] says when, [size]
     * whether its resolution too); null as a video stops, when the mode goes back if the settings say so. True: the
     * TV is switching.
     */
    fun screenFor(shape: Engine.Shape?, rate: RateMatch, size: Boolean): Boolean = false

    /** Whether [screenFor] would ask the TV for another mode for [shape]; nothing is asked. */
    fun screenWould(shape: Engine.Shape, rate: RateMatch, size: Boolean): Boolean = false

    /**
     * After [screenFor] asked the TV for a mode: waits, at most [ms], until the box says the TV is on it. True when it
     * did (false: no answer in time, or nothing asked).
     */
    suspend fun screenShown(ms: Long): Boolean = false

    /** A YouTube video in the box's YouTube app (trailers from YouTube). False when no app takes it. */
    fun openYoutube(key: String): Boolean = false

    /** The app's id (YouTube's player inside Prism TV names it as its address). */
    val appId: String get() = "com.prismtv.tv"

    /** Home's trailer player (none in tests: nothing starts). */
    val trailerVideo: com.prismtv.tv.home.TrailerVideo get() = com.prismtv.tv.home.NoTrailerVideo

    /** The Live TV guide's small preview player (none in tests: nothing starts). */
    val previewVideo: com.prismtv.tv.home.TrailerVideo get() = com.prismtv.tv.home.NoTrailerVideo

    /** The box's music player (plays on with the screen elsewhere; none in tests). */
    val musicEngine: com.prismtv.core.music.MusicEngine? get() = null

    /** What translates lyrics on the box (none in tests, or in a build without its library). */
    val lyricsEngine: com.prismtv.core.music.LyricsEngine? get() = null

    /** Where its models are kept (in no backup), and where they come from (Prism TV's own releases). */
    val lyricsModels: java.io.File? get() = null
    val lyricsModelsAddress: String get() = ""

    /** Where the side keyboard keeps what it learns (its own file on the box, in no backup; in memory in tests). */
    val keyboardStore: com.prismtv.core.keyboard.WordPredictor.Store get() = com.prismtv.core.keyboard.WordPredictor.MemoryStore()

    /**
     * Voice typing for the side keyboard's microphone (Android's speech recogniser, through the remote's microphone):
     * on (true) or off; what is heard goes to [heard]. Without one it says so.
     */
    fun dictate(on: Boolean, heard: (com.prismtv.tv.keyboard.Heard) -> Unit) {
        if (on) heard(com.prismtv.tv.keyboard.Heard.Failed("Voice typing isn’t available on this box."))
    }

    /** Plays an interface sound (Prism TV Originals) at [volume] (0..1). None in tests. */
    fun sound(cue: com.prismtv.core.sound.Cue, volume: Float) = Unit

    /** Plays the start-up piece [file] (res/raw) at [volume], once. */
    fun hello(file: String, volume: Float) = Unit

    /** Stops the start-up piece (a film, a trailer or music begins). */
    fun stopHello() = Unit

    /**
     * Hands Continue Watching, Next Episodes and Recommended to Android TV (Watch Next and Prism TV's channel), which
     * the launcher's widgets and Spotlight read. Blocking: called off the main thread.
     */
    fun publishCards(cards: LauncherCards) = Unit

    /** The box's address on its home network (Wi-Fi or Ethernet), for the phone app; null when it has none. */
    fun homeAddress(): java.net.InetAddress? = null

    /**
     * The box's volume from the phone's remote (Prism TV on the phone): 1 up, -1 down, 0 mute or unmute, as the remote's
     * own volume keys (a box that passes its volume to the TV or the amplifier over HDMI-CEC does so here too). False
     * where it can't.
     */
    fun volume(step: Int): Boolean = false

    /** The box's sound is muted, or its volume at nothing: subtitles come on by themselves. Asked twice a second. */
    fun soundOff(): Boolean = false

    /** Where your own font files are kept (the app's own folder on the box); null where there is none (tests). */
    val fontsDir: java.io.File? get() = null

    /** Where Watch here keeps a film's pieces while the phone plays it (the app's cache folder); null keeps them in memory. */
    val watchDir: java.io.File? get() = null

    /**
     * Keeps Prism TV running behind other apps and the screensaver while the phone app is on (a foreground service, so
     * Android doesn't close it to free memory and the phone's link keeps answering). Started while Prism TV is shown.
     */
    fun phoneBehind(on: Boolean) = Unit

    /**
     * Brings Prism TV forward for the phone (its screensaver ended): through Prism TV Launcher where it can (Android
     * lets an app behind others open a screen only that way), else by asking Android. False when neither could.
     */
    fun comeForward(): Boolean = false

    /** Prism TV Launcher is installed with the link that brings Prism TV forward. */
    val launcherLink: Boolean get() = false

    /** Storage free where the disk cache lives (MB), null when unknown. */
    fun freeStorageMb(): Long? = null

    /** The box's connection to the router (wired, or Wi-Fi with its band, link speed and signal), null when unknown. */
    fun link(): com.prismtv.core.play.CapsCheck.Link? = null

    /**
     * Draw in [drawWith] from now on (OwnFonts.INTER, SYSTEM or OWN: the files in [fontsDir]); [stamp] changes when
     * those files do.
     */
    fun useFont(drawWith: String, stamp: Int) = Unit

    /** The main thread, for the phone app's actions on the TV (tests: the caller's own). */
    val main: kotlin.coroutines.CoroutineContext get() = kotlinx.coroutines.Dispatchers.Unconfined

    /**
     * The box's own screensaver time in minutes (Android TV's "Start screensaver after"), or null when it has none or
     * it never starts. The music screensaver opens after it while music plays.
     */
    fun screensaverMinutes(): Int? = null

    /** Keeps the screen on (no screensaver, no sleep) while music plays on Prism TV's screen, or lets it go. */
    fun keepAwake(on: Boolean) = Unit

    /** The box's profiles (null in tests: kept in memory, a switch only noted). */
    val profiles: com.prismtv.tv.profiles.ProfileHost? get() = null
}

/** What the launcher's widgets and Spotlight show from Prism TV. */
data class LauncherCards(val continuing: List<Title>, val next: List<Title>, val recommended: List<Title>)

/** The box's way to the web: requests, and where answers are kept. */
class Web(val http: Http, val cache: Cache)

/** No web (tests without one): every request answers nothing. */
private object NoWeb : Http {
    override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
}

/** A newer version, waiting for a yes. */
data class UpdateOffer(val versionName: String, val notes: String, val versionCode: Int = 0) {
    /**
     * What's new as the pop-up shows it: whole changes ("; " between them in update.json), each on its own line, as
     * many as fit in about [budget] letters, the first one shortened at a word if it alone is longer. On his AM9 Pro
     * (21 Dec 2026) six long changes ran past the pop-up's lines and cut off mid-word.
     */
    fun shortNotes(budget: Int = NOTES_BUDGET): String {
        val items = notes.split("; ", "\n").map { it.trim().removeSuffix(";").trim() }.filter { it.isNotEmpty() }
        val kept = mutableListOf<String>()
        var used = 0
        for (item in items) {
            val line = if (kept.isEmpty() && item.length > budget) shorten(item, budget) else item
            if (kept.isNotEmpty() && used + line.length > budget) break
            kept += line
            used += line.length
        }
        return kept.joinToString("\n")
    }

    private fun shorten(text: String, max: Int): String {
        val cut = text.take(max - 1)
        val atWord = cut.lastIndexOf(' ').takeIf { it > max / 2 } ?: cut.length
        return cut.take(atWord).trimEnd(' ', ',', ';', ':') + "…"
    }

    companion object {
        /** The pop-up's buttons, in order (Back is the second). */
        val WORDS = listOf("Install now", "Not now")

        /** About four of the pop-up's lines of notes (318 dp wide, 12 sp). */
        const val NOTES_BUDGET = 190
    }
}

/**
 * Prism TV's parts, made once for the app's life: the settings, the look, and one small model per screen. Keys come
 * in through [onKey]; each screen's model decides what a key does. Nothing here draws.
 */
class AppGraph(
    val store: SettingsStore,
    val platform: Platform,
    minutesNow: () -> Int = { LocalTime.now().let { it.hour * 60 + it.minute } },
    private val clockMs: () -> Long = System::currentTimeMillis,
    /** Null (tests): Home shows the made-up titles. */
    web: Web? = null,
    /** Runs work off the main thread and comes back to it (the activity's scope; tests run it at once). */
    private val background: (suspend () -> Unit) -> Unit = { f -> kotlinx.coroutines.runBlocking { f() } },
    /** Waits (a sign-in's looks every few seconds); tests do not wait. */
    private val pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    /** Nuvio's own public key, when one is built in (empty: only a self-hosted Nuvio server can be used). */
    nuvioKey: String = "",
    /** Check this TV and box's speed test (tests: none). */
    private val measureNet: () -> com.prismtv.core.play.CapsCheck.Net? = { com.prismtv.core.play.CapsCheck.measure() },
) {
    val looks = LooksModel(store, minutesNow)
    val motion = FocusMotion()

    var screen by mutableStateOf(Screen.HOME)
        private set

    /** A short line at the bottom of the screen (something not built yet, an update check's answer). */
    var notice by mutableStateOf<String?>(null)
        private set
    var noticeTick by mutableIntStateOf(0)
        private set

    /** A newer version found by Software update, waiting for OK (install) or Back (not now). */
    var offer by mutableStateOf<UpdateOffer?>(null)

    /** The update pop-up's button in focus (0 Install now, 1 Not now). */
    var offerAt by mutableIntStateOf(0)
        private set

    /** What Check for updates shows on its right after a look: checking, up to date, a version ready, or no answer. */
    var updateStatus by mutableStateOf<String?>(null)
        private set

    /** The newer version last found (Check for updates offers it again without looking). */
    private var found: UpdateOffer? = null

    /** A newer version found by the automatic look, waiting for a quiet moment on Home. */
    private var waiting: UpdateOffer? = null

    /** The look in progress is the automatic one (it says nothing unless it finds something). */
    private var automatic = false
    private var lastAutoCheck = Long.MIN_VALUE

    val settings = SettingsModel(
        store,
        runAction = ::runAction,
        close = { screen = Screen.HOME },
        hiddenRows = (if (platform.play) setOf(AndroidCatalogue.SOFTWARE_UPDATE, AndroidCatalogue.UPDATE_AUTO, AndroidCatalogue.UPDATE_PREVIEWS) else emptySet()) +
            (if (platform.stableBuild) AndroidCatalogue.DESIGN_ROWS else emptySet()),
        actionValue = {
            when (it) {
                AndroidCatalogue.SOFTWARE_UPDATE -> updateStatus ?: "Version ${platform.versionName}"
                AndroidCatalogue.DISPLAY_CAPS -> platform.caps.shortHdr()
                AndroidCatalogue.WEATHER_PLACE -> weatherChoiceWords()
                else -> null
            }
        },
        caps = { platform.caps.withTvDolby(store[com.prismtv.core.play.TvDolby.ID]).answer(it) },
        type = { keyboard.open(it) },
    )

    /**
     * TMDb with the key of the profile in use (each person adds their own in Settings › Accounts; Trung, 9 Dec 2026:
     * never one built into the app, and each profile its own). Until profiles come, the one profile's.
     */
    /** The web's kept answers (Settings › System › Clear cache empties them). */
    private val webCache: com.prismtv.core.net.Cache? = web?.cache

    val tmdb: Tmdb? = web?.let { Tmdb(it.http, ::tmdbKey, it.cache) }
    private val browse: Browse? = tmdb?.let { t ->
        Browse(t).also { b -> web?.let { w -> b.omdb = com.prismtv.core.browse.Omdb(w.http, w.cache, { store[com.prismtv.core.browse.Omdb.SETTING] }) } }
    }
    private val tmdbFeed: TmdbFeed? = browse?.let { TmdbFeed(it) { id -> store[id] } }

    /** Debug builds (CI's pictures, `prism.sample`): the made-up titles whatever the key. */
    var sampleTitles = false
        set(value) {
            if (field == value) return
            field = value
            home.reload()
            alertsTick()
        }

    fun tmdbKey(): TmdbKey = TmdbKey(store[AndroidCatalogue.TMDB_KEY], store[AndroidCatalogue.TMDB_TOKEN]).normal()

    init {
        SampleFeed.layoutText = { store[HomeLayout.ID] }
    }

    private fun baseFeed(): Feed = if (sampleTitles) SampleFeed else tmdbFeed ?: SampleFeed

    /** A title's age rating for a restricted profile: its own, else looked up once from its details and kept. */
    private val certs by lazy { TitleCerts(web?.cache ?: com.prismtv.core.net.MemoryCache(), ::certOf, clockMs) }

    /** A film's or a show's age rating from TMDb's small answers (not the whole page's details); the made-up titles' own. */
    private suspend fun certOf(kind: Kind, id: Int): String? {
        val t = tmdb
        if (sampleTitles || t == null) return SampleFeed.details(Title(kind, id, "")).cert
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (kind == Kind.MOVIE) t.get("/movie/$id/release_dates", ttlMs = 30L * 86_400_000)?.let {
                com.prismtv.core.browse.Titles.certMovie(kotlinx.serialization.json.JsonObject(mapOf("release_dates" to it)))
            } else t.get("/tv/$id/content_ratings", ttlMs = 30L * 86_400_000)?.let {
                com.prismtv.core.browse.Titles.certTv(kotlinx.serialization.json.JsonObject(mapOf("content_ratings" to it)))
            }
        }
    }
    private val siftedSample by lazy { RestrictedFeed(SampleFeed, { lock.limits }, certs) }
    private val siftedTmdb by lazy { tmdbFeed?.let { RestrictedFeed(it, { lock.limits }, certs) } }

    /** Home's titles, sifted for this profile's restrictions (as they are when it has none). */
    private fun feed(): Feed = if (sampleTitles) siftedSample else siftedTmdb ?: siftedSample

    /** What Home's titles depend on: when it changes, Home loads them again. */
    private fun feedStamp(): String =
        (listOf(AndroidCatalogue.TMDB_KEY, AndroidCatalogue.TMDB_TOKEN) + FEED_SETTINGS).joinToString("|") { store[it] } + "|" + tmdb?.show.orEmpty()
    private var lastFeedStamp = ""

    val home = HomeModel(
        store,
        motion,
        openSettings = { openSettings() },
        // Back on the bar and OK on the right capsule: Prism TV's own Control Centre, over Home (Trung, 9 Dec 2026:
        // "it should open within the app", not the launcher's)
        back = { openControlCentre() },
        // beside the side menu, Up from the top of the content: the Control Centre on the profile's ring (9241)
        up = { openControlCentre(com.prismtv.tv.cc.CcItem.PROFILE) },
        capsule = { openControlCentre() },
        say = ::show,
        feed = ::feed,
        openTitle = { openTitle(it) },
        openSearch = { openSearch() },
        openPage = ::openPage,
        playCard = ::playCard,
        playSpot = { playSpot(it) },
        watchedFilms = { watchData.watched().movies.values.mapNotNull { it.first.ids["tmdb"]?.toIntOrNull() }.toSet() },
        hubHidden = { lock.limits.hubHidden(it) },
        // MORE on the Spotlight's cut synopsis: all of it over the dimmed screen (the add-on's fulltext)
        fullText = { t -> fullText = com.prismtv.tv.home.FullText(t.title, t.meta, t.plot) },
    )

    /** Search, from the bar's last tab. Back returns to Home. */
    val search: com.prismtv.tv.search.SearchModel = com.prismtv.tv.search.SearchModel(
        motion, feed = ::feed, openTitle = { openTitle(it) }, close = { closeSearch() },
        openResults = { text, found ->
            leaving()
            folder.openResults(text, found)
            screen = Screen.FOLDER
        },
        predictor = { predictorNow() },
        dictate = { on -> platform.dictate(on) { h -> background { search.side.heard(h) } } },
        recentSearches = { recentSearches },
    )

    /**
     * Recent searches, each search its own list (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Search history
     * somewhere for everywhere search is"), in the profile's settings.
     */
    val recentSearches: com.prismtv.core.keyboard.RecentSearches by lazy {
        com.prismtv.core.keyboard.RecentSearches(com.prismtv.core.accounts.Keep({ store[it] }, { id, v -> store[id] = v }))
    }

    /**
     * The keyboard's language (Settings › Keyboard › Keyboard language, Trung's pick A7 of 1 Jan 2027: the launcher's
     * five): the one chosen, or the menus' language where the keyboard has it, else English.
     */
    fun keyboardLanguage(): com.prismtv.core.keyboard.KeyboardLanguage =
        com.prismtv.core.keyboard.KeyboardLanguage.chosen(store[com.prismtv.core.keyboard.KeyboardLanguage.SETTING], wordsIn.code)

    /** The side keyboard's word lists (the launcher's) in the keyboard's language, read when Search first opens. */
    @Volatile private var wordPredictor: com.prismtv.core.keyboard.WordPredictor? = null
    private var readingWords: com.prismtv.core.keyboard.KeyboardLanguage? = null

    /** The lists of the language typed in now; null while they are read (one language is kept, a few MB). */
    private fun predictorNow(): com.prismtv.core.keyboard.WordPredictor? = wordPredictor?.takeIf { it.language == keyboardLanguage() }

    private fun readWords() {
        val language = keyboardLanguage()
        if (wordPredictor?.language == language || readingWords == language) return
        readingWords = language
        background {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.prismtv.core.keyboard.WordPredictor.bundled(platform.keyboardStore, language) }.getOrNull() }
            if (readingWords == language) readingWords = null
            if (p != null && language == keyboardLanguage()) {
                wordPredictor = p
                search.side.listsReady()
                keyboard.side.listsReady()
            }
        }
    }

    private fun closeSearch() {
        if (search.side.listening) platform.dictate(false) {}
        screen = Screen.HOME
    }

    /**
     * OK on a bar tab that is a page, not rows: Upcoming opens its calendar. The hubs not built yet in the app say so.
     * False for a tab with rows.
     */
    private fun openPage(id: String): Boolean = if (!lock.page(id)) true else when (id) {
        "upcoming" -> {
            openUpcoming()
            true
        }
        "music" -> {
            music.open()
            if (!sampleMusic) askFilesOnce(music = true) { if (screen == Screen.MUSIC) music.page.reload() }
            true
        }
        "servers" -> {
            // rows like the other hubs; with no server signed in there are none, so say where they come from
            if (!mediaServers.signedIn() && !sampleTitles) show("Sign in to Plex, Jellyfin or Emby in Settings › Accounts to see your servers here.")
            false
        }
        "iptv" -> {
            openLive()
            true
        }
        "photos" -> {
            openPhotos()
            true
        }
        else -> false
    }

    fun openSearch() {
        if (!lock.page("search")) return
        // Settings › Appearance › Keyboard in Search: ABC (the side keyboard) unless Android's keyboard is chosen
        search.sideMode = store[SIDE_KEYBOARD] != "qwerty"
        if (search.sideMode) readWords()
        search.open(autoCorrect = store[AUTO_CORRECT] != "false", predictive = store[PREDICTIVE] != "false", online = store[SUGGEST] != "false")
        screen = Screen.SEARCH
    }

    /** A title's page, over Home, Search or a browse page. */
    val title: TitleModel = TitleModel(
        motion, say = ::show, feed = ::feed, close = ::browseBack, openPerson = { openTitle(it) }, play = { p, list -> play(p, list) },
        watchParty = { party.start() },
        actions = titleActions(),
        trailer = { playTrailer(it) },
        setting = { store[it] },
        // Left / Right on a card stage: Home's row moves one card along under it
        swipe = { way -> stageSwipe(way) },
        fullText = { t -> fullText = com.prismtv.tv.home.FullText(t.title, t.meta, t.plot) },
        findExtras = ::extrasOf,
        playExtra = ::playExtra,
    )

    /** The Upcoming calendar (the bar's Upcoming tab): Back returns to Home, Back from a title's page to the calendar. */
    val upcoming = com.prismtv.tv.upcoming.UpcomingModel(
        motion,
        gather = { upcomingCards() },
        openTitle = { openTitle(it) },
        dayList = { heading, rows -> pop.show(rows.map { (words, run) -> PopRow.of(words, run) }, heading = heading, wide = true) },
        close = { screen = Screen.HOME },
        background = background,
    )

    /** Edit Home (Settings › Home › Edit Home rows): Back returns to Settings. */
    val editHome = com.prismtv.tv.edit.EditHomeModel(
        store, motion,
        menu = { rows, heading, at -> pop.show(rows, heading = heading, at = at) },
        changed = { settingsChanged() },
        close = { screen = Screen.SETTINGS },
        choices = { collections ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val s = if (sampleTitles) null else sourceRows
                when {
                    s == null -> if (sampleTitles) SampleFeed.rowChoices(collections) else emptyList()
                    collections -> s.collectionChoices()
                    else -> s.catalogChoices()
                }
            }
        },
        background = background,
        notice = { show(it) },
        builder = com.prismtv.tv.edit.RowBuilder(
            menu = { rows, heading, at -> pop.show(rows, heading = heading, at = at) },
            ask = { keyboard.open(it) },
            background = background,
            notice = { show(it) },
            finder = { rowFinder },
        ),
        ask = { keyboard.open(it) },
        // Add a Row's preview: the row's first titles (made-up ones in the pictures)
        preview = { spec ->
            if (sampleTitles) (0 until 6).map { SampleFeed.title(it + spec.uid.hashCode().mod(8)) }
            else tmdbFeed?.let { f -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { f.row(spec) } }
        },
    )

    /** Make Your Own's questions to TMDb (genres, services, people, studios) and the lists' names. */
    private val rowFinder: com.prismtv.tv.edit.RowFinder = object : com.prismtv.tv.edit.RowFinder {
        override fun genres(kind: Kind) =
            tmdb?.genres(kind)?.mapNotNull { g -> g["id"].int?.let { it to g["name"].str } }.orEmpty()
        override fun providers(kind: Kind) =
            tmdb?.providers(kind)?.mapNotNull { p -> p["provider_id"].int?.let { it to p["provider_name"].str } }.orEmpty()
        override fun people(text: String) = sourceRows?.findPeople(text).orEmpty()
        override fun studios(text: String) = sourceRows?.findStudios(text).orEmpty()
        override fun listName(url: String) = sourceRows?.listName(url).orEmpty()
    }

    fun openEditBar() {
        lock.unlockThen {
            editHome.openBar()
            screen = Screen.EDIT_HOME
        }
    }

    fun openEditHome(hub: String? = null) {
        lock.unlockThen {
            editHome.open(hub)
            screen = Screen.EDIT_HOME
        }
    }

    fun openUpcoming() {
        if (!lock.page("upcoming")) return
        trail.clear()
        browseFrom = Screen.HOME
        upcoming.open()
        screen = Screen.UPCOMING
    }

    // ------------------------------------------------------------------------------------------------ live TV

    /** Live TV's sources and guides (the add-on's iptv.py): kept copies first, read on the IO threads. */
    private val liveTv = com.prismtv.core.live.LiveTv(
        web?.http ?: NoWeb, web?.cache ?: com.prismtv.core.net.MemoryCache(), { store[it] }, addons = { liveAddons() }, clock = clockMs,
    )

    /** Debug builds (CI's pictures, `prism.action live`): made-up channels and programmes instead of your sources. */
    var sampleLive = false

    /**
     * Your add-ons, their manifests read (once while the app runs), for their live catalogues: every add-on, those
     * switched off for sources too (the add-on's addon_links() without a purpose).
     */
    private fun liveAddons(): List<Addon> = runCatching { addonLinks.forRows().map { it.first } }.getOrDefault(emptyList()).distinct().mapNotNull { link ->
        synchronized(manifests) { manifests[link] }
            ?: runCatching { Addon.load(http, link) }.getOrNull()?.also { synchronized(manifests) { manifests[link] = it } }
    }

    /** The Live TV page (the bar's IPTV tab): Back returns to Home. */
    val live = com.prismtv.tv.live.LiveModel(
        motion,
        loadChannels = {
            if (sampleLive) com.prismtv.core.live.SampleLive.channels()
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.channels() }
        },
        loadGuide = {
            if (sampleLive) com.prismtv.core.live.SampleLive.guide(clockMs() / 1000)
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.guide() }
        },
        why = { if (sampleLive) "" else liveTv.addonReport },
        setting = { store[it] },
        put = { k, v -> store[k] = v },
        play = { ch, now -> playLive(ch, now) },
        menu = { rows, heading -> pop.show(rows, heading = heading) },
        type = { keyboard.open(it) },
        say = ::show,
        addSources = { liveSourcesMenu() },
        close = { screen = Screen.HOME },
        sport = { openSport() },
        series = object : com.prismtv.tv.live.LiveSeries {
            override suspend fun categories() =
                if (sampleLive) com.prismtv.core.live.SampleSeries.categories()
                else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.seriesCategories() }

            override suspend fun shows(cat: com.prismtv.core.live.SeriesCategory) =
                if (sampleLive) com.prismtv.core.live.SampleSeries.shows(cat)
                else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.seriesShows(cat) }

            override suspend fun episodes(show: com.prismtv.core.live.SeriesShow) =
                if (sampleLive) com.prismtv.core.live.SampleSeries.episodes(show)
                else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.seriesEpisodes(show) }

            override fun openTitle(show: com.prismtv.core.live.SeriesShow, otherwise: () -> Unit) = openSeriesTitle(show, otherwise)

            override fun play(show: com.prismtv.core.live.SeriesShow, episode: com.prismtv.core.live.SeriesEpisode) = playSeriesEpisode(show, episode)
        },
        background = background,
        clock = clockMs,
    )

    /** The guide's small preview of the channel rested on (Settings › Media › Live TV › Channel preview). */
    val livePreview = com.prismtv.tv.live.LivePreview(
        platform.previewVideo,
        streams = { ch ->
            if (sampleLive) emptyList()
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { liveTv.streams(ch).map { it.url to it.headers } }
        },
        clock = clockMs,
        background = background,
    )

    /**
     * Four times a second: the preview starts after five seconds on a channel of the guide's list, with the guide in
     * front and nothing else playing (livepreview.wanted: never in Lite mode); it ends as the guide is left.
     */
    fun liveTick() {
        if (screen != Screen.LIVE && screen != Screen.PLAYER) {
            if (livePreview.state != com.prismtv.tv.live.LivePreview.State.NONE || livePreview.playing != null) livePreview.leave()
            return
        }
        val front = screen == Screen.LIVE && !pop.isOpen && !keyboard.isOpen && !musicSaver.open && offer == null
        val onList = live.mode == com.prismtv.tv.live.LiveModel.Mode.LIVE &&
            (live.area == com.prismtv.tv.live.LiveModel.Area.CHANNELS || live.area == com.prismtv.tv.live.LiveModel.Area.SCHEDULE)
        val wanted = store["live_preview"] != "false" && store["lite_mode"] != "true"
        val busy = player.item != null || music.player.playing || music.player.loading
        livePreview.tick(if (front && onList) live.rows.getOrNull(live.chanAt) else null, wanted && !busy)
    }

    /** Four times a second while Prism TV is on the screen: the trailers, the music screensaver, the guide's preview. */
    fun fastTick() {
        trailerTick()
        saverTick()
        liveTick()
        if (screen == Screen.SPORT) sport.tick()
    }

    /** The guide's Sport page (its rail's Sports button): scores from ESPN, channels from your own guide. */
    val sport = com.prismtv.tv.live.SportModel(
        motion,
        loadGames = { day ->
            val zone = java.time.ZoneId.systemDefault()
            if (sampleLive) com.prismtv.core.live.SampleSport.games(day, zone, java.time.Instant.ofEpochMilli(clockMs()).atZone(zone).toLocalDate())
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.prismtv.core.live.Sport.games(web?.http ?: NoWeb, web?.cache ?: sportCache, day, zone, clockMs())
            }
        },
        guideRows = {
            val now = clockMs() / 1000
            live.channels.map { ch -> live.guide.nowNext(ch.tvgId, now).let { (on, next) -> com.prismtv.core.live.GuideRow(ch, on, next) } }
        },
        play = { ch, now -> playLive(ch, now) },
        menu = { rows, heading -> pop.show(rows, heading = heading, wide = true) },
        say = ::show,
        close = { screen = Screen.LIVE },
        background = background,
        today = { java.time.Instant.ofEpochMilli(clockMs()).atZone(java.time.ZoneId.systemDefault()).toLocalDate() },
        clock = clockMs,
    )

    private val sportCache by lazy { com.prismtv.core.net.MemoryCache() }

    fun openSport() {
        if (!lock.page("sports")) return
        livePreview.leave()
        sport.open()
        screen = Screen.SPORT
    }

    /** Debug builds (CI's pictures): the Sport page with made-up games, over the made-up channels. */
    fun openSampleSport() {
        openSampleLive()
        openSport()
    }

    fun openLive() {
        if (!lock.page("iptv")) return
        trail.clear()
        live.open()
        screen = Screen.LIVE
    }

    /** Debug builds (CI's pictures): the Live TV page with made-up channels. */
    fun openSampleLive() {
        sampleLive = true
        openLive()
    }

    private var liveAsk = 0

    /** A channel played since Home's rows were last made: Channels Watched Lately is made again as the player closes. */
    private var liveRowStale = false

    /**
     * Home's Channels Watched Lately (the add-on's live_recent; Trung's pick E17 of 1 Jan 2027): the Live TV page's
     * Recently Watched, newest first. What is on now and next only when the Live TV page has read the guides already
     * (reading every guide again for one row would cost the Shield's memory each time Home loads).
     */
    private fun liveRecentRow(id: String): List<Title>? {
        if (id != com.prismtv.core.browse.Rows.LIVE_RECENT) return null
        val ids = com.prismtv.core.live.LiveTv.ids(store[com.prismtv.core.live.LiveTv.RECENT])
        if (ids.isEmpty()) return emptyList()
        val channels = live.channels.ifEmpty { runCatching { liveTv.channels() }.getOrDefault(emptyList()) }
        return com.prismtv.core.live.LiveRows.recent(channels, live.guide.takeUnless { it.isEmpty }, ids, clockMs() / 1000)
    }

    /** OK on a card of Channels Watched Lately: the channel plays, and the player closes back to where it was. */
    private fun playChannel(t: Title) {
        val from = screen
        background {
            val ch = live.channels.firstOrNull { it.id == t.channel }
                ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { liveTv.channels() }.getOrDefault(emptyList()) }
                    .firstOrNull { it.id == t.channel }
            if (ch == null) {
                show("${t.title} isn’t in your Live TV sources any more.")
                return@background
            }
            // moved on while the sources were read: nothing starts behind their back
            if (screen != from) return@background
            leaving()
            playLive(ch, t.subtitle.substringBefore("  ·  ").takeIf { it.startsWith("Now: ") }?.removePrefix("Now: ").orEmpty(), from)
        }
    }

    /**
     * A channel chosen on the Live TV page: played in Prism TV's player as a live channel (nothing kept, nobody told;
     * the add-on's iptv.play). An add-on's channel asks for its streams first, and they are tried in turn.
     */
    private fun playLive(ch: com.prismtv.core.live.Channel, now: String, from: Screen = Screen.LIVE) {
        // the small preview ends first (one player at a time)
        livePreview.stop()
        val item = PlayItem(
            Title(Kind.MOVIE, title = ch.name, plot = ch.description, landscape = ch.art, fanart = ch.art, logo = ch.logo),
            episodeName = now, still = ch.art, live = true,
        )
        val ask = ++liveAsk
        playerFrom = from
        quietForVideo()
        if (sampleLive) {
            show("Made-up channels have nothing to play.")
            return
        }
        player.finding(item, "Starting…")
        screen = Screen.PLAYER
        background {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { liveTv.streams(ch) }.getOrDefault(emptyList()) }
            if (ask != liveAsk || screen != Screen.PLAYER || player.item != item || player.source != null) return@background
            val list = found.filter { it.url.isNotEmpty() }.mapIndexed { i, s -> Sources.describe(s, i) }
            if (list.isEmpty()) {
                player.stopAndClose(keepPlace = false)
                show("Nothing to play on ${ch.name} right now.")
                return@background
            }
            live.remember(ch)
            // Home's Channels Watched Lately has it first once the player closes
            liveRowStale = true
            startPlaying(item, list, 0, fallBack = true, from = from)
        }
    }

    /**
     * A series of the guide's Series page with an IMDb or TMDb id: its own title page (seasons, sources, trailers);
     * [otherwise] when TMDb doesn't know it (or there is no TMDb key).
     */
    private fun openSeriesTitle(show: com.prismtv.core.live.SeriesShow, otherwise: () -> Unit) {
        val b = browse
        if (b == null) {
            otherwise()
            return
        }
        background {
            val page = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val found = if (show.id.startsWith("tmdb:")) show.id.substringAfter(':').substringBefore(':').toIntOrNull()?.let { Kind.TV to it }
                    else tmdb?.findImdb(show.id.substringBefore(':'))
                    found?.let { (kind, id) -> b.details(kind, id) }
                }.getOrNull()
            }
            if (screen != Screen.LIVE) return@background
            if (page == null) otherwise() else openTitle(page)
        }
    }

    /**
     * An episode of an add-on's series (the add-on's iptv.play_episode): the streams of its own add-on, else of the
     * others that answer for its id, best first, tried in turn. Nothing is kept or sent: it has no TMDb id.
     */
    private fun playSeriesEpisode(show: com.prismtv.core.live.SeriesShow, ep: com.prismtv.core.live.SeriesEpisode) {
        livePreview.stop()
        val item = PlayItem(
            Title(Kind.TV, title = show.name, plot = ep.plot.ifEmpty { show.description }, poster = show.poster, fanart = show.art, landscape = show.art, logo = show.logo),
            season = ep.season, episode = ep.episode, episodeName = ep.title, still = ep.thumb, untracked = true, episodePlot = ep.plot,
        )
        val ask = ++liveAsk
        playerFrom = Screen.LIVE
        quietForVideo()
        if (sampleLive) {
            show("Made-up series have nothing to play.")
            return
        }
        player.finding(item, "Finding a stream…")
        screen = Screen.PLAYER
        background {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { liveTv.episodeStreams(show, ep) }.getOrDefault(emptyList()) }
            if (ask != liveAsk || screen != Screen.PLAYER || player.item != item || player.source != null) return@background
            val list = Sources.arrange(found.filter { it.url.isNotEmpty() }.mapIndexed { i, s -> Sources.describe(s, i) })
            if (list.isEmpty()) {
                player.stopAndClose(keepPlace = false)
                show("No stream for this episode")
                return@background
            }
            startPlaying(item, list, 0, fallBack = switchesSources(), from = Screen.LIVE)
        }
    }

    /**
     * Settings › Media › Live TV sources… and the Live TV page's Add sources (the add-on's iptv.sources_menu): a
     * switch per kind of source, each playlist and programme-guide link by its host with Remove, a row to add
     * another, and the Xtream login. Only a link's host is ever shown.
     */
    fun liveSourcesMenu(at: Int = 0) {
        if (!lock.unlocked) return lock.unlockThen { liveSourcesMenu(at) }
        val rows = ArrayList<PopRow>()
        val kinds = listOf(
            Triple(com.prismtv.core.live.LiveTv.LIVE_ADDONS, "My add-ons", liveAddonLinksSet()),
            Triple(com.prismtv.core.live.LiveTv.LIVE_M3U, "M3U links", com.prismtv.core.live.Channels.links(store[com.prismtv.core.live.LiveTv.M3U_LINKS]).isNotEmpty()),
            Triple(com.prismtv.core.live.LiveTv.LIVE_XTREAM, "Xtream login", store[com.prismtv.core.live.LiveTv.XTREAM_SERVER].isNotBlank()),
        )
        for ((key, label, has) in kinds) {
            val on = store[key] != "false"
            val n = rows.size
            rows += PopRow("$label  ·  ${if (on) "On" else "Off"}" + if (has) "" else "  ·  Nothing set up yet", if (on) "check_circle" else "radio_button_unchecked") {
                store[key] = if (on) "false" else "true"
                liveChanged()
                liveSourcesMenu(n)
            }
        }
        for ((setting, word, add) in listOf(
            Triple(com.prismtv.core.live.LiveTv.M3U_LINKS, "M3U", "Add an M3U link…"),
            Triple(com.prismtv.core.live.LiveTv.GUIDE_LINKS, "Programme guide", "Add a programme guide (XMLTV) link…"),
        )) {
            val links = com.prismtv.core.live.Channels.links(store[setting])
            links.forEachIndexed { i, link ->
                val host = com.prismtv.core.live.Channels.hostOf(link)
                val state = if (setting == com.prismtv.core.live.LiveTv.GUIDE_LINKS) liveTv.guideState(link) else ""
                val n = rows.size
                rows += PopRow("${i + 1}.  $word  ·  $host" + if (state.isNotEmpty()) "  ·  $state" else "", "link") {
                    // moved or removed, as every list of links (the Kodi add-on's 0.99.131)
                    pop.show(
                        com.prismtv.core.phone.LinkLists.moves(i, links.size).map { how ->
                            PopRow(how.words, MOVE_SYMBOLS[how], red = how == com.prismtv.core.phone.LinkLists.Move.REMOVE) {
                                store[setting] = com.prismtv.core.phone.LinkLists.move(store[setting], setting, i, how)
                                liveTv.forget()
                                liveChanged()
                                liveSourcesMenu((n + com.prismtv.core.phone.LinkLists.focusAfter(how, i, links.size) - i).coerceAtLeast(0))
                            }
                        },
                        heading = "$word  ·  $host",
                        back = { liveSourcesMenu(n) }, over = true,
                    )
                }
            }
            val n = rows.size
            rows += PopRow(add, "add_circle") {
                keyboard.open(com.prismtv.tv.keyboard.TextAsk(add.removeSuffix("…")) { typed ->
                    val text = typed.trim()
                    val new = text.split(Regex("\\s+")).filter { it.startsWith("http") }
                    val had = com.prismtv.core.live.Channels.links(store[setting])
                    if (new.isNotEmpty()) {
                        store[setting] = (had + new.filter { it !in had }).joinToString(" ")
                        show("Added  ·  ${com.prismtv.core.live.Channels.hostOf(new[0])}")
                        liveChanged()
                    } else if (text.isNotEmpty()) {
                        show("A link starts with http")
                    }
                    liveSourcesMenu(n)
                })
            }
        }
        val server = store[com.prismtv.core.live.LiveTv.XTREAM_SERVER]
        val xn = rows.size
        rows += PopRow("Xtream login…" + if (server.isNotBlank()) "  ·  ${com.prismtv.core.live.Channels.hostOf(server)}" else "", "vpn_key") { xtreamMenu(xn) }
        val n = rows.size
        rows += PopRow("Read the sources again", "refresh") {
            liveTv.forget()
            liveChanged()
            show("Reading your live TV sources again…")
            liveSourcesMenu(n)
        }
        pop.show(rows, heading = "Live TV sources", at = at, wide = true)
    }

    private fun liveAddonLinksSet(): Boolean = runCatching { addonLinks.listed().isNotEmpty() }.getOrDefault(false)

    /** The Xtream login: server, username, password (the password typed as dots, never shown). */
    private fun xtreamMenu(back: Int) {
        val fields = listOf(
            Triple(com.prismtv.core.live.LiveTv.XTREAM_SERVER, "server", "Xtream server (http://host:port)"),
            Triple(com.prismtv.core.live.LiveTv.XTREAM_USER, "username", "Xtream username"),
            Triple(com.prismtv.core.live.LiveTv.XTREAM_PASS, "password", "Xtream password"),
        )
        val rows = fields.mapIndexed { i, (key, word, title) ->
            val set = store[key].isNotBlank()
            PopRow(if (set) "Change the Xtream $word…" else "Type the Xtream $word…", "vpn_key") {
                val secret = key == com.prismtv.core.live.LiveTv.XTREAM_PASS
                keyboard.open(com.prismtv.tv.keyboard.TextAsk(title, text = if (secret) "" else store[key], secret = secret) { typed ->
                    store[key] = typed.trim()
                    liveChanged()
                    xtreamMenu(back)
                })
            }
        }.toMutableList()
        if (fields.any { store[it.first].isNotBlank() }) {
            rows += PopRow("Remove the Xtream login", com.prismtv.core.browse.MenuWords.BIN, red = true) {
                fields.forEach { store[it.first] = "" }
                liveChanged()
                liveSourcesMenu(back)
            }
        }
        pop.show(rows, heading = "Xtream login")
    }

    /** A source changed: the Live TV page reads them again (now when it is open, else when it next opens). */
    private fun liveChanged() {
        if (screen == Screen.LIVE) live.reload()
    }

    /**
     * The calendar's titles (upcoming.gather): the made-up ones in debug pictures; nothing without a TMDb key; else
     * the shows you watch and the watchlist, asked of TMDb.
     */
    private suspend fun upcomingCards(): List<com.prismtv.core.sync.UpcomingCard> {
        if (sampleTitles) return sampleUpcoming()
        val b = browse ?: return emptyList()
        if (tmdbKey().let { it.apiKey.isEmpty() && it.token.isEmpty() }) return emptyList()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.prismtv.core.diag.Busy.run("upcoming") { com.prismtv.core.sync.Upcoming(watchData, b, watchlist = { runCatching { writes.readWatchlist() }.getOrNull() ?: watchlistKeys }).gather() }
        }
    }

    private fun sampleUpcoming(): List<com.prismtv.core.sync.UpcomingCard> {
        val day = java.time.LocalDate.now()
        val airs = listOf("S2 E5", "S1 E1 · Coming Soon", "Film", "S4 E1 · New Season", "S3 E9", "Film", "S1 E3", "S2 E2", "Film", "S5 E6", "S1 E8", "S2 E1 · New Season")
        val gaps = listOf(0L, 0L, 1L, 2L, 2L, 2L, 2L, 3L, 6L, 9L, 15L, 34L)
        return com.prismtv.core.sync.UpcomingCalendar.sorted(
            gaps.mapIndexed { i, g -> com.prismtv.core.sync.UpcomingCard(SampleFeed.title(i), day.plusDays(g).toString(), airs[i]) },
        )
    }

    /** A browse page: a genre's, a streaming service's, a collection's or a person's. */
    val folder = com.prismtv.tv.folder.FolderModel(
        motion, feed = ::feed, openTitle = { openTitle(it) }, close = ::browseBack,
        // Spread out, kept per page by its name (the add-on's browse_view.json): the last 200 pages, one a line
        isSpread = { key -> key.isNotEmpty() && key in store[SPREAD_PAGES].lines() },
        keepSpread = { key, on ->
            if (key.isNotEmpty()) {
                val kept = store[SPREAD_PAGES].lines().filter { it.isNotBlank() && it != key }
                store[SPREAD_PAGES] = (if (on) kept + key else kept).takeLast(200).joinToString("\n")
            }
        },
    )

    /**
     * The pages to come back to, last first: a title's page and the browse pages open one another (a film's cast
     * opens a person, a person's film its page, and so on), and Back walks back along them to where it began.
     */
    private val trail = ArrayList<() -> Unit>()

    /** Where the trail began: Home or Search. */
    private var browseFrom = Screen.HOME

    private fun leaving() {
        when (screen) {
            Screen.TITLE -> title.keep().let { k -> trail += { title.restore(k); screen = Screen.TITLE } }
            Screen.FOLDER -> folder.keep().let { k -> trail += { folder.restore(k); screen = Screen.FOLDER } }
            Screen.UPCOMING -> trail += { screen = Screen.UPCOMING }
            // a series of the guide's Series page opens its title page: Back returns to the guide
            Screen.LIVE -> trail += { screen = Screen.LIVE }
            else -> {
                trail.clear()
                browseFrom = if (screen == Screen.SEARCH) Screen.SEARCH else Screen.HOME
            }
        }
        if (trail.size > MAX_TRAIL) trail.removeAt(0)
    }

    private fun browseBack() {
        if (trail.isEmpty()) screen = browseFrom else trail.removeAt(trail.size - 1)()
    }

    /**
     * Play from a Home card: a film, or an episode (Continue Watching and Next Episodes), from where it was stopped
     * (the add-on's play link with resume). Needs the title's IMDb id (the add-ons ask by it): a card without one
     * opens its page instead.
     */
    private fun playCard(t: Title): Boolean {
        if (t.server != null) {
            playServer(t, fromStart = false)
            return true
        }
        if (t.imdb.isEmpty() || t.kind !in setOf(Kind.MOVIE, Kind.EPISODE)) return false
        val item = if (t.kind == Kind.EPISODE) {
            PlayItem(
                t.copy(kind = Kind.TV, title = t.showTitle.ifEmpty { t.title }, titleEn = t.showTitleEn, season = null, episode = null, progress = 0, subtitle = ""),
                season = t.season, episode = t.episode, episodeName = t.title, still = t.still, resumePercent = t.progress.toDouble(),
                episodePlot = t.plot,
            )
        } else {
            PlayItem(t.copy(progress = 0, subtitle = ""), resumePercent = t.progress.toDouble())
        }
        if (!item.isEpisode && t.kind == Kind.EPISODE) return false
        leaving()
        play(item, list = false)
        return true
    }

    /**
     * OK on a card or More Info: a film's or a show's page (an episode opens its show's), a browse page or a person's.
     * In a profile with an age limit a title over it does not open, nor a person's page (it cannot be sifted yet).
     */
    fun openTitle(t: Title) {
        val limit = lock.limits.limit
        if (limit != null && t.kind == Kind.PERSON) return show("Not in this profile")
        if (limit != null && Restrictions.rated(t)) {
            background {
                if (Restrictions.allowed(t, certs.of(t), limit)) openTitleNow(t) else show("Not in this profile")
            }
            return
        }
        openTitleNow(t)
    }

    private fun openTitleNow(t: Title) {
        if (t.channel.isNotEmpty()) {
            playChannel(t)
            return
        }
        if (t.server != null) {
            // a server's card plays (the add-on's play_plex / play_server): it has no page
            playServer(t, fromStart = false)
            return
        }
        val page = pageOf(t)
        if ((t.kind == Kind.FOLDER && t.folder != null) || (t.kind == Kind.PERSON && t.tmdb != 0)) {
            leaving()
            folder.open(t)
            screen = Screen.FOLDER
            return
        }
        if (page == null) return
        // a card in Home's rows or a browse page's (a collection's, a confirmed search's results: the Kodi skin's
        // 0.99.139) opens as the card stage, its neighbours beside it (the skin's pt.zoom / pt.stage); the Spotlight,
        // the Search page's own cards and the other pages open the whole page at once
        stageFrom = when {
            screen == Screen.HOME && home.area == com.prismtv.tv.home.HomeArea.ROWS && home.focused?.key == t.key -> StageFrom.HOME
            screen == Screen.FOLDER && folder.held()?.key == t.key -> StageFrom.FOLDER
            else -> null
        }
        val sides = if (stageFrom != null) stageSides() else null
        leaving()
        stageBack = if (stageFrom == StageFrom.FOLDER) trail.lastOrNull() else null
        if (sides != null) title.openStaged(page, sides) else title.open(page)
        screen = Screen.TITLE
    }

    /** Where the card stage on show came from: Home's rows or a browse page's row. */
    private enum class StageFrom { HOME, FOLDER }
    private var stageFrom: StageFrom? = null

    /** A browse page's card stage is on show: the page stays drawn under it (Home is under Home's own). */
    val stageOverFolder: Boolean get() = screen == Screen.TITLE && title.canStage && stageFrom == StageFrom.FOLDER

    private fun stageRowSides(): Pair<Title?, Title?> = when (stageFrom) {
        StageFrom.HOME -> home.focusedSides()
        StageFrom.FOLDER -> folder.focusedSides()
        null -> null to null
    }

    /** The pages of the cards beside the focused one in the row the card stage came from (none for a card without one). */
    private fun stageSides(): Pair<Title?, Title?> = stageRowSides().let { (a, b) -> a?.let(::pageOf) to b?.let(::pageOf) }

    /** Left / Right on the card stage: its row moves one card along; the new title and its neighbours. */
    private fun stageSwipe(way: Int): Pair<Title, Pair<Title?, Title?>>? {
        val next = stageRowSides().let { if (way < 0) it.first else it.second }
        if (next == null || pageOf(next) == null) return null
        val moved = when (stageFrom) {
            StageFrom.HOME -> home.slideCard(way)
            StageFrom.FOLDER -> folder.slideCard(way)?.also { folderSlid() }
            null -> null
        }
        return moved?.let(::pageOf)?.let { it to stageSides() }
    }

    /**
     * The way back to the browse page a card stage came from (the page as it was kept): Left / Right on the card moves
     * its row along, so Back lands on the title the card shows, as on Home (the Kodi skin's 0.99.139: "Back shrank into
     * the right poster with the page on that title").
     */
    private var stageBack: (() -> Unit)? = null

    private fun folderSlid() {
        val i = trail.indexOfFirst { it === stageBack }
        if (i < 0) return
        val k = folder.keep()
        val back: () -> Unit = { folder.restore(k); screen = Screen.FOLDER }
        trail[i] = back
        stageBack = back
    }

    /** The page a card opens: a film's or a show's (an episode's is its show's); null for anything else. */
    private fun pageOf(t: Title): Title? = when {
        t.server != null -> null
        t.kind == Kind.MOVIE || t.kind == Kind.TV -> t
        t.kind == Kind.EPISODE -> t.copy(kind = Kind.TV, title = t.showTitle.ifEmpty { t.title }, titleEn = t.showTitleEn, season = null, episode = null)
        else -> null
    }

    /** Where Back from the design samples goes: the page they were opened from (Settings), not Home (his boxes, 21 Dec 2026). */
    private var samplesFrom = Screen.HOME
    val samples = SamplesModel(close = { screen = samplesFrom })

    /** The keyboard, over whichever page asked for text. */
    val keyboard: KeyboardModel = KeyboardModel(
        motion,
        predictor = { predictorNow() },
        dictate = { on -> platform.dictate(on) { h -> background { keyboard.side.heard(h) } } },
        recentSearches = { recentSearches },
    )

    /**
     * Android's keyboard types into every keyboard (Trung's pick, 9 Dec 2026), Prism TV's own keys only where the box
     * has none. MainActivity sets it.
     */
    var systemKeyboard: Boolean = false
        set(value) {
            field = value
            keyboard.system = value
            search.keys.system = value
        }

    /**
     * The keyboard being typed into now (the one over a page, or Search's own while its focus is on it), for
     * Android's text box behind it.
     */
    val typing: KeyboardModel?
        get() = when {
            // (not while its recent searches' bar has the focus: Android's keyboard steps aside so the arrows reach it)
            keyboard.isOpen -> keyboard.takeIf { !it.isSide && !it.recent.lit }
            screen == Screen.SEARCH && !search.sideMode && search.keys.isOpen && !search.inResults && search.suggestAt < 0 -> search.keys
            else -> null
        }

    /** Every account and key of the profile in use (until profiles come, the one profile's settings). */
    val accountsData = Accounts(web?.http ?: NoWeb, Keep({ store[it] }, { id, v -> store[id] = v }), nuvioKey, platform.versionName)

    /** The Servers hub's rows and playing from Plex, Jellyfin and Emby (the profile's own sign-ins). */
    val mediaServers = MediaServers(web?.http ?: NoWeb, accountsData.plex, accountsData.jellyfin, accountsData.emby)

    /** The music and photos on the box and its USB drives, read at most once a minute (pick E4). */
    private val boxFiles = platform.boxFiles?.let { com.prismtv.core.files.KeptBoxFiles(it, clockMs) }

    private fun filesOn(music: Boolean) =
        store[if (music) com.prismtv.core.settings.AndroidCatalogue.FILES_MUSIC else com.prismtv.core.settings.AndroidCatalogue.FILES_PHOTOS] != "false"

    /** The two switches of the box's files as last seen, to see one turned on. */
    private var filesWere: Pair<Boolean, Boolean> = filesOn(true) to filesOn(false)

    /**
     * The Music or Photos page opened with the box's files ticked: Android is asked once for leave to read them (its own
     * question), not every time. Said no: asked again only when the switch is turned off and on in Settings
     * ([filesSwitched]); Android itself stops asking after two noes (its settings give the leave then).
     */
    private fun askFilesOnce(music: Boolean, then: () -> Unit) {
        val files = boxFiles ?: return
        val asked = if (music) FILES_ASKED_MUSIC else FILES_ASKED_PHOTOS
        if (!filesOn(music) || store[asked] == "true") return
        background {
            val allowed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { files.allowed(music) }
            if (allowed || store[asked] == "true") return@background
            store[asked] = "true"
            platform.askFiles(music) { given ->
                if (!given) return@askFiles
                files.forget()
                then()
            }
        }
    }

    /** A box's files switch just turned on in Settings: Android is asked at once (its question over Settings). */
    private fun filesSwitched() {
        if (boxFiles == null || samplePhotos) return
        val now = filesOn(true) to filesOn(false)
        val were = filesWere
        filesWere = now
        if (now.first && !were.first) {
            store[FILES_ASKED_MUSIC] = ""
            askFilesOnce(music = true) { runCatching { musicHub.forget() } }
        }
        if (now.second && !were.second) {
            store[FILES_ASKED_PHOTOS] = ""
            askFilesOnce(music = false) { photos.forget() }
        }
    }

    /** The Photos page's pictures: the box's own, Plex, Jellyfin and Emby (Settings › Media › Photo sources). */
    private val photos = com.prismtv.core.photos.Photos(
        web?.http ?: NoWeb, accountsData.plex, accountsData.jellyfin, accountsData.emby, { store[it] }, clockMs, boxFiles,
    )

    /** Debug builds (CI's pictures, `prism.action photos`): made-up photos instead of your servers'. */
    var samplePhotos = false

    /** The Photos page (the bar's Photos tab): Back returns to Home. */
    val photosPage = com.prismtv.tv.photos.PhotosModel(
        motion,
        library = { if (samplePhotos) com.prismtv.core.photos.SamplePhotos.library() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.library() } },
        albums = { if (samplePhotos) com.prismtv.core.photos.SamplePhotos.albums() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.albums() } },
        album = { a -> if (samplePhotos) com.prismtv.core.photos.SamplePhotos.album(a) else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.album(a) } },
        say = ::show,
        close = { screen = Screen.HOME },
        background = background,
    )

    fun openPhotos() {
        trail.clear()
        photosPage.open()
        screen = Screen.PHOTOS
        if (!samplePhotos) askFilesOnce(music = false) { if (screen == Screen.PHOTOS) photosPage.open() }
    }

    /** Debug builds (CI's pictures): the Photos page with made-up photos. */
    fun openSamplePhotos() {
        samplePhotos = true
        openPhotos()
    }

    // ------------------------------------------------------------------------------------------- viewing stats

    /** Debug builds (CI's pictures, `prism.action stats`): made-up stats instead of the watch history's. */
    var sampleStats = false

    /** Settings › Viewing stats (the add-on's stats page): Back returns to Settings. */
    val stats = com.prismtv.tv.stats.StatsModel(
        motion,
        compute = { viewingStats() },
        close = { screen = Screen.SETTINGS },
        background = background,
        clock = clockMs,
    )

    fun openStats() {
        stats.open()
        screen = Screen.STATS
    }

    /** Debug builds (CI's pictures): the stats page with made-up numbers. */
    /**
     * Debug builds (CI's pictures): made-up profiles, then [page]: "cc" the Control Centre's profile list, "ask" Who's
     * watching over Home, "pictures" the picture list of the second profile.
     */
    fun openSampleProfiles(page: String) {
        val list = profiles.addSamples()
        when (page) {
            "ask" -> {
                goHome()
                profiles.open(ask = true)
            }
            "pictures" -> {
                openControlCentre()
                list.getOrNull(1)?.let { profiles.pictures(it.id) }
            }
            else -> {
                openControlCentre()
                profiles.open()
            }
        }
    }

    fun openSampleStats() {
        sampleStats = true
        openStats()
    }

    /**
     * The stats from the main sync source's watch history (the add-on's stats.compute): genres, run times and people
     * from TMDb for the most-watched shows and the latest films; without a TMDb key only the counts and times.
     */
    private suspend fun viewingStats(): com.prismtv.core.sync.ViewingStats? {
        if (sampleStats) return com.prismtv.core.sync.SampleStats.stats()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.prismtv.core.diag.Busy.run("stats") { com.prismtv.core.sync.Stats.compute(watchData.watched(), watchData.source.orEmpty(), details = { kind, ids -> statsDetails(kind, ids) }) }
        }
    }

    private suspend fun statsDetails(kind: Kind, ids: Map<String, String>): Title? {
        val b = browse ?: return null
        if (tmdbKey().let { it.apiKey.isEmpty() && it.token.isEmpty() }) return null
        val id = ids["tmdb"]?.toIntOrNull() ?: ids["imdb"]?.let { tmdb?.findImdb(it) }?.takeIf { it.first == kind }?.second ?: return null
        return b.details(kind, id)
    }

    /** Settings › Keyboard › Keyboard suggestions (the add-on's suggest.py): Google's completions for the chips. */
    private val suggest by lazy { Suggest(http) }
    private var suggestAsk = 0

    /** [text] changed on [side]: its completions asked a quarter of a second after typing rests (a newer ask wins). */
    private fun askSuggest(text: String, side: com.prismtv.tv.keyboard.SideKeyboardModel) {
        val n = ++suggestAsk
        if (!Suggest.allowed(text)) return
        worker.launch {
            pause(250)
            if (n != suggestAsk) return@launch
            val hl = keyboardLanguage().tag
            val words = io { suggest.words(text, hl) }
            if (n == suggestAsk && words.isNotEmpty()) side.heardOnline(text, words)
        }
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = background { block() }
        override suspend fun <T> io(job: () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { job() }
        override suspend fun pause(ms: Long) = this@AppGraph.pause(ms)
    }

    /** Settings › Accounts › Accounts and sync: the add-on's Accounts page. Back returns to Settings. */
    val accounts = AccountsModel(
        store,
        motion,
        say = ::show,
        type = { keyboard.open(it) },
        checkTmdb = { answer ->
            val t = tmdb
            if (t == null) {
                answer(TmdbTrouble.OFFLINE)
            } else {
                background {
                    val trouble = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { t.check() }
                    answer(trouble)
                    if (trouble == null) home.reload()
                }
            }
        },
        close = { screen = Screen.SETTINGS },
        accounts = accountsData,
        worker = worker,
        addonLinks = { addonLinksList() },
        pickTextFile = { answer -> platform.pickTextFile(answer) },
    )

    /** The add-ons asked for streams: typed on the Add-ons card, then Nuvio's and Stremio's. */
    private val addonLinks = AddonLinks(accountsData)

    /** Home rows from the person's add-ons and from collections (Edit Home's Add a Row: Your add-ons, Collections). */
    val sourceRows: SourceRows? = browse?.let { b ->
        web?.let { w ->
            SourceRows(
                w.http, w.cache, b,
                links = { runCatching { addonLinks.forRows() }.getOrDefault(emptyList()).map { it.first } },
                sourceOf = { link -> runCatching { addonLinks.forRows() }.getOrDefault(emptyList()).firstOrNull { it.first == link }?.second ?: SourceRows.TYPED },
                setting = { store[it] },
                nuvioCollections = { accountsData.nuvio.collections() },
                traktId = { accountsData.trakt.clientId },
            )
        }
    }

    init {
        tmdbFeed?.sources = sourceRows
    }

    // ------------------------------------------------------------------------------------------- the phone app

    /** Prism TV is on the screen (MainActivity's onStart to onStop): the phone app runs only then. */
    var shown = false
        private set

    /** Prism TV has been on the screen in this run (the phone app stays on behind it only after that). */
    private var everShown = false

    fun shown(on: Boolean) {
        shown = on
        if (on) everShown = true
        phoneHost.follow(on, recheck = true)
        // (the service can start only while Prism TV is on the screen; it stops when the phone app or the setting is off)
        if (on || !phoneBehindWanted) platform.phoneBehind(phoneBehindWanted)
    }

    /** Settings › Accounts › Phone app with "Keep it on behind other apps" (on by default; his 23 Dec 2026 ask). */
    private val phoneBehindWanted: Boolean
        get() = store.bool(com.prismtv.tv.phone.PhoneHost.SETTING) && store.bool(com.prismtv.tv.phone.PhoneHost.BEHIND)

    /** A language chosen on the phone for one play (the title it was chosen for, its code). */
    private var audioOnce: Pair<PlayItem, String>? = null

    /** What the phone app does on the TV and reads from it (the add-on's phone.py, on the TV's side). */
    private val phoneTv = object : com.prismtv.tv.phone.PhoneTv {
        override val store get() = this@AppGraph.store
        override val accounts get() = this@AppGraph.accounts
        override val accountsData get() = this@AppGraph.accountsData

        override fun feed(): Feed = this@AppGraph.feed()

        override fun homeFeed(hub: String) = home.keptFeed(hub)

        override val watchHere: com.prismtv.core.watch.WatchHere get() = this@AppGraph.watchHere

        // (before Prism TV has been on the screen there is nothing to bring forward)
        override val shown: Boolean get() = this@AppGraph.shown || !everShown

        override suspend fun toFront(): Boolean {
            if (shown) return true
            if (!kotlinx.coroutines.withContext(platform.main) { platform.comeForward() }) return false
            // Prism TV's onStart says it is on the screen
            repeat(60) {
                kotlinx.coroutines.delay(100)
                if (shown) return true
            }
            return shown
        }

        override fun watchPlace(p: com.prismtv.core.play.Playing): Pair<Long, Double> {
            val ms = progress.resumeAt(p)
            if (ms > 0) return ms to 0.0
            val ref = p.ref ?: return 0L to 0.0
            val pct = runCatching { watchData.playback() }.getOrDefault(emptyList()).firstOrNull { it.ref == ref }?.percent ?: 0.0
            return 0L to if (pct >= 2 && pct < 92) pct else 0.0
        }

        override fun watchLanguages(): List<String> =
            listOf(store["lang_main"].ifEmpty { "en" }, store["lang_second"]).filter { it.isNotEmpty() && it != "none" }

        override suspend fun watchSubtitles(p: PlayItem): List<Triple<String, String, String>> =
            addonSubtitles(p).mapNotNull { s -> s.text?.let { Triple(s.language, s.label, it) } }

        override fun watchProgress(p: com.prismtv.core.play.Playing, what: String, atMs: Long, ofMs: Long) {
            if (ofMs <= 0) return
            // as the TV's player: the place kept on the box (past 92 % it counts as watched), the accounts told
            progress.keepPlace(p, atMs, ofMs)
            if (what != "tick") progress.scrobble(p, what, atMs * 100.0 / ofMs, atMs / 1000.0 to ofMs / 1000.0)
        }

        override fun watched() = watchData.watched()

        override suspend fun stats() = viewingStats()

        override fun channels() = liveTv.channels()

        override fun guide() = liveTv.guide()

        override fun check(id: String) = accountsData.check(id) {
            // check()'s null is the key working (a "?: OFFLINE" after it read every working key as no answer)
            val t = tmdb
            when (if (t == null) TmdbTrouble.OFFLINE else t.check()) {
                null -> com.prismtv.core.accounts.Check(true, "Working")
                TmdbTrouble.KEY_REFUSED -> com.prismtv.core.accounts.Check(false, "Key refused")
                TmdbTrouble.NO_KEY -> com.prismtv.core.accounts.Check(false, "No key yet")
                TmdbTrouble.OFFLINE -> com.prismtv.core.accounts.Check(false, "No answer (network)")
            }
        }

        override suspend fun sources(p: PlayItem) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val l = addonLinks.forStreams()
            if (l.isEmpty()) emptyList() else orderSources(p, findSources(l, p).flatMap { it.sources })
        }

        override fun open(t: Title) {
            closeForPhone()
            openTitle(t)
        }

        override fun play(kind: Kind, tmdb: Int, season: Int?, episode: Int?, resume: Boolean) = playFromPhone(kind, tmdb, season, episode, resume)

        override fun playSource(p: PlayItem, list: List<Source>, at: Int, language: String) {
            closeForPhone()
            audioOnce = language.trim().takeIf { it.isNotEmpty() }?.let { p to it }
            sourcesFrom = screen
            startPlaying(p, list, at, fallBack = switchesSources(), from = screen)
        }

        override fun playChannel(ch: com.prismtv.core.live.Channel) {
            closeForPhone()
            playLive(ch, "")
        }

        override fun keyboard(): Triple<Boolean, String, String>? {
            if (keyboard.isSide) keyboard.ask?.let { a -> return Triple(true, if (a.secret) "" else keyboard.current, a.title) }
            if (screen == Screen.SEARCH && search.sideMode && !search.inResults) return Triple(true, search.side.text, "Search")
            val k = typing ?: return null
            val a = k.ask ?: return Triple(true, k.text, "Search")
            // a password's text never leaves the box
            return Triple(true, if (a.secret) "" else k.text, a.title)
        }

        override fun type(text: String, done: Boolean) {
            if (keyboard.isSide) {
                keyboard.replace(text)
                if (done) keyboard.submit()
                return
            }
            if (screen == Screen.SEARCH && search.sideMode && !search.inResults) {
                search.side.replaceText(text)
                if (done) search.side.pressSearch()
                return
            }
            val k = typing ?: return
            k.replace(text)
            if (done) k.submit()
        }

        override fun settingsChanged() = this@AppGraph.settingsChanged()

        override val ownFonts get() = this@AppGraph.ownFonts
        override fun fontsChanged() = this@AppGraph.fontsChanged()

        override val versionName get() = platform.versionName
        override fun maskedLog(): String = this@AppGraph.maskedLog()
        override val rowFinder get() = this@AppGraph.rowFinder
        override suspend fun madeRow(q: com.prismtv.core.browse.RowQuery): List<Title> =
            if (sampleTitles) (0 until 12).map { SampleFeed.title(it) } else sourceRows?.custom(q).orEmpty()
        override fun rowChoices(): List<com.prismtv.core.browse.RowChoice> =
            if (sampleTitles) SampleFeed.rowChoices(true) + SampleFeed.rowChoices(false)
            else sourceRows?.let { runCatching { it.collectionChoices() }.getOrDefault(emptyList()) + runCatching { it.catalogChoices() }.getOrDefault(emptyList()) }.orEmpty()

        override fun accountsChanged() {
            accounts.refresh()
            this@AppGraph.settingsChanged()
        }

        override fun linksChanged(id: String) = this@AppGraph.linksChanged(id)

        override fun linkName(link: String): String = synchronized(linkNames) { linkNames[link] }.orEmpty()

        override fun key(name: String) {
            when (name) {
                // Prism TV's own Home: not while a film fills the screen (Back, then Stop, ends it there)
                "home" -> if (screen != Screen.PLAYER) {
                    closeForPhone()
                    goHome()
                }
                "hold" -> if (!(canHold() && onHold())) onKey(Nav.OK)
                else -> PHONE_KEYS[name]?.let { onKey(it) }
            }
        }

        override fun volume(step: Int) = platform.volume(step.coerceIn(-1, 1))

        override fun now(): com.prismtv.core.phone.PhoneNow {
            val at = screen.name.lowercase()
            val p = player
            val v = p.item
            if (v != null && !v.trailer) {
                val n = p.nextUp
                return com.prismtv.core.phone.PhoneNow(
                    "video", v.heading, v.line.replace("  ·  ", " · "),
                    art = v.still.ifEmpty { v.title.fanart }.ifEmpty { v.title.landscape }.ifEmpty { v.title.poster },
                    logo = v.title.logo, positionMs = p.positionMs, durationMs = p.durationMs, playing = p.playing,
                    buffering = p.buffering || !p.running, live = p.playingLive,
                    next = n?.let { "S${it.season} E${it.episode}" + if (it.episodeName.isNotEmpty()) " · ${it.episodeName}" else "" }.orEmpty(),
                    screen = at,
                )
            }
            val m = music.player
            val song = m.now
            if (song != null) {
                return com.prismtv.core.phone.PhoneNow(
                    "music", song.title, song.artist, art = song.art, positionMs = m.positionMs, durationMs = m.durationMs,
                    playing = m.playing, buffering = m.loading, next = m.queue.peekNext()?.title.orEmpty(), screen = at,
                )
            }
            return com.prismtv.core.phone.PhoneNow(screen = at)
        }

        override fun control(what: String, seconds: Double) {
            val p = player
            if (p.item != null && p.running) {
                when (what) {
                    "toggle" -> p.togglePlay()
                    "back" -> p.nudge(back = true)
                    "forward" -> p.nudge(back = false)
                    "seek" -> p.seekFromPhone(seconds)
                    "stop" -> p.stopAndClose(keepPlace = true)
                    "next" -> p.nextFromPhone()
                }
                return
            }
            val m = music.player
            if (m.now == null) return
            when (what) {
                "toggle" -> m.toggle()
                "back" -> m.seekBy(-10)
                "forward" -> m.seekBy(10)
                "seek" -> m.seekBy((seconds - m.positionMs / 1000.0).toInt())
                "stop" -> m.stop()
                "next" -> m.next()
                "previous" -> m.previous()
            }
        }

        override val music: com.prismtv.tv.music.MusicPages get() = this@AppGraph.music

        override fun videoPlaying(): Boolean = player.item != null && player.running

        override fun target(kind: Kind, tmdb: Int): com.prismtv.core.sync.PlayTarget? {
            val rows = watchRows ?: return null
            if (tmdb <= 0) return null
            return if (kind == Kind.MOVIE) rows.movieTarget(tmdb) else rows.showTarget(tmdb)
        }
    }

    /** Watch here (Prism TV on the phone, stage 3): films from the sources played on the phone. */
    internal val watchHere: com.prismtv.core.watch.WatchHere by lazy {
        com.prismtv.core.watch.WatchHere(platform.watchDir, clockMs, log = { platform.logLine(it) })
    }

    internal val phoneApi: com.prismtv.tv.phone.PhoneApi = com.prismtv.tv.phone.PhoneApi(phoneTv, platform.main, clockMs)

    private val phoneHost: com.prismtv.tv.phone.PhoneHost = com.prismtv.tv.phone.PhoneHost(
        store,
        homeAddress = { platform.homeAddress() },
        api = phoneApi,
        watch = { path, range -> watchHere.answer(path, range) },
        keepRunning = { watchHere.watching || (everShown && phoneBehindWanted) },
        changed = {
            background {
                // the code page first: whoever waits on the switch finds the page with the address on it
                phone.refresh()
                phoneRunning = phoneHost.running
            }
        },
    )

    /** Settings › Accounts › Open the phone app, and the Control Centre's Phone pill: the code to scan. */
    val phone: com.prismtv.tv.phone.PhoneModel = com.prismtv.tv.phone.PhoneModel(
        motion,
        address = { phoneHost.link },
        turnOff = {
            store[com.prismtv.tv.phone.PhoneHost.SETTING] = "false"
            phoneHost.follow(shown)
            show("Phone app off")
            screen = phoneFrom
        },
        close = {
            screen = phoneFrom
            if (phone.welcome) afterWelcome()
        },
        read = { store[it] },
        typeKey = ::welcomeTypeKey,
    )

    private var phoneFrom = Screen.SETTINGS

    /** The welcome was looked at in this run of Prism TV (it comes at most once a start, as the add-on's). */
    private var welcomeChecked = false

    /**
     * The welcome (the add-on's actions.first_run): once Home is up after a start, while no TMDb key is set, the phone
     * app's setup page headed "Welcome to Prism TV". The very first time, Check this TV and box comes first and the
     * welcome follows once it is closed (Trung, 25 Dec 2026). [force]: debug builds' picture of it.
     */
    fun welcomeAtStart(force: Boolean = false) {
        if (!force && (welcomeChecked || sampleTitles)) return
        welcomeChecked = true
        if (!force && !com.prismtv.core.settings.FirstRun.due { store[it] }) return
        if (!force && !store.bool(com.prismtv.core.settings.FirstRun.CHECKED)) {
            store[com.prismtv.core.settings.FirstRun.CHECKED] = "true"
            capsCheck(after = ::openWelcome)
            return
        }
        openWelcome()
    }

    /** The phone app's setup page headed "Welcome to Prism TV", over Home. */
    private fun openWelcome() {
        phoneHost.follow(shown, recheck = true)
        phoneFrom = Screen.HOME
        phone.openWelcome()
        screen = Screen.PHONE
    }

    /** The welcome's Type a key (link.type_keys): which, then the keyboard; it says what was saved. */
    private fun welcomeTypeKey() {
        val rows = com.prismtv.core.settings.FirstRun.TYPED.map { (field, label) ->
            PopRow(label) {
                keyboard.open(com.prismtv.tv.keyboard.TextAsk(label, doneLabel = "Save", secret = field != "addon_links") { typed ->
                    val put = com.prismtv.core.settings.FirstRun.store(field, typed) { store[it] }
                    if (put.isNotEmpty()) {
                        put.forEach { (k, v) ->
                            val before = store[k]
                            store[k] = v
                            accountsData.keySaved(k, before, v)
                        }
                        settingsChanged()
                    }
                })
            }
        }
        pop.show(rows, heading = "Type a key")
    }

    /** After the welcome: with a key in and no watch history source picked, the question that leads to it. */
    private fun afterWelcome() {
        if (!com.prismtv.core.settings.FirstRun.askMain { store[it] }) return
        pop.show(
            listOf(PopRow("Open") { openAccounts() }, PopRow("Later") {}),
            heading = "Prism TV", note = com.prismtv.core.settings.FirstRun.MAIN_NOTE,
        )
    }

    /** The phone app is running (the Control Centre's Phone pill). */
    var phoneRunning by mutableStateOf(false)
        private set

    /** [withSwitch]: from the Control Centre (it turns the phone app on first, and offers Turn Off). */
    fun openPhone(withSwitch: Boolean) {
        if (!lock.unlocked) return lock.unlockThen { openPhone(withSwitch) }
        if (withSwitch && !store.bool(com.prismtv.tv.phone.PhoneHost.SETTING)) store[com.prismtv.tv.phone.PhoneHost.SETTING] = "true"
        phoneHost.follow(shown, recheck = true)
        phoneFrom = if (screen == Screen.CONTROL_CENTRE) Screen.CONTROL_CENTRE else Screen.SETTINGS
        phone.open(withSwitch)
        screen = Screen.PHONE
    }

    /** Before the phone starts something on the TV: the code page, a menu or the Control Centre make way. */
    private fun closeForPhone() {
        if (screen == Screen.PHONE || screen == Screen.CONTROL_CENTRE) screen = Screen.HOME
    }

    /** Play on TV from the phone: a film or a show as Spotlight's Play does, an episode from where it was stopped. */
    private fun playFromPhone(kind: Kind, tmdb: Int, season: Int?, episode: Int?, resume: Boolean) {
        val b = browse ?: return
        background {
            val page = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { b.details(if (kind == Kind.MOVIE) Kind.MOVIE else Kind.TV, tmdb) }.getOrNull()
            }
            if (page == null) {
                show("Couldn’t open that title. Check the TMDb key in Settings › Accounts.")
                return@background
            }
            closeForPhone()
            if (player.item != null) player.stopAndClose(keepPlace = true)
            if (season == null || episode == null || page.kind == Kind.MOVIE) {
                playSpot(page)
                return@background
            }
            val rows = watchRows
            val (ep, aim) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { b.episodes(page, season).firstOrNull { it.episode == episode } }.getOrNull() to
                    (if (resume) runCatching { rows?.showTarget(tmdb) }.getOrNull() else null)
            }
            val percent = aim?.takeIf { it.season == season && it.episode == episode }?.percent ?: 0.0
            leaving()
            play(PlayItem(page, season, episode, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty(), resumePercent = percent), false)
        }
    }

    /** Your own font files, sent from the phone app (Settings › Appearance › Font › Your own font set). */
    val ownFonts: com.prismtv.core.looks.OwnFonts? = platform.fontsDir?.let { com.prismtv.core.looks.OwnFonts(it) }

    /** Changes each time font files come or go, so the font is made again from them. */
    private var fontsStamp = 0
    private var fontShown = ""

    /** Settings › Font, drawn: Inter, the box's own, or your own set when its files are here (else Inter). */
    private fun applyFont() {
        val want = com.prismtv.core.looks.OwnFonts.drawWith(store[com.prismtv.core.looks.OwnFonts.ID], ownFonts?.ready == true)
        val key = "$want:$fontsStamp"
        if (key == fontShown) return
        fontShown = key
        platform.useFont(want, fontsStamp)
    }

    /** Font files came from the phone or were taken away: the font follows. */
    fun fontsChanged() {
        fontsStamp++
        applyFont()
    }

    init {
        // the font from the first frame on
        applyFont()
    }

    /** A series' episodes from Cinemeta (kept three days): Stremio's watched marks are kept per episode by them. */
    private val cinemeta = com.prismtv.core.sync.CinemetaVideos(accountsData.http, web?.cache, clockMs)

    /** Where each title was stopped, and the trackers told what plays. */
    val progress = Progress(accountsData.keep, accountsData, videos = { cinemeta(it) })

    /** The add-ons' manifests, read once while the app runs. */
    private val manifests = HashMap<String, Addon>()
    private val http: Http = web?.http ?: NoWeb

    /** Where TheIntroDB's answers are kept (the web's cache; in memory without one). */
    private val segmentCache: com.prismtv.core.net.Cache = web?.cache ?: com.prismtv.core.net.MemoryCache()

    /**
     * What was watched and where things were stopped (the add-on's library.py): from the Sync page's main source,
     * one account or every signed-in one combined (Trakt, Simkl, Nuvio, MDBList, Stremio), and this box's own places.
     */
    val watchData = WatchData(
        accountsData.sync,
        mapOf(
            "trakt" to TraktSource(http, accountsData.trakt),
            "simkl" to SimklSource(http, accountsData.simkl),
            "mdblist" to MdblistSource(http) { accountsData.keep[KeyCheck.MDBLIST] },
            "nuvio" to NuvioSource(http, accountsData.nuvio, ::imdbToTmdb),
            "stremio" to StremioSource(http, accountsData.stremio, ::imdbToTmdb, web?.cache),
        ),
        web?.cache ?: com.prismtv.core.net.MemoryCache(),
        local = progress::places,
        clock = clockMs,
    )

    private fun imdbToTmdb(imdb: String): Int? = tmdb?.findImdb(imdb)?.second

    /** Writes to your accounts: watched marks, the watchlist, your rating (the add-on's SyncHub writes). */
    private val writes = SyncWrites(accountsData, toTmdb = ::imdbToTmdb, toImdb = { kind, id ->
        browse?.let { b -> kotlinx.coroutines.runBlocking { runCatching { b.details(if (kind == "movie") Kind.MOVIE else Kind.TV, id)?.imdb }.getOrNull() } }
    }, clock = clockMs, videos = { cinemeta(it) })

    /** What's on the watchlist ("movie:603", "tv:1399"), as last read; read again when over half an hour old. */
    private var watchlistKeys by mutableStateOf<Set<String>>(emptySet())
    private var watchlistRead = Long.MIN_VALUE / 2

    private fun refreshWatchlist(force: Boolean = false) {
        if (!force && clockMs() - watchlistRead < WATCHLIST_TTL) return
        if (writes.watchlistTargets().isEmpty()) return
        watchlistRead = clockMs()
        background {
            val keys = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { writes.readWatchlist() }.getOrNull() }
            if (keys != null) watchlistKeys = keys
        }
    }

    // the English title, whatever the menus' language: what accounts keep is read on other devices too
    private fun writeRef(t: Title) = WriteRef(if (t.kind == Kind.MOVIE) "movie" else "tv", t.tmdb, t.imdb, title = t.englishTitle)

    /**
     * The card written to Nuvio or Stremio's library: in English, as the Kodi add-on writes it (TMDb asked without the
     * menus' wording; its English answer is kept already), else what the page has.
     */
    private fun libraryCard(t: Title): LibraryCard {
        val en = if (tmdb?.show.isNullOrEmpty()) null else runCatching {
            when (t.kind) {
                Kind.MOVIE -> tmdb?.movie(t.tmdb, words = false)?.let { com.prismtv.core.browse.Titles.movie(it) }
                Kind.TV -> tmdb?.tv(t.tmdb, words = false)?.let { com.prismtv.core.browse.Titles.show(it) }
                else -> null
            }
        }.getOrNull()
        return LibraryCard(en?.title ?: t.englishTitle, t.poster, t.fanart, en?.plot ?: t.plot, t.year, en?.genres ?: t.genres)
    }

    private fun names(ids: List<String>) = ids.sorted().joinToString(", ") { SyncWrites.NAMES[it] ?: it }

    /** The title page's Add to Watchlist, Rate and Mark as watched (watchlist.change, ratings_mine, actions.mark). */
    private fun titleActions() = object : TitleActions {
        override fun listed(t: Title) = SyncWrites.key(if (t.kind == Kind.MOVIE) "movie" else "tv", t.tmdb) in watchlistKeys

        override fun list(t: Title, on: Boolean) {
            val targets = writes.watchlistTargets()
            if (targets.isEmpty()) {
                show("Sign in to Trakt, Simkl, MDBList or Nuvio and send to it (Settings › Accounts › Sync) to keep a watchlist.")
                return
            }
            val key = SyncWrites.key(if (t.kind == Kind.MOVIE) "movie" else "tv", t.tmdb)
            val before = watchlistKeys
            watchlistKeys = if (on) before + key else before - key
            background {
                val failed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    writes.watchlist(writeRef(t), on, libraryCard(t))
                }
                if (failed.size == targets.size) {
                    watchlistKeys = before
                    show("Watchlist not changed (${names(failed)} didn’t answer).")
                } else {
                    show((if (on) "Added to Watchlist" else "Removed from Watchlist") + if (failed.isNotEmpty()) " (not sent to ${names(failed)})" else "")
                    home.reload()
                }
            }
        }

        override fun canRate() = writes.ratingTargets().isNotEmpty()

        override fun rating(t: Title): Int = accountsData.keep.json(MY_RATINGS)[SyncWrites.key(if (t.kind == Kind.MOVIE) "movie" else "tv", t.tmdb)].str.toIntOrNull() ?: 0

        override fun rate(t: Title, rating: Int) {
            val targets = writes.ratingTargets()
            if (targets.isEmpty()) {
                show("Sign in to Trakt, Simkl or MDBList to rate.")
                return
            }
            background {
                val failed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { writes.rate(writeRef(t), rating.takeIf { it > 0 }) }
                val went = targets - failed.toSet()
                if (went.isEmpty()) {
                    show("The rating couldn’t be sent (${names(failed)}).")
                    return@background
                }
                val key = SyncWrites.key(if (t.kind == Kind.MOVIE) "movie" else "tv", t.tmdb)
                val all = accountsData.keep.json(MY_RATINGS).mapValues { it.value.str }.toMutableMap<String, Any?>()
                if (rating > 0) all[key] = rating.toString() else all.remove(key)
                accountsData.keep.putJson(MY_RATINGS, all)
                val to = went.sorted().joinToString(" and ") { SyncWrites.NAMES[it] ?: it }
                show((if (rating > 0) "Rated $rating on $to" else "Rating removed from $to") + if (failed.isNotEmpty()) " (not ${names(failed)})" else "")
                title.refresh()
            }
        }

        override fun seen(t: Title, answer: (Boolean) -> Unit) {
            refreshWatchlist()
            if (watchData.source == null) return
            background {
                val seen = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { watchData.watched().has(com.prismtv.core.sync.MediaRef.movie(mapOf("tmdb" to t.tmdb))!!) }.getOrDefault(false)
                }
                answer(seen)
            }
        }

        override fun target(t: Title, answer: (com.prismtv.core.sync.PlayTarget?, com.prismtv.core.sync.EpisodeMarks) -> Unit) {
            val rows = watchRows ?: return
            if (t.tmdb == 0 || t.kind !in setOf(Kind.MOVIE, Kind.TV)) return
            background {
                val (aim, marks) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        if (t.kind == Kind.MOVIE) rows.movieTarget(t.tmdb) to com.prismtv.core.sync.EpisodeMarks()
                        else rows.showTarget(t.tmdb) to rows.episodeMarks(t.tmdb)
                    }.getOrDefault(null to com.prismtv.core.sync.EpisodeMarks())
                }
                answer(aim, marks)
            }
        }

        override fun markWatched(t: Title, on: Boolean) {
            val targets = writes.targets()
            if (targets.isEmpty()) {
                show("Choose an account to send to first (Settings › Accounts › Sync).")
                return
            }
            background {
                val failed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { writes.watched(listOf(writeRef(t)), on) }
                listOfNotNull(MediaRef.movie(mapOf("tmdb" to t.tmdb))).let { watchData.marked(it, on) }
                show((if (on) "Marked as watched" else "Marked as unwatched") + if (failed.isNotEmpty()) " (not sent to ${names(failed)})" else "")
                title.refreshTarget()
                home.refresh()
            }
        }
    }

    // ------------------------------------------------------------------------------------------- card menus

    /** Prism TV's own menus: a card's long-press menu and the short lists it leads to. */
    val pop = PopMenuModel(motion)

    /** Who is watching: the box's profiles, each with its own settings, sign-ins and history. */
    val profileHost: com.prismtv.tv.profiles.ProfileHost = platform.profiles ?: com.prismtv.tv.profiles.MemoryProfiles()
    val lock = com.prismtv.tv.profiles.ProfileLock(store, pop, type = { keyboard.open(it) }, say = { show(it) }, clockMs = clockMs, changed = { settingsChanged() })
    val profiles = com.prismtv.tv.profiles.ProfileMenus(
        profileHost, store, pop, type = { keyboard.open(it) }, say = { show(it) }, lock = lock,
        nuvio = object : com.prismtv.tv.profiles.ProfileMenus.NuvioProfiles {
            @Volatile override var known: List<Pair<Int, String>> = emptyList()
            private var lookedAt = Long.MIN_VALUE / 2
            override val current: Int get() = accountsData.nuvio.profile

            override fun look() {
                if (!accountsData.nuvio.ready() || clockMs() - lookedAt < 5 * 60_000L) return
                lookedAt = clockMs()
                background {
                    known = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { accountsData.nuvio.profiles() }.getOrDefault(known) }
                }
            }

            override fun choose(index: Int) {
                store[com.prismtv.core.accounts.Nuvio.PROFILE] = index.toString()
                // progress, watched titles, the library, add-ons and collections belong to the Nuvio profile
                addonLinks.forget()
                sourceRows?.forgetCollections()
                refreshRows(done = "Now syncing with ${known.firstOrNull { it.first == index }?.second?.ifEmpty { null } ?: "profile $index"}")
            }
        },
    )

    /** Where the focused card is on the screen (the cards say as they are laid out), for its menu to open by it. */
    val cardSpot = CardSpot()

    // ------------------------------------------------------------------------------------------------ music

    /** Debug builds (CI's pictures, `prism.action music`): the made-up music, played by a player that keeps time only. */
    var sampleMusic = false

    private val musicHub = com.prismtv.core.music.MusicHub(
        web?.http ?: NoWeb, web?.cache ?: com.prismtv.core.net.MemoryCache(), { store[it] }, { accountsData },
        com.prismtv.core.music.MusicLibrary({ store[com.prismtv.core.music.MusicLibrary.ID] }, { store[com.prismtv.core.music.MusicLibrary.ID] = it }),
        log = { platform.logLine(it) },
        files = boxFiles,
    )

    private var sampleLibrary = ""
    private val sampleHub by lazy {
        com.prismtv.core.music.MusicHub(
            NoWeb, com.prismtv.core.net.MemoryCache(),
            { id -> if (id.startsWith("music_") && id != "music_catalog" && id != com.prismtv.core.settings.AndroidCatalogue.FILES_MUSIC) "false" else store[id] }, { null },
            com.prismtv.core.music.MusicLibrary({ sampleLibrary }, { sampleLibrary = it }),
            // the made-up music, and made-up files "on the box" (Recently Added, a second source's albums)
            standIns = mapOf(
                "catalog" to com.prismtv.core.music.SampleMusic,
                com.prismtv.core.music.FilesMusic.KIND to com.prismtv.core.music.FilesMusic(com.prismtv.core.files.SampleBoxFiles),
            ),
        )
    }
    private val silentEngine by lazy { com.prismtv.core.music.SilentEngine(clockMs) }

    /** The Music hub's pages and the music that plays (the bar's Music tab). */
    val music = com.prismtv.tv.music.MusicPages(
        hubOf = { if (sampleMusic) sampleHub else musicHub },
        lyrics = web?.let { com.prismtv.core.music.Lyrics(it.http, it.cache, platform.versionName) },
        translation = web?.let { w ->
            platform.lyricsModels?.let { folder ->
                com.prismtv.core.music.LyricsTranslation(
                    com.prismtv.core.music.BoxTranslator(
                        w.http, { platform.lyricsEngine }, folder, platform.lyricsModelsAddress,
                        fetching = { mb -> background { show("Getting the translation ($mb MB, once)…") } },
                        log = { platform.logLine(it) },
                    ),
                    w.cache,
                )
            }
        },
        engine = { if (sampleMusic && com.prismtv.core.music.SampleMusic.realUrl == null) silentEngine else platform.musicEngine },
        setting = { store[it] },
        setSetting = { id, v -> store[id] = v },
        pop = pop,
        type = { keyboard.open(it) },
        say = ::show,
        screenNow = { screen },
        show = { screen = it },
        background = background,
        pause = pause,
        sample = { sampleMusic },
        saver = { openMusicSaver() },
        trouble = { e -> e?.let(platform::noteTrouble) },
        youtube = { key, name, over -> playSongOnYoutube(key, name, over) },
        closeYoutube = { if (youtube.key != null) youtube.finish() },
        log = { platform.logLine(it) },
        playVideos = { list, at -> musicVideos.play(list, at) },
    )

    /** Debug builds: a keyboard over Home asking for a name (the side keyboard, or the compact card with kb_card). */
    fun openSampleAsk() {
        keyboard.open(com.prismtv.tv.keyboard.TextAsk("Name this row") {})
    }

    /** Debug builds: the Music page with the made-up music ([page]: home, albums, album, nowplaying, lyrics, queue, saver, saver-photos, sources). */
    fun openSampleMusic(page: String) {
        sampleMusic = true
        music.open()
        when (page) {
            "albums", "artists", "playlists", "videos" -> music.page.open(page)
            "album" -> music.openAlbum(com.prismtv.core.music.SampleMusic.album(1))
            // Up Next of music videos beside YouTube's player (its window empty: nothing is played), or over Prism TV's
            "video-upnext", "video-upnext-player" -> {
                val videos = com.prismtv.core.music.SampleMusic.videoRows()[0].items
                if (page == "video-upnext") {
                    youtubeFrom = screen
                    screen = Screen.YOUTUBE
                } else {
                    openSamplePlayer(60_000L, film = true)
                }
                musicVideos.showSample(videos[0], videos.drop(1))
            }
            "nowplaying", "lyrics", "queue", "saver", "saver-photos", "sources" -> {
                val songs = (0 until 11).map { com.prismtv.core.music.SampleMusic.song(it, 1, it) }
                music.player.play(songs, 2)
                music.openNowPlaying()
                if (page == "lyrics" || page == "queue") music.nowPlaying.show(page)
                if (page == "sources") music.sampleSources(songs[2])
                if (page.startsWith("saver")) {
                    samplePhotos = page == "saver-photos"
                    if (samplePhotos) store[com.prismtv.core.music.MusicSaver.SETTING] = "photos"
                    openMusicSaver()
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ music screensaver

    /** The screensaver while music plays (Settings › Media › Music screensaver). */
    val musicSaver = com.prismtv.tv.music.MusicSaverModel(
        music.player,
        setting = { store[it] },
        photos = {
            val choice = com.prismtv.core.music.MusicSaver.choice(store[com.prismtv.core.music.MusicSaver.PHOTOS_SETTING])
            val found = when {
                samplePhotos -> com.prismtv.core.photos.SamplePhotos.library()
                choice != null -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.album(choice.album) }
                else -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.library() }
            }
            com.prismtv.core.music.MusicSaver.pictures(found)
        },
        clock = clockMs,
        background = background,
    )

    /**
     * Settings › Media › Screensaver photos… (photos.choose_saver): every photo, or one album of the photo sources.
     * (A Kodi folder is Kodi's own: not offered.)
     */
    private fun saverPhotosMenu() {
        show("Looking for your albums…")
        background {
            val albums = if (samplePhotos) com.prismtv.core.photos.SamplePhotos.albums()
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.albums() }
            val now = com.prismtv.core.music.MusicSaver.choice(store[com.prismtv.core.music.MusicSaver.PHOTOS_SETTING])
            fun mark(on: Boolean) = if (on) "check_circle" else "radio_button_unchecked"
            val rows = arrayListOf(PopRow(com.prismtv.core.music.MusicSaver.ALL_PHOTOS, mark(now == null)) {
                store[com.prismtv.core.music.MusicSaver.PHOTOS_SETTING] = ""
            })
            albums.forEach { a ->
                rows += PopRow(a.title.ifEmpty { "An album" }, mark(now?.src == a.src && now.id == a.id)) {
                    store[com.prismtv.core.music.MusicSaver.PHOTOS_SETTING] =
                        com.prismtv.core.music.MusicSaver.store(com.prismtv.core.music.MusicSaver.Choice(a.src, a.id, a.title))
                }
            }
            if (!samplePhotos && photos.sources().isEmpty()) show("Sign in to Plex, Jellyfin or Emby for your photos (Settings › Accounts).")
            pop.show(rows, heading = "Screensaver photos")
        }
    }

    /** When a key was last pressed (the music screensaver opens after the box's screensaver time without one). */
    private var lastKeyAt = clockMs()
    private var saverAskedAt = 0L
    private var saverMinutes: Int? = null
    private var saverMinutesRead = Long.MIN_VALUE / 2
    private var awake = false

    /** The screensaver: the music one while music plays, else the box's own (the launcher's, or Android's). */
    fun openMusicSaver(): Boolean {
        if (!musicSaver.show()) return false
        // it lies over everything (a menu or the keyboard is still there after it)
        saverAskedAt = clockMs()
        return true
    }

    /**
     * Four times a second while Prism TV is on the screen (saver_tick): while music plays the screen is kept on, and
     * after the box's own screensaver time with no key the music screensaver opens. The box's time is read again
     * every five minutes.
     */
    fun saverTick() {
        val now = clockMs()
        val on = music.player.now != null && (music.player.playing || music.player.loading)
        if (on && now - saverMinutesRead > SAVER_READ_MS) {
            saverMinutesRead = now
            saverMinutes = platform.screensaverMinutes()
        }
        val keep = on && saverMinutes != null && player.item == null
        if (keep != awake) {
            awake = keep
            platform.keepAwake(keep)
        }
        musicSaver.tick()
        if (player.item == null && com.prismtv.core.music.MusicSaver.due(on, saverMinutes, now - lastKeyAt, musicSaver.open, now - saverAskedAt)) {
            openMusicSaver()
        }
    }

    /** Title page's and the menus' writes to the accounts. */
    private val cardActions: TitleActions by lazy { titleActions() }

    /** The card in focus that a long press of OK would open a menu for, and whether it is a page's (a title's). */
    private fun heldCard(): Pair<Title, Boolean>? = when (screen) {
        Screen.HOME -> home.held()?.let { it to false }
        Screen.FOLDER -> folder.held()?.let { it to false }
        Screen.SEARCH -> search.held()?.let { it to false }
        Screen.TITLE -> title.held()?.let { it to true }
        else -> null
    }?.takeIf { (t, _) -> t.kind == Kind.MOVIE || t.kind == Kind.TV || t.kind == Kind.EPISODE }

    /** A long press of OK can open a menu here (MainActivity then waits to see whether OK is held). */
    fun canHold(): Boolean = !startingUp && offer == null && !pop.isOpen && (keyboard.isSide ||
        !keyboard.isOpen && (screen == Screen.EDIT_HOME || heldCard() != null || (screen == Screen.MUSIC && music.page.canHold) || (screen == Screen.LIVE && live.canHold) || (screen == Screen.ALBUM && music.album.canHold) || (screen == Screen.NOW_PLAYING && music.nowPlaying.canHold) ||
            (screen == Screen.SEARCH && search.sideMode && !search.inResults) || (screen == Screen.SEARCH && searchRecentHeld())))

    /** A recent search (or their Clear row) has the focus on Search's own page: a hold opens its menu. */
    private fun searchRecentHeld(): Boolean = search.recentHeld() != null || search.onRecentClear

    /**
     * OK held (550 ms, the launcher's long press): the card's menu, as the add-on's (kodi_items.py on Home's and the
     * browse pages' cards, windows.card_menu on a title's episodes and More Like This). False when nothing in focus has
     * one: OK then does what it always does.
     */
    fun onHold(): Boolean {
        if (keyboard.isOpen) return keyboard.hold()
        if (screen == Screen.EDIT_HOME && !pop.isOpen) {
            editHome.onHold()
            return true
        }
        if (screen == Screen.MUSIC && music.page.canHold) {
            music.page.hold()
            return true
        }
        if (screen == Screen.ALBUM && music.album.canHold) {
            music.album.hold()
            return true
        }
        if (screen == Screen.NOW_PLAYING && music.nowPlaying.canHold) {
            music.nowPlaying.hold()
            return true
        }
        // a recent search: Remove from Recents, Clear Recent Searches (the Kodi skin's 0.99.140)
        if (screen == Screen.SEARCH && searchRecentHeld()) {
            val q = search.recentHeld()
            val rows = buildList {
                if (q != null) add(PopRow.of(com.prismtv.core.keyboard.RecentSearches.REMOVE) { search.forget(q) })
                add(PopRow.of(com.prismtv.core.keyboard.RecentSearches.CLEAR) { search.forget(null) })
            }
            pop.show(rows, heading = q ?: com.prismtv.core.keyboard.RecentSearches.HEADING)
            return true
        }
        if (screen == Screen.SEARCH && search.hold()) return true
        if (screen == Screen.LIVE && live.canHold) {
            live.onKey(Nav.MENU)
            return true
        }
        val (t, page) = heldCard() ?: return false
        val state = cardState(t)
        val rows = if (page) {
            // Full synopsis first for an episode with a plot its card shows (windows.card_menu), however short
            CardMenus.page(t, state, synopsis = t.kind == Kind.EPISODE && t.plot.isNotBlank() && !title.plotHidden(t))
        } else {
            CardMenus.home(t, state)
        }
        if (rows.isEmpty()) return false
        pop.show(rows.map { r -> PopRow(r.words, r.symbol, r.red, green = r.green) { runCardRow(t, r, page) } }, cardSpot.place(rows.size))
        return true
    }

    /** What a card's menu needs to know: watched (the kept history), on the watchlist, rated. */
    private fun cardState(t: Title): CardState {
        val ratingOf = if (t.kind == Kind.EPISODE) t.copy(kind = Kind.TV) else t
        val watched = runCatching {
            val ref = refOf(t) ?: return@runCatching false
            watchData.keptWatched().has(ref)
        }.getOrDefault(false)
        return CardState(
            watched = watched,
            listed = t.kind != Kind.EPISODE && cardActions.listed(t),
            canRate = cardActions.canRate(),
            rating = cardActions.rating(ratingOf),
            trailer = t.tmdb != 0,
        )
    }

    /** A film's or an episode's place in the watch history. */
    private fun refOf(t: Title): MediaRef? = when (t.kind) {
        Kind.MOVIE -> MediaRef.movie(mapOf("tmdb" to t.tmdb))
        Kind.EPISODE -> MediaRef.ep(mapOf("tmdb" to t.tmdb), t.season, t.episode)
        else -> null
    }

    /** The show an episode belongs to, as a title's page and the writes take it. */
    private fun showOf(t: Title): Title =
        if (t.kind != Kind.EPISODE) t else t.copy(kind = Kind.TV, title = t.showTitle.ifEmpty { t.title }, titleEn = t.showTitleEn, season = null, episode = null, progress = 0, subtitle = "", hide = null)

    private fun runCardRow(t: Title, r: MenuRow, page: Boolean) {
        when (r.does) {
            MenuDo.PLAY -> cardPlay(t, list = false, fromStart = false)
            MenuDo.RESUME -> cardPlay(t, list = false, fromStart = false)
            MenuDo.CHOOSE -> cardPlay(t, list = true, fromStart = false)
            MenuDo.RESTART -> cardPlay(t, list = false, fromStart = true)
            MenuDo.DETAILS, MenuDo.GO_TO_SHOW -> if (page && t.kind != Kind.EPISODE) title.open(t, over = true) else openTitle(t)
            // the episode's whole synopsis in the same pop-up as the Spotlight's MORE (windows._full_text)
            MenuDo.SYNOPSIS -> fullText = com.prismtv.tv.home.FullText(
                t.title.ifBlank { "Episode ${t.episode ?: 1}" },
                listOf("Season ${t.season ?: 1}, Episode ${t.episode ?: 1}", Titles.episodeLine(t)).filter { it.isNotEmpty() }.joinToString(" · "),
                t.plot,
            )
            MenuDo.TRAILER -> playTrailer(showOf(t))
            MenuDo.WATCHLIST_ADD -> cardActions.list(t, true)
            MenuDo.WATCHLIST_REMOVE -> cardActions.list(t, false)
            MenuDo.RATE -> rateMenu(showOf(t))
            MenuDo.WATCHED -> markMany(listOf(t), true)
            MenuDo.EPISODE_WATCHED -> {
                val ref = refOf(t)
                // watched before (a series watched again): Next Episodes follows this round from here
                if (ref != null && runCatching { watchData.keptHas(ref) }.getOrDefault(false)) ref.showKey()?.let(rewatches::begin)
                // the box's own place goes too, so the episode leaves Continue Watching at once
                progress.keepPlace(com.prismtv.core.play.Playing(t.tmdb, t.imdb, t.season, t.episode), 0, 0)
                markMany(listOf(t), true, "Episode marked as watched")
            }
            MenuDo.UNWATCHED -> markMany(listOf(t), false)
            MenuDo.SEASON_WATCHED -> seasonOf(t, page) { eps -> markMany(CardMenus.aired(eps, today()), true, "Season ${t.season} marked as watched") }
            MenuDo.EARLIER_WATCHED -> markMany(CardMenus.aired(title.episodesBefore(), today()), true, "Earlier episodes marked as watched")
            MenuDo.HIDE -> t.hide?.let { h ->
                hiddenRows.hide(h)
                show(if (h.row == "continue") "Removed from Continue Watching" else "Removed from Next Episodes")
                background { home.refresh() }
                publishCards()
            }
        }
    }

    private fun today(): String = java.time.LocalDate.now().toString()

    private val trailers by lazy { com.prismtv.core.play.TrailerFinder(web?.http ?: NoWeb) }

    /**
     * Trailers on Home (Settings › Playback › Trailers): rest on a title and its trailer plays behind the page. From
     * IMDb whatever Trailers from says (YouTube's player may not be drawn under the rows).
     */
    private val homeTrailerFind: (Title, (String?) -> Unit) -> Unit = { t, done ->
        background {
            val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val title = showOf(t)
                    val imdb = title.imdb.ifEmpty { feed().details(title)?.imdb.orEmpty() }
                    if (imdb.isEmpty()) null else trailers.find(imdb, com.prismtv.core.play.Trailers.maxHeight(store["trailer_from"]))
                }.getOrNull()
            }
            done(url)
        }
    }

    val homeTrailer = com.prismtv.tv.home.HomeTrailer(store, platform.trailerVideo, find = homeTrailerFind, now = clockMs)

    /** A title card's own trailer (Settings › Playback › Trailers › Trailer on a title's card). */
    val cardTrailer = com.prismtv.tv.home.CardTrailer(store, platform.trailerVideo, find = homeTrailerFind, now = clockMs)

    /** Home's trailer looks at what is in front (twice a second, and after each key). */
    fun trailerTick() {
        // music queued (playing, starting, between songs or paused) keeps both trailers quiet: one sound at a time, as
        // Kodi's Player.HasAudio (a song still being found used to let Home's trailer start over it)
        val musicOn = music.player.now != null
        cardTrailer.tick(title.title, ready = title.staged && title.textIn, open = screen == Screen.TITLE && title.canStage && !sampleTitles && !musicOn)
        val onHome = screen == Screen.HOME && offer == null && !startingUp
        val focused = if (home.area == com.prismtv.tv.home.HomeArea.ROWS || home.area == com.prismtv.tv.home.HomeArea.SPOTLIGHT) home.focused else null
        val busy = player.item != null || musicOn || sampleTitles
        homeTrailer.tick(focused, onHome, busy, canStart = !pop.isOpen && !keyboard.isOpen)
    }
    private var trailerAsk = 0

    /**
     * A title's trailer (an episode's is its show's): from IMDb in Prism TV's player, or from YouTube in YouTube's own
     * player inside Prism TV or in the box's YouTube app, as Settings › Playback › Trailers from says (trailers.lookup).
     */
    fun playTrailer(t: Title) {
        val title = showOf(t)
        val ask = ++trailerAsk
        val from = store["trailer_from"]
        show("Finding the trailer…")
        background {
            if (com.prismtv.core.play.Trailers.fromYoutube(from)) {
                val key = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { com.prismtv.core.play.Trailers.youtubeKey(tmdb?.videos(title.kind, title.tmdb)) }.getOrDefault("")
                }
                if (ask != trailerAsk) return@background
                when {
                    key.isEmpty() -> show("No trailer found.")
                    from == com.prismtv.core.play.Trailers.YOUTUBE_HERE -> playYoutube(key, title.title)
                    !platform.openYoutube(key) -> show("Trailers from YouTube need the YouTube app on this box.")
                }
                return@background
            }
            val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val imdb = title.imdb.ifEmpty { feed().details(title)?.imdb.orEmpty() }
                    trailers.find(imdb, com.prismtv.core.play.Trailers.maxHeight(from))
                }.getOrNull()
            }
            if (ask != trailerAsk) return@background
            if (url == null) {
                show("No trailer found.")
                return@background
            }
            playClip(title, url)
        }
    }

    /**
     * A trailer or an extra in Prism TV's player. Stopped, or over, the page it was started from is back as it was: the
     * title's page, never Home in its place (his word for Kodi, 30 Dec 2026), or the page a card's menu was opened on.
     */
    internal fun playClip(t: Title, url: String) {
        playerFrom = if (screen == Screen.PLAYER) playerFrom else screen
        screen = Screen.PLAYER
        quietForVideo()
        player.startTrailer(PlayItem(t.copy(progress = 0, subtitle = "", hide = null)), url)
    }

    /** A title's Trailers & Extras, from where Settings › Playback › Trailers from says. */
    private suspend fun extrasOf(t: Title): List<com.prismtv.core.play.Extra> {
        if (sampleTitles) return SampleFeed.extras(t)
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (com.prismtv.core.play.Trailers.fromYoutube(store["trailer_from"])) com.prismtv.core.play.Extras.fromTmdb(tmdb?.videos(t.kind, t.tmdb), t.englishTitle)
            else trailers.extras(t.imdb, t.englishTitle)
        }
    }

    /** One of them, full screen, as the Trailer button plays the trailer. */
    private fun playExtra(t: Title, x: com.prismtv.core.play.Extra) {
        val ask = ++trailerAsk
        val from = store["trailer_from"]
        if (x.youtube) {
            when {
                from != com.prismtv.core.play.Trailers.YOUTUBE_APP -> playYoutube(x.id, "${t.title} · ${x.name}")
                !platform.openYoutube(x.id) -> show("Trailers from YouTube need the YouTube app on this box.")
            }
            return
        }
        background {
            val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { trailers.link(x.id, com.prismtv.core.play.Trailers.maxHeight(from)) }.getOrNull()
            }
            if (ask != trailerAsk) return@background
            if (url == null) {
                show("This video can’t be played.")
                return@background
            }
            playClip(t.copy(title = "${t.title} · ${x.name}"), url)
        }
    }

    /** Where Back from a YouTube trailer goes. */
    private var youtubeFrom = Screen.TITLE

    /** A trailer in YouTube's own player inside Prism TV (Trailers from › YouTube). */
    val youtube = com.prismtv.tv.trailer.YoutubeModel(
        appId = platform.appId,
        say = ::show,
        openApp = { platform.openYoutube(it) },
        close = { if (screen == Screen.YOUTUBE) screen = youtubeFrom },
    )

    /**
     * A song no music source has, in YouTube's own player (music's last resort): the music stays (its queue goes on
     * when [over] is told), Back returns to the music page it came from.
     */
    private fun playSongOnYoutube(key: String, name: String, over: (com.prismtv.tv.trailer.YoutubeEnd) -> Unit): Boolean {
        val from = screen
        if (!youtube.open(key, name, over)) return false
        if (from != Screen.YOUTUBE) youtubeFrom = from
        screen = Screen.YOUTUBE
        return true
    }

    /**
     * Music videos one after another, full screen (Trung, 28 Dec 2026): a YouTube video in YouTube's own player, a
     * Jellyfin or Emby one in Prism TV's player; Up Next is the videos to come, YouTube's picks at the end.
     */
    val musicVideos: com.prismtv.tv.music.MusicVideoModel = com.prismtv.tv.music.MusicVideoModel(
        picks = { v -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { music.hub.videosAfter(v) } },
        stream = { v -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { music.hub.videoStream(v) } },
        youtube = { v, over -> musicVideoOnYoutube(v, over) },
        server = { v, s -> musicVideoInPlayer(v, s) },
        pauseMusic = {
            // a song playing in YouTube's player stops (its player is needed); any other pauses, to go back to; one still
            // being asked for stops (Kodi 0.99.144: it started behind the video once its link came)
            when {
                music.player.onYoutube.isNotEmpty() -> music.stopForVideo()
                music.player.loading -> music.player.stop()
                music.player.playing -> music.player.toggle()
            }
            platform.stopHello()
        },
        done = {
            if (screen == Screen.YOUTUBE && youtube.key != null) youtube.finish()
            if (screen == Screen.PLAYER && player.item == null) screen = playerFrom
        },
        say = ::show,
        background = background,
        subtitleWords = { youtube.captionsWords },
        nextSubtitles = { youtube.nextCaptions() },
        watched = { v -> background { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { music.library.videoWatched(v) } } } },
    )

    /** A music video in YouTube's own player; the page it was started from stays where Back goes. */
    private fun musicVideoOnYoutube(v: com.prismtv.core.music.MusicItem, over: (com.prismtv.tv.trailer.YoutubeEnd) -> Unit): Boolean {
        val from = when (screen) {
            Screen.PLAYER -> {
                // a server's video before it: Prism TV's player steps aside
                if (player.item?.musicVideo == true) player.stopAndClose(keepPlace = false, leave = false)
                playerFrom
            }
            Screen.YOUTUBE -> youtubeFrom
            else -> screen
        }
        val words = if (v.artist.isEmpty()) v.title else "${v.artist} – ${v.title}"
        if (!youtube.open(v.id, words, over)) return false
        youtubeFrom = from
        screen = Screen.YOUTUBE
        return true
    }

    /** A Jellyfin or Emby music video in Prism TV's player (nothing kept, nothing sent to an account). */
    private fun musicVideoInPlayer(v: com.prismtv.core.music.MusicItem, s: com.prismtv.core.music.MusicStream) {
        val from = when (screen) {
            Screen.PLAYER -> playerFrom
            Screen.YOUTUBE -> youtubeFrom.also { if (youtube.key != null) youtube.finish() }
            else -> screen
        }
        val t = Title(Kind.MOVIE, title = v.title, plot = v.artist, poster = v.art, fanart = v.art, landscape = v.art)
        val file = com.prismtv.core.stremio.Stream(s.url, s.headers, s.via, "", "", "", 0, s.via)
        startPlaying(PlayItem(t, fromStart = true, untracked = true, musicVideo = true), listOf(Sources.describe(file, 0)), 0, fallBack = false, from = from)
    }

    fun playYoutube(key: String, name: String) {
        if (screen != Screen.YOUTUBE) youtubeFrom = screen
        if (youtube.open(key, name)) {
            quietForVideo()
            screen = Screen.YOUTUBE
        } else {
            show("No trailer found.")
        }
    }

    /**
     * Play from a card's menu: as Play on its page (the source list, or the first source as Settings › Playback says),
     * from where it was stopped unless [fromStart]; [list]: Choose a source.
     */
    private fun cardPlay(t: Title, list: Boolean, fromStart: Boolean) {
        if (t.server != null) {
            playServer(t, fromStart)
            return
        }
        val resume = if (fromStart) 0.0 else t.progress.toDouble()
        val item = when (t.kind) {
            Kind.EPISODE -> PlayItem(showOf(t), season = t.season, episode = t.episode, episodeName = t.title, still = t.still, episodePlot = t.plot, resumePercent = resume, fromStart = fromStart)
            Kind.MOVIE -> PlayItem(t.copy(progress = 0, subtitle = "", hide = null), resumePercent = resume, fromStart = fromStart)
            else -> return
        }
        if (screen != Screen.TITLE) leaving()
        play(item, list)
    }

    /**
     * Spotlight's Play, as Play on the title's page (TitleWindow._setup_movie / _setup_show): a film from where it was
     * stopped; a show's part-watched episode, else the next after the last watched, else S1 E1.
     */
    private fun playSpot(t: Title) {
        if (t.kind != Kind.MOVIE && t.kind != Kind.TV) {
            openTitle(t)
            return
        }
        val rows = watchRows
        background {
            val aim = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    when {
                        rows == null || t.tmdb == 0 -> null
                        t.kind == Kind.MOVIE -> rows.movieTarget(t.tmdb)
                        else -> rows.showTarget(t.tmdb)
                    }
                }.getOrNull()
            }
            val plain = t.copy(progress = 0, subtitle = "", hide = null)
            if (t.kind == Kind.MOVIE) {
                leaving()
                play(PlayItem(plain, resumePercent = aim?.percent ?: 0.0), false)
                return@background
            }
            val s = aim?.season ?: 1
            val n = aim?.episode ?: 1
            val ep = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { feed().episodes(plain, s).firstOrNull { it.episode == n } }.getOrNull()
            }
            leaving()
            play(PlayItem(plain, s, n, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty(), resumePercent = aim?.percent ?: 0.0), false)
        }
    }

    /** The list of ten ratings for a film or a show (ratings_mine.ask), Remove my rating last when there is one. */
    private fun rateMenu(t: Title) {
        val now = cardActions.rating(t)
        val rows = (10 downTo 1).map { n -> PopRow("$n · ${TitleModel.rateWords(n)}", if (n == now) "check_circle" else null) { cardActions.rate(t, n) } } +
            listOfNotNull(PopRow.of("Remove my rating") { cardActions.rate(t, 0) }.takeIf { now > 0 })
        pop.show(rows, heading = "Rate ${t.title}", at = if (now > 0) 10 - now else 0)
    }

    /** An episode's season (on its page, the episodes on show; elsewhere asked of TMDb), then [then] with them. */
    private fun seasonOf(t: Title, page: Boolean, then: (List<Title>) -> Unit) {
        val s = t.season ?: return
        if (page && title.season == s && title.episodes.isNotEmpty()) {
            then(title.episodes)
            return
        }
        background {
            val eps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { feed().episodes(showOf(t), s) }.getOrDefault(emptyList())
            }
            if (eps.isEmpty()) show("Season $s couldn’t be read.") else then(eps)
        }
    }

    /**
     * Mark films or episodes watched or unwatched (actions.mark and mark_many): to every account the Sync page sends to,
     * and at once in the kept history; Home's rows follow.
     */
    private fun markMany(titles: List<Title>, on: Boolean, done: String? = null) {
        if (titles.isEmpty()) {
            show("Nothing to mark: none of those episodes has aired yet.")
            return
        }
        val targets = writes.targets()
        if (targets.isEmpty()) {
            show("Choose an account to send to first (Settings › Accounts › Sync).")
            return
        }
        val refs = titles.map { t ->
            if (t.kind == Kind.EPISODE) WriteRef("episode", t.tmdb, t.imdb, t.season, t.episode, t.showTitleEn.ifEmpty { t.showTitle.ifEmpty { t.title } }) else writeRef(t)
        }
        background {
            val failed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { writes.watched(refs, on) }
            if (failed.size == targets.size) {
                show("Not marked (${names(failed)} didn’t answer).")
                return@background
            }
            watchData.marked(titles.mapNotNull(::refOf), on)
            val words = done ?: if (on) "Marked as watched" else "Marked as unwatched"
            show(words + if (failed.isNotEmpty()) " (not sent to ${names(failed)})" else "")
            if (screen == Screen.TITLE) {
                title.refresh()
                title.refreshTarget()
            }
            home.refresh()
            publishCards()
        }
    }

    /** Titles removed by hand from Continue Watching and Next Episodes (a card's menu). */
    private val hiddenRows = HiddenRows(accountsData.keep)

    /** Shows watched again: Next Episodes follows this round (Mark episode as watched, or an episode watched again). */
    private val rewatches = com.prismtv.core.sync.Rewatches(accountsData.keep, clockMs)

    /** Continue Watching, Next Episodes and Recently Watched, as Home's rows take them. */
    private val watchRows: WatchRows? = browse?.let { WatchRows(watchData, it, hidden = { hiddenRows.snapshot() }, rewatches = { rewatches.snapshot() }) }

    /** What the watch rows depend on (the main source, who is signed in): when it changes, Home's rows follow. */
    private fun watchStamp(): String = watchData.source + "|" + accountsData.sync.rows().joinToString(",") { "${it.id}:${it.read}" } +
        "|" + listOf(accountsData.plex.ready(), accountsData.jellyfin.ready(), accountsData.emby.ready()).joinToString(",")
    private var lastWatchStamp = ""

    init {
        tmdbFeed?.own = { id -> mediaServers.row(id) ?: watchRows?.load(id) ?: liveRecentRow(id) }
        // an account brought news behind a kept copy, or something stopped playing here: the rows load again in place
        watchData.onRefreshed = {
            background { home.refresh() }
            publishCards()
            alertsAt = Long.MIN_VALUE / 2
            background { alertsTick() }
        }
        progress.stopped = { p, percent ->
            // an episode watched to its end again: its show is being watched again, and Next Episodes follows this round
            p.ref?.takeIf { !p.film && percent >= com.prismtv.core.sync.WatchData.DONE_PERCENT }?.let { ref ->
                if (runCatching { watchData.keptHas(ref) }.getOrDefault(false)) ref.showKey()?.let(rewatches::begin)
            }
            watchData.stopped(p.ref, percent)
            background { home.refresh() }
            // the launcher's cards and the alerts wait for the history's refresh that Stop starts (onRefreshed does
            // them with what it brings), or for the half-minute tick AFTER_STOP_MS on if it brings nothing: run beside
            // it, they read the same history at the same moment (the Shield, 25 Dec 2026: the Java heap at its 512 MB
            // limit just after Stop, with the alerts, the history and a Home row all busy at once)
            val now = clockMs()
            lastPublish = now - PUBLISH_MS + AFTER_STOP_MS
            alertsAt = now - Alerts.FRESH_MS + AFTER_STOP_MS
        }
    }

    private var lastPublish = Long.MIN_VALUE / 2
    private val publishing = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Continue Watching, Next Episodes and Recommended for the launcher (his ask, 9 Dec 2026: Prism TV in the
     * launcher's widgets and Spotlight): when what you watch changes, when the app leaves the screen, and every
     * quarter of an hour while it is open. Recommended is "because you watched", else what's trending.
     */
    fun publishCards() {
        val rows = watchRows ?: return
        val b = browse ?: return
        if (sampleTitles || tmdbKey().let { it.apiKey.isEmpty() && it.token.isEmpty() }) return
        if (!publishing.compareAndSet(false, true)) return
        lastPublish = clockMs()
        background {
            try {
                val cards = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    LauncherCards(
                        continuing = runCatching { rows.continueAll() }.getOrDefault(emptyList()),
                        next = runCatching { rows.nextUp() }.getOrDefault(emptyList()),
                        recommended = runCatching { rows.recommended(limit = 20).ifEmpty { b.trending("all").take(20) } }.getOrDefault(emptyList()),
                    )
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { platform.publishCards(cards) } }
            } finally {
                publishing.set(false)
            }
        }
    }

    /**
     * A Prism TV link from the launcher's cards: plays a film or an episode from where it was stopped, or opens a
     * title's page. False when it isn't one.
     */
    fun openLink(text: String?): Boolean {
        val link = Link.parse(text) ?: return false
        val b = browse ?: return false
        background {
            val page = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                b.details(if (link.kind == Kind.MOVIE) Kind.MOVIE else Kind.TV, link.tmdb)
            }
            if (page == null) {
                show("Couldn’t open that title. Check the TMDb key in Settings › Accounts.")
                return@background
            }
            if (player.item != null) player.stopAndClose(keepPlace = true)
            screen = Screen.HOME
            when {
                !link.play -> openTitle(page)
                link.kind == Kind.MOVIE -> {
                    leaving()
                    play(PlayItem(page, resumePercent = link.percent), list = false)
                }
                else -> {
                    val ep = b.episodes(page, link.season ?: 1).firstOrNull { it.episode == link.episode }
                    leaving()
                    play(PlayItem(page, link.season, link.episode, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty(), resumePercent = link.percent), list = false)
                }
            }
        }
        return true
    }

    /**
     * The add-ons' answers, without what Settings › Sources and media leaves out: cinema recordings (Hide cinema
     * recordings), the formats switched on in Hide sources by format (for a TV or box that can't show them), sources
     * under the Minimum quality and over the Highest quality.
     */
    private fun findSources(links: List<String>, p: PlayItem): List<Sources.Found> {
        val found = Sources.find(http, links, p.type, p.title.imdb, p.season, p.episode, manifests)
        val noCam = store.bool("hide_cam")
        val hidden = com.prismtv.core.sources.SourceFilters.hidden { store[it] }
        val most = com.prismtv.core.sources.SourceFilters.most(store[com.prismtv.core.sources.SourceFilters.MAX_QUALITY])
        val least = when (store["min_quality"]) {
            "720p" -> 720
            "1080p" -> 1080
            "4k" -> 2160
            else -> 0
        }
        return found.map { f ->
            f.copy(
                sources = f.sources.filter { s ->
                    !(noCam && s.cam) && (least == 0 || s.resolution >= least) && com.prismtv.core.sources.SourceFilters.keeps(s, hidden, most)
                },
            )
        }
    }

    /** Servers that didn't answer lately (15 minutes) and files found not cached lately (6 hours): host or file -> until. */
    private val silentHosts = HashMap<String, Long>()
    private val notReady = HashMap<String, Long>()

    /** Where the version played last is kept: per show (the next episode plays the same kind), or per film. */
    private fun rememberKey(p: PlayItem) = if (p.isEpisode || p.title.kind == Kind.TV) "remember_tv_${p.title.tmdb}" else "remember_movie_${p.title.tmdb}"

    private fun remembered(p: PlayItem): Sources.Remembered? {
        val o = accountsData.keep.json(rememberKey(p))
        if (o.isEmpty()) return null
        val profile = o.filterKeys { it.startsWith("p_") }.map { (k, v) -> k.removePrefix("p_") to v.str }.toMap()
        return Sources.Remembered(o["filename"].str, o["binge_group"].str, profile, hash = o["hash"].str, pack = o["pack"].str, addon = o["addon"].str, release = o["release"].str)
    }

    /** Kept after a source starts playing: the next episode (or the film again) prefers it. */
    fun rememberSource(p: PlayItem, s: Source) {
        val r = Sources.remember(s)
        accountsData.keep.putJson(
            rememberKey(p),
            mapOf(
                "filename" to r.filename, "binge_group" to r.bingeGroup, "hash" to r.hash, "pack" to r.pack, "addon" to r.addon, "release" to r.release,
            ) + r.profile.mapKeys { "p_" + it.key },
        )
    }

    /** The second language when its sources come straight after the top pick (Settings › Languages), else null. */
    private fun secondFirst(): String? {
        val second = store["lang_second"]
        return if (second.isEmpty() || second == "none" || store["lang_second_first"] == "false") null else second
    }

    /** Settings › Playback › Switch sources automatically: a source that doesn't play hands over to the next one. */
    private fun switchesSources() = store[AndroidCatalogue.SWITCH_SOURCES] != "false"

    /** The add-on's order (player._play): failed servers and not-ready files marked, the last version first, sorted. */
    private fun orderSources(p: PlayItem, list: List<Source>): List<Source> {
        val now = clockMs()
        silentHosts.values.removeAll { it < now }
        notReady.values.removeAll { it < now }
        val known = Sources.markNotReady(Sources.markSilent(list.map { it.copy(remembered = false) }, silentHosts.keys), notReady.keys)
        // a file named as another episode than the one asked for, or sent as one lately: last, and tagged
        val marked = Sources.markOtherEpisodes(
            known, p.season, p.episode, wrong = if (p.isEpisode) otherFiles(episodeMark(p)) else emptyMap(),
            byName = com.prismtv.core.sources.EpisodeNames.judged(p.title), badPacks = if (p.isEpisode) badPacks(p) else emptySet(),
        )
        // Fit sources to my connection: too big for the speed measured (or chosen) after those that fit
        val limit = com.prismtv.core.sources.SourceFit.limitMbit(store[com.prismtv.core.sources.SourceFit.ID], store[com.prismtv.core.sources.SourceFit.SPEED])
        val sized = Sources.markHeavy(marked, com.prismtv.core.sources.SourceFit.runtime(p.title.runtime, p.isEpisode), limit)
        return Sources.arrange(Sources.carryOn(sized, remembered(p)), sort = store["source_sort"].ifEmpty { "recommended" }, second = secondFirst())
    }

    /** A source whose server didn't answer: last in the list for 15 minutes. */
    fun sourceSilent(s: Source) {
        Sources.hostOf(s.stream.url).takeIf { it.isNotEmpty() }?.let { silentHosts[it] = clockMs() + 15 * 60_000L }
    }

    /** A source the debrid service hasn't got yet (its "downloading" clip played): not cached for 6 hours. */
    fun sourceNotReady(s: Source) {
        Sources.fileMark(s).takeIf { it.isNotEmpty() }?.let { notReady[it] = clockMs() + 6 * 3_600_000L }
    }

    private fun episodeMark(p: PlayItem) = "${p.title.tmdb}:${p.season}:${p.episode}:"

    /**
     * The files whose server sent another episode than [of]'s ([sourceOtherEpisode]): each one's mark -> the episode it
     * holds. Kept for 30 days, the newest [OTHER_FILES] (as Kodi's 0.99.140): "until|S01E01" by "show:season:episode:mark".
     */
    private fun otherFiles(of: String): Map<String, String> = accountsData.keep.json(OTHER_FILES_KEY)
        .filter { (k, v) -> k.startsWith(of) && (v.str.substringBefore('|').toLongOrNull() ?: 0) > clockMs() }
        .map { (k, v) -> k.removePrefix(of) to v.str.substringAfter('|') }.toMap()

    /** The show's season packs ([Sources.packMark]) that sent another episode's file lately, for any of its episodes. */
    private fun badPacks(p: PlayItem): Set<String> = accountsData.keep.json(OTHER_PACKS_KEY)
        .filter { (k, v) -> k.startsWith("${p.title.tmdb}:") && (v.str.toLongOrNull() ?: 0) > clockMs() }
        .keys.map { it.substringAfter(':') }.toSet()

    /** [s]'s server sent another episode's file than [p]'s: last and tagged in that episode's list for 30 days. */
    fun sourceOtherEpisode(p: PlayItem, s: Source) {
        val now = clockMs()
        val kept = accountsData.keep.json(OTHER_FILES_KEY).mapValues { it.value.str }.filterValues { (it.substringBefore('|').toLongOrNull() ?: 0) > now }
        val mark = episodeMark(p) + Sources.linkMark(s)
        val all = (kept - mark).entries.toList().takeLast(OTHER_FILES - 1).associate { it.key to it.value } + (mark to "${now + 30 * 24 * 3_600_000L}|${s.otherEpisode}")
        accountsData.keep.putJson(OTHER_FILES_KEY, all)
        // its season pack goes last for every episode of the show (as Kodi's 0.99.141)
        val pack = Sources.packMark(s)
        if (pack.isNotEmpty()) {
            val packs = accountsData.keep.json(OTHER_PACKS_KEY).mapValues { it.value.str }.filterValues { (it.toLongOrNull() ?: 0) > now }
            val own = "${p.title.tmdb}:$pack"
            accountsData.keep.putJson(OTHER_PACKS_KEY, (packs - own).entries.toList().takeLast(OTHER_FILES - 1).associate { it.key to it.value } + (own to "${now + 30 * 24 * 3_600_000L}"))
        }
        if (sources.item == p) sources.otherEpisode(s)
    }

    /**
     * A show's learnt credits lengths ([CreditsGuess]): the show played last goes last, and only the latest
     * [CreditsGuess.SHOWS] are kept.
     */
    private fun keepCreditsLine(show: String, line: String) {
        val kept = accountsData.keep.json(CreditsGuess.STORE).mapValues { it.value.str }
        val others = (kept - show).entries.toList().takeLast(CreditsGuess.SHOWS - 1).associate { it.key to it.value }
        accountsData.keep.putJson(CreditsGuess.STORE, others + (show to line))
    }

    /** The source list, over the title's page. */
    val sources = SourcesModel(
        motion,
        worker,
        links = { addonLinks.forStreams() },
        find = ::findSources,
        play = { p, list, at -> startPlaying(p, list, at, fallBack = switchesSources(), from = Screen.SOURCES) },
        close = { screen = sourcesFrom },
        order = ::orderSources,
        sort = { store["source_sort"].ifEmpty { "recommended" } },
        setSort = { store["source_sort"] = it },
        imdbOf = { t -> feed().details(t)?.imdb.orEmpty() },
    )

    /** Where Back from the source list goes: the title's page, or Home (a Continue Watching card). */
    private var sourcesFrom = Screen.TITLE

    /** Where Back from the player goes: the source list, or the title's page (Play the first source). */
    private var playerFrom = Screen.TITLE

    /** Back was pressed in a playing film: it plays on behind the pages (until it ends, stops or comes back in front). */
    private var behind by mutableStateOf(false)

    /**
     * A film plays on behind the pages (Back from the player while it played; Trung, 13 Dec 2026: "it still plays in
     * the backdrop and you can browse the hub"): Home shows it where its picture was, as the skin's videowindow.
     */
    val filmBehind: Boolean get() = behind && player.item != null && screen != Screen.PLAYER

    /** Settings › Playback › Back during a film: browse with it playing (on), or stop it (off). */
    private fun browseWhilePlaying(): Boolean {
        if (store[AndroidCatalogue.BACK_BROWSE] == "false") return false
        behind = true
        leaving()
        screen = Screen.HOME
        return true
    }

    /** The film back in front, full screen (Now Playing's card in the Control Centre). */
    fun backToFilm() {
        if (player.item == null) return
        behind = false
        screen = Screen.PLAYER
        player.backInFront()
    }

    val player: PlayerModel = PlayerModel(
        worker,
        engine = { sampleEngine ?: platform.engine },
        progress = { progress },
        say = ::show,
        failed = { p, list, s ->
            if (sources.item != p) sources.open(p, given = list)
            sources.reopenAfter(s, player.whyNot)
            screen = Screen.SOURCES
        },
        close = {
            sampleEngine = null
            // Back or Stop on a server's music video: the videos stop there
            musicVideos.closed()
            if (behind && screen != Screen.PLAYER) {
                // it ended or stopped behind the pages: the page in front stays
                behind = false
            } else {
                behind = false
                screen = playerFrom
                // Recently Watched has the channel first now
                if (playerFrom == Screen.LIVE) live.returned()
            }
            if (liveRowStale) {
                liveRowStale = false
                background { home.refresh() }
            }
        },
        clock = clockMs,
        played = { p, s ->
            rememberSource(p, s)
            // Back goes to the list: on the source that plays, not on the one chosen that didn't
            if (sources.item == p) sources.playingNow(s)
        },
        notReady = ::sourceNotReady,
        setup = { p -> playerSetup(p) },
        screen = { shape -> sampleEngine == null && platform.screenFor(shape, RateMatch.of(store[RateMatch.ID]), store[ResolutionMatch.ID] == "true") },
        screenWould = { shape -> sampleEngine == null && platform.screenWould(shape, RateMatch.of(store[RateMatch.ID]), store[ResolutionMatch.ID] == "true") },
        screenShown = { ms -> platform.screenShown(ms) },
        // a box that switches the TV itself (Amlogic's Automatic frame rate) gets a moment first: two switchers fought
        // on the AM9 Pro (24 Dec 2026), but its own switching didn't always come (Dolby Vision once it plays is left to it)
        boxSwitches = { platform.caps.boxSwitches },
        preflight = { sampleEngine == null && RateMatch.of(store[RateMatch.ID]) != RateMatch.OFF },
        streams = { p, list, s ->
            if (sources.item != p) sources.open(p, given = list)
            sources.reopenAt(s)
            sourcesFrom = playerFrom.takeIf { it != Screen.SOURCES } ?: sourcesFrom
            screen = Screen.SOURCES
        },
        hideAfterMs = { (store["osd_hide_secs"].toLongOrNull() ?: 5L) * 1000 },
        setting = { store[it] },
        creditsLine = { show -> accountsData.keep.json(CreditsGuess.STORE)[show]?.str.orEmpty() },
        creditsLearnt = ::keepCreditsLine,
        nextEpisode = { p -> if (sampleEngine != null) SampleEngine.next.takeIf { p == SampleEngine.item } else nextEpisode(p) },
        playNext = { next -> play(next, list = false, auto = true) },
        subtitlesFor = { p -> if (sampleEngine != null) emptyList() else subtitlesAhead(p) },
        subtitleOffers = { p -> if (sampleEngine != null) SampleEngine.offers else addonSubtitleOffers(p) },
        fetchSubtitle = { o -> if (sampleEngine != null) SampleEngine.fetched(o) else fetchAddonSubtitle(o) },
        segmentsOf = { p, length ->
            val film = !p.isEpisode
            if (sampleEngine != null) {
                SampleEngine.segmentsOf(p)
            } else {
                Segments.params(p.title.tmdb, p.title.imdb, p.season, p.episode, film, length)?.let { q ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Segments.fetch(http, segmentCache, q, length, clockMs()) }
                } ?: emptyMap()
            }
        },
        moreLike = { p ->
            if (sampleEngine != null) {
                SampleEngine.more
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val page = p.title.takeIf { it.recommendations.isNotEmpty() } ?: runCatching { feed().details(p.title) }.getOrNull()
                    val more = page?.recommendations.orEmpty().filter { it.kind == Kind.MOVIE || it.kind == Kind.TV }
                    // title logos over the screen and on the cards, as on the title page's row
                    runCatching { feed().logos(more.take(12)) + more.drop(12) }.getOrDefault(more)
                }
            }
        },
        nextFresh = { next ->
            if (sampleEngine != null) {
                true
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val marks = watchRows?.let { r -> runCatching { r.episodeMarks(next.title.tmdb) }.getOrNull() }
                    val k = (next.season ?: 0) to (next.episode ?: 0)
                    marks == null || (k !in marks.watched && (marks.part[k] ?: 0) !in 2..94)
                }
            }
        },
        endPick = { t, playIt ->
            sampleEngine = null
            behind = false
            if (playIt) playSpot(t) else openTitle(t)
        },
        endUp = {
            // it came while the film played on behind the pages (the add-on's: over Home): the player in front
            if (filmBehind) {
                behind = false
                screen = Screen.PLAYER
            }
        },
        silent = ::sourceSilent,
        otherEpisode = ::sourceOtherEpisode,
        events = { party.event(it) },
        party = { party.people },
        watchParty = { party.start() },
        browse = ::browseWhilePlaying,
        musicVideoEnded = { musicVideos.serverEnded() },
        musicList = { musicVideos.openList() },
        soundOff = platform::soundOff,
        inTurn = { l, at -> Sources.inTurn(l, at, store["source_sort"].ifEmpty { "recommended" }, store["lang_main"].ifEmpty { "en" }, secondFirst()) },
        online = { platform.network().connected },
        toServer = { ref, what, at, length, paused ->
            val took = mediaServers.report(ref, what, at, length, paused)
            if (what == "stop") {
                // the server's Continue Watching and Next Up changed: its rows are read again
                mediaServers.forget()
                if (took) background { home.refresh() }
            }
        },
        episodesBar = com.prismtv.tv.title.SeasonsBar(motion, ::feed),
        showOf = { p ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val show = p.title.takeIf { it.seasonList.isNotEmpty() } ?: runCatching { feed().details(p.title) }.getOrNull() ?: return@withContext null
                val rows = watchRows
                val marks = rows?.let { r -> runCatching { r.episodeMarks(show.tmdb) }.getOrNull() } ?: com.prismtv.core.sync.EpisodeMarks()
                val next = rows?.let { r -> runCatching { r.showTarget(show.tmdb) }.getOrNull() }?.let { a -> a.season?.let { it to (a.episode ?: 1) } }
                Triple(show, marks, next)
            }
        },
        playPicked = { p -> play(p, list = false) },
        castOf = { p ->
            if (sampleEngine != null) SampleFeed.cast(p.title, p.season, p.episode) else feed().cast(p.title, p.season, p.episode)
        },
        alsoStopped = {
            if (sampleEngine != null) {
                SampleFeed.going()
            } else {
                val all = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { watchRows?.continueTogether(30).orEmpty() }
                siftedTmdb?.sifted(all) ?: all
            }
        },
        openPerson = ::personFromFilm,
        carryOnWith = { t ->
            sampleEngine = null
            behind = false
            if (!playCard(t)) openTitle(t)
        },
    )

    /**
     * A person picked in the player's Cast (his ask of 29 Dec 2026): their page over the video, which waits paused
     * behind it; Back from the page is the video again, playing on. In a Watch Party it plays on (a pause would be
     * everyone's). With an age limit set there are no people's pages.
     */
    private fun personFromFilm(c: com.prismtv.core.browse.Credit) {
        if (lock.limits.limit != null) return show("Not in this profile")
        val held = player.playing && party.people == null
        if (held) player.togglePlay()
        behind = true
        leaving()
        trail += {
            if (player.item == null) {
                screen = browseFrom
            } else {
                backToFilm()
                if (held && !player.playing) player.togglePlay()
            }
        }
        folder.open(Title(kind = Kind.PERSON, tmdb = c.id, title = c.name, role = c.role, poster = c.thumb))
        screen = Screen.FOLDER
    }

    /**
     * Watch Party (the add-on's party.py): friends watch one title together, each on their own TV, kept in step by a
     * relay of their own. Its page shows over the page it was opened from (over the player, the video plays on).
     */
    val party: PartyModel = PartyModel(
        store,
        worker,
        say = ::show,
        type = { keyboard.open(it) },
        local = ::partyLocal,
        hands = object : PartyModel.Hands {
            override fun pause() = player.partyPause()
            override fun resume() = player.partyResume()
            override fun seek(seconds: Double) = player.partySeek(seconds)
            override fun open(title: PartyTitle) = partyOpen(title)
        },
        showPage = { page ->
            if (page == PartyPage.NONE) {
                if (screen == Screen.PARTY) screen = partyFrom
            } else {
                if (screen != Screen.PARTY) partyFrom = screen
                screen = Screen.PARTY
            }
        },
    )

    /** Where Back from Watch Party's page goes. */
    private var partyFrom = Screen.HOME

    /** Watch Party's page is over the player (the video plays on under it). */
    val partyOverPlayer: Boolean get() = screen == Screen.PARTY && partyFrom == Screen.PLAYER && player.item != null

    /** The title as a Watch Party holds it (numbers and a name), for a film or an episode. */
    private fun partyTitle(p: PlayItem): PartyTitle? = if (p.isEpisode) {
        PartyTitle.make("episode", p.title.tmdb, p.title.imdb, p.title.title, p.title.year, p.season, p.episode)
    } else {
        PartyTitle.make("movie", p.title.tmdb, p.title.imdb, p.title.title, p.title.year)
    }

    /** What the player plays, for Watch Party: a title of Prism TV's that has started, playing or paused, and where. */
    private fun partyLocal(): Local? {
        val p = player.item ?: return null
        if (!player.running || sampleEngine != null) return null
        val info = partyTitle(p) ?: return null
        return Local.of(info, playing = !player.held, position = player.positionNowS())
    }

    /**
     * The room's title on a guest's box (the add-on's RunPlugin action=play): its details from TMDb, then Play as
     * Settings › Playback › When you press Play says (the source list, or its first source).
     */
    private fun partyOpen(t: PartyTitle) {
        show("Watch Party: opening ${t.name.ifEmpty { "the title" }}")
        val b = browse
        if (b == null) {
            show("Watch Party needs your TMDb key (Settings › Accounts) to open what the room watches.")
            return
        }
        background {
            val page = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { b.details(if (t.type == "movie") Kind.MOVIE else Kind.TV, t.tmdb) }.getOrNull()
            }
            if (page == null) {
                show("Watch Party: couldn’t open ${t.name.ifEmpty { "the title" }}.")
                return@background
            }
            if (player.item != null) player.stopAndClose(keepPlace = true, leave = false)
            screen = Screen.HOME
            leaving()
            if (t.type == "movie") {
                play(PlayItem(page), list = false)
            } else {
                val s = t.season ?: 1
                val ep = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { b.episodes(page, s) }.getOrNull()?.firstOrNull { it.episode == t.episode }
                }
                play(PlayItem(page, s, t.episode, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty()), list = false)
            }
        }
    }

    /** Debug builds (CI's pictures): Watch Party's page with a made-up room. */
    fun openSampleParty() = party.showSample()

    private var playAsk = 0

    /**
     * Settings › Playback › Subtitles from my add-ons: the best subtitle in each of your languages from the add-ons
     * that offer subtitles (the add-on's subtitles.py), downloaded and checked. None when subtitles are off.
     */
    /**
     * The add-ons' subtitles for a title, asked for as Play is pressed (while the sources are found, or the list is
     * open), so the video opens without first waiting up to 6 s for them (the player takes them as the video opens):
     * the title they are for, and their answer.
     */
    private var subsAhead: Pair<String, kotlinx.coroutines.CompletableDeferred<List<Engine.OutsideSubtitle>>>? = null

    private fun subsKey(p: PlayItem) = "${p.title.tmdb}:${p.title.imdb}:${p.season}:${p.episode}"

    private fun askSubtitlesAhead(p: PlayItem) {
        if (sampleEngine != null || p.live) return
        val key = subsKey(p)
        if (subsAhead?.first == key) return
        val answer = kotlinx.coroutines.CompletableDeferred<List<Engine.OutsideSubtitle>>()
        subsAhead = key to answer
        background { answer.complete(runCatching { addonSubtitles(p) }.getOrDefault(emptyList())) }
    }

    /** The subtitles asked for ahead ([askSubtitlesAhead]) when they are this title's, else asked for now. */
    private suspend fun subtitlesAhead(p: PlayItem): List<Engine.OutsideSubtitle> {
        val ahead = subsAhead?.takeIf { it.first == subsKey(p) }?.second
        subsAhead = null
        return ahead?.let { runCatching { it.await() }.getOrNull() } ?: addonSubtitles(p)
    }

    private suspend fun addonSubtitles(p: PlayItem): List<Engine.OutsideSubtitle> {
        if (store["addon_subtitles"] == "false" || store["subtitle_mode"] == "off") return emptyList()
        val (type, id) = AddonSubtitles.stremioId(p.title.imdb, p.season, p.episode) ?: return emptyList()
        val mine = listOf(store["lang_main"].ifEmpty { "en" }, store["lang_second"]).filter { it.isNotEmpty() && it != "none" }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val offers = AddonSubtitles.find(http, addonLinks.forStreams(), type, id, manifests, waitS = 6)
            // Only my languages (on by default); off, the other languages too, one each, fetched side by side
            val chosen = if (store["subs_mine_only"] == "false") AddonSubtitles.pickAll(offers, mine) else AddonSubtitles.pick(offers, mine)
            chosen.map { o ->
                async {
                    val text = runCatching { http.get(o.url) }.getOrNull()?.takeIf { it.ok }?.body?.let(AddonSubtitles::asText)
                        ?: return@async null
                    val name = com.prismtv.core.sources.Languages.NAMES[o.language] ?: o.language
                    Engine.OutsideSubtitle(o.url, o.language, "$name · ${o.addon}", text, AddonSubtitles.kind(text))
                }
            }.mapNotNull { it.await() }
        }
    }

    /** Subtitles › More from my add-ons (while a video plays): everything they offer, yours first, not downloaded. */
    private suspend fun addonSubtitleOffers(p: PlayItem): List<Engine.OutsideSubtitle> {
        val (type, id) = AddonSubtitles.stremioId(p.title.imdb, p.season, p.episode) ?: return emptyList()
        val mine = listOf(store["lang_main"].ifEmpty { "en" }, store["lang_second"]).filter { it.isNotEmpty() && it != "none" }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            AddonSubtitles.listed(AddonSubtitles.find(http, addonLinks.forStreams(), type, id, manifests, waitS = 8), mine).map { o ->
                val name = com.prismtv.core.sources.Languages.NAMES[o.language] ?: o.language.ifEmpty { "Unknown language" }
                Engine.OutsideSubtitle(o.url, o.language, "$name · ${o.addon}")
            }
        }
    }

    /** One of those downloaded and checked (null when it isn't a subtitle). */
    private suspend fun fetchAddonSubtitle(o: Engine.OutsideSubtitle): Engine.OutsideSubtitle? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { http.get(o.url) }.getOrNull()?.takeIf { it.ok }?.body?.let(AddonSubtitles::asText)
                ?.let { o.copy(text = it, kind = AddonSubtitles.kind(it)) }
        }

    /**
     * Play on a title's page or an episode: the source list, or (Settings › Playback › When you press Play: Play the
     * first source) the best source straight away. One that does not play: [switchesSources].
     */
    fun play(p: PlayItem, list: Boolean, auto: Boolean = false) {
        if (screen != Screen.SOURCES && screen != Screen.PLAYER) sourcesFrom = screen
        askSubtitlesAhead(p)
        // Up Next (auto) always plays the first source, as the add-on's player.play(auto=True)
        if (list || (!auto && store["playback_method"] != "first") || p.title.imdb.isEmpty()) {
            sources.open(p)
            screen = Screen.SOURCES
            return
        }
        val ask = ++playAsk
        // from the player (the next episode): Back still goes where the first one came from
        val from = if (screen == Screen.PLAYER) playerFrom else screen
        // the skin's loading page while the add-ons are asked (Back there goes back to the page)
        playerFrom = from
        quietForVideo()
        player.finding(p)
        screen = Screen.PLAYER
        worker.launch {
            val found = io {
                val l = addonLinks.forStreams()
                // the same season pack, or the source most like it, before the suggestion: an episode carries on from the
                // one before it (the add-on's player._play)
                if (l.isEmpty()) emptyList() else Sources.carriedFirst(orderSources(p, findSources(l, p).flatMap { it.sources }))
            }
            if (ask != playAsk || screen != Screen.PLAYER || player.item != p || player.source != null) return@launch
            if (found.isEmpty()) {
                player.stopAndClose(keepPlace = false)
                sources.open(p, given = emptyList())
                screen = Screen.SOURCES
            } else {
                startPlaying(p, found, 0, fallBack = switchesSources(), from = from)
            }
        }
    }

    /**
     * The episode after [p]'s (the add-on's service_main._next_episode): the next in its season, else the first of the
     * next season, aired by today; null for none, or without TMDb.
     */
    private suspend fun nextEpisode(p: PlayItem): PlayItem? {
        val b = browse ?: return null
        val season = p.season ?: return null
        val number = p.episode ?: return null
        val today = java.time.LocalDate.now().toString()
        for ((s, n) in listOf(season to number + 1, season + 1 to 1)) {
            val ep = runCatching { b.episodes(p.title, s) }.getOrNull()?.firstOrNull { it.episode == n } ?: continue
            if (ep.airDate.isNotEmpty() && ep.airDate.take(10) <= today) return PlayItem(p.title, s, n, ep.title, ep.still, episodePlot = ep.plot, episodeRuntime = ep.runtime, airDate = ep.airDate)
        }
        return null
    }

    private var serverAsk = 0

    /**
     * A Servers hub card (the add-on's plex.play / mediaserver.play): the server's own file as it is, from where the
     * server says it was stopped ([fromStart]: from the beginning), and the place told back to the server as it plays.
     */
    private fun playServer(t: Title, fromStart: Boolean) {
        val ref = t.server ?: return
        val name = when (ref.server) {
            MediaServers.PLEX -> "Plex"
            else -> accountsData.server(ref.server).name
        }
        val item = PlayItem(
            t.copy(progress = 0, subtitle = "", hide = null), season = t.season, episode = t.episode,
            episodeName = ref.episodeName, still = t.landscape, fromStart = fromStart, episodePlot = t.plot,
        )
        val ask = ++serverAsk
        val from = if (screen == Screen.PLAYER) playerFrom else screen
        leaving()
        playerFrom = from
        quietForVideo()
        player.finding(item, "Starting…")
        screen = Screen.PLAYER
        background {
            val got = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { mediaServers.stream(ref) }.getOrNull() }
            if (ask != serverAsk || screen != Screen.PLAYER || player.item != item || player.source != null) return@background
            if (got == null) {
                player.stopAndClose(keepPlace = false)
                show("$name didn’t answer, or this has no file to play.")
                return@background
            }
            val stream = com.prismtv.core.stremio.Stream(got.url, got.headers, name, "", "", "", 0, name)
            startPlaying(item.copy(startAtMs = if (fromStart) 0L else got.resumeMs), listOf(Sources.describe(stream, 0)), 0, fallBack = false, from = from)
        }
    }

    private fun startPlaying(p: PlayItem, list: List<Source>, at: Int, fallBack: Boolean, from: Screen) {
        // a film playing on behind the pages stops first, its place kept (and the accounts told)
        if (filmBehind) player.stopAndClose(keepPlace = true, leave = false)
        behind = false
        playerFrom = from
        // the player's screen first: a source that fails at once goes straight back to the list
        screen = Screen.PLAYER
        quietForVideo()
        player.start(p, list, at, fallBack)
    }

    /** Debug builds (CI's pictures): the source list with made-up sources for a made-up film. */
    fun openSampleSources() {
        sources.open(SampleSources.item, given = Sources.arrange(SampleSources.sources()))
        screen = Screen.SOURCES
    }

    /**
     * Debug builds (CI's pictures): the player on a made-up episode from [atMs] (no video: the test picture behind the
     * controls), with made-up tracks, stream info, intro and credits, and a next episode.
     */
    var sampleEngine: SampleEngine? = null
        private set

    fun openSamplePlayer(atMs: Long, film: Boolean = false) {
        sampleEngine = SampleEngine(atMs)
        startPlaying(if (film) SampleEngine.film else SampleEngine.item, SampleSources.sources(), 0, fallBack = false, from = screen)
    }

    /**
     * Debug builds (CI's pictures): a real video file through the box's own player, under a made-up film's name (CI
     * has no add-ons): the ASS subtitle test (libass drawing over the picture).
     */
    fun openTestVideo(url: String) {
        sampleEngine = null
        val file = com.prismtv.core.stremio.Stream(
            url = url, headers = emptyMap(), name = "Test", description = "Test video", bingeGroup = "",
            filename = url.substringAfterLast('/'), size = 0, addon = "Test",
        )
        // untracked: a 20 s file is far shorter than the made-up film, which would read as a debrid "not ready" clip
        startPlaying(SampleSources.item.copy(untracked = true), listOf(Sources.describe(file, 0)), 0, fallBack = false, from = screen)
    }

    /** Debug builds (CI's pictures): the loading page, as while the add-ons are asked for a made-up film. */
    /**
     * Debug builds (CI's pictures): Settings' list of add-on links with two made-up ones (example.org, which answers
     * nothing), over Settings, so a pick opens its moves over the list.
     */
    fun openSampleLinks() {
        store[AddonLinks.TYPED] = com.prismtv.core.phone.LinkLists.add(
            "", listOf("https://example.org/one/manifest.json", "https://example.org/two/manifest.json"), AddonLinks.TYPED,
        )
        openSettings(null, null)
        addonLinksList()
    }

    fun openSampleLoading() {
        playerFrom = screen
        player.finding(SampleSources.item)
        screen = Screen.PLAYER
    }

    fun openAccounts() {
        lock.unlockThen {
            accounts.open()
            screen = Screen.ACCOUNTS
        }
    }

    val cc = ControlCentreModel(
        store,
        motion,
        // the Screensaver circle: the music screensaver while music plays (music_window.music_saver), else the box's
        ask = object : ControlCentreModel.Asks by platform {
            override fun startScreensaver(): Boolean = openMusicSaver() || platform.startScreensaver()
        },
        say = ::show,
        close = {
            screen = Screen.HOME
            home.afterControlCentre()
        },
        openSettings = { openSettings() },
        watchParty = { party.join(done = { if (screen == Screen.CONTROL_CENTRE) screen = Screen.HOME }) },
        partyLine = { party.pillLine },
        refreshRows = ::refreshRows,
        // Now Playing's card: the music, or a film playing on behind the pages (the skin's card shows both: its poster,
        // Back 10 / Play / Stop / Forward 10; OK on the picture = the player full screen)
        music = object : com.prismtv.tv.cc.CcNowPlaying {
            override val film get() = filmBehind
            override val song get() = if (filmBehind) player.item?.let { p ->
                com.prismtv.core.music.MusicItem("film", com.prismtv.core.music.MusicKind.TRACK, "${p.title.tmdb}:${p.season}:${p.episode}", title = p.heading, artist = p.line, art = p.title.poster)
            } else music.player.now
            override val playing get() = if (filmBehind) player.playing || player.buffering else music.player.playing || music.player.loading
            override val positionMs get() = if (filmBehind) player.positionMs else music.player.positionMs
            override val durationMs get() = if (filmBehind) player.durationMs else music.player.durationMs
            override fun previous() = if (filmBehind) player.nudge(back = true) else music.player.previous()
            override fun toggle() = if (filmBehind) player.togglePlay() else music.player.toggle()
            override fun stop() = if (filmBehind) player.stopAndClose(keepPlace = true) else music.player.stop()
            override fun next() = if (filmBehind) player.nudge(back = false) else music.player.next()
            override fun open() {
                if (filmBehind) return backToFilm()
                screen = Screen.HOME
                music.openNowPlaying()
            }
        },
        phone = { openPhone(withSwitch = true) },
        phoneOn = { phoneRunning },
        profiles = { profiles.open() },
        avatar = { profiles.avatar },
        weatherShown = { weatherOn },
        // OK on the card: the Weather page (the skin's); with no weather yet, where it is for
        openWeather = { if (weatherNow != null) openWeather() else weatherMenu() },
        weatherNow = { weatherNow },
        fahrenheitNow = { fahrenheit },
        notesNow = {
            val today = java.time.LocalDate.now()
            alertsShown.map { com.prismtv.tv.cc.CcNote(Alerts.key(it), Alerts.title(it), Alerts.whenWords(it, today), Alerts.picture(it)) }
        },
        // OK on a notification: its show's page (actions.alert_open)
        openNote = { n -> alertsShown.firstOrNull { Alerts.key(it) == n.key }?.let { t -> screen = Screen.HOME; openTitle(t) } },
        clearNote = { n -> clearAlerts(alertsShown.filter { Alerts.key(it) == n.key }) },
        sleepMenu = { sleepMenu() },
        clearAll = {
            clearAlerts(alertsShown)
            show("Notifications cleared")
        },
        netPanel = com.prismtv.tv.cc.NetPanel(store, worker, read = { platform.netDetails() }, h24 = { platform.h24 }),
    )

    /** The Sleep Timer's times (the add-on's sleep_timer): 5 minutes to 2 hours, then Custom… (minutes typed). */
    private fun sleepMenu() {
        val rows = com.prismtv.tv.cc.ControlCentreModel.SLEEP_TIMES.map { m ->
            PopRow(com.prismtv.tv.cc.ControlCentreModel.sleepLabel(m)) { cc.startSleep(m) }
        } + PopRow("Custom…") {
            keyboard.open(com.prismtv.tv.keyboard.TextAsk("Minutes until sleep", hint = "Minutes", doneLabel = "Start") { typed ->
                typed.trim().toIntOrNull()?.let { cc.startSleep(it.coerceAtMost(24 * 60)) }
            })
        }
        pop.show(rows, heading = "Sleep Timer")
    }

    /** The Spotlight's synopsis in full (MORE), over the dimmed screen; null while shut. */
    var fullText by mutableStateOf<com.prismtv.tv.home.FullText?>(null)
        private set

    // ---- the notifications (the add-on's alerts): new and coming-this-week episodes of the shows you watch, under
    // the Control Centre and counted by the bell on the bar

    private var alertsFound: List<Title> = emptyList()
    private var alertsAt = Long.MIN_VALUE / 2
    private var alertsFor: String? = null
    private val alertsLoading = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The notifications on show, cleared ones left out; none with no main source on the Sync page (sync_main). */
    var alertsShown by mutableStateOf<List<Title>>(emptyList())
        private set

    private fun showAlerts() {
        alertsShown = Alerts.shown(if (sampleTitles) Alerts.sample(java.time.LocalDate.now()) else alertsFound, store[Alerts.DISMISSED])
    }

    /** Cleared: they go, and stay away (the add-on's _dismiss). */
    private fun clearAlerts(items: List<Title>) {
        if (items.isEmpty()) return
        store[Alerts.DISMISSED] = Alerts.dismiss(store[Alerts.DISMISSED], items)
        showAlerts()
    }

    /**
     * The list made again every six hours while Prism TV is open (the add-on's service kept it that long), at once
     * when the main source changes or what you watched did, ten minutes after a try that failed.
     */
    fun alertsTick(force: Boolean = false) {
        val source = if (sampleTitles) "sample" else watchData.source
        if (source != alertsFor) {
            alertsFound = emptyList()
            alertsFor = source
            alertsAt = Long.MIN_VALUE / 2
            showAlerts()
        }
        if (source == null || sampleTitles) return
        val rows = watchRows ?: return
        if (tmdbKey().let { it.apiKey.isEmpty() && it.token.isEmpty() }) return
        val now = clockMs()
        if (!force && now - alertsAt < Alerts.FRESH_MS) return
        if (!alertsLoading.compareAndSet(false, true)) return
        alertsAt = now
        background {
            try {
                val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { com.prismtv.core.diag.Busy.run("alerts") { Alerts.pick(rows.nextUp(Alerts.ASK, includeUpcoming = true), java.time.LocalDate.now()) } }.getOrNull()
                }
                if (alertsFor != source) return@background
                if (found != null) {
                    alertsFound = found
                    showAlerts()
                } else alertsAt = clockMs() - Alerts.FRESH_MS + ALERTS_RETRY_MS
            } finally {
                alertsLoading.set(false)
            }
        }
    }

    // ---- the weather (the skin read Kodi's weather add-on; here Open-Meteo, for the place Settings says)

    private val weatherSource = web?.let { com.prismtv.core.weather.WeatherSource(it.http, it.cache) }
    private var weatherFound by mutableStateOf<com.prismtv.core.weather.Weather?>(null)
    private var weatherAt = Long.MIN_VALUE / 2
    private var weatherFor: String? = null

    /** Settings › System › Weather is not Off. */
    val weatherOn: Boolean get() = store[com.prismtv.core.weather.WeatherWords.PLACE] != com.prismtv.core.weather.WeatherWords.OFF

    /** The weather on the bar and in the Control Centre (made up in the debug build's pictures); null while none. */
    val weatherNow: com.prismtv.core.weather.Weather?
        get() = when {
            !weatherOn -> null
            sampleTitles -> com.prismtv.core.weather.SampleWeather.weather
            else -> weatherFound
        }

    /** Temperatures in Fahrenheit (Settings › System › Temperature; Automatic: the weather place's country, else the box's). */
    val fahrenheit: Boolean
        get() = com.prismtv.core.weather.WeatherWords.fahrenheit(
            store[com.prismtv.core.weather.WeatherWords.UNIT],
            weatherNow?.country?.takeIf { it.isNotEmpty() } ?: java.util.Locale.getDefault().country,
        )

    /**
     * The weather asked for again every half hour while Prism TV is open (the launcher's), at once when the place
     * changes, five minutes after an answer that didn't come. Nothing about the place is logged.
     */
    fun weatherTick(force: Boolean = false, fresh: Boolean = false) {
        val choice = store[com.prismtv.core.weather.WeatherWords.PLACE]
        if (choice != weatherFor) weatherFound = null
        if (choice == com.prismtv.core.weather.WeatherWords.OFF) {
            weatherFor = choice
            return
        }
        val now = clockMs()
        if (!force && choice == weatherFor && now - weatherAt < WEATHER_MS) return
        val source = weatherSource ?: return
        weatherFor = choice
        weatherAt = now
        background {
            val w = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { source.forChoice(choice, fresh) }.getOrNull() }
            if (store[com.prismtv.core.weather.WeatherWords.PLACE] != choice) return@background
            if (w != null) weatherFound = w else weatherAt = clockMs() - WEATHER_MS + WEATHER_RETRY_MS
        }
    }

    /**
     * The Weather page (OK on the Control Centre's card): Change Location is the weather's choices, Refresh asks again
     * now, OK on Highlights reads the forecast in words in full. Back returns to the Control Centre.
     */
    val weatherPage = com.prismtv.tv.weather.WeatherModel(
        motion,
        weatherNow = { weatherNow },
        fahrenheitNow = { fahrenheit },
        h24Now = { platform.h24 },
        changePlace = { weatherMenu() },
        refresh = {
            show("Asking for the weather again…")
            weatherTick(force = true, fresh = true)
        },
        readAll = { place, text -> pop.show(listOf(PopRow("Close") {}), heading = place, note = text, wide = true) },
        close = { screen = Screen.CONTROL_CENTRE },
    )

    fun openWeather() {
        weatherPage.open()
        screen = Screen.WEATHER
    }

    /** What Weather… shows on its right: Automatic, the place picked, or Off. */
    private fun weatherChoiceWords(): String {
        val stored = store[com.prismtv.core.weather.WeatherWords.PLACE]
        return when {
            stored == com.prismtv.core.weather.WeatherWords.OFF -> "Off"
            else -> com.prismtv.core.weather.WeatherPlace.of(stored)?.name ?: "Automatic"
        }
    }

    /**
     * Weather… (and OK on the Control Centre's card): where the weather is for. Automatic (the internet connection's
     * place), the place picked, Pick a place… (typed, then Open-Meteo's places of that name), or no weather.
     */
    private fun weatherMenu() {
        val key = com.prismtv.core.weather.WeatherWords.PLACE
        val stored = store[key]
        val picked = com.prismtv.core.weather.WeatherPlace.of(stored)
        fun mark(on: Boolean) = if (on) "check_circle" else "radio_button_unchecked"
        fun choose(value: String) {
            store[key] = value
            weatherTick(force = true)
        }
        val rows = arrayListOf(PopRow("Automatic", mark(stored != com.prismtv.core.weather.WeatherWords.OFF && picked == null), note = "From your internet connection") { choose("") })
        if (picked != null) rows += PopRow(picked.name, mark(true), note = picked.area) { choose(picked.stored) }
        rows += PopRow("Pick a place…", "search") { askWeatherPlace() }
        rows += PopRow("No weather", mark(stored == com.prismtv.core.weather.WeatherWords.OFF)) { choose(com.prismtv.core.weather.WeatherWords.OFF) }
        pop.show(rows, heading = "Weather")
    }

    private fun askWeatherPlace() {
        keyboard.open(com.prismtv.tv.keyboard.TextAsk("Weather place", hint = "A town or city", doneLabel = "Search") { typed ->
            val name = typed.trim()
            if (name.isEmpty()) return@TextAsk
            val source = weatherSource ?: return@TextAsk show("The weather needs the internet.")
            show("Looking for $name…")
            background {
                val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { source.search(name, wordsIn.code) }.getOrDefault(emptyList()) }
                if (found.isEmpty()) {
                    show("No place called $name was found: try another name.")
                    return@background
                }
                pop.show(
                    found.map { p ->
                        PopRow(p.name, "place", note = p.area) {
                            store[com.prismtv.core.weather.WeatherWords.PLACE] = p.stored
                            weatherTick(force = true)
                            show("Weather for ${p.name}")
                        }
                    },
                    heading = "Places called $name",
                )
            }
        })
    }

    /**
     * The Control Centre's Refresh (actions.refresh_rows): what you watch read again from the accounts now, the
     * watchlist too, then every row loaded again in place.
     */
    private fun refreshRows(done: String = "Rows refreshed") {
        show("Refreshing the rows…")
        mediaServers.forget()
        photos.forget()
        stats.forget()
        background {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { watchData.refresh(force = true) } }
            refreshWatchlist(force = true)
            home.refresh()
            publishCards()
            show(done)
        }
    }

    /**
     * Settings › Sources › Add-ons to search for sources (actions.source_addons): every add-on in use, ticked when it
     * is searched; OK ticks or unticks and the list stays (all are searched until some are unticked).
     */
    private fun sourceAddons(at: Int = 0) {
        background {
            val listed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { addonLinks.listed() }.getOrDefault(emptyList())
            }
            if (listed.isEmpty()) {
                show("No add-ons yet: sign in to Nuvio or add a link")
                return@background
            }
            val off = AddonLinks.offOf(store[AddonLinks.OFF])
            val rows = listed.mapIndexed { i, (link, name) ->
                PopRow(name, if (link in off) "radio_button_unchecked" else "check_circle") {
                    val now = AddonLinks.offOf(store[AddonLinks.OFF])
                    store[AddonLinks.OFF] = (if (link in now) now - link else now + link).joinToString("\n")
                    sourceAddons(i)
                }
            }
            pop.show(rows, heading = "Search these add-ons for sources", at = at.coerceIn(0, rows.size - 1))
        }
    }

    /** A film or trailer begins: the music and the start-up piece stop. */
    private fun quietForVideo() {
        music.stopForVideo()
        platform.stopHello()
    }

    fun show(text: String) {
        notice = text
        noticeTick++
        cue(Cue.Notify)
    }

    // ---------------------------------------------------------------- sounds (the launcher's way)

    /** The cue chosen by whatever handled the key being pressed; else [onKey] infers one. */
    private var keyCue: Cue? = null
    private var inKey = false
    private var lastTickAt = 0L

    /**
     * Plays [c] now (Settings › Sounds decides whether and how loud), or, while a key is being handled, in place of
     * the sound that key would make. Silent while a video plays (Kodi's own "only when playback is stopped").
     */
    fun cue(c: Cue) {
        if (inKey) {
            keyCue = c
            return
        }
        if (videoUp()) return
        val read = store.reader()
        val chosen = Sounds.pick(c, read) ?: return
        if (chosen.isFocus) {
            val now = FocusMotion.now()
            if (now - lastTickAt < Sounds.FOCUS_GAP_MS) return
            lastTickAt = now
        }
        platform.sound(chosen, Sounds.volume(chosen, read))
    }

    private fun videoUp(): Boolean = screen == Screen.PLAYER || screen == Screen.YOUTUBE || (screen == Screen.PARTY && player.item != null)

    /** What is on the screen: a different one after a key is a page or a layer that opened or closed. */
    private fun surface(): List<Any?> = listOf(screen, pop.isOpen, keyboard.isOpen, offer != null, music.sources.isOpen, settings.onSections, settings.stack.size, search.sideMode && search.side.accents != null)

    /** Where the focus is on screens whose models tell [motion] nothing (a change after an arrow is a move). */
    private fun focusSig(): List<Any?> = if (music.sources.isOpen) listOf("music sources", music.sources.at) else when (screen) {
        Screen.SETTINGS -> listOf(settings.tab, settings.onSections, settings.rowFocus(), settings.listAt, settings.stepAt)
        Screen.MUSIC -> with(music.page) { listOf(area, railAt, rowAt, cardAt[rowAt], gridAt, sideAt) }
        Screen.ALBUM -> with(music.album) { listOf(focus, at) }
        Screen.NOW_PLAYING -> with(music.nowPlaying) { listOf(mode, focus, listAt) }
        Screen.PARTY -> listOf(party.which, party.at)
        Screen.LIVE -> with(live) { listOf(area, railAt, catAt, chanAt, cursor, gridShift, schedAt) }
        Screen.PHOTOS -> with(photosPage) { listOf(area, tabAt, at, viewing, viewAt) }
        Screen.SPORT -> with(sport) { listOf(area, tabAt, dayAt, leagueAt, gameAt, chanAt) }
        Screen.STATS -> listOf(stats.at)
        Screen.PHONE -> listOf(phone.at)
        else -> emptyList()
    }

    /** The sound for a move, by what has the focus (the skin's sound windows; the launcher's focusCue). */
    private fun focusCue(): Cue = when {
        keyboard.isOpen -> Cue.FocusKey
        pop.isOpen -> Cue.FocusSmall
        else -> when (screen) {
            Screen.HOME -> when (home.area) {
                HomeArea.BAR -> Cue.FocusApp
                HomeArea.CAPSULE -> Cue.FocusSmall
                HomeArea.SPOTLIGHT, HomeArea.ROWS -> Cue.FocusLarge
            }
            Screen.SEARCH -> when {
                search.inResults -> Cue.FocusLarge
                search.sideMode && search.side.row >= 0 -> Cue.FocusKey
                !search.sideMode && !search.keys.system && search.suggestAt < 0 -> Cue.FocusKey
                else -> Cue.FocusSmall
            }
            Screen.FOLDER -> if (folder.onTabs) Cue.FocusSmall else Cue.FocusLarge
            Screen.TITLE -> when (title.part) {
                TitlePart.EPISODES, TitlePart.CAST, TitlePart.MORE -> Cue.FocusLarge
                else -> Cue.FocusSmall
            }
            Screen.MUSIC -> when (music.page.area) {
                MusicModel.Area.RAIL -> Cue.FocusApp
                MusicModel.Area.SEARCH, MusicModel.Area.PILL -> Cue.FocusSmall
                MusicModel.Area.ROWS, MusicModel.Area.GRID -> Cue.FocusLarge
                MusicModel.Area.SIDE -> if (music.page.sideAt == MusicModel.Side.COVER) Cue.FocusLarge else Cue.FocusSmall
            }
            Screen.ALBUM, Screen.UPCOMING -> Cue.FocusLarge
            Screen.PHOTOS -> if (photosPage.area == com.prismtv.tv.photos.PhotosModel.Area.TABS) Cue.FocusSmall else Cue.FocusLarge
            Screen.SPORT -> when (sport.area) {
                com.prismtv.tv.live.SportModel.Area.GAMES, com.prismtv.tv.live.SportModel.Area.CHANNELS -> Cue.FocusLarge
                else -> Cue.FocusSmall
            }
            Screen.LIVE -> when (live.area) {
                com.prismtv.tv.live.LiveModel.Area.RAIL -> Cue.FocusApp
                else -> Cue.FocusSmall
            }
            else -> Cue.FocusSmall
        }
    }

    /**
     * The sound a key made, when what handled it chose none (the launcher's onKey): the Control Centre unfolds and
     * folds with its own; a setting that changed toggles; OK clicks, Back goes back; an arrow that opened something
     * opens, and one that moved the focus ticks by what is in focus now.
     */
    private fun inferredCue(k: Nav, used: Boolean, before: List<Any?>, screenBefore: Screen, tick: Int, sig: List<Any?>, values: Map<String, String>): Cue? {
        val opened = surface() != before
        val moved = (motion.tick != tick && !motion.edge) || focusSig() != sig
        val arrow = k == Nav.UP || k == Nav.DOWN || k == Nav.LEFT || k == Nav.RIGHT
        return when {
            screen == Screen.CONTROL_CENTRE && screenBefore != Screen.CONTROL_CENTRE -> Cue.RevealRight
            screenBefore == Screen.CONTROL_CENTRE && screen != Screen.CONTROL_CENTRE && k == Nav.BACK -> Cue.HideRight
            store.values.value !== values && (k == Nav.OK || arrow) &&
                (screenBefore == Screen.SETTINGS || screenBefore == Screen.CONTROL_CENTRE) -> Cue.Toggle
            k == Nav.OK -> if (used) Cue.Click else null
            k == Nav.BACK -> if (used) Cue.Back else null
            opened -> Cue.Open
            arrow && moved -> focusCue()
            else -> null
        }
    }

    /** The page goes away: the start-up piece stops with it. */
    fun stopSounds() = platform.stopHello()

    /** The start-up screen (the skin's) is up: Home loads underneath it, and keys wait until it has gone. */
    var startingUp by mutableStateOf(false)
        private set
    private var startUpAt = 0L

    /** Debug builds (CI's picture of it): the screen stays up. */
    private var startUpHeld = false

    /** Prism TV opens fresh on Home: the start-up screen until Watch Now is ready ([StartUp]). */
    fun beginStartUp(hold: Boolean = false) {
        if (screen != Screen.HOME) return
        startingUp = true
        startUpAt = clockMs()
        startUpHeld = hold
    }

    /** Asked a few times a second while the start-up screen is up: has Watch Now loaded? */
    fun startUpCheck() {
        if (!startingUp || startUpHeld) return
        val loaded = home.loaded != null
        val first = loaded && home.rows.take(StartUp.SOME).all { it.titles.isNotEmpty() }
        if (StartUp.done(loaded, first, clockMs() - startUpAt) || screen != Screen.HOME) {
            startingUp = false
            // the add-on's question once Home is up after a start (with more than one profile), then its welcome
            if (screen == Screen.HOME && !pop.isOpen) profiles.askAtStart()
            if (screen == Screen.HOME && !pop.isOpen) welcomeAtStart()
            // the run before ended in a crash: said once, its details in the shared log
            runCatching { platform.takeCrash() }.getOrNull()?.let { note ->
                show("Prism TV stopped last time (${com.prismtv.core.diag.CrashNote.headline(note)}). Settings › Help › Share the log has the details.")
            }
        }
    }

    /** Background work failed and Prism TV got over it (written down for the shared log). */
    fun trouble(e: Throwable) {
        show("Something went wrong (${com.prismtv.core.diag.CrashNote.headline(com.prismtv.core.diag.CrashNote.of(e))}). Settings › Help › Share the log has the details.")
    }

    /** The start-up piece, once, when Prism TV opens fresh (Settings › Sounds › Start-up sound). */
    fun hello() {
        val read = store.reader()
        val file = Sounds.hello(read) ?: return
        platform.hello(file, Sounds.level(read))
    }

    init {
        keyboard.sound = ::cue
        // Settings › Keyboard: ABC puts every ask on the side keyboard (its word lists read as it first opens)
        keyboard.sideWanted = { (store[SIDE_KEYBOARD] != "qwerty").also { if (it) readWords() } }
        keyboard.language = ::keyboardLanguage
        search.keys.language = ::keyboardLanguage
        keyboard.cardWanted = { store["kb_card"] == "true" }
        keyboard.corrections = { store[AUTO_CORRECT] != "false" }
        keyboard.predictions = { store[PREDICTIVE] != "false" }
        keyboard.online = { store[SUGGEST] != "false" }
        keyboard.side.askOnline = { t -> askSuggest(t, keyboard.side) }
        search.keys.sound = ::cue
        search.side.sound = ::cue
        search.side.askOnline = { t -> askSuggest(t, search.side) }
        lastFeedStamp = feedStamp()
        // After an update, say once which app it was: both apps are called Prism TV, and Android closes an app
        // that updates itself, which leaves the launcher on the screen (Trung, 9 Dec 2026: "the current update
        // updated the launcher I think")
        val seen = store[AndroidCatalogue.VERSION_SEEN]
        if (seen != platform.versionName) {
            store[AndroidCatalogue.VERSION_SEEN] = platform.versionName
            if (seen.isNotBlank()) show("Prism TV is now version ${platform.versionName}.")
        }
    }

    fun openSettings(tab: String? = null, steps: StepsKind? = null) {
        // a restricted profile's settings open with its PIN (the add-on's kids.guard / gate)
        lock.unlockThen {
            settings.openAt(tab, steps)
            screen = Screen.SETTINGS
        }
    }

    fun goHome() {
        screen = Screen.HOME
    }

    /** CI's pictures: the network panel open over the Control Centre with made-up values ([com.prismtv.tv.cc.NetPanel.demo]). */
    fun openSampleNetPanel(kind: String) {
        cc.netPanel?.demo(kind)
        cc.openNet()
    }

    fun openControlCentre(at: com.prismtv.tv.cc.CcItem = com.prismtv.tv.cc.CcItem.POWER) {
        alertsTick()
        cc.open(at)
        screen = Screen.CONTROL_CENTRE
    }

    fun openSamples(page: Int = 0) {
        samples.open(page)
        if (screen != Screen.SAMPLES) samplesFrom = screen
        screen = Screen.SAMPLES
    }

    /**
     * The Playback settings for [p] (null: for no video in particular, as the player is first made: its sound and
     * buffer settings are fixed then, and a film whose settings match them starts on that player instead of a new one).
     */
    fun playerSetup(p: PlayItem? = null): PlayerSetup {
        val read = store.reader()
        // a language chosen on the phone for this one play (the add-on's pt.audio.once)
        val once = p?.let { audioOnce?.takeIf { it.first == p }?.second }
        return PlayerSetup.from(
            if (once == null) read else { id -> if (id == "lang_main") once else if (id == "audio_order") "mine" else read(id) },
            platform.caps.withTvDolby(store[com.prismtv.core.play.TvDolby.ID]), p?.title?.language, live = p?.live == true,
        )
    }

    /**
     * Fast-forward, Rewind and Stop on the remote (MediaKey): in the player they skip 10 seconds and stop, as its own
     * buttons do; a film playing on behind the pages takes them too, and Stop ends Home's trailer or a YouTube one.
     * False: not Prism TV's (Android passes them on: to the music's own session while music plays). On 24 Dec 2026 the
     * AM9 Pro's Fast-forward and Rewind did nothing in a film, and Stop was taken for Back, which on Home opens the
     * Control Centre.
     */
    fun onMediaKey(k: MediaKey): Boolean {
        lastKeyAt = clockMs()
        if (screen == Screen.PLAYER) return player.mediaKey(k)
        if (filmBehind) {
            when (k) {
                MediaKey.FORWARD -> player.nudge(back = false)
                MediaKey.REWIND -> player.nudge(back = true)
                MediaKey.STOP -> player.stopAndClose(keepPlace = true)
            }
            return true
        }
        if (k != MediaKey.STOP) return false
        return when {
            screen == Screen.YOUTUBE -> musicVideos.onYoutubeKey(Nav.BACK) || youtube.onKey(Nav.BACK)
            screen == Screen.HOME && homeTrailer.playing -> {
                homeTrailer.stop()
                true
            }
            else -> false
        }
    }

    fun onKey(k: Nav): Boolean {
        lastKeyAt = clockMs()
        // the music screensaver: any key closes it and does nothing else (MusicSaverWindow.onAction)
        if (musicSaver.open) return musicSaver.onKey()
        offer?.let {
            val install = k == Nav.OK && offerAt == 0
            when {
                k == Nav.UP || k == Nav.DOWN -> {
                    // two buttons, round as every list (the action sheet's keys)
                    offerAt = 1 - offerAt
                    motion.moved(0f, if (k == Nav.UP) -1f else 1f)
                }
                install -> {
                    offer = null
                    show("Downloading Prism TV ${it.versionName}…")
                    platform.installUpdate()
                }
                k == Nav.OK || k == Nav.BACK || k == Nav.MENU -> {
                    offer = null
                    // not offered on its own again (Check for updates still offers it)
                    store[AndroidCatalogue.UPDATE_SKIPPED] = it.versionCode.toString()
                }
                else -> Unit
            }
            return true
        }
        // the start-up screen takes no keys: Home is still loading under it (the skin's covers Home the same way)
        if (startingUp) return true
        val before = surface()
        val screenBefore = screen
        val tick = motion.tick
        val sig = focusSig()
        val values = store.values.value
        keyCue = null
        inKey = true
        val used = try {
            when {
                keyboard.isOpen -> keyboard.onKey(k)
                pop.isOpen -> pop.onKey(k)
                // music's Play from… page: OK picks a source, Back none (the add-on's SourcesPage)
                music.sources.isOpen -> music.sources.onKey(k)
                // the whole synopsis: OK or Back closes it (FullTextWindow), nothing else goes past it
                fullText != null -> {
                    if (k == Nav.OK || k == Nav.BACK || k == Nav.MENU) fullText = null
                    true
                }
                // a film playing on behind the pages: Play / Pause is its (Kodi's)
                k == Nav.PLAY_PAUSE && filmBehind -> {
                    player.togglePlay()
                    true
                }
                else -> onScreenKey(k)
            }
        } finally {
            inKey = false
        }
        val sound = keyCue ?: inferredCue(k, used, before, screenBefore, tick, sig, values)
        keyCue = null
        sound?.let(::cue)
        if (music.player.playing) platform.stopHello()
        // a setting may have changed: the look follows at once (a LookState equal to the last changes nothing)
        settingsChanged()
        trailerTick()
        settings.notice?.let {
            show(it)
            settings.notice = null
        }
        return used
    }

    private fun onScreenKey(k: Nav): Boolean {
        val used = when (screen) {
            Screen.ACCOUNTS -> accounts.onKey(k)
            Screen.TITLE -> title.onKey(k)
            Screen.SEARCH -> search.onKey(k)
            Screen.FOLDER -> folder.onKey(k)
            Screen.HOME -> when {
                // the trailer has the screen: any key brings Home back; Back stops a background one
                homeTrailer.takesKeys -> {
                    homeTrailer.stop()
                    true
                }
                k == Nav.BACK && homeTrailer.playing -> {
                    homeTrailer.stop()
                    true
                }
                else -> home.onKey(k)
            }
            Screen.SETTINGS -> settings.onKey(k)
            Screen.SAMPLES -> samples.onKey(k)
            Screen.CONTROL_CENTRE -> cc.onKey(k)
            Screen.SOURCES -> sources.onKey(k)
            Screen.PLAYER -> if (musicVideos.listOpen) { musicVideos.listKey(k); true } else player.onKey(k)
            Screen.PARTY -> party.onKey(k)
            Screen.UPCOMING -> upcoming.onKey(k)
            Screen.WEATHER -> weatherPage.onKey(k)
            Screen.LIVE -> live.onKey(k)
            Screen.SPORT -> sport.onKey(k)
            Screen.PHOTOS -> photosPage.onKey(k)
            Screen.STATS -> stats.onKey(k)
            Screen.PHONE -> phone.onKey(k)
            Screen.EDIT_HOME -> editHome.onKey(k)
            Screen.YOUTUBE -> musicVideos.onYoutubeKey(k) || youtube.onKey(k)
            Screen.MUSIC -> music.page.onKey(k)
            Screen.ALBUM -> music.album.onKey(k)
            Screen.NOW_PLAYING -> music.nowPlaying.onKey(k)
        }
        return used
    }

    /** After settings change (a key, the look, what Home shows): everything that depends on them follows. */
    /** Prism TV's own words in the language chosen; read off the main thread, English until then. */
    var words by mutableStateOf(com.prismtv.core.words.Words.NONE)
        private set
    private var wordsIn = com.prismtv.core.words.WordLanguage.ENGLISH

    private fun applyLanguage() {
        val want = com.prismtv.core.words.WordLanguage.of(store[com.prismtv.core.words.WordLanguage.ID], platform.deviceLanguage)
        if (want == wordsIn) return
        wordsIn = want
        // TMDb's titles and synopses in the same language (Trung's pick D2; the Kodi add-on's 0.99.161): what holds
        // them is made again; Home's rows load again with it ([feedStamp])
        val wording = com.prismtv.core.browse.TmdbWording.codeFor(want)
        if (tmdb != null && tmdb.show != wording) {
            tmdb.show = wording
            stats.forget()
        }
        background {
            val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.prismtv.core.words.Words.load(want) }
            if (wordsIn == want) words = read
        }
    }

    init {
        // the start-up screen and Home come up in it
        applyLanguage()
    }

    fun settingsChanged() {
        looks.changed()
        applyLanguage()
        applyFont()
        filesSwitched()
        // the welcome says what has been saved, from the phone or the remote
        if (screen == Screen.PHONE && phone.welcome) phone.refresh()
        home.settingsChanged()
        // Image quality: High asks TMDb for full-size backdrops (the add-on's big_images)
        tmdb?.bigImages = store["image_quality"] == "high"
        phoneHost.follow(shown)
        if (shown || !phoneBehindWanted) platform.phoneBehind(phoneBehindWanted)
        val stamp = feedStamp()
        if (stamp != lastFeedStamp) {
            lastFeedStamp = stamp
            lastWatchStamp = watchStamp()
            home.reload()
            return
        }
        val watch = watchStamp()
        if (watch != lastWatchStamp) {
            val first = lastWatchStamp.isEmpty()
            lastWatchStamp = watch
            if (!first) {
                mediaServers.forget()
                photos.forget()
                stats.forget()
                background { home.refresh() }
            }
        }
    }

    /** A list of links changed (on the TV or the phone): what reads it reads it again. */
    fun linksChanged(id: String) {
        when (id) {
            com.prismtv.core.music.MusicHub.ECLIPSE_LINKS -> runCatching { musicHub.forget() }
            "addon_links" -> {
                addonLinks.forget()
                accounts.refresh()
                settingsChanged()
            }
            com.prismtv.core.live.LiveTv.M3U_LINKS, com.prismtv.core.live.LiveTv.GUIDE_LINKS -> {
                liveTv.forget()
                liveChanged()
            }
        }
    }

    /** The add-ons' own names in the lists of links, by link ("" when it didn't answer), read once while the app runs. */
    private val linkNames = HashMap<String, String>()

    /**
     * The names of a list's add-ons not read yet, in the background (each add-on has a few seconds to answer); [then]
     * runs when any came in, so an open list can show them.
     */
    private fun readLinkNames(id: String, links: List<String>, then: () -> Unit) {
        val spec = com.prismtv.core.phone.LinkLists.spec(id)
        if (spec == null || !spec.manifests) return
        val missing = synchronized(linkNames) { links.filter { it !in linkNames } }
        if (missing.isEmpty()) return
        background {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                missing.map { link ->
                    async {
                        val name = runCatching {
                            if (id == com.prismtv.core.music.MusicHub.ECLIPSE_LINKS) com.prismtv.core.music.EclipseAddon(link, http).manifest()["name"].str
                            else (synchronized(manifests) { manifests[link] } ?: Addon.load(http, link)?.also { synchronized(manifests) { manifests[link] = it } })?.manifest?.let { it["name"].str }.orEmpty()
                        }.getOrDefault("")
                        synchronized(linkNames) { linkNames[link] = name }
                    }
                }.awaitAll()
            }
            then()
        }
    }

    /**
     * One list of links on the TV (the Kodi add-on's linklist.menu, 0.99.131; Trung, 27 Dec 2026: "Each type opens a list
     * of what's been added ... Links can be reordered and removed"): each link by its add-on's name and its host, in the
     * order they are asked; OK on one moves it or removes it; then a row to type one and one to paste them on the phone,
     * then [extra] rows.
     */
    fun linkList(id: String, heading: String, addWords: String, at: Int = 0, extra: () -> List<PopRow> = { emptyList() }) {
        val lists = com.prismtv.core.phone.LinkLists
        val found = lists.linksOf(id, store[id])
        fun again(focus: Int) = linkList(id, heading, addWords, focus, extra)
        val rows = ArrayList<PopRow>()
        found.forEachIndexed { n, link ->
            val host = lists.host(link)
            val name = synchronized(linkNames) { linkNames[link] }.orEmpty()
            val word = when (id) {
                com.prismtv.core.music.MusicHub.ECLIPSE_LINKS -> "Eclipse add-on"
                com.prismtv.core.live.LiveTv.M3U_LINKS -> "M3U list"
                com.prismtv.core.live.LiveTv.GUIDE_LINKS -> "Programme guide"
                else -> "Add-on"
            }
            val shown = name.ifBlank { host }
            val note = listOfNotNull(host.takeIf { name.isNotBlank() } ?: word, "asked first".takeIf { n == 0 && found.size > 1 }).joinToString("  ·  ")
            rows += PopRow("${n + 1}.  $shown", "link", note = note) {
                val moves = lists.moves(n, found.size)
                pop.show(
                    moves.map { how ->
                        PopRow(how.words, MOVE_SYMBOLS[how], red = how == com.prismtv.core.phone.LinkLists.Move.REMOVE) {
                            val now = lists.linksOf(id, store[id])
                            val i = now.indexOf(link)
                            if (i >= 0) {
                                store[id] = lists.move(store[id], id, i, how)
                                linksChanged(id)
                                if (how == com.prismtv.core.phone.LinkLists.Move.REMOVE) show("Removed  ·  $shown")
                            }
                            again(lists.focusAfter(how, n, found.size))
                        }
                    },
                    heading = shown,
                    back = { again(n) }, over = true,
                )
            }
        }
        rows += PopRow(addWords, "add_circle") {
            keyboard.open(com.prismtv.tv.keyboard.TextAsk(addWords.removeSuffix("…"), hint = "https://…") { typed ->
                val text = typed.trim()
                val spec = lists.spec(id)
                val new = lists.find(text, spec?.manifests == true).filter { it !in found }
                when {
                    new.isNotEmpty() -> {
                        store[id] = lists.add(store[id], new, id)
                        linksChanged(id)
                        show(if (new.size == 1) "Added  ·  ${lists.host(new[0])}" else "${new.size} links added")
                    }
                    text.isNotEmpty() && lists.find(text, false).isNotEmpty() -> show("Already in the list")
                    text.isNotEmpty() -> show("A link starts with https://")
                }
                again(found.size)
            })
        }
        rows += PopRow("Paste the links on your phone…", "phone_iphone") { openPhone(withSwitch = true) }
        rows += extra()
        pop.show(
            rows, heading = heading, at = at.coerceIn(0, rows.size - 1), wide = true,
            note = if (found.isEmpty()) "None added yet." else if (found.size > 1) "Asked in this order: OK on one moves it or removes it." else "",
        )
        readLinkNames(id, found) { if (pop.isOpen && pop.heading == heading) again(pop.at) }
    }

    /**
     * Settings › Sources and media › Add-ons › Add-on and collection links… (and Sources › Films and shows…): the add-ons
     * added by their links, then the collections link and the AIOMetadata config.
     */
    fun addonLinksList(at: Int = 0) {
        if (!lock.unlocked) return lock.unlockThen { addonLinksList(at) }
        linkList(AddonLinks.TYPED, "Add-on and collection links", "Add an add-on link…", at) {
            listOf("collections_url" to "Collections link", "aiometa_config" to "AIOMetadata config").map { (key, label) ->
                val now = store[key]
                PopRow("$label…", "link", note = if (now.isBlank()) (if (key == "collections_url") "Default" else "None") else com.prismtv.core.phone.LinkLists.host(now)) {
                    keyboard.open(com.prismtv.tv.keyboard.TextAsk(label, text = "", doneLabel = "Save", hint = "https://…") { typed ->
                        val text = typed.trim()
                        if (text.isNotEmpty()) {
                            val before = store[key]
                            store[key] = text
                            accountsData.keySaved(key, before, text)
                            sourceRows?.forgetCollections()
                            refreshRows(done = "$label saved")
                        }
                        addonLinksList(at)
                    })
                }
            }
        }
    }

    /** This TV and box › Put back what the check changed. */
    private fun capsPutBack() {
        val check = com.prismtv.core.play.CapsCheck
        val undo = check.undoOf(store[check.UNDO]).filter { (id, v) -> store[id] != v }
        if (undo.isEmpty()) {
            store[check.UNDO] = ""
            show("Nothing to put back: the settings are as they were")
            return
        }
        for ((id, v) in undo) store[id] = v
        store[check.UNDO] = ""
        settingsChanged()
        show(if (undo.size == 1) "1 setting put back" else "${undo.size} settings put back")
    }

    /**
     * Settings › Reset to Defaults (the Kodi add-on's resetall.py): after a yes, with the focus on Cancel, every switch,
     * list and slider of the sections and the slider pages' looks go back to how Prism TV starts; links, keys, sign-ins,
     * profiles and Home's rows stay.
     */
    private fun askReset() {
        pop.show(
            listOf(
                PopRow("Reset", com.prismtv.core.browse.MenuWords.MINUS, red = true) {
                    AndroidCatalogue.resetIds.forEach { store.reset(it) }
                    settingsChanged()
                    show("Settings are back as they were at the start")
                },
                PopRow("Cancel") {},
            ),
            heading = "Reset to Defaults",
            note = "Put every setting on these pages back as it was at the start? Your links, keys, sign-ins and Home’s rows stay as they are.",
            at = 1,
            wide = true,
        )
    }

    /** Settings' actions that reach outside Settings. */
    private fun runAction(name: String): Boolean = when (name) {
        com.prismtv.tv.settings.SettingsModel.RESET -> {
            askReset()
            true
        }
        AndroidCatalogue.CAPS_UNDO -> {
            capsPutBack()
            true
        }
        AndroidCatalogue.LINKS_LIVE -> {
            liveSourcesMenu()
            true
        }
        "android_settings" -> platform.openAndroidSettings()
        AndroidCatalogue.SOFTWARE_UPDATE -> found?.let {
            offerAt = 0
            offer = it
            true
        } ?: lookForUpdate(automatic = false)
        AndroidCatalogue.DESIGN_SAMPLES -> {
            openSamples()
            true
        }
        "accounts" -> {
            openAccounts()
            true
        }
        "party_setup" -> {
            party.setup()
            true
        }
        "iptv_sources" -> {
            liveSourcesMenu()
            true
        }
        "saver_photos" -> {
            saverPhotosMenu()
            true
        }
        "addon_links_menu", AndroidCatalogue.LINKS_ADDONS -> {
            addonLinksList()
            true
        }
        "edit_home" -> {
            openEditHome()
            true
        }
        "edit_bar" -> {
            openEditBar()
            true
        }
        "source_addons" -> {
            sourceAddons()
            true
        }
        "refresh_all" -> {
            refreshRows()
            true
        }
        "sync_collections" -> {
            sourceRows?.forgetCollections()
            refreshRows(done = "Collections read again")
            true
        }
        "clear_cache" -> {
            webCache?.clear()
            addonLinks.forget()
            refreshRows(done = "Cache cleared")
            true
        }
        AndroidCatalogue.DISPLAY_CAPS -> {
            capsCheck()
            true
        }
        "eclipse_links", AndroidCatalogue.LINKS_ECLIPSE -> {
            linkList(com.prismtv.core.music.MusicHub.ECLIPSE_LINKS, "Eclipse Music add-ons", "Add an Eclipse add-on link…")
            true
        }
        "music_clear_history" -> {
            music.askClearHistory()
            true
        }
        AndroidCatalogue.RECENT_SEARCHES_CLEAR -> {
            show(if (recentSearches.clear()) "Recent searches cleared" else "No recent searches")
            true
        }
        "stats" -> {
            openStats()
            true
        }
        "profiles" -> {
            profiles.open()
            true
        }
        "phone" -> {
            openPhone(withSwitch = false)
            true
        }
        AndroidCatalogue.WEATHER_PLACE -> {
            weatherMenu()
            true
        }
        "diagnostics" -> {
            diagnostics()
            true
        }
        "share_log" -> {
            shareLog()
            true
        }
        // a backup is a file kept on the phone and chosen there (a TV box has nowhere handy to keep one)
        "backup", "restore" -> {
            openPhone(withSwitch = false)
            show("Backups are made on your phone: in the phone app, Settings › System › Backup and restore.")
            true
        }
        else -> false
    }

    /**
     * Diagnostics (the add-on's): TMDb, each account that keeps what you watch, and the add-on links typed in (named
     * when they answer, by host when not), in a wide pop.
     */
    /**
     * This TV and box (Trung, 23 Dec 2026): what the box and TV can do, the network's speed, and the Playback
     * settings that fit them: all taken at once, one at a time, or none.
     */
    fun capsCheck(after: (() -> Unit)? = null) {
        show("Checking this TV, the box and the network…")
        background {
            val done = runCatching {
                val measured = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { measureNet() }.getOrNull() }
                val link = runCatching { platform.link() }.getOrNull()
                val net = measured?.copy(link = link) ?: link?.let { com.prismtv.core.play.CapsCheck.Net(null, null, it) }
                val free = runCatching { platform.freeStorageMb() }.getOrNull()
                val caps = platform.capsNow()
                platform.logLine("caps check: ${caps.shortHdr()}, net ${net?.mbps?.toInt() ?: -1} Mbit/s, ${link?.words ?: "connection not known"}")
                // kept for Settings › Sources › Fit sources to my connection (As measured)
                net?.mbps?.let { store[com.prismtv.core.sources.SourceFit.SPEED] = it.toInt().toString() }
                showCaps(com.prismtv.core.play.CapsCheck.report(caps, { store[it] }, net, free), net, free, after)
            }
            // the check failed: whatever was to follow it (the first start's welcome) still comes
            if (done.isFailure) after?.invoke()
        }
    }

    /**
     * The report: a few lines and the suggestions to take one by one (each named, even a single one: "Use the
     * suggestion" said nothing of what it changes, 23 Dec 2026), the reasons and the whole report on pages of their
     * own (all of it on one page was cut off: his friend's photo, 23 Dec 2026).
     */
    private fun showCaps(r: com.prismtv.core.play.CapsCheck.Report, net: com.prismtv.core.play.CapsCheck.Net?, free: Long?, after: (() -> Unit)? = null) {
        val s = r.suggestions
        val note = (r.summary + "" + when (s.size) {
            0 -> "Your Playback settings already fit this TV, box and network."
            1 -> "One setting would fit better:"
            else -> "${s.size} settings would fit better:"
        }).joinToString("\n")
        val check = com.prismtv.core.play.CapsCheck
        // the settings as they were before the check first changed them: what "Put back" restores
        fun keep(ids: List<String>) {
            val kept = check.undoOf(store[check.UNDO])
            store[check.UNDO] = check.undoText(kept + ids.filter { it !in kept }.associateWith { store[it] })
        }
        fun use(list: List<com.prismtv.core.play.CapsCheck.Suggestion>) {
            keep(list.map { it.id })
            for (x in list) store[x.id] = x.suggested
            settingsChanged()
        }
        val undo = check.undoOf(store[check.UNDO]).filter { (id, v) -> store[id] != v }
        val changedFromDefault = check.IDS.filter { store[it] != store.default(it) }
        fun again() = showCaps(com.prismtv.core.play.CapsCheck.report(platform.caps, { store[it] }, net, free), net, free, after)
        fun page(i: Int) {
            val (title, lines) = r.sections[i]
            val rows = buildList {
                if (i + 1 < r.sections.size) add(PopRow("Next: " + r.sections[i + 1].first) { page(i + 1) })
                add(PopRow("Back to the summary") { showCaps(r, net, free, after) })
            }
            pop.show(rows, heading = title, note = lines.joinToString("\n"), wide = true, back = { showCaps(r, net, free, after) })
        }
        val rows = buildList {
            if (s.size > 1) add(PopRow("Use all ${s.size} suggestions") {
                use(s)
                show("Playback settings changed")
                after?.invoke()
            })
            for (x in s) add(PopRow("Use: ${x.label}", note = x.suggestedTitle) { use(listOf(x)); again() })
            if (s.isNotEmpty()) add(PopRow("Why these suggestions") {
                pop.show(
                    listOf(PopRow("Back to the summary") { showCaps(r, net, free, after) }), heading = "Why these suggestions",
                    note = s.joinToString("\n") { "${it.label}: ${it.nowTitle} → ${it.suggestedTitle}. ${it.why}" }, wide = true,
                    back = { showCaps(r, net, free, after) },
                )
            })
            if (r.sections.isNotEmpty()) add(PopRow("The full report") { page(0) })
            // the ways back (his ask, 23 Dec 2026): the settings as they were before, or Prism TV's own
            if (undo.isNotEmpty()) add(PopRow("Put back what I changed", note = if (undo.size == 1) "1 setting" else "${undo.size} settings") {
                for ((id, v) in undo) store[id] = v
                store[check.UNDO] = ""
                settingsChanged()
                again()
            })
            if (changedFromDefault.isNotEmpty()) add(PopRow("Back to Prism TV’s defaults", note = if (changedFromDefault.size == 1) "1 setting" else "${changedFromDefault.size} settings") {
                keep(changedFromDefault)
                for (id in changedFromDefault) store.reset(id)
                settingsChanged()
                again()
            })
            add(PopRow(if (after != null) "Next" else "Close") { after?.invoke() })
        }
        // The focus starts on Close (his ask, 23 Dec 2026: "no option to just close"): one stray OK changes nothing.
        // At the first start Back and Next lead on to the welcome.
        pop.show(rows, heading = "This TV and box", at = rows.lastIndex, note = note, wide = true, back = after)
    }

    fun diagnostics() {
        show("Checking…")
        background {
            val lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val tmdbState = com.prismtv.core.diag.Diagnostics.tmdbState(tmdb?.let { t -> { t.check() } })
                val trackers = accountsData.sync.rows().map { com.prismtv.core.diag.Diagnostics.Tracker(it.name, it.on, it.main, it.send) }
                val links = com.prismtv.core.sources.AddonLinks.typed(store[com.prismtv.core.sources.AddonLinks.TYPED])
                // each add-on once, as Add-ons to search for sources lists them (one in Nuvio and Stremio counted twice: 11 for 9)
                val fromAccounts = runCatching { addonLinks.fromAccountsOnce().size }.getOrDefault(0)
                com.prismtv.core.diag.Diagnostics.lines(tmdbState, trackers, links, fromAccounts) { link ->
                    com.prismtv.core.stremio.Addon.load(accountsData.http, link)?.name
                }
            }
            val all = lines + listOfNotNull(runCatching { platform.smoothness() }.getOrNull())
            pop.show(listOf(PopRow("Close") {}), heading = "Prism TV diagnostics", note = all.joinToString("\n"), wide = true)
        }
    }

    /** Share the log: the phone app turned on if it is off, then the QR code of the masked log on its server. */
    fun shareLog() {
        if (!lock.unlocked) return lock.unlockThen { shareLog() }
        val wasOff = !store.bool(com.prismtv.tv.phone.PhoneHost.SETTING)
        if (wasOff) store[com.prismtv.tv.phone.PhoneHost.SETTING] = "true"
        phoneHost.follow(shown, recheck = true)
        phoneFrom = Screen.SETTINGS
        phone.openLog(withSwitch = wasOff)
        screen = Screen.PHONE
    }

    /** The app's log (Android keeps this app's own lines), masked with every private setting of this profile. */
    fun maskedLog(): String {
        val notes = runCatching { platform.keptNotes() }.getOrDefault("")
        val log = runCatching { platform.appLog() }.getOrNull() ?: return notes.ifEmpty { "The log could not be read." }
        val page = com.prismtv.core.diag.LogMask.page(log, com.prismtv.core.diag.LogMask.secrets(store.values.value))
        return if (notes.isEmpty()) page else "$notes\n$page"
    }

    private fun lookForUpdate(automatic: Boolean): Boolean {
        if (!platform.checkForUpdate(automatic)) return false
        this.automatic = automatic
        updateStatus = "Checking…"
        if (!automatic) show("Looking for a newer Prism TV…")
        return true
    }

    /**
     * Check automatically (on by default, GitHub edition): when Prism TV starts or comes back, and every six hours
     * while it is open, as the launcher does.
     */
    fun autoCheck() {
        if (platform.play || !store.bool(AndroidCatalogue.UPDATE_AUTO)) return
        val now = clockMs()
        if (lastAutoCheck != Long.MIN_VALUE && now - lastAutoCheck < AUTO_CHECK_MS) return
        lastAutoCheck = now
        lookForUpdate(automatic = true)
    }

    /** Software update's answer. */
    fun updateFound(offer: UpdateOffer?, failed: String? = null, current: String = "") {
        val asked = !automatic
        automatic = false
        when {
            failed != null -> {
                updateStatus = "Couldn’t check"
                if (asked) show(failed)
            }
            offer == null -> {
                found = null
                updateStatus = "Up to date"
                if (asked) show("Prism TV is up to date ($current).")
            }
            else -> {
                found = offer
                updateStatus = "${offer.versionName} ready"
                when {
                    asked -> {
                        offerAt = 0
                        this.offer = offer
                    }
                    offer.versionCode.toString() != store[AndroidCatalogue.UPDATE_SKIPPED] -> waiting = offer
                }
            }
        }
        offerWaiting()
    }

    private val quiet: Boolean get() = screen == Screen.HOME && offer == null && home.quiet

    /** An update found on its own is offered on Home with nothing open, never over Settings or a film. */
    private fun offerWaiting() {
        val w = waiting ?: return
        if (!quiet) return
        waiting = null
        offerAt = 0
        offer = w
    }

    /** Every half minute: Automatic follows the sun at a quiet moment (Home showing, nothing open). */
    fun tick() {
        cc.tick()
        phoneHost.follow(shown, recheck = true)
        looks.tick(quiet = quiet)
        // no network a moment ago: Home looks again while it is in front
        if (screen == Screen.HOME && home.trouble == TmdbTrouble.OFFLINE) home.reload()
        autoCheck()
        weatherTick()
        alertsTick()
        offerWaiting()
        if (clockMs() - lastPublish > PUBLISH_MS) publishCards()
    }

    private companion object {
        /** Android was asked once for leave to read the box's music / photos (this box only, never backed up). */
        const val FILES_ASKED_MUSIC = "status_files_asked_music"
        const val FILES_ASKED_PHOTOS = "status_files_asked_photos"

        /** Files whose server sent another episode ([otherFiles]): where they are kept, and how many. */
        const val OTHER_FILES_KEY = "other_episode_files"
        const val OTHER_PACKS_KEY = "other_episode_packs"
        const val OTHER_FILES = 300

        /** The phone's remote buttons (Prism TV on the phone), as the remote's own keys. */
        val PHONE_KEYS = mapOf(
            "up" to Nav.UP, "down" to Nav.DOWN, "left" to Nav.LEFT, "right" to Nav.RIGHT, "ok" to Nav.OK, "back" to Nav.BACK,
            "menu" to Nav.MENU, "playpause" to Nav.PLAY_PAUSE,
        )

        /** The browse pages left in Spread out, by name (lower case), one a line. */
        const val SPREAD_PAGES = "browse_spread"
        const val AUTO_CHECK_MS = 6L * 60 * 60 * 1000
        const val WEATHER_MS = 30L * 60 * 1000
        const val WEATHER_RETRY_MS = 5L * 60 * 1000
        const val ALERTS_RETRY_MS = 10L * 60 * 1000

        /** The box's screensaver time is read again after this long (saver_tick: five minutes). */
        const val SAVER_READ_MS = 5L * 60 * 1000

        /** Settings › Appearance › Keyboard: the keyboard in Search (abc: the side keyboard), its corrections and chips. */
        const val SIDE_KEYBOARD = "kb_layout"
        const val AUTO_CORRECT = "kb_autocorrect"
        const val PREDICTIVE = "kb_predictive"
        const val SUGGEST = "kb_suggest"

        /** The watchlist as last read is read again after this long (watchlist.TTL). */
        const val WATCHLIST_TTL = 30L * 60 * 1000

        /** Your ratings as given here ("movie:603" -> "9"), so the Rate button shows them (ratings_mine's file). */
        const val MY_RATINGS = "my_ratings"

        /** How often the launcher's cards are handed over again while the app is open. */
        const val PUBLISH_MS = 15L * 60 * 1000

        /** After Stop, how long the launcher's cards and the alerts wait for the history's refresh before going ahead. */
        const val AFTER_STOP_MS = 20_000L

        /** Pages kept to come back to; past this the oldest is let go (Back then ends at Home or Search sooner). */
        const val MAX_TRAIL = 24

        /** The settings that change Home's titles besides the key. */
        /** The symbols of a list's moves. */
        val MOVE_SYMBOLS = mapOf(
            com.prismtv.core.phone.LinkLists.Move.UP to "arrow_upward",
            com.prismtv.core.phone.LinkLists.Move.DOWN to "arrow_downward",
            com.prismtv.core.phone.LinkLists.Move.TOP to "vertical_align_top",
            com.prismtv.core.phone.LinkLists.Move.REMOVE to com.prismtv.core.browse.MenuWords.MINUS,
        )

        val FEED_SETTINGS = listOf("spotlight_row", "spotlight_movies", "spotlight_tv", "spotlight_discover", "spotlight_count", HomeLayout.ID, "watched_display", "image_quality", Restrictions.ID)
    }
}
