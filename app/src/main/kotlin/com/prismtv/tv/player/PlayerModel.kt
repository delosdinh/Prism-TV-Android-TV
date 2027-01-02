package com.prismtv.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.ServerRef
import com.prismtv.core.browse.Title
import com.prismtv.core.looks.TextSize
import com.prismtv.core.play.AutoSubs
import com.prismtv.core.play.EndScreens
import com.prismtv.core.play.Chapters
import com.prismtv.core.play.Engine
import com.prismtv.core.play.PlayerSetup
import com.prismtv.core.play.CreditsGuess
import com.prismtv.core.play.Segments
import com.prismtv.core.play.UpNext
import com.prismtv.core.play.Progress
import com.prismtv.core.sources.EpisodeFit
import com.prismtv.core.sources.EpisodeNames
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.tv.MediaKey
import com.prismtv.tv.Nav
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SourcesModel

/** The player's round buttons, as the Kodi skin has them (gen_player CLICKS), left to right. */
enum class PlayerButton(val label: String) {
    START_OVER("Start over"),
    BACK10("Back 10 seconds"),
    PLAY("Pause"),
    FWD10("Forward 10 seconds"),
    SKIP("Skip ahead"),
    STOP("Stop"),
    SUBTITLES("Subtitles"),
    AUDIO("Audio"),
    INFO("Stream info"),

    /**
     * (the add-on's 0.99.116, Trung: "Episode panel too in playing shows") While an episode plays: the show's seasons
     * side bar over the video, on the episode playing; a pick plays that episode. (0.99.120) For a film whose file has
     * chapters: its chapters ("Chapters"); an episode's bar then has Episodes and Chapters pills.
     */
    EPISODES("Episodes"),
    STREAMS("Streams"),

    /** Watch Party (gen_player.party_button): a party with what plays, or the party's page while in one. */
    PARTY("Watch Party");

    /** In the middle group (the transport) or the right-hand one. */
    val transport: Boolean get() = ordinal <= SKIP.ordinal
}

/** The Skip Intro / Recap / Credits button (prismtv-skip.xml): its words, where OK goes, and which stretch it is for. */
data class SkipButton(val label: String, val toS: Double, val key: Pair<String, Double>)

/** The Audio or Subtitles list over the player: its tracks (Subtitles: "Off" first), the one in focus. */
data class TrackMenu(val title: String, val subtitles: Boolean, val tracks: List<Engine.Track>, val at: Int)

/**
 * The player: a source playing full screen, and over it (the Kodi skin's floating layout) the title, a thin bar with
 * the times, shown for a few seconds after a key. OK and Play/Pause pause and play; Left and Right go back and on
 * ten seconds; Up or Down opens the skin's row of round buttons over the bar (Play/Pause in focus): Left and Right
 * move along it, OK presses, Down goes to the bar (Left and Right move through the video there), Back closes it.
 * Back hides the controls, and with them hidden stops. Where it stopped is kept (Play starts there next time), and
 * the accounts the Sync page sends to are told as it starts, pauses and stops.
 */
