package com.prismtv.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.play.Extra
import com.prismtv.core.sync.EpisodeMarks
import com.prismtv.core.sync.PlayTarget
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.sources.PlayItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The parts of a title's page, top to bottom. */
enum class TitlePart { BUTTONS, SEASONS, EPISODES, EXTRAS, CAST, MORE, FACTS }

/** The page's round buttons beside Play (the skin's: sources, trailer, watchlist, rate, watched, Watch Party). */
enum class TitleButton(val label: String) {
    PLAY("Play"), SOURCES("Choose a source"), TRAILER("Trailer"), WATCHLIST("Add to Watchlist"), RATE("Rate"),
    WATCHED("Mark as watched"), PARTY("Watch Party"),
}

/**
 * What the title page's account buttons ask of your accounts (the add-on's watchlist.py, ratings_mine.py and
 * actions.mark): the watchlist, your rating and, for a film, watched. Each goes to every signed-in account the Sync
 * page sends to.
 */
interface TitleActions {
    /** On the watchlist as last read (no network). */
    fun listed(t: Title): Boolean = false
    fun list(t: Title, on: Boolean) = Unit

    /** An account that takes ratings is signed in and sent to (the Rate button is there then). */
    fun canRate(): Boolean = false

    /** Your rating as given here (0: none). */
    fun rating(t: Title): Int = 0

    /** Sends [rating] (1 to 10; 0 takes it away). */
    fun rate(t: Title, rating: Int) = Unit

    /** Watched (a film): looked up behind the page, [answer] on the main thread. */
    fun seen(t: Title, answer: (Boolean) -> Unit) = Unit
    fun markWatched(t: Title, on: Boolean) = Unit

    /**
     * Where Play starts and how far each episode was watched (TitleWindow._setup_movie / _setup_show): looked up
     * behind the page, [answer] on the main thread.
     */
    fun target(t: Title, answer: (PlayTarget?, EpisodeMarks) -> Unit) = Unit
}

/**
 * A title's page (the add-on's TitleWindow): its picture, words and buttons, then for a show its seasons and
 * episodes, the facts, its trailers and extras, the cast and crew and More Like This. Down goes part by part, Left and Right along a row;
 * Left and Right on the seasons change the season. OK on More Like This opens that title's page over this one; Back
 * from a row goes to the buttons, from the buttons to the title before or out of the page.
 */