class PlayerModel(
    private val worker: Worker,
    /** The box's player (none in tests without one: then nothing plays). */
    private val engine: () -> Engine?,
    private val progress: () -> Progress,
    private val say: (String) -> Unit,
    /** A source did not play and no other is tried: back to the source list on the next one. */
    private val failed: (PlayItem, List<Source>, Source) -> Unit,
    private val close: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A source started playing (kept, so the next episode prefers the same kind). */
    private val played: (PlayItem, Source) -> Unit = { _, _ -> },
    /** The debrid service's "downloading" clip played instead of the title. */
    private val notReady: (Source) -> Unit = {},
    /** The source's server didn't answer. */
    private val silent: (Source) -> Unit = {},
    /** The source's server sent another episode's file than the one asked for ([EpisodeNames]). */
    private val otherEpisode: (PlayItem, Source) -> Unit = { _, _ -> },
    /** The Playback settings for [PlayItem] as they are now (read again for every video). */
    private val setup: (PlayItem) -> PlayerSetup = { PlayerSetup() },
    /**
     * Match frame rate and Match resolution: the video's rate and size once known, null as the video stops (the TV's
     * mode goes back if set so). True: the TV is switching (the video waits for it).
     */
    private val screen: (Engine.Shape?) -> Boolean = { false },
    /** Whether [screen] would switch the TV for this shape (nothing asked yet): the video then waits for it. */
    private val screenWould: (Engine.Shape) -> Boolean = { false },
    /** Waits, at most the ms given, until the TV is on the mode [screen] asked for; true when it is (false: no word). */
    private val screenShown: suspend (Long) -> Boolean = { false },
    /**
     * The box switches the TV's mode itself (Amlogic's Automatic frame rate): it is given [BOX_FIRST_MS] first, and
     * [screen] asks only if the TV is still on another mode.
     */
    private val boxSwitches: () -> Boolean = { false },
    /**
     * The TV's mode is asked for before the video opens, from its header ([Engine.probeShape]): Match frame rate is on
     * (each look costs a request to the server first).
     */
    private val preflight: () -> Boolean = { false },
    /** The Streams button: the source list, on the source playing (its place is kept first). */
    private val streams: (PlayItem, List<Source>, Source) -> Unit = { _, _, _ -> },
    /** How long the controls stay up after a key (Settings › Playback › Hide controls after; 0: they stay). */
    private val hideAfterMs: () -> Long = { CONTROLS_MS },
    /** A setting's value (Next episode's: autoplay_next, upnext_when, upnext_percent, upnext_seconds). */
    private val setting: (String) -> String = { "" },
    /** A show's learnt credits lengths ([CreditsGuess]), by its TMDb id, and keeping a show's new line. */
    private val creditsLine: (String) -> String = { "" },
    private val creditsLearnt: (String, String) -> Unit = { _, _ -> },
    /** The episode after [PlayItem]'s, aired by today, or null (off the main thread). */
    private val nextEpisode: suspend (PlayItem) -> PlayItem? = { null },
    /** Plays the next episode (its first source, as Play the first source does). */
    private val playNext: (PlayItem) -> Unit = {},
    /** Your subtitle add-ons' subtitles for [PlayItem], downloaded (off the main thread; empty when off). */
    private val subtitlesFor: suspend (PlayItem) -> List<Engine.OutsideSubtitle> = { emptyList() },
    /** Every subtitle your add-ons offer for [PlayItem], not yet downloaded, yours first (Subtitles › More…). */
    private val subtitleOffers: suspend (PlayItem) -> List<Engine.OutsideSubtitle> = { emptyList() },
    /** One offer downloaded and checked; null when it can't be had. */
    private val fetchSubtitle: suspend (Engine.OutsideSubtitle) -> Engine.OutsideSubtitle? = { null },
    /** TheIntroDB's intro, recap and credits times for [PlayItem] of this length (s) (off the main thread). */
    private val segmentsOf: suspend (PlayItem, Double) -> Map<String, List<Segments.Span>> = { _, _ -> emptyMap() },
    /**
     * The end screen's More Like This for [PlayItem]: a film's, or the show's when its last episode there is just
     * played (the title page's row; off the main thread).
     */
    private val moreLike: suspend (PlayItem) -> List<Title> = { emptyList() },
    /** The next episode is neither watched nor begun, so Settings › Spoilers applies to it (off the main thread). */
    private val nextFresh: suspend (PlayItem) -> Boolean = { true },
    /**
     * A title picked on the end screen, the video stopped first: Play ([Boolean] true) plays it as Home's Play does (a
     * film from where it was left, a show its next episode); More Info or OK on its card opens its page.
     */
    private val endPick: (Title, Boolean) -> Unit = { _, _ -> },
    /** The end screen came up: the player comes in front if the film played on behind the pages. */
    private val endUp: () -> Unit = {},
    /** Watch Party hears the player: "started", "paused", "resumed", "seeked", "stopped", "ended" (party.py event). */
    private val events: (String) -> Unit = {},
    /** In a Watch Party: who is watching ("3 watching: Mia, Alex, Sam"); null in none. */
    private val party: () -> String? = { null },
    /** The Watch Party button: a party with what plays, or the party's page. */
    private val watchParty: () -> Unit = {},
    /**
     * Back while the film plays with its controls hidden: Home with the film playing on behind it (Kodi's Back from a
     * film; Trung, 13 Dec 2026). False: Back stops as before.
     */
    private val browse: () -> Boolean = { false },
    /**
     * A media server's card (the Servers hub): where it plays goes back to its server instead of the accounts ("start",
     * "progress" every ten seconds, "pause", "stop"; the place and the length in ms, paused). Off the main thread.
     */
    private val toServer: (ServerRef, String, Long, Long, Boolean) -> Unit = { _, _, _, _, _ -> },
    /** The Episodes button's side bar (the show page's own kind), or null where there is none (tests). */
    val episodesBar: com.prismtv.tv.title.SeasonsBar? = null,
    /** The show playing with its seasons, its episodes' marks and Play's next episode (off the main thread). */
    private val showOf: suspend (PlayItem) -> Triple<com.prismtv.core.browse.Title, com.prismtv.core.sync.EpisodeMarks, Pair<Int, Int>?>? = { null },
    /** An episode picked in the side bar: played as Play plays it. */
    private val playPicked: (PlayItem) -> Unit = {},
    /** Who is in what plays (its page's cast, or this episode's with its guests), for the side bar. */
    private val castOf: suspend (PlayItem) -> com.prismtv.core.browse.Cast = { com.prismtv.core.browse.Cast(emptyList()) },
    /** What else was stopped part-way (Continue Watching), for the side bar. */
    private val alsoStopped: suspend () -> List<Title> = { emptyList() },
    /** A person of the side bar's Cast: their page opens, this video waiting behind it. */
    private val openPerson: (com.prismtv.core.browse.Credit) -> Unit = {},
    /** A title of the side bar's Continue Watching: it plays from where it stopped (this video has stopped, its place kept). */
    private val carryOnWith: (Title) -> Unit = {},
    /** A music video came to its end: true when the next one takes over (the player is not closed then). */
    private val musicVideoEnded: () -> Boolean = { false },
    /** A music video's Episodes button: the list of the music videos to come. */
    private val musicList: () -> Unit = {},
    /** The box's sound is muted, or its volume at nothing (subtitles then come on by themselves: [AutoSubs]). */
    private val soundOff: () -> Boolean = { false },
    /** The sources to try by themselves, in turn, after the one at a place in the list didn't play ([Sources.inTurn]). */
    private val inTurn: (List<Source>, Int) -> List<Int> = { l, at -> Sources.inTurn(l, at) },
    /** The box has a network: without one no source plays, so none is tried after another. */
    private val online: () -> Boolean = { true },
) {
    /** Settings › Playback › True black bars for the video playing: the screen leaves the bars undrawn. */
    var trueBlack by mutableStateOf(false)
        private set

    var item by mutableStateOf<PlayItem?>(null)
        private set
    var source by mutableStateOf<Source?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set

    /** The video's chapters (their starts in ms; [Chapters]): Start over and Skip ahead go by them, the bar marks them. */
    var chapters by mutableStateOf<List<Long>>(emptyList())
        private set
    var about by mutableStateOf("")
        private set

    /** Debug builds' made-up player (CI's pictures): the test picture shows where the video would be. */
    var sample by mutableStateOf(false)
        private set

    /** The loading page's words while nothing plays yet: "Finding sources…", "Starting…"; "" once the video shows. */
    var status by mutableStateOf("")
        private set

    /** The controls are up until this time (ms); 0: hidden. */
    var controlsUntil by mutableLongStateOf(0L)
        private set

    /** Changes with every key that shows the controls (the screen counts their few seconds from it). */
    var poke by mutableIntStateOf(0)
        private set

    /** The title's sources, which one plays, and whether the next is tried when one fails (Switch sources automatically). */
    private var list: List<Source> = emptyList()
    private var index = 0
    private var tryNext = false

    /** The source chosen (by hand, or by Play): the others are tried from there down; and those that didn't play. */
    private var chosenAt = 0
    private val triedAt = mutableSetOf<Int>()

    /** Servers that didn't answer since this title was started: their other sources are tried after everyone else's. */
    private val noAnswer = mutableSetOf<String>()

    /** Where the video was last opened (ms): a source that never played hands this on, whatever its player said since. */
    private var openedFrom = 0L

    /** The source that failed was paused by the viewer: the one that takes over stays paused too. */
    private var stayPaused = false

    /**
     * A source switched to while the film played: the one before it and the second it was at, so the film goes on
     * from there with it if the new one does not play (the add-on's 0.99.115). Null once the new one plays.
     */
    private var switchedFrom: Pair<Int, Long>? = null

    /** How many sources were passed over for sending another episode ([notThisEpisode]). */
    private var passed = 0
    private var started = false

    /**
     * Paused by the viewer or the party, not waiting for the stream (party.py's own "paused", kept true by the
     * player's events): what Watch Party calls playing or paused.
     */
    var held by mutableStateOf(false)
        private set

    /** This box is in a Watch Party (its button's symbol is blue). */
    val inParty: Boolean get() = party() != null

    /** The video has started and still plays or is paused (not loading, not stopped). */
    val running: Boolean get() = started && source != null && item != null

    /** Where the video is now, in seconds (asked of the player, not the bar's last look). */
    fun positionNowS(): Double = (engine()?.positionMs ?: positionMs) / 1000.0

    /** The video ended by itself: its stop is not told to the party twice. */
    private var endTold = false
    private var lastKept = 0L

    /** The row of round buttons is open (Up or Down), and which one is in focus. */
    var buttonsOpen by mutableStateOf(false)
        private set
    var buttonAt by mutableIntStateOf(PlayerButton.PLAY.ordinal)
        private set

    /** With the buttons open: the bar is in focus (Left and Right move through the video). */
    var onBar by mutableStateOf(false)
        private set

    /** The Audio or Subtitles list, while open. */
    var menu by mutableStateOf<TrackMenu?>(null)
        private set

    /** The end screen ([EndCard]: the video in the corner, the next episode or More Like This), while up. */
    var endScreen by mutableStateOf<EndCard?>(null)
        private set

    /** The end screen has come (or was asked for) for this video: not again by itself. */
    private var endAsked = false

    /** It is on its way (the next episode or More Like This being read). */
    private var endComing = false

    /** It was put away for the credits or a scene: it comes back when the video runs out (the add-on's "watching"). */
    private var endWatching = false

    /** It found nothing to show (no next episode, no title like it, no scene): a film's Skip Credits works as before. */
    private var endNone = false

    /**
     * (0.99.122, Trung 20 Dec 2026: "after the title finishes it not auto playing the next episode") The video ran to its
     * end and the player stays on it while the end screen decides: the screen that was up (the next episode without
     * autoplay, More Like This), the screen that was on its way, or one that comes now (a short countdown).
     */
    var afterEnd by mutableStateOf(false)
        private set
    private var endedAt = 0L

    /** The Skip button, while up. */
    var skip by mutableStateOf<SkipButton?>(null)
        private set

    /** This video's intro, recap and credits times (TheIntroDB), the stretches already skipped or waved away. */
    private var segments: Map<String, List<Segments.Span>> = emptyMap()
    private val handled = HashSet<Pair<String, Double>>()

    /** An episode's next one, when it is out (the Next button plays it). */
    var nextUp by mutableStateOf<PlayItem?>(null)
        private set

    /** Stream info, while open: its lines. */
    var info by mutableStateOf<List<Pair<String, String>>?>(null)
        private set

    /**
     * The Streams button's panel from the right, while open: the row in focus ([sourceRows]: the sources found, then
     * All sources…). Trung, 13 Dec 2026: "source button on playing title should be like a floating thing from the
     * right" and "should also show which source is playing". The film plays on under it.
     */
    var sourcePanel by mutableStateOf<Int?>(null)
        private set

    /** The panel's sources: the ones this title's list held as it started (the one playing is [playingAt]). */
    val sourceRows: List<Source> get() = list

    /** Which of [sourceRows] plays now. */
    val playingAt: Int get() = index

    val controls: Boolean get() = !afterEnd && endScreen == null && (controlsUntil > clock() || !playing || menu != null || info != null || sourcePanel != null)

    /**
     * Settings › Playback › Player controls: the glass panel (the skin's 0.99.107 layout, his pick from its sample) or
     * the floating buttons.
     */
    val panel: Boolean get() = setting(LAYOUT) == "panel"

    /** The tags on the glass panel's title line: the picture's size, its HDR and the sound (4K, DOLBY VISION, ATMOS). */
    val chips: List<String> get() = chipsOf(about)

    /**
     * The video is HDR10, HDR10+, HLG or Dolby Vision (the skin's VideoPlayer.HdrType not empty): pop-ups over it are
     * filled more (filmfill.py: 98 %, else 95 %).
     */
    val overHdr: Boolean get() = chips.any { it == "DOLBY VISION" || it.startsWith("HDR") || it == "HLG" }

    /** The buttons shown now (the seeking ones only when the video's length is known). */
    val buttons: List<PlayerButton>
        get() = (if (panel) PANEL_ORDER else PlayerButton.entries).filter { b ->
            when (b) {
                // a live channel has no beginning to go back to, nor ten minutes ahead
                PlayerButton.START_OVER -> durationMs > 0 && !isLive
                PlayerButton.BACK10, PlayerButton.FWD10 -> durationMs > 0
                PlayerButton.SKIP -> !isLive && (durationMs > 0 || nextUp != null)
                // while a title of Prism TV's plays (the skin's pt.playing.tmdb), or in a party
                PlayerButton.PARTY -> item?.tracked == true && ((item?.title?.tmdb ?: 0) > 0 || party() != null)
                // a trailer: the transport, Stop and Stream info only
                // a server's file has one source: no Streams button (its own subtitles and audio tracks still show)
                // a live channel: its streams were tried in turn as it opened
                PlayerButton.STREAMS -> item?.tracked == true
                // an episode of a show of Prism TV's (a server's file, a live channel or a trailer: none)
                // (0.99.120) or any other video whose file has two chapters or more (a trailer or a channel: never):
                // its chapters
                PlayerButton.EPISODES -> item?.musicVideo == true || episodesBar != null && (
                    // (29 Dec 2026) a film of Prism TV's too: who is in it, and what else there is to continue
                    (item?.tracked == true && (item?.title?.tmdb ?: 0) > 0) ||
                        (!isTrailer && !isLive && Chapters.listed(chapters))
                    )
                PlayerButton.SUBTITLES, PlayerButton.AUDIO -> !isTrailer
                else -> true
            }
        }

    /** The line over the row: what the button in focus does (the skin's PTOSDHint). */
    val hint: String
        get() = when {
            !buttonsOpen -> ""
            onBar -> "Use left and right to move through the video"
            else -> when (val b = buttons.getOrNull(buttonAt.coerceIn(0, (buttons.size - 1).coerceAtLeast(0)))) {
                PlayerButton.PLAY -> if (playing) "Pause" else "Play"
                // the skin's PTOSDHint: chapters make them Previous and Next chapter
                PlayerButton.START_OVER -> if (chapters.isNotEmpty()) "Previous chapter" else b.label
                PlayerButton.SKIP -> when {
                    nextUp != null -> "Next episode"
                    chapters.isNotEmpty() -> "Next chapter"
                    else -> b.label
                }
                PlayerButton.PARTY -> party()?.let { "Watch Party  ·  $it" } ?: "Start a Watch Party"
                PlayerButton.EPISODES -> when {
                    item?.musicVideo == true -> "Up Next"
                    item?.isEpisode == true -> "Episodes"
                    Chapters.listed(chapters) -> "Chapters"
                    else -> "Cast"
                }
                null -> ""
                else -> b.label
            }
        }

    /** The loading page while the add-ons are asked for [p] (Play the first source); Back leaves. */
    fun finding(p: PlayItem, words: String = "Finding sources…") {
        engine()?.let {
            it.listener = null
            it.stop()
        }
        item = p
        source = null
        started = false
        playing = false
        buffering = false
        positionMs = 0
        durationMs = 0
        about = ""
        chapters = emptyList()
        status = words
    }

    /** Plays [list] from [at]; [fallBack]: on failure the next source is tried (Switch sources automatically). */
    fun start(p: PlayItem, list: List<Source>, at: Int, fallBack: Boolean) {
        item = p
        this.list = list
        index = at
        tryNext = fallBack
        chosen(at)
        noAnswer.clear()
        passed = 0
        switchedFrom = null
        endScreen = null
        endAsked = false
        endComing = false
        endWatching = false
        endNone = false
        afterEnd = false
        sourcePanel = null
        autoSubs.reset(if (p.trailer) "off" else setting(AutoSubs.ID))
        skip = null
        segments = emptyMap()
        handled.clear()
        nextUp = null
        outside = null
        // a media server's file starts where its server says it was stopped (its own place, not this box's)
        val here = if (p.fromStart || p.trailer || p.live) 0L else p.title.server?.let { p.startAtMs ?: 0L } ?: progress().resumeAt(p.playing)
        // this box's own place first; else where the account says it was stopped (a Continue Watching card)
        resumePercent = if (!p.fromStart && here == 0L && p.tracked && p.resumePercent >= 2 && p.resumePercent < 92) p.resumePercent else 0.0
        openCurrent(here)
    }

    private fun chosen(at: Int) {
        chosenAt = at
        triedAt.clear()
        stayPaused = false
    }

    /** Where to go once the length is known (an account's place, in per cent); 0 for none. */
    private var resumePercent = 0.0

    private fun openCurrent(startMs: Long) {
        val s = list.getOrNull(index) ?: return
        val e = engine()
        source = s
        started = false
        held = false
        endTold = false
        playing = false
        buffering = true
        positionMs = startMs
        openedFrom = startMs
        durationMs = 0
        about = ""
        chapters = emptyList()
        status = "Starting…"
        sample = e is SampleEngine
        show()
        if (e == null) {
            say("This box has no player.")
            return
        }
        e.listener = object : Engine.Listener {
            override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) = changed(playing, buffering, ended)
            override fun failed(why: String, unreachable: Boolean) {
                if (unreachable) source?.let {
                    silent(it)
                    noAnswer += Sources.hostOf(it.stream.url)
                }
                didNotPlay(why)
            }
            override fun videoShape(shape: Engine.Shape) {
                if (!boxSwitches()) {
                    if (screenWould(shape)) settle(e, shape)
                    return
                }
                // the box's own switching, given a moment first: on the AM9 Pro (24 Dec 2026) it switched for a film
                // once and then not again (never while Dolby or DTS went out as it is), so a film stayed at 60 Hz
                val was = item
                worker.launch {
                    pause(BOX_FIRST_MS)
                    if (item !== was || item == null) return@launch
                    if (screenWould(shape)) settle(e, shape)
                }
            }
        }
        val p = item
        val subs = outside
        if (p != null && subs == null && p.tracked) {
            // the add-ons' subtitles first (once a title, a few seconds at most): Android's player takes them as the
            // video opens
            worker.launch {
                val got = runCatching { subtitlesFor(p) }.getOrNull().orEmpty()
                if (item !== p || source !== s) return@launch
                outside = got
                begin(e, p, s, got, startMs)
            }
            return
        }
        begin(e, p, s, subs.orEmpty(), startMs)
    }

    /** Add-on subtitles for the title playing (fetched once; null: not yet). */
    private var outside: List<Engine.OutsideSubtitle>? = null

    private fun begin(e: Engine, p: PlayItem?, s: Source, subs: List<Engine.OutsideSubtitle>, startMs: Long) {
        // HDR10+ as Dolby Vision only for a source named HDR10+, HDR10 as Dolby Vision for one named neither (one that
        // is Dolby Vision already stays as it is)
        p?.let {
            val ps = setup(it).forSource(s.hdr10plus, s.dv)
            trueBlack = ps.trueBlack
            e.setup(ps)
        }
        e.addSubtitles(subs)
        if (p == null || p.trailer || p.live || !preflight()) return open(e, s, startMs)
        // the TV takes the video's mode before any decoder or sound output is made (Nuvio's preflight, Kodi's order):
        // the video's rate from its header; else it is asked for as the video's format comes, as before. On the AM9 Pro
        // (24 Dec 2026) the switch made once the film played held it up 6.4 s; Nuvio switched first and never stopped.
        // Dolby Vision too: on an Amlogic box only here, before its decoder exists (the box then sets Dolby Vision's
        // colour as it starts); a switch once it plays blacked the picture out there, so the engine leaves that to the box
        worker.launch {
            val shape = worker.io { runCatching { e.probeShape(s.stream.url, s.stream.headers) }.getOrNull() }
            if (item !== p || source !== s) return@launch
            // an account's place (in per cent) opened at, now the header has said how long the film is: not opened at
            // the start and moved once it plays (the Shield, 25 Dec 2026: 11.7 s to play, against about 7 from a place
            // kept on the box)
            var at = startMs
            val length = if (at == 0L && resumePercent > 0) runCatching { e.probedLengthMs(s.stream.url) }.getOrDefault(0L) else 0L
            if (length > 0) {
                at = (length * resumePercent / 100).toLong()
                // kept for the next source too, should this one not play
                positionMs = at
                openedFrom = at
                resumePercent = 0.0
            }
            // the server has answered: another episode's file is not opened at all
            if (p != null) {
                if (sentStandIn(e, p, s)) return@launch notReadyYet(p, s)
                sentInstead(e, p, s)?.let { return@launch notThisEpisode(p, s, it) }
            }
            if (shape != null && screenWould(shape)) {
                status = "Matching the TV to the video…"
                if (screen(shape)) {
                    val shown = screenShown(SWITCH_MS)
                    pause(if (shown) BEFORE_OPEN_MS else SETTLE_MS)
                }
                if (item !== p || source !== s) return@launch
                status = "Starting…"
            }
            open(e, s, at)
        }
    }

    private fun open(e: Engine, s: Source, startMs: Long) {
        e.open(s.stream.url, s.stream.headers, startMs)
        if (startMs > 0 && source === s) say("Resuming at ${time(startMs)}.")
        watchStart(e, s)
    }

    /** When the video last opened (clock ms), for [watchStart]. */
    private var openedAt = 0L

    /**
     * A video that shows nothing is not left on "Starting…" with no word: after [SLOW_START_MS] the page says the
     * server is slow, and once [START_LIMIT_MS] have passed with nothing more loaded in the last [START_CHECK_MS] (or
     * [START_MOST_MS] in all), it counts as a source that didn't play (the next is tried, or the list comes back). On
     * the Shield (26 Dec 2026) a 73 GB remux whose server sent nothing sat on "Starting…" for 78 s until stopped.
     */
    private fun watchStart(e: Engine, s: Source) {
        if (started || source !== s || item == null) return
        val at = clock()
        openedAt = at
        worker.launch {
            var waited = 0L
            var loaded = -1L
            while (true) {
                pause(START_CHECK_MS)
                if (started || source !== s || item == null || openedAt != at) return@launch
                // the time really passed (a test's waits take none)
                if (clock() - at < waited + START_CHECK_MS) return@launch
                waited += START_CHECK_MS
                val now = runCatching { e.bufferedMs }.getOrDefault(0L)
                val moving = now > loaded + LOADING_MS
                loaded = now
                if (waited >= SLOW_START_MS) status = "Still starting… the server is slow to send the video"
                if ((waited >= START_LIMIT_MS && !moving) || waited >= START_MOST_MS) {
                    noAnswer += Sources.hostOf(s.stream.url)
                    didNotPlay("That source didn’t start: its server sent nothing for ${waited / 1000} s. Choose another source.")
                    return@launch
                }
            }
        }
    }

    private fun changed(isPlaying: Boolean, isBuffering: Boolean, ended: Boolean) {
        val e = engine() ?: return
        val was = playing
        playing = isPlaying
        buffering = isBuffering
        read(e)
        if (isPlaying && !started) {
            val p = item
            val s = source
            if (p != null && s != null && sentStandIn(e, p, s)) return notReadyYet(p, s)
            // far too short to be the title: the debrid service's "not cached yet, downloading" clip (0.51.0)
            if (p != null && s != null && p.tracked && Sources.isPlaceholder(durationMs / 1000.0, p.title.runtime)) {
                notReady(s)
                notCached(s)
                didNotPlay("Not cached on your debrid service yet: it’s downloading. Choose another source.")
                return
            }
            if (p != null && s != null) {
                val sent = sentInstead(e, p, s)
                if (sent != null) return notThisEpisode(p, s, sent)
            }
            if (resumePercent > 0 && durationMs > 0 && positionMs < 5_000) {
                val to = (durationMs * resumePercent / 100).toLong()
                e.seekTo(to)
                positionMs = to
                say("Resuming at ${time(to)}.")
            }
            resumePercent = 0.0
            started = true
            switchedFrom = null
            held = false
            status = ""
            if (p != null && s != null && p.tracked) played(p, s)
            tell("start")
            if (p != null && p.tracked) lookAhead(p)
            tellParty("started")
            if (stayPaused) {
                stayPaused = false
                e.pause()
            }
        } else if (was && !isPlaying && !ended && !isBuffering) {
            tell("pause")
            keep(force = true)
            // the TV switching its mode for the video is not anyone's pause
            if (!settling) {
                held = true
                tellParty("paused")
            }
        } else if (!was && isPlaying && started && held) {
            held = false
            tellParty("resumed")
        }
        if (ended) {
            endTold = true
            tellParty("ended")
            tell("stop", 100.0)
            item?.takeIf { it.tracked }?.let { progress().keepPlace(it.playing, durationMs, durationMs) }
            afterTheEnd(ranOut = durationMs > 0 && positionMs * 100.0 / durationMs >= UpNext.ENDED_NEAR)
        }
    }

    /**
     * The video ended (the add-on's Monitor._next_after and EndScreen.over, 0.99.122 / 0.99.128). The end screen is up:
     * ran out, the next episode plays at once with autoplay, else the screen stays with the watched title's picture in
     * the corner; broken off early, the player closes. It was put away for the credits or a scene: ran out, it comes
     * back now. It is on its way: the player waits for it. None came (the file ended before its moment: a source
     * shorter than the running time it was told): one comes now, with a short countdown. Otherwise the player closes.
     */
    private fun afterTheEnd(ranOut: Boolean) {
        val p = item
        val card = endScreen
        when {
            // a music video: the next one plays (Trung, 28 Dec 2026: music videos go on to music videos)
            p?.musicVideo == true -> {
                stopAndClose(keepPlace = false, leave = false)
                if (!musicVideoEnded()) close()
            }
            card != null && ranOut && card.next != null && card.autoplay -> {
                endScreen = null
                stopAndClose(keepPlace = false, leave = false)
                playNext(card.next)
            }
            card != null && ranOut -> holdAfterEnd(card.endedNow().takeIf { it.topCount > 0 || it.more.isNotEmpty() })
            card == null && ranOut && p != null && endWatching -> {
                endWatching = false
                holdAfterEnd(null)
                askEnd(p, minOf(setting("upnext_seconds").toIntOrNull() ?: 20, UpNext.AFTER_END), setting("autoplay_next") != "false")
            }
            card == null && ranOut && endComing -> holdAfterEnd(null)
            card == null && ranOut && p != null && !endAsked && endsWithScreen(p) -> {
                endAsked = true
                holdAfterEnd(null)
                askEnd(p, minOf(setting("upnext_seconds").toIntOrNull() ?: 20, UpNext.AFTER_END), setting("autoplay_next") != "false")
            }
            else -> stopAndClose(keepPlace = false)
        }
    }

    /**
     * The player stays on the ended video with nothing over it but the end screen ([afterEnd]): [card], or none yet
     * while it is on its way. A screen left with nothing to choose (scenes only, gone with the video) closes the player.
     */
    private fun holdAfterEnd(card: EndCard?) {
        if (card == null && endScreen != null) {
            stopAndClose(keepPlace = false)
            return
        }
        afterEnd = true
        endedAt = clock()
        started = false
        held = false
        playing = false
        menu = null
        info = null
        sourcePanel = null
        skip = null
        controlsUntil = 0L
        closeButtons()
        endScreen = card
    }

    /** This title ends on the end screen: an episode, or a film with Settings › Playback › More Like This at the end on. */
    private fun endsWithScreen(p: PlayItem): Boolean =
        p.tracked && (p.isEpisode || (p.title.kind == com.prismtv.core.browse.Kind.MOVIE && setting("morelike_end") != "false"))

    /**
     * The episode [s]'s server sent when it isn't [p]'s ("S01E18"), by the name it gives the file; null when it is the
     * right one or doesn't say. Not for a row that named another episode itself (chosen all the same), nor for one
     * chosen again after this; one whose pack only sent another before is looked at like any other.
     */
    private fun sentInstead(e: Engine, p: PlayItem, s: Source): String? {
        val season = p.season ?: return null
        val episode = p.episode ?: return null
        if (!p.tracked || (s.holdsOther && s.otherEpisode != Sources.ANOTHER) || !EpisodeNames.judged(p.title) || EpisodeNames.fit(s, season, episode) == EpisodeFit.OTHER) return null
        val named = EpisodeNames.named(e.fileName(s.stream.url))
        if (named.isEmpty() || (season to episode) in named) return null
        return named.first().let { (a, b) -> EpisodeNames.label(a, b) }
    }

    /**
     * The server sent another episode's file (a season pack's largest, most often): the next source is tried when
     * sources are tried in turn, else the list comes back with this one tagged and last. Chosen again, it plays.
     */
    private fun notThisEpisode(p: PlayItem, s: Source, sent: String) {
        val marked = s.copy(otherEpisode = sent)
        otherEpisode(p, marked)
        passOver(s, marked, "That source holds $sent, not this episode.")
    }

    /** The server sent the clip a debrid service puts in a file's place when it can't give it ("download_failed.mp4"). */
    private fun sentStandIn(e: Engine, p: PlayItem, s: Source): Boolean = p.tracked && EpisodeNames.standIn(e.fileName(s.stream.url))

    /** That clip is never played: the source counts as not cached for six hours, and the next one is tried as above. */
    private fun notReadyYet(p: PlayItem, s: Source) {
        if (item !== p) return
        notReady(s)
        notCached(s)
        passOver(s, s.copy(cached = false), "That source isn’t ready on your debrid service.")
    }

    /** The debrid service hasn't got [s]'s file: the same file listed by another add-on isn't asked of it either. */
    private fun notCached(s: Source) {
        val file = Sources.fileMark(s)
        if (file.isEmpty()) return
        list = list.map { if (it.stream != s.stream && it.service == s.service && it.cached != false && Sources.fileMark(it) == file) it.copy(cached = false) else it }
    }

    /** [s], now [marked], isn't played: on to the next source where they are tried in turn, else back to the list. */
    private fun passOver(s: Source, marked: Source, why: String) {
        list = list.map { if (it.stream == s.stream) marked else it }
        source = marked
        val pack = if (marked.holdsOther) Sources.packMark(s) else ""
        if (marked.holdsOther) passed++
        // several wrong episodes in a row: the show is most likely numbered another way, not the sources wrong
        val more = !marked.holdsOther || passed < MOST_PASSED
        // not another file of the pack that just sent the wrong one
        if (more && tryAnother(why) { pack.isNotEmpty() && Sources.packMark(it) == pack }) return
        didNotPlay("$why Choose another source.", inTurn = false)
    }

    /**
     * The source playing failed ([why], in words): the next one in turn plays from the same place, without those left out
     * by [skip]. False when none is tried: the setting is off, all have been, or the box has no network.
     */
    private fun tryAnother(why: String, skip: (Source) -> Boolean = { false }): Boolean {
        val p = item ?: return false
        triedAt += index
        if (!tryNext || afterEnd || unproven() != null || !online()) return false
        val next = if (p.live) {
            // a channel's feeds: two more at the start, as ever; one that stops is the channel's own end
            (index + 1).takeIf { !started && triedAt.size <= LIVE_MORE && it < list.size }
        } else {
            val left = inTurn(list, chosenAt).filter { it !in triedAt && !skip(list[it]) }
            left.firstOrNull { Sources.hostOf(list[it].stream.url) !in noAnswer } ?: left.firstOrNull()
        } ?: return false
        val place = if (started) positionMs else openedFrom
        if (started) {
            stayPaused = held
            keep(force = true)
            menu = null
            info = null
            sourcePanel = null
            this.skip = null
            closeButtons()
        }
        index = next
        say("$why Trying the next one…")
        openCurrent(place)
        return true
    }

    /** A source switched to by hand that hasn't played yet: the one before it, and the second the film was at. */
    private fun unproven(): Pair<Int, Long>? = switchedFrom?.takeIf { !started && it.first in list.indices && it.first != index }

    /** Why the source sent back to the list didn't play: the list says so too, a banner is gone in seconds. */
    var whyNot = ""
        private set

    private fun didNotPlay(why: String, inTurn: Boolean = true) {
        val p = item ?: return
        val s = source ?: return
        if (p.trailer) {
            say("The trailer didn’t play.")
            stopAndClose(keepPlace = false)
            return
        }
        if (p.musicVideo) {
            // a music video has no source list: the next one plays
            say("“${p.title.title}” didn’t play: skipped.")
            stopAndClose(keepPlace = false, leave = false)
            if (!musicVideoEnded()) close()
            return
        }
        // a source switched to mid-film that does not play: the one before comes back at the same second
        val back = unproven()
        if (back != null) {
            val failedAt = index
            switchedFrom = null
            index = back.first
            chosen(index)
            triedAt += failedAt
            openCurrent(back.second)
            say(if (inTurn) "That source didn’t play: back to the one before." else why.substringBefore(" Choose") + " Back to the one before.")
            return
        }
        if (inTurn && tryAnother(if (started) "That source stopped playing." else "That source didn’t play.")) return
        if (p.live) {
            // a live channel has no source list to go back to
            say(if (started) "The channel stopped playing." else "The channel didn’t play.")
            stopAndClose(keepPlace = false)
            return
        }
        // after several: how many, and in the list the last one's reason too
        val many = if (triedAt.size > 1 && passed < MOST_PASSED) "${triedAt.size} sources tried, none played." else ""
        say(if (many.isEmpty()) why else "$many Choose another source.")
        engine()?.stop()
        screen(null)
        item = null
        source = null
        status = ""
        whyNot = if (many.isEmpty()) why else "$many\n$why"
        failed(p, list, s)
    }

    /** Every half second while playing: the bar's times, the place kept every ten seconds, the end screen and Skip. */
    fun tick() {
        val e = engine() ?: return
        if (item == null || source == null) return
        if (afterEnd) {
            endTick()
            return
        }
        read(e)
        subtitlesByThemselves(e)
        keep(force = false)
        // (the add-on's 0.99.128) the end screen's moment first: a film's Skip Credits button then knows to give way to it
        endTick()
        segmentTick(e)
    }

    /** Subtitles on while the sound is muted, and for the stretch just skipped back over. */
    private val autoSubs = AutoSubs()

    private fun subtitlesByThemselves(e: Engine) {
        if (!started || item == null) return
        val mine = listOf(setting("lang_main").ifEmpty { "en" }, setting("lang_second")).filter { it.isNotEmpty() && it != "none" }
        autoSubs.tick(e, positionMs, soundOff, mine)
    }

    /**
     * Where the end credits start, in seconds: TheIntroDB's time, else (an episode; the Kodi add-on's 0.99.143) a
     * chapter named for them in the second half, else the show's own credits length learnt on this box ([CreditsGuess]).
     * Null: the next-episode card comes at the set share of the episode (99 %), as before.
     */
    private fun creditsAt(total: Double): Double? {
        Segments.creditsStart(segments, total)?.let { return it }
        val p = item ?: return null
        if (!p.isEpisode || p.trailer || p.live || p.untracked || total <= 0) return null
        val names = engine()?.chapterNames.orEmpty()
        val key = listOf(p, chapters, names, total)
        if (key != guessFor) {
            guessFor = key
            guessedCredits = CreditsGuess.guess(chapters, names, total, if (p.title.tmdb != 0) creditsLine(p.title.tmdb.toString()) else "")
        }
        return guessedCredits
    }

    /** What [guessedCredits] was worked out for (the episode, its chapters and length). */
    private var guessFor: Any? = null
    private var guessedCredits: Double? = null

    /** An episode whose credits TheIntroDB knows teaches the show's credits length, for its episodes that have none. */
    private fun learnCredits(p: PlayItem, found: Map<String, List<Segments.Span>>, total: Double) {
        val season = p.season ?: return
        val episode = p.episode ?: return
        if (p.title.tmdb == 0 || p.untracked) return
        val at = Segments.creditsStart(found, total) ?: return
        val show = p.title.tmdb.toString()
        CreditsGuess.learn(creditsLine(show), CreditsGuess.episodeKey(season, episode), at, total)?.let { creditsLearnt(show, it) }
    }

    /** Once a video plays: its intro and credits times (unless Skip intros is off), and an episode's next one. */
    private fun lookAhead(p: PlayItem) {
        val length = durationMs / 1000.0
        if (setting("skip_mode") != "off") {
            worker.launch {
                val found = runCatching { segmentsOf(p, length) }.getOrDefault(emptyMap())
                if (item === p) {
                    segments = found
                    learnCredits(p, found, if (length > 0) length else durationMs / 1000.0)
                }
            }
        }
        if (p.isEpisode) {
            worker.launch {
                val next = runCatching { nextEpisode(p) }.getOrNull()
                if (item === p) nextUp = next
            }
        }
    }

    /**
     * The add-on's _segment_tick: in an intro or a recap (a film's credits too, unless they run to the end) the Skip
     * button comes up, or with Skip automatically the stretch is jumped over at once. A stretch is offered once. (the
     * add-on's 0.99.128) A film's Skip Credits gives way to the end screen, whose scene buttons do its work.
     */
    private fun segmentTick(e: Engine) {
        if (segments.isEmpty()) return
        val film = item?.isEpisode == false
        val kinds = if (film && (!endAsked || endNone)) listOf("intro", "recap", "credits") else listOf("intro", "recap")
        val total = durationMs / 1000.0
        var hit = Segments.active(segments, positionMs / 1000.0, total, kinds)
        if (hit != null && hit.first == "credits" && total > 0 && hit.second >= total - 5) hit = null
        val key = hit?.let { it.first to it.second }
        val shown = skip
        if (shown != null) {
            if (key != shown.key) {
                handled += shown.key
                skip = null
            }
            return
        }
        if (hit == null || key == null || key in handled) return
        val (kind, stop) = hit
        val auto = setting("skip_mode") == "auto"
        if (auto && setting("auto_skip_$kind") != "false") {
            handled += key
            seekTo(e, (stop * 1000).toLong())
            say(Segments.LABELS.getValue(kind).replace("Skip ", "Skipped ").lowercase().replaceFirstChar { it.uppercase() } + ".")
        } else if (!buttonsOpen && playing && menu == null && info == null && endScreen == null) {
            skip = SkipButton(Segments.LABELS.getValue(kind), stop, key)
        }
    }

    /**
     * The end screen: its countdown, or its moment (the add-on's _end_due): an episode, or a film with More Like This at
     * the end on, when Settings › Playback › Next episode says (the credits' start, a share watched, or a time before
     * the end). The video ended and the screen is still on its way: not waited for for ever.
     */
    private fun endTick() {
        val p = item ?: return
        val card = endScreen
        if (card != null) {
            if (card.next != null && card.autoplay && card.endsAt > 0 && clock() >= card.endsAt) goNext(card.next)
            return
        }
        if (afterEnd) {
            if (clock() - endedAt > AFTER_END_WAIT_MS) stopAndClose(keepPlace = false)
            return
        }
        if (endAsked || !started || durationMs <= 0 || !endsWithScreen(p)) return
        val countdown = setting("upnext_seconds").toIntOrNull() ?: 20
        val total = durationMs / 1000.0
        val due = UpNext.due(
            setting("upnext_when").ifEmpty { "credits" }, positionMs / 1000.0, total, creditsAt = creditsAt(total),
            percent = setting("upnext_percent").toIntOrNull() ?: 99, countdown = countdown,
        )
        if (!due.now) return
        // (Kodi 0.99.146: the end screen waits out pop-ups) not over the controls, a menu, Stream info, the sources panel
        // or the side bar, and not while paused: it comes once they are gone, rather than closing them under his hands
        if (controls || episodesBar?.open == true) return
        endAsked = true
        askEnd(p, UpNext.seconds(countdown, positionMs / 1000.0, total, due.atCredits), setting("autoplay_next") != "false")
    }

    /**
     * The end screen's details, then the screen (the add-on's _up_next / _more_like): the next episode counting down
     * [seconds], or (a film, the last episode there is of a show) More Like This, with a button per scene in the
     * credits while the video plays. Nothing to show: a film's Skip Credits works as before (and an ended player
     * closes). A screen that comes after the end says so (the watched title's picture in the corner).
     */
    private fun askEnd(p: PlayItem, seconds: Int, autoplay: Boolean) {
        endComing = true
        worker.launch {
            val next = if (p.isEpisode) runCatching { nextEpisode(p) }.getOrNull() else null
            val more = if (next == null && setting("morelike_end") != "false") {
                runCatching { moreLike(p) }.getOrDefault(emptyList()).filter { it.tmdb == 0 || it.tmdb != p.title.tmdb }
            } else {
                emptyList()
            }
            val fresh = next != null && runCatching { nextFresh(next) }.getOrDefault(true)
            // still the same video (playing, or ended and waiting)
            if (item !== p) return@launch
            endComing = false
            val scenes = if (afterEnd) emptyList() else Segments.sceneLabels(Segments.scenes(segments, durationMs / 1000.0)).take(EndScreens.MOST_SCENES)
            if (next == null && more.isEmpty() && scenes.isEmpty()) {
                endNone = true
                if (afterEnd) stopAndClose(keepPlace = false)
                return@launch
            }
            val labels = listOf(EndCard.WATCH_CREDITS) + scenes.map { it.second }
            val scale = TextSize.of(setting(TextSize.ID)).scale
            val card = EndCard(
                watched = p, next = next, more = more, scenes = scenes,
                rows = EndScreens.cornerRows(labels, { pillWidth(it, scale) }, CORNER_W, PILL_GAP),
                endsAt = if (next != null && autoplay) clock() + seconds * 1000L else 0L, autoplay = autoplay,
                ended = afterEnd, spoilers = EndScreens.spoilers(setting("spoilers"), fresh),
            ).firstFocus()
            if (!afterEnd) {
                menu = null
                info = null
                sourcePanel = null
                skip = null
                controlsUntil = 0L
                closeButtons()
                episodesBar?.close()
            }
            endScreen = card
            endUp()
        }
    }

    /** Next Episode, its countdown's end, or the episode's end with autoplay: the next episode. */
    private fun goNext(next: PlayItem) {
        endScreen = null
        stopAndClose(keepPlace = true, leave = false)
        playNext(next)
    }

    /**
     * Keys on the end screen. OK: the next episode; Play or More Info for the title in focus (the video stops first);
     * Watch Credits (the video full screen again) or a scene (it jumps there), after which the screen comes back when
     * the video runs out. Back: Watch Credits while the video plays, else leaves.
     */
    private fun endKey(card: EndCard, k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN, Nav.LEFT, Nav.RIGHT -> endScreen = card.move(k)
            Nav.OK -> when (card.area) {
                EndArea.TOP -> if (card.next != null) goNext(card.next) else card.chosen?.let { pick(it, play = card.topAt == 0) }
                EndArea.ROW -> card.chosen?.let { pick(it, play = false) }
                EndArea.CORNER -> {
                    val at = card.cornerIndex
                    if (at > 0) card.scenes.getOrNull(at - 1)?.let { seekTo(engine(), (it.first * 1000).toLong()) }
                    watchOn()
                }
            }
            Nav.BACK -> if (card.ended) stopAndClose(keepPlace = false) else watchOn()
            Nav.PLAY_PAUSE, Nav.MENU -> Unit
        }
    }

    /** Watch Credits, a scene, or Back while the video plays: the video full screen again, the screen back at its end. */
    private fun watchOn() {
        endScreen = null
        endWatching = true
    }

    /** Play or More Info for a title of More Like This: the video stops (its place kept), then the title. */
    private fun pick(t: Title, play: Boolean) {
        val ended = afterEnd
        endScreen = null
        stopAndClose(keepPlace = !ended, leave = !play)
        endPick(t, play)
    }

    private fun read(e: Engine) {
        positionMs = e.positionMs
        durationMs = e.durationMs
        bufferedMs = e.bufferedMs
        // read until it has both the picture and the sound: the sound's format can come a moment after the picture's
        // (preview 325 on the AM9 Pro, 24 Dec 2026: the panel showed 4K and DOLBY VISION but not 5.1); kept after that,
        // so the tags don't go while the decoders are let go of
        if (" · " !in about) e.about.takeIf { it.isNotEmpty() }?.let { about = it }
        e.chapters.let { if (it != chapters) chapters = it }
    }

    /** What a trailer plays is nobody's business: no party, no account, no kept place. */
    /**
     * (the skin's seek bar window) Paused, not waiting for the video: the paused screen shows (the picture dimmed, the
     * title, its synopsis and when it ends). Not while the TV switches its mode for the video: once a video whose file
     * doesn't say its rate has shown a few seconds, the TV may switch then ([settling]).
     */
    val paused: Boolean get() = item != null && started && !playing && !buffering && status.isEmpty() && !settling && endScreen == null

    /** A live channel plays (no "Ends at"). */
    val live: Boolean get() = isLive

    private val isTrailer: Boolean get() = item?.trailer == true

    /** A live channel: nothing kept, nobody told. */
    private val isLive: Boolean get() = item?.live == true

    /** A media server's file: its place goes to its server only (no party, no account, nothing kept here). */
    private val serverRef: ServerRef? get() = item?.title?.server

    /** Tells the Watch Party (not for a trailer, nor a server's file: the others' boxes cannot open it). */
    private fun tellParty(what: String) {
        if (item?.tracked == true) events(what)
    }

    /** Tells the server where its file is ("start", "progress", "pause", "stop"); at the end, its whole length. */
    private fun tellServer(ref: ServerRef, what: String, atEnd: Boolean = false) {
        // the first progress report ten seconds after the start
        if (what == "start") lastKept = clock()
        val at = if (atEnd && durationMs > 0) durationMs else positionMs
        val length = durationMs
        val paused = what == "pause" || (!playing && what == "progress")
        worker.launch { io { toServer(ref, what, at, length, paused) } }
    }

    /** A trailer from a title's page (Settings › Playback › Trailers from IMDb): played as it is, from the start. */
    fun startTrailer(p: PlayItem, url: String) {
        val stream = com.prismtv.core.stremio.Stream(url, emptyMap(), "Trailer", "", "", "", 0, "IMDb")
        start(p.copy(trailer = true), listOf(Sources.describe(stream, 0)), 0, fallBack = false)
    }

    private fun keep(force: Boolean) {
        if (isTrailer || isLive || item?.untracked == true) return
        val p = item ?: return
        if (!started || durationMs <= 0) return
        val now = clock()
        serverRef?.let { ref ->
            // the server hears every ten seconds while it plays; a stop or a pause is told by tell()
            if (!force && now - lastKept >= KEEP_EVERY_MS) {
                lastKept = now
                tellServer(ref, "progress")
            }
            return
        }
        if (!force && now - lastKept < KEEP_EVERY_MS) return
        lastKept = now
        progress().keepPlace(p.playing, positionMs, durationMs)
    }

    private val percent: Double get() = if (durationMs > 0) positionMs * 100.0 / durationMs else 0.0

    private fun tell(what: String, pct: Double = percent) {
        if (isTrailer || isLive || item?.untracked == true || item?.musicVideo == true) return
        serverRef?.let { ref ->
            tellServer(ref, what, atEnd = what == "stop" && pct >= 100.0)
            return
        }
        val p = item?.playing ?: return
        val pr = progress()
        // the place and the length in seconds (Nuvio keeps real times)
        val times = if (durationMs > 0) (if (what == "stop" && pct >= 100.0) durationMs else positionMs) / 1000.0 to durationMs / 1000.0 else null
        worker.launch { io { pr.scrobble(p, what, pct, times) } }
    }

    private fun show() {
        val after = hideAfterMs()
        controlsUntil = clock() + if (after <= 0) STAY_MS else after
        poke++
    }

    fun onKey(k: Nav): Boolean {
        val e = engine()
        if (source == null || status.isNotEmpty()) {
            // the loading page: Back leaves (and stops a source that is starting), the rest waits
            if (k == Nav.BACK) stopAndClose(keepPlace = false)
            return true
        }
        endScreen?.let {
            endKey(it, k)
            return true
        }
        // ended, the end screen on its way: Back leaves, nothing else does anything
        if (afterEnd) {
            if (k == Nav.BACK) stopAndClose(keepPlace = false)
            return true
        }
        // the Skip button: OK skips; any other key puts it away and does what it always does
        skip?.let {
            handled += it.key
            skip = null
            if (k == Nav.OK) {
                seekTo(e, (it.toS * 1000).toLong())
                return true
            }
            if (k == Nav.BACK) return true
        }
        menu?.let {
            menuKey(it, k)
            show()
            return true
        }
        if (info != null) {
            if (k == Nav.BACK || k == Nav.OK || k == Nav.MENU) info = null
            if (k == Nav.PLAY_PAUSE) toggle(e)
            show()
            return true
        }
        sourcePanel?.let {
            sourcePanelKey(it, k, e)
            if (item != null) show()
            return true
        }
        episodesBar?.takeIf { it.open }?.let { bar ->
            if (k == Nav.PLAY_PAUSE) toggle(e) else bar.onKey(k)
            return true
        }
        // the controls went away: the row closes with them
        if (!controls) {
            buttonsOpen = false
            onBar = false
        }
        if (buttonsOpen && !onBar) {
            val list = buttons
            buttonAt = buttonAt.coerceIn(0, (list.size - 1).coerceAtLeast(0))
            when (k) {
                // the row of buttons goes round (Trung, 13 Dec 2026: "Most menus should be a rail")
                Nav.LEFT -> buttonAt = if (list.isEmpty()) 0 else (buttonAt - 1 + list.size) % list.size
                Nav.RIGHT -> buttonAt = if (list.isEmpty()) 0 else (buttonAt + 1) % list.size
                Nav.OK -> list.getOrNull(buttonAt)?.let { press(it, e) }
                // the bar: below the floating buttons, above the glass panel's row
                Nav.DOWN -> if (durationMs > 0 && !panel) onBar = true
                Nav.PLAY_PAUSE -> toggle(e)
                Nav.BACK -> closeButtons()
                Nav.UP -> if (durationMs > 0 && panel) onBar = true
                Nav.MENU -> Unit
            }
            if (item != null) show()
            return true
        }
        when (k) {
            // OK opens the controls with their buttons, Play / Pause in focus (Kodi's Select in a film is "OSD", as the
            // skin's; Trung, 13 Dec 2026: the player's buttons "never" showed); on the bar it plays or pauses
            Nav.OK -> if (!buttonsOpen) openButtons() else toggle(e)
            Nav.PLAY_PAUSE -> toggle(e)
            Nav.LEFT, Nav.RIGHT -> seekBy(e, if (k == Nav.LEFT) -SEEK_MS else SEEK_MS)
            // on the bar: back to the row (Up to the floating buttons, Down to the glass panel's)
            Nav.UP -> if (!buttonsOpen) openButtons() else if (!panel) onBar = false
            Nav.DOWN -> if (!buttonsOpen) openButtons() else if (panel) onBar = false
            Nav.MENU -> if (!buttonsOpen) openButtons()
            Nav.BACK -> when {
                buttonsOpen -> closeButtons()
                controls && playing -> {
                    controlsUntil = 0
                    return true
                }
                // playing on behind the pages (paused, Back still stops: the place is kept); a music video stops
                playing && started && !isTrailer && item?.musicVideo != true && browse() -> {
                    closeButtons()
                    return true
                }
                else -> {
                    stopAndClose(keepPlace = true)
                    return true
                }
            }
        }
        show()
        return true
    }

    /**
     * The remote's Fast-forward and Rewind skip 10 seconds (as Right and Left do) and show the bar; Stop stops and goes
     * back, the place kept. On the loading page Stop leaves, as Back does; true: taken.
     */
    fun mediaKey(k: MediaKey): Boolean {
        val e = engine()
        if (item == null) return false
        if (source == null || status.isNotEmpty() || afterEnd) {
            if (k == MediaKey.STOP) stopAndClose(keepPlace = false)
            return true
        }
        when (k) {
            MediaKey.STOP -> {
                stopAndClose(keepPlace = true)
                return true
            }
            MediaKey.FORWARD, MediaKey.REWIND -> {
                // the end screen keeps the keys it has
                if (endScreen != null) return true
                // the Skip button goes away, as with any other key
                skip?.let {
                    handled += it.key
                    skip = null
                }
                seekBy(e, if (k == MediaKey.REWIND) -SEEK_MS else SEEK_MS)
            }
        }
        show()
        return true
    }

    private fun openButtons() {
        buttonsOpen = true
        onBar = false
        buttonAt = buttons.indexOf(PlayerButton.PLAY).coerceAtLeast(0)
    }

    private fun closeButtons() {
        buttonsOpen = false
        onBar = false
    }

    private fun toggle(e: Engine?) {
        if (e == null) return
        if (settling) {
            // paused while the TV switched: it stays paused
            settling = false
            return
        }
        if (playing) e.pause() else e.play()
    }

    /** The TV is changing its mode for the video: it waits, paused, until the TV shows pictures again. */
    private var settling by mutableStateOf(false)

    /**
     * The video waits while the TV switches (the screen goes black for a moment and the sound with it), as Kodi
     * pauses during a refresh rate change; then it goes on, unless paused meanwhile.
     *
     * The player first lets go of its decoders and its sound output ([Engine.sleep]), and takes them again only once
     * the TV is on its new mode and [AFTER_SWITCH_MS] more have passed: a switch sets the box's whole HDMI output up
     * again, sound included, and Nuvio and Kodi make no decoder or sound output until it is over (Kodi waits 2 s after
     * the switch before it opens sound sent as it is). On the AM9 Pro (23 Dec 2026) a whole-box restart came within
     * 29 s of the TV being switched with Prism TV's decoder and sound output open. With no word from the box, it waits
     * [SETTLE_MS] as before.
     */
    private fun settle(e: Engine, shape: Engine.Shape) {
        val was = item
        settling = true
        e.pause()
        val slept = e.sleep()
        if (!started) status = "Matching the TV to the video…"
        worker.launch {
            // the decoders and the sound output are let go of before the TV is asked
            if (slept) pause(LET_GO_MS)
            if (item !== was || item == null) return@launch
            if (screen(shape)) {
                val shown = screenShown(SWITCH_MS)
                pause(if (shown) AFTER_SWITCH_MS else SETTLE_MS)
                if (item !== was || item == null) return@launch
            }
            if (slept) e.wake()
            if (settling) {
                settling = false
                e.play()
            }
        }
    }

    private fun seekBy(e: Engine?, by: Long) = moveTo(e, (e?.positionMs ?: positionMs) + by)

    /** The viewer goes to [ms] themselves: skipped back a little, subtitles come on for what they hear again. */
    private fun moveTo(e: Engine?, ms: Long) {
        val from = e?.positionMs ?: positionMs
        seekTo(e, ms)
        if (e == null || durationMs <= 0) return
        autoSubs.moved(from, positionMs)
        subtitlesByThemselves(e)
    }

    private fun seekTo(e: Engine?, ms: Long) {
        if (e == null || durationMs <= 0) return
        val to = ms.coerceIn(0, durationMs)
        e.seekTo(to)
        positionMs = to
        if (started) tellParty("seeked")
    }

    // ---- Watch Party's hands (party.py do): said outright, never a toggle ----

    fun partyPause() {
        val e = engine() ?: return
        if (!running || held) return
        held = true
        settling = false
        e.pause()
    }

    fun partyResume() {
        val e = engine() ?: return
        if (!running || !held) return
        held = false
        e.play()
    }

    fun partySeek(seconds: Double) {
        val e = engine() ?: return
        if (!running) return
        val ms = (seconds * 1000).toLong().coerceAtLeast(0)
        val to = if (durationMs > 0) ms.coerceAtMost(durationMs) else ms
        e.seekTo(to)
        positionMs = to
    }

    private fun press(b: PlayerButton, e: Engine?) {
        when (b) {
            // (the skin's 600: PlayerControl(Previous) with chapters, else Seek to the start)
            PlayerButton.START_OVER -> seekTo(e, if (chapters.isEmpty()) 0 else Chapters.previous(chapters, e?.positionMs ?: positionMs))
            PlayerButton.BACK10 -> seekBy(e, -SEEK_MS)
            PlayerButton.PLAY -> toggle(e)
            PlayerButton.FWD10 -> seekBy(e, SEEK_MS)
            // the next episode when it is out (the skin's Next), else the next chapter (none after the last, as Kodi),
            // else Kodi's big step
            PlayerButton.SKIP -> when {
                nextUp != null -> nextUp?.let { goNext(it) }
                chapters.isNotEmpty() -> Chapters.next(chapters, e?.positionMs ?: positionMs)?.let { seekTo(e, it) }
                else -> seekBy(e, BIG_STEP_MS)
            }
            PlayerButton.STOP -> stopAndClose(keepPlace = true)
            PlayerButton.SUBTITLES -> {
                val tracks = e?.subtitleTracks.orEmpty()
                // (the add-on's subtitles.py while a video plays) more from your add-ons, in any language
                val more = if (item?.tracked == true && item?.title?.imdb.orEmpty().isNotEmpty()) listOf(Engine.Track(MORE, "More from my add-ons…", false)) else emptyList()
                val all = listOf(Engine.Track(OFF, "Off", tracks.none { it.chosen })) + tracks + more
                menu = TrackMenu("Subtitles", subtitles = true, all, all.indexOfFirst { it.chosen }.coerceAtLeast(0))
            }
            PlayerButton.AUDIO -> {
                val tracks = e?.audioTracks.orEmpty()
                if (tracks.isEmpty()) say("This video’s sound tracks aren’t known yet.") else {
                    menu = TrackMenu("Audio", subtitles = false, tracks, tracks.indexOfFirst { it.chosen }.coerceAtLeast(0))
                }
            }
            PlayerButton.INFO -> info = (e?.details.orEmpty() + sourceLines()).ifEmpty { listOf("Video" to "Not known yet") }
            PlayerButton.PARTY -> watchParty()
            PlayerButton.STREAMS -> {
                if (item == null || source == null) return
                // the panel from the right, on the source playing
                sourcePanel = index.coerceIn(0, list.size)
            }
            PlayerButton.EPISODES -> openEpisodes()
        }
    }

    /**
     * The seasons side bar over the video, on the episode playing (its show's seasons are fetched first); (0.99.120)
     * with the file's chapters as a second pill, or a film's chapters alone (actions.episodes).
     */
    private fun openEpisodes() {
        val p = item ?: return
        if (p.musicVideo) {
            controlsUntil = 0L
            buttonsOpen = false
            musicList()
            return
        }
        val bar = episodesBar ?: return
        val e0 = engine()
        val rows = Chapters.rows(chapters, e0?.chapterNames.orEmpty(), durationMs, e0?.positionMs ?: positionMs)
        val seek = { ms: Long -> seekTo(engine(), ms) }
        // a title of Prism TV's own: Cast and Continue Watching beside the rest
        val titled = p.tracked && p.title.tmdb > 0
        val person = { c: com.prismtv.core.browse.Credit -> openPerson(c) }
        val other = { t: Title ->
            stopAndClose(keepPlace = true, leave = false)
            carryOnWith(t)
        }
        fun film() {
            controlsUntil = 0L
            buttonsOpen = false
            val count = if (rows.isEmpty()) "" else "${rows.size} chapters"
            val sub = listOf(p.title.year?.toString().orEmpty(), count).filter { it.isNotEmpty() }.joinToString("  ·  ")
            bar.openFilm(p.title, sub, rows, p.title.fanart.ifEmpty { p.title.landscape }, titled, person, other, seek)
            if (titled) fillBar(bar, p, p.title)
        }
        if (!titled || !p.isEpisode) {
            if (rows.isEmpty() && !titled) say("This video has no chapters.") else film()
            return
        }
        worker.launch {
            val found = runCatching { showOf(p) }.getOrNull()
            if (item !== p) return@launch
            val (show, marks, next) = found?.takeIf { it.first.seasonList.isNotEmpty() } ?: run {
                // the seasons could not be read: the file's chapters, if it has any, and who is in it
                film()
                return@launch
            }
            val now = (p.season ?: 1) to (p.episode ?: 1)
            // the controls go as the bar comes (the skin closes its videoosd first)
            controlsUntil = 0L
            buttonsOpen = false
            bar.openFor(
                show, p.season, marks = marks, playing = now, upNext = next, spoilers = setting("spoilers").ifEmpty { "show" },
                episodesOnly = true, chapters = rows, chapterPicture = p.still.ifEmpty { p.title.landscape }.ifEmpty { p.title.fanart },
                pickChapter = seek, more = true, pickPerson = person, pickGoing = other,
            ) { n, e ->
                if (e == null || (n to (e.episode ?: 0)) == now) return@openFor
                stopAndClose(keepPlace = true, leave = false)
                playPicked(PlayItem(p.title, n, e.episode ?: 1, e.title, e.still, episodePlot = e.plot))
            }
            fillBar(bar, p, show)
        }
    }

    /** The side bar's Cast and Continue Watching, fetched as it opens; what plays now is not in the second. */
    private fun fillBar(bar: com.prismtv.tv.title.SeasonsBar, p: PlayItem, opened: Title) {
        worker.launch {
            val cast = runCatching { castOf(p) }.getOrNull() ?: com.prismtv.core.browse.Cast(emptyList())
            bar.givePeople(opened, cast.people, cast.guests)
        }
        worker.launch {
            val all = runCatching { alsoStopped() }.getOrDefault(emptyList())
            bar.giveGoing(opened, all.filterNot { it.tmdb == p.title.tmdb && (it.kind == com.prismtv.core.browse.Kind.MOVIE) == !p.isEpisode })
        }
    }

    /** The sources panel: Up and Down go round its rows, OK plays the one in focus from here, Back or Left closes it. */
    private fun sourcePanelKey(at: Int, k: Nav, e: Engine?) {
        val rows = list.size + 1
        when (k) {
            Nav.UP -> sourcePanel = (at - 1 + rows) % rows
            Nav.DOWN -> sourcePanel = (at + 1) % rows
            Nav.OK -> pickSource(at)
            Nav.BACK, Nav.LEFT, Nav.MENU -> sourcePanel = null
            Nav.PLAY_PAUSE -> toggle(e)
            Nav.RIGHT -> Unit
        }
    }

    private fun pickSource(at: Int) {
        val p = item ?: return
        val s = source ?: return
        sourcePanel = null
        when {
            // the last row: the whole source list (its tabs and filters), on the source playing; the place is kept
            at >= list.size -> {
                val all = list
                stopAndClose(keepPlace = true, leave = false)
                streams(p, all, s)
            }
            at == index -> Unit
            else -> switchSource(at)
        }
    }

    /** Another of the title's sources, from where this one is now (the add-on's _switch_source; no stop in between). */
    private fun switchSource(at: Int) {
        val e = engine() ?: return
        read(e)
        keep(force = true)
        val here = positionMs
        closeButtons()
        if (started) switchedFrom = index to here
        index = at
        chosen(at)
        resumePercent = 0.0
        openCurrent(here)
    }

    /** Subtitles › More from my add-ons: what they offer, last listed. */
    private var offers: List<Engine.OutsideSubtitle> = emptyList()

    private fun lookForSubtitles() {
        val p = item ?: return
        say("Looking for subtitles in your add-ons…")
        worker.launch {
            val got = runCatching { subtitleOffers(p) }.getOrNull().orEmpty()
            if (item !== p) return@launch
            if (got.isEmpty()) return@launch say("None of your add-ons has subtitles for this.")
            offers = got
            menu = TrackMenu("Subtitles from your add-ons", subtitles = true, got.mapIndexed { i, o -> Engine.Track("$OFFER$i", o.label, false) }, 0)
        }
    }

    private fun addOffer(o: Engine.OutsideSubtitle) {
        val p = item ?: return
        say("Adding ${o.label}…")
        worker.launch {
            val full = runCatching { fetchSubtitle(o) }.getOrNull()
            if (item !== p) return@launch
            val e = engine()
            when {
                full == null -> say("That subtitle couldn’t be downloaded: try another.")
                e?.addSubtitleNow(full) == true -> {
                    autoSubs.chosen()
                    say("Subtitles: ${o.label}")
                }
                else -> say("Subtitles can’t be added to this video.")
            }
        }
    }

    /** Stream info's lines about the source: its add-on, name and size. */
    private fun sourceLines(): List<Pair<String, String>> {
        val s = source ?: return emptyList()
        val from = listOf(SourcesModel.shortName(s.stream.addon), s.status).filter { it.isNotEmpty() }.joinToString(" · ")
        return listOfNotNull(
            ("Source" to from).takeIf { from.isNotEmpty() },
            ("File" to s.release).takeIf { s.release.isNotEmpty() },
            ("Size" to s.size).takeIf { s.size.isNotEmpty() },
        )
    }

    private fun menuKey(m: TrackMenu, k: Nav) {
        when (k) {
            Nav.UP -> menu = m.copy(at = (m.at - 1 + m.tracks.size) % m.tracks.size)
            Nav.DOWN -> menu = m.copy(at = (m.at + 1) % m.tracks.size)
            Nav.OK -> {
                val t = m.tracks[m.at]
                val e = engine()
                menu = null
                when {
                    t.id == MORE -> lookForSubtitles()
                    t.id.startsWith(OFFER) -> offers.getOrNull(t.id.removePrefix(OFFER).toIntOrNull() ?: -1)?.let(::addOffer)
                    m.subtitles -> {
                        autoSubs.chosen()
                        e?.chooseSubtitles(t.id.takeIf { it != OFF })
                    }
                    else -> e?.chooseAudio(t.id)
                }
            }
            Nav.BACK, Nav.MENU, Nav.LEFT, Nav.RIGHT -> menu = null
            Nav.PLAY_PAUSE -> toggle(engine())
        }
    }

    /**
     * Stops (Back, the end, or the app leaving the screen) and goes back to the page it came from; [leave] false: the
     * caller says where to go (Streams).
     */
    fun stopAndClose(keepPlace: Boolean = true, leave: Boolean = true) {
        val e = engine()
        if (item != null && keepPlace) {
            e?.let { read(it) }
            if (started && finished()) {
                // left in its credits, or once its end screen's moment had come: watched, as if it had run out
                tell("stop", 100.0)
                item?.takeIf { it.tracked }?.let { progress().keepPlace(it.playing, durationMs, durationMs) }
            } else if (started) {
                tell("stop")
                keep(force = true)
            }
        }
        if (item != null && started && !endTold) tellParty("stopped")
        started = false
        held = false
        e?.listener = null
        e?.stop()
        screen(null)
        item = null
        source = null
        playing = false
        status = ""
        menu = null
        info = null
        sourcePanel = null
        endScreen = null
        endComing = false
        endWatching = false
        afterEnd = false
        skip = null
        nextUp = null
        closeButtons()
        if (leave) close()
    }

    /**
     * (Trung's list of 27 Dec 2026: finished episodes were sometimes not marked complete, he thought when left while
     * the credits played) Where the video is now lies in its end credits, or past the end screen's moment (Settings ›
     * Playback › Next episode): stopped there, it is watched. The accounts count a stop as watched only past 80 or 90 %
     * and the box kept its place below 92 %, so Next Episode in a half-hour episode's credits (often at 85 to 90 %)
     * left it in Continue Watching. Taken from the place, not from the screen having come: a viewer who went back to
     * the middle after it came is not marked.
     */
    private fun finished(): Boolean {
        val p = item ?: return false
        if (p.trailer || p.live || p.untracked || durationMs <= 0) return false
        val total = durationMs / 1000.0
        val pos = positionMs / 1000.0
        val credits = creditsAt(total)
        if (credits != null && credits < total - UpNext.CREDITS_TAIL && pos >= credits) return true
        return UpNext.due(
            setting("upnext_when").ifEmpty { "credits" }, pos, total, creditsAt = credits,
            percent = setting("upnext_percent").toIntOrNull() ?: 99, countdown = setting("upnext_seconds").toIntOrNull() ?: 20,
        ).now
    }

    /** Play / Pause from the pages while the film plays on behind them. */
    fun togglePlay() {
        if (item != null) toggle(engine())
    }

    /** Back or Forward 10 seconds from the Control Centre's Now Playing card while the film plays behind the pages. */
    fun nudge(back: Boolean) = seekBy(engine(), if (back) -SEEK_MS else SEEK_MS)

    /** The phone's Now Playing bar (Prism TV on the phone): a place on the bar, in seconds. */
    fun seekFromPhone(seconds: Double) {
        if (!running || isLive) return
        moveTo(engine(), (seconds * 1000).toLong())
        show()
    }

    /** The phone's Next: the next episode, else the next chapter (as the Skip button). False when there is neither. */
    fun nextFromPhone(): Boolean {
        val n = nextUp
        if (n != null) {
            goNext(n)
            return true
        }
        val at = Chapters.next(chapters, engine()?.positionMs ?: positionMs) ?: return false
        seekTo(engine(), at)
        return true
    }

    /** A live channel is playing (the phone's Now Playing has no bar to seek on). */
    val playingLive: Boolean get() = isLive

    /** Back to full screen from the pages: the controls show for a moment. */
    fun backInFront() {
        closeButtons()
        show()
    }

    /** The engine let go of the paused video as the app left the screen ([Engine.sleep]): read again on return. */
    private var asleep = false

    /**
     * The app went to the background: pause, and keep the place. The decoders and the buffer go too, and come back when
     * Prism TV does ([shownAgain]): kept, they held both decoders and about 300 MB on his AM9 Pro after Home was
     * pressed, and the launcher's picture behind looked broken (21 Dec 2026).
     */
    fun paused() {
        val e = engine() ?: return
        if (item == null) return
        if (playing) e.pause()
        read(e)
        keep(force = true)
        if (started) asleep = e.sleep()
    }

    /** Prism TV is on the screen again: a video let go of in [paused] is read again where it was, paused. */
    fun shownAgain() {
        if (!asleep) return
        asleep = false
        engine()?.wake()
    }

    companion object {
        const val LAYOUT = "osd_layout"

        /** How long an ended episode waits for its next-episode card's details before the player closes. */
        const val AFTER_END_WAIT_MS = 15_000L

        /** The end screen's corner (dp): the video's width, and the gap between the buttons above it. */
        const val CORNER_W = 320f
        const val PILL_GAP = 8f

        /**
         * A button's width above the corner for its words (dp, 13.5 sp Inter SemiBold, 15 dp each side; at most a few
         * dp over, so a row never runs past the corner), at the Text size's [scale].
         */
        fun pillWidth(words: String, scale: Float): Float = maxOf(85f, words.length * 7.3f * scale + 30f)

        /**
         * The glass panel's row, left to right (gen_player.osd_panel): Episodes (an episode), Streams, Audio, Subtitles, Start over, Back 10 |
         * Play | Forward 10, Next, Stop, Stream info, Watch Party. Stop is three presses right of Play, as on the floating row.
         */
        val PANEL_ORDER = listOf(
            PlayerButton.EPISODES, PlayerButton.STREAMS, PlayerButton.AUDIO, PlayerButton.SUBTITLES, PlayerButton.START_OVER, PlayerButton.BACK10,
            PlayerButton.PLAY, PlayerButton.FWD10, PlayerButton.SKIP, PlayerButton.STOP, PlayerButton.INFO, PlayerButton.PARTY,
        )

        /** The panel's tags from what plays ("3840×2160 · Dolby Vision profile 8 · DD+ Atmos 7.1"). */
        fun chipsOf(about: String): List<String> {
            if (about.isEmpty()) return emptyList()
            val size = Regex("(\\d+)×(\\d+)").find(about)?.let { m ->
                val w = m.groupValues[1].toInt()
                val h = m.groupValues[2].toInt()
                when {
                    w >= 3000 || h >= 1600 -> "4K"
                    w >= 1800 || h >= 1000 -> "1080p"
                    w >= 1200 || h >= 700 -> "720p"
                    else -> "SD"
                }
            }
            val hdr = when {
                "Dolby Vision" in about && "played as HDR10" !in about -> "DOLBY VISION"
                "HDR10+" in about -> "HDR10+"
                "HDR10" in about -> "HDR10"
                "HLG" in about -> "HLG"
                else -> null
            }
            val sound = when {
                "Atmos" in about -> "ATMOS"
                "DTS:X" in about -> "DTS:X"
                "7.1" in about -> "7.1"
                "5.1" in about -> "5.1"
                else -> null
            }
            return listOfNotNull(size, hdr, sound)
        }

        /** How long a video waits for the TV to switch its mode (most TVs take one to three seconds). */
        const val SETTLE_MS = 3_000L

        /**
         * After the TV has taken the video's mode, before the video opens (no decoder or sound output was open while it
         * switched; Nuvio waits 120 ms): the TV's own picture settles.
         */
        const val BEFORE_OPEN_MS = 800L

        /** How long the TV is given to take its new mode before the video goes on anyway ([SETTLE_MS] after). */
        const val SWITCH_MS = 5_000L

        /** After the TV took its new mode: the time it is given to show pictures and take sound again (Kodi's 2 s). */
        const val AFTER_SWITCH_MS = 2_000L

        /** The decoders and the sound output let go of ([Engine.sleep]) before the TV is asked for its new mode. */
        const val LET_GO_MS = 300L

        /** Where the box switches the TV itself: how long it is given before Prism TV asks (it took 0.2 s when it did). */
        const val BOX_FIRST_MS = 2_000L

        /** How often a video still starting is looked at ([watchStart]). */
        const val START_CHECK_MS = 15_000L

        /** After this long with nothing shown, the page says the server is slow. */
        const val SLOW_START_MS = 15_000L

        /** After this long with nothing shown and nothing more loading, the source counts as one that didn't play. */
        const val START_LIMIT_MS = 45_000L

        /** And after this long however slowly it loads. */
        const val START_MOST_MS = 120_000L

        /** Loaded ahead by more than this since the last look: the server is still sending. */
        const val LOADING_MS = 500L
        const val SEEK_MS = 10_000L
        const val CONTROLS_MS = 4_000L

        /** Skip ahead: Kodi's big step, ten minutes. */
        const val BIG_STEP_MS = 600_000L

        /** "Hide controls after 0": they stay (a day). */
        const val STAY_MS = 86_400_000L

        /** Sources that sent another episode before the list is shown instead of trying one more (Kodi's three). */
        const val MOST_PASSED = 3

        /** A live channel's other feeds tried when the first doesn't play. */
        const val LIVE_MORE = 2

        /** The Subtitles list's "Off". */
        const val OFF = "off"

        /** The Subtitles list's "More from my add-ons…", and its offers' ids. */
        const val MORE = "more"
        const val OFFER = "offer:"
        const val KEEP_EVERY_MS = 10_000L

        /** 1:02:05, or 2:05 under an hour. */
        fun time(ms: Long): String {
            val s = (ms.coerceAtLeast(0) / 1000).toInt()
            val h = s / 3600
            val m = s / 60 % 60
            val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }

        /**
         * A length as the paused screen on Kodi shows it (his word, 16 Dec 2026: match Kodi): the skin asks for
         * Player.Duration(h:mm), a format Kodi does not know, so Kodi guesses (StringUtils::SecondsToTimeString,
         * TIME_FORMAT_GUESS): "45:00" under an hour, "01:52:03" from an hour.
         */
        fun kodiLength(ms: Long): String {
            val s = (ms.coerceAtLeast(0) / 1000).toInt()
            val h = s / 3600
            val m = s / 60 % 60
            val sec = s % 60
            return if (h >= 1) "%02d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
        }
    }
}