class TitleModel(
    private val motion: FocusMotion,
    private val say: (String) -> Unit,
    private val feed: () -> Feed,
    private val close: () -> Unit,
    /** A person's page, opened from the cast and crew (over this page: Back comes back here). */
    private val openPerson: (Title) -> Unit = {},
    /** Play (list = false: as Settings › Playback › When you press Play says) or Choose a source (list = true). */
    private val play: (PlayItem, Boolean) -> Unit = { _, _ -> },
    /** Watch Party: a party (whatever plays next is what the room watches), or the party's page while in one. */
    private val watchParty: () -> Unit = {},
    private val actions: TitleActions = object : TitleActions {},
    /** The title's trailer (Settings › Playback › Trailers from). */
    private val trailer: (Title) -> Unit = { say("Trailers come in a later step.") },
    private val setting: (String) -> String = { "" },
    /**
     * Left / Right on the card stage: the row it came from moves one card along; the title now in focus there and
     * its own neighbours, or null at the row's end.
     */
    private val swipe: (Int) -> Pair<Title, Pair<Title?, Title?>>? = { null },
    /** OK on the cut synopsis: all of it over the dimmed page (the add-on's _full_text). */
    private val fullText: (Title) -> Unit = {},
    /** The title's trailers, featurettes and clips (blocking: asked off the main thread). */
    private val findExtras: suspend (Title) -> List<Extra> = { emptyList() },
    /** One of them, full screen as the Trailer button plays. */
    private val playExtra: (Title, Extra) -> Unit = { _, _ -> },
) {
    /** The synopsis was cut to its four lines ("… MORE"): it can take the focus (the skin's 105). */
    var plotCut by mutableStateOf(false)
        private set

    private var onPlot by mutableStateOf(false)

    /** The cut synopsis has the focus (Up from the buttons). */
    val plotFocused: Boolean get() = onPlot && plotCut && !staged && part == TitlePart.BUTTONS

    fun cut(on: Boolean) {
        plotCut = on
        if (!on) onPlot = false
    }

    /**
     * The card stage (the skin's pt.stage, like the Apple TV app): a title opened from a card in Home's rows first
     * shows as a large rounded card, its neighbours' pictures peeking in at the sides; its words come in a moment
     * later with Play alone. Down or OK opens the full page; Left / Right go to the titles beside it; Up and Back put
     * it back in its row.
     */
    var staged by mutableStateOf(false)
        private set

    /** It opened as a card (pt.stagecan): Back and Up at the top of the full page bring the card back. */
    var canStage by mutableStateOf(false)
        private set

    /** The card's words are on show (the screen brings them in 1.25 s after it opens, 0.9 s after Left / Right). */
    var textIn by mutableStateOf(true)

    /** The titles beside it in its row (their pictures peek in at the sides of the card). */
    var sides by mutableStateOf<Pair<Title?, Title?>>(null to null)
        private set

    /** The side the card came in from by Left / Right (-1, 1), or 0: it grew out of its card. */
    var slideFrom by mutableIntStateOf(0)
        private set

    /** Bumped each time a card opens or slides in (the screen's timers start again). */
    var stageTick by mutableIntStateOf(0)
        private set

    /** The card that left the stage last, and a count of the times: its picture goes back into its card. */
    var shrinkFrom by mutableStateOf<Title?>(null)
        private set
    var shrinkTick by mutableIntStateOf(0)
        private set

    /**
     * The picture that card's stage showed (its first one: the details that come a moment later can name another
     * backdrop, which is not in memory, so the shrink had nothing to draw and the stage just cut back to Home).
     */
    var shrinkArt by mutableStateOf("")
        private set
    private var artKey = ""
    private var firstArt = ""

    /** Opens [t] as a card stage with [sides] beside it (a card in Home's rows). */
    fun openStaged(t: Title, sides: Pair<Title?, Title?>) {
        open(t)
        canStage = true
        staged = true
        textIn = false
        this.sides = sides
        slideFrom = 0
        stageTick++
    }

    private fun stageKey(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                val got = swipe(way)
                if (got == null) {
                    motion.bumped(way.toFloat(), 0f)
                    return
                }
                motion.moved(way.toFloat(), 0f)
                stack.clear()
                stack += got.first
                show(got.first)
                sides = got.second
                slideFrom = way
                textIn = false
                stageTick++
            }
            // OK opens the full page, its words on show or not (the Kodi skin's 0.99.153, his word of 31 Dec 2026:
            // "selecting confirm should expand to the full screen info page"); Play is its first button. Pressed
            // while a card slides along, it is the title slid to: the row has moved already. Play / Pause plays.
            Nav.OK, Nav.DOWN -> {
                staged = false
                textIn = true
                motion.moved(0f, 1f)
            }
            Nav.PLAY_PAUSE -> playTitle(list = false)
            Nav.UP, Nav.BACK -> {
                // back into its row: the card's picture shrinks back into its card (gen_pages.shrink_effect)
                motion.moved(0f, -1f)
                shrinkFrom = title
                shrinkArt = firstArt.ifEmpty { title?.let { it.fanart.ifEmpty { it.landscape } }.orEmpty() }
                shrinkTick++
                stack.clear()
                title = null
                close()
            }
            else -> Unit
        }
    }

    /** Settings › Home › Spoilers for the episodes not watched yet: show, blur (their pictures) or hide (and their words). */
    val spoilers: String get() = setting("spoilers").ifEmpty { "show" }

    /** Where Play starts (Resume, or a show's next episode); null: from the start (a show: S1 E1). */
    var target by mutableStateOf<PlayTarget?>(null)
        private set

    /** The show's episodes as watched (a tick on the card, a bar for those stopped part-way). */
    var marks by mutableStateOf(EpisodeMarks())
        private set

    /**
     * Spoilers set to Hide keep this episode's name and plot off its card (not watched nor begun), and its menu has no
     * Full synopsis (windows.py hidden_plots).
     */
    fun plotHidden(e: Title): Boolean {
        if (spoilers != "hide") return false
        val mark = (e.season ?: 0) to (e.episode ?: 0)
        return mark !in marks.watched && (marks.part[mark] ?: 0) == 0
    }

    /** The film has been watched (Mark as watched shows "Mark as unwatched" then). */
    var watched by mutableStateOf(false)
        private set

    /** The list of ten ratings (ratings_mine.ask), and the row in focus. */
    var rateMenu by mutableStateOf(false)
        private set
    var rateAt by mutableIntStateOf(0)
        private set

    /** The rating list's rows: 10 · Masterpiece down to 1 · Unwatchable, then Remove my rating when there is one. */
    val rateRows: List<String>
        get() = (10 downTo 1).map { "$it · ${RATE_WORDS.getValue(it)}" } +
            listOfNotNull("Remove my rating".takeIf { (title?.let(actions::rating) ?: 0) > 0 })

    /** Changes when a rating was sent (the Rate button's star and words follow). */
    private var stamp by mutableIntStateOf(0)

    fun refresh() {
        stamp++
    }

    /** What the button in focus says under the row. */
    fun labelOf(b: TitleButton): String {
        stamp
        val t = title
        return when (b) {
            TitleButton.WATCHLIST -> if (t != null && actions.listed(t)) "Remove from Watchlist" else "Add to Watchlist"
            TitleButton.RATE -> t?.let(actions::rating)?.takeIf { it > 0 }?.let { "Your rating: $it · Change" } ?: "Rate"
            TitleButton.WATCHED -> if (watched) "Mark as unwatched" else "Mark as watched"
            else -> b.label
        }
    }

    /** The button's state for its symbol: on the watchlist, rated, watched. */
    fun isOn(b: TitleButton): Boolean {
        stamp
        val t = title ?: return false
        return when (b) {
            TitleButton.WATCHLIST -> actions.listed(t)
            TitleButton.RATE -> actions.rating(t) > 0
            TitleButton.WATCHED -> watched
            else -> false
        }
    }

    /** The titles opened, the one on show last (More Like This opens one over another). */
    private val stack = mutableListOf<Title>()

    var title by mutableStateOf<Title?>(null)
        private set

    /** True once the full details are in (the card's title shows until then). */
    var full by mutableStateOf(false)
        private set

    var part by mutableStateOf(TitlePart.BUTTONS)
        private set
    var buttonAt by mutableIntStateOf(0)
        private set

    /** Per row, the focused place and the first on the screen. */
    private val at = mutableStateMapOf<TitlePart, Int>()
    private val first = mutableStateMapOf<TitlePart, Int>()

    var season by mutableIntStateOf(1)
        private set
    var episodes by mutableStateOf<List<Title>>(emptyList())
        private set

    /** Trailers & Extras: every video of the title, not only its first trailer (Trung, 29 Dec 2026). */
    var extras by mutableStateOf<List<Extra>>(emptyList())
        private set
    private var extrasOf = ""

    /** Once the details are in: the row comes when its videos are found, between Information and Cast & Crew. */
    suspend fun loadExtras() {
        val t = title ?: return
        if (!full || extrasOf == t.key) return
        extrasOf = t.key
        val found = runCatching { findExtras(t) }.getOrDefault(emptyList())
        if (title?.key == t.key) extras = found
    }

    /** Changes with every title opened, so the page loads it. */
    var opened by mutableIntStateOf(0)
        private set

    fun at(p: TitlePart): Int = at[p] ?: 0
    fun first(p: TitlePart): Int = first[p] ?: 0

    fun open(t: Title, over: Boolean = false) {
        staged = false
        canStage = false
        sides = null to null
        textIn = true
        if (!over) stack.clear()
        stack += t
        show(t)
    }

    private fun show(t: Title) {
        if (t.key != artKey) {
            artKey = t.key
            firstArt = t.fanart.ifEmpty { t.landscape }
        }
        title = t
        onPlot = false
        full = false
        part = TitlePart.BUTTONS
        buttonAt = 0
        at.clear()
        first.clear()
        episodes = emptyList()
        extras = emptyList()
        extrasOf = ""
        season = 1
        wantedSeason = null
        bar.close()
        rateMenu = false
        watched = false
        target = null
        marks = EpisodeMarks()
        if (t.kind == Kind.MOVIE) actions.seen(t) { seen -> if (title?.key == t.key) watched = seen }
        lookUp(t)
        opened++
    }

    /** Where Play starts and the episodes' marks; a show then opens on the season of the episode Play names. */
    private fun lookUp(t: Title) {
        actions.target(t) { found, m ->
            if (title?.key != t.key) return@target
            target = found
            marks = m
            val s = found?.season ?: return@target
            if (part == TitlePart.BUTTONS && s != season && title?.seasonList?.any { it.number == s } == true) {
                startEpisode = found.episode
                wantedSeason = s
            } else if (s == season) {
                focusEpisode(found.episode)
            }
        }
    }

    /** After a mark or a rating: the page asks again where Play starts. */
    fun refreshTarget() {
        title?.let(::lookUp)
    }

    /** The episode to focus once its season is in (Play's episode). */
    private var startEpisode: Int? = null

    private fun focusEpisode(n: Int?) {
        val i = episodes.indexOfFirst { it.episode == n }
        if (i < 0) return
        at[TitlePart.EPISODES] = i
        first[TitlePart.EPISODES] = (i - 1).coerceAtLeast(0)
        title?.seasonList?.indexOfFirst { it.number == season }?.takeIf { it >= 0 }?.let { at[TitlePart.SEASONS] = it }
    }

    /**
     * OK on a season: the seasons side bar (the add-on's SeasonsBar, 0.99.115; Trung, 13 Dec 2026: "instead of sub menu
     * of seasons and episodes, maybe a floating side bar"). A season picked there is shown on the page; an episode
     * picked there has the page's focus.
     */
    val bar = SeasonsBar(motion, feed)

    private fun rateKey(k: Nav) {
        val rows = rateRows
        when (k) {
            Nav.UP -> if (rateAt > 0) rateAt-- else motion.bumped(0f, -1f)
            Nav.DOWN -> if (rateAt < rows.size - 1) rateAt++ else motion.bumped(0f, 1f)
            Nav.OK -> {
                rateMenu = false
                title?.let { actions.rate(it, if (rateAt >= 10) 0 else 10 - rateAt) }
            }
            Nav.BACK, Nav.MENU, Nav.LEFT -> rateMenu = false
            else -> Unit
        }
    }

    /** The side bar's pick: season [n] on the page, and [e] (when picked) in focus there. */
    private fun fromBar(n: Int, e: Title?) {
        val t = title ?: return
        val to = t.seasonList.indexOfFirst { it.number == n }
        if (to < 0) return
        at[TitlePart.SEASONS] = to
        val shown = full(TitlePart.SEASONS)
        val f = first(TitlePart.SEASONS)
        first[TitlePart.SEASONS] = when {
            to < f -> to
            to > f + shown - 1 -> to - shown + 1
            else -> f
        }
        if (n != season) {
            startEpisode = e?.episode
            wantedSeason = n
        } else if (e != null) {
            focusEpisode(e.episode)
        }
        part = TitlePart.EPISODES
        motion.moved(0f, 1f)
    }

    /** The page as it stands, to come back to after a page opened from it (a person's, from the cast). */
    class Kept internal constructor(
        val stack: List<Title>, val title: Title?, val full: Boolean, val part: TitlePart, val buttonAt: Int,
        val at: Map<TitlePart, Int>, val first: Map<TitlePart, Int>, val season: Int, val episodes: List<Title>, val wantedSeason: Int?,
        val staged: Boolean = false, val canStage: Boolean = false, val sides: Pair<Title?, Title?> = null to null,
        val extras: List<Extra> = emptyList(),
    )

    fun keep() = Kept(stack.toList(), title, full, part, buttonAt, at.toMap(), first.toMap(), season, episodes, wantedSeason, staged, canStage, sides, extras)

    fun restore(k: Kept) {
        stack.clear()
        stack += k.stack
        title = k.title
        full = k.full
        part = k.part
        buttonAt = k.buttonAt
        at.clear()
        at.putAll(k.at)
        first.clear()
        first.putAll(k.first)
        season = k.season
        episodes = k.episodes
        extras = k.extras
        extrasOf = if (k.extras.isEmpty()) "" else k.title?.key.orEmpty()
        wantedSeason = k.wantedSeason
        // a page that opened as a card comes back as it was left
        staged = k.staged
        canStage = k.canStage
        sides = k.sides
        textIn = true
        slideFrom = 0
        // another title's page may have been open in between: where Play starts is asked again
        target = null
        marks = EpisodeMarks()
        k.title?.let(::lookUp)
    }

    /** The full details of the title on show, and for a show its first season's episodes. */
    suspend fun load() {
        val t = title ?: return
        if (full) return    // already in (the page shown again after a person's page)
        val source = feed()
        val d = withContext(Dispatchers.IO) { runCatching { source.details(t) }.getOrNull() } ?: return
        if (title?.key != t.key) return
        title = d
        full = true
        if (d.kind == Kind.TV) {
            val wanted = target?.season?.takeIf { s -> d.seasonList.any { it.number == s } }
            val start = wanted ?: d.seasonList.firstOrNull { it.number >= 1 }?.number ?: d.seasonList.firstOrNull()?.number ?: return
            loadSeason(start)
        }
    }

    suspend fun loadSeason(n: Int) {
        val t = title ?: return
        if (season == n && episodes.isNotEmpty()) return
        season = n
        val got = withContext(Dispatchers.IO) { runCatching { feed().episodes(t, n) }.getOrDefault(emptyList()) }
        if (title?.key == t.key && season == n) {
            episodes = got
            at[TitlePart.EPISODES] = 0
            first[TitlePart.EPISODES] = 0
            val start = startEpisode ?: target?.takeIf { it.season == n }?.episode
            startEpisode = null
            if (start != null) focusEpisode(start)
        }
    }

    /** The season to load next, asked for by Left and Right on the seasons (the page loads it). */
    var wantedSeason by mutableStateOf<Int?>(null)

    val buttons: List<TitleButton>
        get() = TitleButton.entries.filter {
            when (it) {
                TitleButton.WATCHED -> title?.kind == Kind.MOVIE
                // the Rate button: there when an account that takes ratings is signed in (windows._rate_state)
                TitleButton.RATE -> actions.canRate()
                else -> true
            }
        }

    /**
     * The rows this title has, top to bottom (Trung, 9 Dec 2026: "Information first then cast and crew then more
     * like this. Tv shows get episodes before information").
     */
    val parts: List<TitlePart>
        get() {
            val t = title ?: return listOf(TitlePart.BUTTONS)
            return buildList {
                add(TitlePart.BUTTONS)
                if (t.kind == Kind.TV && t.seasonList.isNotEmpty()) {
                    add(TitlePart.SEASONS)
                    add(TitlePart.EPISODES)
                }
                if (t.facts.isNotEmpty()) add(TitlePart.FACTS)
                if (extras.isNotEmpty()) add(TitlePart.EXTRAS)
                if (t.cast.isNotEmpty() || t.crew.isNotEmpty()) add(TitlePart.CAST)
                if (t.recommendations.isNotEmpty()) add(TitlePart.MORE)
            }
        }

    /** How many places a row has, and how many are wholly on the screen. */
    fun size(p: TitlePart): Int {
        val t = title ?: return 0
        return when (p) {
            TitlePart.BUTTONS -> buttons.size
            TitlePart.SEASONS -> t.seasonList.size
            TitlePart.EPISODES -> episodes.size
            TitlePart.EXTRAS -> extras.size
            TitlePart.CAST -> t.castAndCrew.size
            TitlePart.MORE -> t.recommendations.size
            TitlePart.FACTS -> 1
        }
    }

    private fun full(p: TitlePart): Int = when (p) {
        TitlePart.SEASONS -> 8
        TitlePart.EPISODES, TitlePart.EXTRAS -> 4
        TitlePart.CAST -> 9
        TitlePart.MORE -> 9
        else -> 99
    }

    fun onKey(k: Nav): Boolean {
        if (bar.open) {
            bar.onKey(k)
            return true
        }
        if (rateMenu) {
            rateKey(k)
            return true
        }
        if (staged) {
            stageKey(k)
            return true
        }
        val list = parts
        val i = list.indexOf(part).coerceAtLeast(0)
        // the cut synopsis above the buttons: OK shows all of it, Down goes back to the buttons, Up and Back as above
        if (plotFocused) {
            when (k) {
                Nav.DOWN -> {
                    onPlot = false
                    motion.moved(0f, 1f)
                    return true
                }
                Nav.OK -> {
                    title?.let(fullText)
                    return true
                }
                Nav.LEFT, Nav.RIGHT -> {
                    motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                    return true
                }
                Nav.UP, Nav.BACK -> onPlot = false
                else -> return true
            }
        } else if (k == Nav.UP && part == TitlePart.BUTTONS && plotCut && !staged) {
            onPlot = true
            motion.moved(0f, -1f)
            return true
        }
        // the full page of a title that opened as a card: Up and Back at its top bring the card back
        if (canStage && part == TitlePart.BUTTONS && (k == Nav.UP || k == Nav.BACK)) {
            staged = true
            // the card has Play alone: the focus left on another button (Trailer) made OK there start the trailer, with
            // its sound, under a card that showed Play (his boxes, 21 Dec 2026)
            buttonAt = 0
            motion.moved(0f, -1f)
            return true
        }
        when (k) {
            Nav.UP -> if (i > 0) {
                part = list[i - 1]
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (i < list.size - 1) {
                part = list[i + 1]
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.LEFT, Nav.RIGHT -> along(if (k == Nav.LEFT) -1 else 1)
            Nav.OK -> activate()
            Nav.PLAY_PAUSE -> if (part == TitlePart.EPISODES) playEpisode() else playTitle(list = false)
            Nav.BACK -> back()
            else -> Unit
        }
        return true
    }

    /** Left and Right: every row on the page goes round at its ends (Trung, 13 Dec 2026: "Most menus should be a rail"). */
    private fun along(way: Int) {
        if (part == TitlePart.BUTTONS) {
            val n = buttons.size
            if (n > 1) {
                buttonAt = (buttonAt + way + n) % n
                motion.moved(way.toFloat(), 0f)
            } else {
                motion.bumped(way.toFloat(), 0f)
            }
            return
        }
        val n = size(part)
        if (part == TitlePart.FACTS || n < 2) {
            motion.bumped(way.toFloat(), 0f)
            return
        }
        val to = (at(part) + way + n) % n
        at[part] = to
        val f = first(part)
        val shown = full(part)
        first[part] = when {
            to < f -> to
            to > f + shown - 1 -> (to - shown + 1).coerceAtLeast(0)
            else -> f
        }
        motion.moved(way.toFloat(), 0f)
        if (part == TitlePart.SEASONS) title?.seasonList?.getOrNull(to)?.let { wantedSeason = it.number }
    }

    private fun activate() {
        val t = title ?: return
        when (part) {
            TitlePart.BUTTONS -> when (buttons[buttonAt]) {
                TitleButton.PLAY -> playTitle(list = false)
                TitleButton.SOURCES -> playTitle(list = true)
                TitleButton.TRAILER -> trailer(t)
                TitleButton.WATCHLIST -> actions.list(t, !actions.listed(t))
                TitleButton.RATE -> {
                    val now = actions.rating(t)
                    rateAt = if (now > 0) 10 - now else 0
                    rateMenu = true
                }
                TitleButton.WATCHED -> {
                    actions.markWatched(t, !watched)
                    watched = !watched
                }
                TitleButton.PARTY -> watchParty()
            }
            TitlePart.EPISODES -> playEpisode()
            TitlePart.SEASONS -> if (t.seasonList.isNotEmpty()) {
                val number = t.seasonList.getOrNull(at(TitlePart.SEASONS))?.number ?: season
                bar.openFor(
                    t, number, pageEpisode = if (number == season) episodes.getOrNull(at(TitlePart.EPISODES))?.episode else null,
                    marks = marks, upNext = target?.let { a -> a.season?.let { s -> s to (a.episode ?: 1) } }, spoilers = spoilers,
                    known = if (episodes.isNotEmpty()) season to episodes else null, pick = ::fromBar,
                )
            }
            TitlePart.EXTRAS -> extras.getOrNull(at(TitlePart.EXTRAS))?.let { playExtra(t, it) }
            TitlePart.CAST -> t.castAndCrew.getOrNull(at(TitlePart.CAST))?.let { c ->
                openPerson(Title(kind = Kind.PERSON, tmdb = c.id, title = c.name, poster = c.thumb))
            }
            TitlePart.MORE -> t.recommendations.getOrNull(at(TitlePart.MORE))?.let { open(it, over = true) }
            else -> Unit
        }
    }

    /** The card in focus for its long-press menu: an episode (with its show's numbers) or a More Like This title. */
    fun held(): Title? {
        if (bar.open || rateMenu) return null
        val t = title ?: return null
        return when (part) {
            TitlePart.EPISODES -> episodes.getOrNull(at(TitlePart.EPISODES))
            TitlePart.MORE -> t.recommendations.getOrNull(at(TitlePart.MORE))
            else -> null
        }
    }

    /** The episodes of the season on show before the one in focus (Mark earlier episodes as watched). */
    fun episodesBefore(): List<Title> = episodes.take(at(TitlePart.EPISODES).coerceIn(0, episodes.size))

    /** Play on a film plays it; on a show, the first episode of its first season (the one Play's words name). */
    private fun playTitle(list: Boolean) {
        val t = title ?: return
        val aim = target
        if (t.kind != Kind.TV) {
            play(PlayItem(t, resumePercent = aim?.percent ?: 0.0), list)
            return
        }
        val s = aim?.season ?: t.seasonList.firstOrNull { it.number >= 1 }?.number ?: 1
        val n = aim?.episode ?: 1
        val ep = episodes.firstOrNull { it.season == s && it.episode == n }
        play(PlayItem(t, s, n, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty(), resumePercent = aim?.percent ?: 0.0), list)
    }

    private fun playEpisode() {
        val t = title ?: return
        val ep = episodes.getOrNull(at(TitlePart.EPISODES)) ?: return
        play(PlayItem(t, ep.season ?: season, ep.episode ?: 1, ep.title, ep.still, episodePlot = ep.plot), false)
    }

    private fun back() {
        if (part != TitlePart.BUTTONS) {
            part = TitlePart.BUTTONS
            motion.moved(0f, -1f)
            return
        }
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1)
            show(stack.last())
        } else {
            stack.clear()
            title = null
            close()
        }
    }

    companion object {
        /** The words beside a rating of [n] (ratings_mine.WORDS). */
        fun rateWords(n: Int): String = RATE_WORDS[n].orEmpty()
    }

    /** Play's words: Play or Resume; for a show the episode it plays ("Resume S2 E4", "Play S2 E5", "Play S1 E1"). */
    val playLabel: String
        get() {
            val t = title ?: return "Play"
            val aim = target
            val resume = (aim?.percent ?: 0.0) > 0
            if (t.kind != Kind.TV) return if (resume) "Resume" else "Play"
            if (aim?.season != null && aim.episode != null) return (if (resume) "Resume" else "Play") + " S${aim.season} E${aim.episode}"
            val s = t.seasonList.firstOrNull { it.number >= 1 }?.number ?: 1
            return "Play S$s E1"
        }

    /** Beside the buttons while Play resumes: how long is left ("42 min left"). */
    val playHint: String
        get() {
            val t = title ?: return ""
            val pct = target?.percent ?: 0.0
            if (pct <= 0) return ""
            val runtime = if (t.kind == Kind.TV) episodes.firstOrNull { it.season == target?.season && it.episode == target?.episode }?.runtime ?: t.runtime else t.runtime
            return Titles.remainingText(runtime, pct.toInt())
        }

    /** How far Play's title or episode was watched, per cent (the bar under the buttons); 0 for none. */
    val playPercent: Int get() = (target?.percent ?: 0.0).toInt()
}

/** The words beside each rating (the add-on's ratings_mine.WORDS). */
private val RATE_WORDS = mapOf(
    10 to "Masterpiece", 9 to "Superb", 8 to "Great", 7 to "Good", 6 to "Fine", 5 to "So-so", 4 to "Poor", 3 to "Bad",
    2 to "Terrible", 1 to "Unwatchable",
)
