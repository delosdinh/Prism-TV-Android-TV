package com.prismtv.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Credit
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SeasonInfo
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.play.ChapterRow
import com.prismtv.core.sync.EpisodeMarks
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The side bar's pills, in their order (his 29 Dec 2026 ask: "Continue Watching and Cast in the player's side panel"). */
enum class BarTab(val label: String) { EPISODES("Episodes"), CHAPTERS("Chapters"), CAST("Cast"), CONTINUE("Continue Watching") }

/**
 * A show's seasons and episodes in a floating side bar (the add-on's windows.SeasonsBar, prismtv-seasons.xml, 0.99.115
 * to 0.99.117; Trung: "Switching seasons is a bit clunky also instead of sub menu of seasons and episodes, maybe a
 * floating side bar", then "Episode panel too in playing shows"). The seasons on the left; the episodes of the season
 * the focus rests on ([WAIT]) on the right. On a show's page OK on a season shows that season on the page, OK on an
 * episode puts the page's focus on it; over the video ([episodesOnly]) OK on a season opens its episodes and OK on
 * an episode plays it. Back on the episodes goes back to the seasons, Back there closes. Up and Down go round each
 * list (the skin's lists name themselves as their own onup / ondown: Kodi wraps them).
 *
 * (0.99.120, Trung: "Also in film, the show episode panel should be chapters?", then "Don't episodes have chapters
 * too? How should we do this?", agreeing to one button) Over a film whose file has chapters the bar is its chapters
 * alone ([openFilm]); over an episode whose file has them it has two pills at its top, Episodes and Chapters
 * ([tabs]): moving onto one shows its list, Down goes into it, and Up from the top of a list goes back to them. A
 * chapter picked: the video goes to its start.
 *
 * (29 Dec 2026, Trung: "Continue Watching and Cast in the player's side panel ... Cast would list who is in the film or
 * episode, not scene by scene") Over a film or an episode of Prism TV's own it has two pills more ([more]): Cast (who
 * is in this film or this very episode, its guests after the season's own; OK opens the person's page) and Continue
 * Watching (what else was stopped part-way; OK leaves this one where it is and carries on with that). Their lists come
 * a moment after the bar ([givePeople], [giveGoing]).
 */
class SeasonsBar(private val motion: FocusMotion, private val feed: () -> Feed) {
    var open by mutableStateOf(false)
        private set
    var show by mutableStateOf<Title?>(null)
        private set
    val seasons: List<SeasonInfo> get() = show?.seasonList.orEmpty()

    var seasonAt by mutableIntStateOf(0)
        private set

    /** The episodes column has the focus. */
    var onEpisodes by mutableStateOf(false)
        private set

    /** The season whose episodes are in the right column, and they. */
    var shown by mutableStateOf<Int?>(null)
        private set
    var episodes by mutableStateOf<List<Title>>(emptyList())
        private set
    var episodeAt by mutableIntStateOf(0)
        private set

    /** The season the focus is on: its episodes are fetched once the focus has rested there ([WAIT]). */
    var wanted by mutableStateOf<Int?>(null)
        private set

    /** The first season is being fetched (later ones keep the last season's episodes meanwhile). */
    var loading by mutableStateOf(false)
        private set

    /** Watched episodes and how far others were watched (season to episode). */
    var marks by mutableStateOf(EpisodeMarks())
        private set

    /** Over the video: the episode that plays ("Playing now", in focus at first). */
    var playing by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** The episode Play starts ("Up next"). */
    var upNext by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** Settings › Home › Spoilers: show, blur or hide (an episode not watched nor begun has no name with hide). */
    var spoilers by mutableStateOf("show")
        private set

    /** Over the video: OK on a season opens its episodes (there is no page to show it on). */
    var episodesOnly by mutableStateOf(false)
        private set

    /** The pills there are, in their order (one alone is not drawn), and the one whose list shows. */
    var tabList by mutableStateOf(listOf(BarTab.EPISODES))
        private set
    var tab by mutableStateOf(BarTab.EPISODES)
        private set
    val tabs: Boolean get() = tabList.size > 1

    /** (0.99.120) The chapters are shown (Kodi's Window.Property(mode) = chapters): a film's, or the Chapters pill's. */
    val chapterMode: Boolean get() = tab == BarTab.CHAPTERS

    /** The focus is on the pills (on [tab]'s). */
    var onTabs by mutableStateOf(false)
        private set

    /** A film: no seasons nor episodes ([sub] is its own). */
    var film by mutableStateOf(false)
        private set

    /** Who is in it (null while it is being fetched); [guests] of them, the last ones, are only in this episode. */
    var people by mutableStateOf<List<Credit>?>(null)
        private set
    var guests by mutableIntStateOf(0)
        private set
    var personAt by mutableIntStateOf(0)
        private set

    /** What else was stopped part-way (null while it is being fetched). */
    var going by mutableStateOf<List<Title>?>(null)
        private set
    var goingAt by mutableIntStateOf(0)
        private set

    var chapters by mutableStateOf<List<ChapterRow>>(emptyList())
        private set
    var chapterAt by mutableIntStateOf(0)
        private set

    /** The picture the chapters' rows show (the episode's or the film's own: Kodi takes no frame from a link). */
    var chapterPicture by mutableStateOf("")
        private set

    private var filmSub = ""
    private val cache = HashMap<Int, List<Title>>()
    private var pick: (Int, Title?) -> Unit = { _, _ -> }
    private var pickChapter: (Long) -> Unit = {}
    private var pickPerson: (Credit) -> Unit = {}
    private var pickGoing: (Title) -> Unit = {}
    private var pageSeason: Int? = null
    private var pageEpisode: Int? = null

    /**
     * Opens the bar on [season] (the page's, or the one playing). [pageEpisode]: the episode the page has in focus
     * there. [pick]: a season (episode null) or an episode chosen.
     */
    fun openFor(
        show: Title, season: Int?, pageEpisode: Int? = null, marks: EpisodeMarks = EpisodeMarks(),
        playing: Pair<Int, Int>? = null, upNext: Pair<Int, Int>? = null, spoilers: String = "show",
        episodesOnly: Boolean = false, known: Pair<Int, List<Title>>? = null,
        chapters: List<ChapterRow> = emptyList(), chapterPicture: String = "", pickChapter: (Long) -> Unit = {},
        more: Boolean = false, pickPerson: (Credit) -> Unit = {}, pickGoing: (Title) -> Unit = {},
        pick: (Int, Title?) -> Unit,
    ) {
        if (show.seasonList.isEmpty()) return
        setChapters(chapters, chapterPicture, pickChapter)
        setMore(pickPerson, pickGoing)
        film = false
        tabList = listOf(BarTab.EPISODES) + pills(chapters, more)
        tab = BarTab.EPISODES
        if (this.show?.key != show.key) cache.clear()
        known?.let { (n, list) -> if (list.isNotEmpty()) cache[n] = list }
        this.show = show
        this.marks = marks
        this.playing = playing
        this.upNext = upNext
        this.spoilers = spoilers
        this.episodesOnly = episodesOnly
        this.pick = pick
        pageSeason = season
        this.pageEpisode = pageEpisode
        seasonAt = show.seasonList.indexOfFirst { it.number == season }.coerceAtLeast(0)
        shown = null
        episodes = emptyList()
        episodeAt = 0
        onEpisodes = false
        wanted = show.seasonList[seasonAt].number
        cache[wanted!!]?.let { fill(wanted!!, it) }
        // over the video the focus starts on the episode that plays (fill moves it there once its season is in)
        open = true
    }

    /**
     * (0.99.120) Over a film: its file's chapters, the one that plays in focus, and with [more] who is in it and what
     * else there is to carry on with (without chapters, Cast comes first). [sub]: under its name ("2024 · 8 chapters").
     * [pick]: a chapter's start, ms.
     */
    fun openFilm(
        film: Title, sub: String, chapters: List<ChapterRow>, picture: String, more: Boolean = false,
        pickPerson: (Credit) -> Unit = {}, pickGoing: (Title) -> Unit = {}, pick: (Long) -> Unit,
    ) {
        val list = pills(chapters, more)
        if (list.isEmpty()) return
        if (show?.key != film.key) cache.clear()
        show = film
        filmSub = sub
        playing = null
        upNext = null
        episodesOnly = true
        shown = null
        episodes = emptyList()
        onEpisodes = false
        wanted = null
        setChapters(chapters, picture, pick)
        setMore(pickPerson, pickGoing)
        this.film = true
        tabList = list
        tab = list.first()
        open = true
    }

    private fun pills(chapters: List<ChapterRow>, more: Boolean): List<BarTab> =
        (if (chapters.isNotEmpty()) listOf(BarTab.CHAPTERS) else emptyList()) + (if (more) listOf(BarTab.CAST, BarTab.CONTINUE) else emptyList())

    private fun setChapters(rows: List<ChapterRow>, picture: String, pick: (Long) -> Unit) {
        chapters = rows
        chapterAt = rows.indexOfFirst { it.playing }.coerceAtLeast(0)
        chapterPicture = picture
        pickChapter = pick
        onTabs = false
    }

    private fun setMore(person: (Credit) -> Unit, title: (Title) -> Unit) {
        people = null
        guests = 0
        personAt = 0
        going = null
        goingAt = 0
        pickPerson = person
        pickGoing = title
    }

    /** Who is in what [of] is (the title the bar was opened on), the last [guests] of them its guests. */
    fun givePeople(of: Title, list: List<Credit>, guests: Int = 0) {
        if (show?.key != of.key) return
        people = list
        this.guests = guests.coerceIn(0, list.size)
        came(BarTab.CAST, list.isEmpty())
    }

    /** What else was stopped part-way. */
    fun giveGoing(of: Title, list: List<Title>) {
        if (show?.key != of.key) return
        going = list
        came(BarTab.CONTINUE, list.isEmpty())
    }

    /** A list that was waited for came, and there is nothing in it to stand on: the focus goes to its pill. */
    private fun came(t: BarTab, empty: Boolean) {
        if (empty && tab == t && tabs) onTabs = true
    }

    fun close() {
        open = false
        onEpisodes = false
        onTabs = false
    }

    /** Fetches season [n]'s episodes (the screen asks once the focus has rested on it). */
    suspend fun load(n: Int) {
        val t = show ?: return
        if (shown == n) return
        cache[n]?.let {
            if (wanted == n) fill(n, it)
            return
        }
        if (shown == null) loading = true
        val got = withContext(Dispatchers.IO) { runCatching { feed().episodes(t, n) }.getOrDefault(emptyList()) }
        if (show?.key != t.key) return
        cache[n] = got
        if (wanted == n) fill(n, got)
    }

    private fun fill(n: Int, list: List<Title>) {
        loading = false
        shown = n
        episodes = list
        val now = playing?.takeIf { it.first == n }?.second
        val at = when {
            now != null -> list.indexOfFirst { it.episode == now }
            n == pageSeason && pageEpisode != null -> list.indexOfFirst { it.episode == pageEpisode }
            else -> list.indexOfFirst { e ->
                val k = (e.season ?: n) to (e.episode ?: 0)
                k == upNext || k !in marks.watched
            }
        }
        episodeAt = at.coerceAtLeast(0)
        if (now != null && !onEpisodes && list.isNotEmpty()) onEpisodes = true
    }

    /** "Season 2" (or "Specials"). */
    fun seasonName(s: SeasonInfo): String = if (s.number == 0) "Specials" else "Season ${s.number}"

    /**
     * A season's own name, when it has one ("Book 4: Balance" for Avatar's fourth season): its second line
     * (0.99.118). Specials have none (TMDb names them "Specials", already the first line).
     */
    fun seasonOwn(s: SeasonInfo): String {
        val generic = "Season ${s.number}"
        return s.name.takeIf { it.isNotEmpty() && it != generic && !it.lowercase().startsWith("season ") && s.number != 0 }.orEmpty()
    }

    /** How many episodes a season has ("12 episodes"), its last line. */
    fun seasonCount(s: SeasonInfo): String =
        if (s.episodes > 0) "${s.episodes} episode${if (s.episodes == 1) "" else "s"}" else ""

    /**
     * The pills are three lines high when any season has a name of its own (0.99.118: Season 4, Book 4: Balance,
     * 12 episodes, one under another), else two.
     */
    val names: Boolean get() = seasons.any { seasonOwn(it).isNotEmpty() }

    /** Under the show's name: how many seasons and episodes (a film's: its year and how many chapters). */
    val sub: String
        get() {
            if (film) return filmSub
            val regular = seasons.count { it.number > 0 }.takeIf { it > 0 } ?: seasons.size
            val total = seasons.sumOf { it.episodes }
            return listOfNotNull(
                "$regular season${if (regular == 1) "" else "s"}", if (total > 0) "$total episodes" else null,
            ).joinToString("  ·  ")
        }

    /** The episodes column's heading. */
    val episodesTitle: String
        get() {
            val n = shown ?: wanted ?: return ""
            val name = if (n == 0) "SPECIALS" else "SEASON $n"
            return if (shown == null) name else "$name  ·  ${episodes.size} EPISODE${if (episodes.size == 1) "" else "S"}"
        }

    /** Over the chapters: "S1 E3 · 8 CHAPTERS" over an episode, "8 CHAPTERS" over a film. */
    val chaptersTitle: String
        get() {
            val count = "${chapters.size} CHAPTER${if (chapters.size == 1) "" else "S"}"
            return playing?.let { (s, e) -> "S$s E$e  ·  $count" } ?: count
        }

    /** Over the people: "S1 E3 · 8 PEOPLE · 3 GUEST STARS" over an episode, "20 PEOPLE" over a film. */
    val castTitle: String
        get() {
            val all = people?.size?.takeIf { it > 0 } ?: return ""
            return listOfNotNull(
                playing?.let { (s, e) -> "S$s E$e" }, "$all ${if (all == 1) "PERSON" else "PEOPLE"}",
                if (guests > 0) "$guests GUEST STAR${if (guests == 1) "" else "S"}" else null,
            ).joinToString("  ·  ")
        }

    /** Over what was stopped part-way: how many. */
    val goingTitle: String get() = going?.size?.takeIf { it > 0 }?.let { "$it TITLE${if (it == 1) "" else "S"}" }.orEmpty()

    /** What a list with nothing in it says (yet, or at all). */
    val castNote: String get() = if (people == null) "Loading…" else if (people!!.isEmpty()) "No cast listed" else ""
    val goingNote: String get() = if (going == null) "Loading…" else if (going!!.isEmpty()) "Nothing else to continue" else ""

    /** Under a person's name: who they play, and that they are only in this episode. */
    fun personLine(i: Int): String {
        val c = people?.getOrNull(i) ?: return ""
        val guest = i >= people!!.size - guests
        return listOf(c.role, if (guest) "Guest star" else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    /** Over a stopped title's name: which episode ("S2 E5 · The Long Way Home"), or a film's year. */
    fun goingTop(t: Title): String =
        if (t.kind == Kind.EPISODE) listOf("S${t.season} E${t.episode}", t.title).filter { it.isNotEmpty() }.joinToString("  ·  ")
        else t.year?.toString().orEmpty()

    /** Its name (an episode's show). */
    fun goingName(t: Title): String = if (t.kind == Kind.EPISODE) t.showTitle.ifEmpty { t.title } else t.title

    /** Under it: what is left ("42 min left"). */
    fun goingLine(t: Title): String = Titles.remainingText(t.runtime, t.progress).ifEmpty { "Resume" }

    /** Its picture, at the size the row draws it. */
    fun goingPicture(t: Title): String {
        val url = t.landscape.ifEmpty { t.still }.ifEmpty { t.fanart }.ifEmpty { t.poster }
        return if ("/t/p/" in url) url.replaceFirst(Regex("/t/p/[a-z0-9]+/"), "/t/p/w300/") else url
    }

    /** What the episodes column says when it has none. */
    val note: String get() = if (loading && shown == null) "Loading…" else if (shown != null && episodes.isEmpty()) "No episodes yet" else ""

    /** Neither watched nor begun: with Spoilers on Blur or Hide its picture is blurred, with Hide its title hidden. */
    private fun fresh(e: Title): Boolean {
        val k = key(e)
        return k !in marks.watched && (marks.part[k] ?: 0) !in 2..94
    }

    /** "Episode 3" ("Special 3" among the specials). */
    private fun number(e: Title): String = (if ((e.season ?: shown ?: 1) == 0) "Special " else "Episode ") + (e.episode ?: "")

    /**
     * An episode's row (0.99.118, his "the artwork and besides it: episode number - air date / Episode title"): its
     * title, or "Episode 3" with Spoilers set to Hide while it is neither watched nor begun.
     */
    fun episodeName(e: Title): String {
        val hidden = spoilers == "hide" && fresh(e)
        return e.title.takeIf { !hidden && it.isNotEmpty() } ?: number(e)
    }

    /** Over the title: "Episode 3 · 30 Sep 1984" (only the day when the number is the title already). */
    fun episodeTop(e: Title): String {
        val shownTitle = episodeName(e) != number(e)
        return listOf(if (shownTitle) number(e) else "", Titles.shortDate(e.airDate)).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    /** Under the title: Playing now or Up next, then how long it is (or what is left of it). */
    fun episodeLine(e: Title): String {
        val k = key(e)
        val part = marks.part[k] ?: 0
        return listOf(
            when (k) {
                playing -> "Playing now"
                upNext -> "Up next"
                else -> ""
            },
            if (part in 2..94) Titles.remainingText(e.runtime, part) else Titles.runtimeText(e.runtime),
        ).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    /** How far a part-watched episode got (per cent, the cards' bar on its picture), else null. */
    fun progress(e: Title): Int? = (marks.part[key(e)] ?: 0).takeIf { it in 2..94 }

    /** Its picture is blurred (Spoilers on Blur or Hide, as on the show page's cards). */
    fun blurred(e: Title): Boolean = spoilers != "show" && fresh(e)

    /**
     * Its picture (TMDb's still, else the show's wide picture), at the size the row draws it (TMDb's w300 for the
     * 185 px picture; the smallest, w92, stretched when blurred, as the show page's).
     */
    fun picture(e: Title): String {
        val url = e.still.ifEmpty { e.landscape }.ifEmpty { show?.landscape.orEmpty() }.ifEmpty { show?.fanart.orEmpty() }
        if ("/t/p/" !in url) return url
        return url.replaceFirst(Regex("/t/p/[a-z0-9]+/"), if (blurred(e)) "/t/p/w92/" else "/t/p/w300/")
    }

    fun isPlaying(e: Title): Boolean = key(e) == playing
    fun isWatched(e: Title): Boolean = key(e) in marks.watched

    private fun key(e: Title): Pair<Int, Int> = (e.season ?: shown ?: 0) to (e.episode ?: 0)

    fun onKey(k: Nav): Boolean {
        if (!open) return false
        if (onTabs) return tabsKey(k)
        when (tab) {
            BarTab.EPISODES -> Unit
            BarTab.CHAPTERS -> return listKey(k, chapterAt, chapters.size, { chapterAt = it }) {
                chapters.getOrNull(chapterAt)?.let { c ->
                    close()
                    pickChapter(c.start)
                }
            }
            BarTab.CAST -> return listKey(k, personAt, people.orEmpty().size, { personAt = it }) {
                people?.getOrNull(personAt)?.let { c ->
                    close()
                    pickPerson(c)
                }
            }
            BarTab.CONTINUE -> return listKey(k, goingAt, going.orEmpty().size, { goingAt = it }) {
                going?.getOrNull(goingAt)?.let { t ->
                    close()
                    pickGoing(t)
                }
            }
        }
        if (onEpisodes) {
            when (k) {
                Nav.UP -> if (episodeAt > 0) {
                    episodeAt--
                    motion.moved(0f, -1f)
                } else toTabsOr { if (episodes.size > 1) episodeAt = episodes.size - 1 }
                Nav.DOWN -> if (episodeAt < episodes.size - 1) {
                    episodeAt++
                    motion.moved(0f, 1f)
                } else if (episodes.size > 1) {
                    episodeAt = 0
                    motion.moved(0f, 1f)
                } else motion.bumped(0f, 1f)
                Nav.LEFT, Nav.BACK -> {
                    onEpisodes = false
                    motion.moved(-1f, 0f)
                }
                Nav.RIGHT -> motion.bumped(1f, 0f)
                Nav.OK -> {
                    val n = shown ?: return true
                    val e = episodes.getOrNull(episodeAt) ?: return true
                    close()
                    pick(n, e)
                }
                else -> Unit
            }
            return true
        }
        when (k) {
            Nav.UP -> if (seasonAt > 0) {
                seasonAt--
                motion.moved(0f, -1f)
                wanted = seasons[seasonAt].number
            } else toTabsOr {
                if (seasons.size > 1) {
                    seasonAt = seasons.size - 1
                    wanted = seasons[seasonAt].number
                }
            }
            Nav.DOWN -> if (seasonAt < seasons.size - 1) {
                seasonAt++
                motion.moved(0f, 1f)
                wanted = seasons[seasonAt].number
            } else if (seasons.size > 1) {
                seasonAt = 0
                motion.moved(0f, 1f)
                wanted = seasons[seasonAt].number
            } else motion.bumped(0f, 1f)
            Nav.RIGHT -> if (shown != null && episodes.isNotEmpty()) {
                onEpisodes = true
                motion.moved(1f, 0f)
            } else motion.bumped(1f, 0f)
            Nav.LEFT -> motion.bumped(-1f, 0f)
            Nav.BACK -> close()
            Nav.OK -> {
                val n = seasons.getOrNull(seasonAt)?.number ?: return true
                if (episodesOnly) {
                    wanted = n
                    cache[n]?.let { fill(n, it) }
                    if (shown == n && episodes.isNotEmpty()) {
                        onEpisodes = true
                        motion.moved(1f, 0f)
                    }
                } else {
                    close()
                    pick(n, null)
                }
            }
            else -> Unit
        }
        return true
    }

    /** Up from a list's top: to the pills when there are any, else [wrap] (Kodi's list goes round). */
    private fun toTabsOr(wrap: () -> Unit) {
        if (tabs) {
            onTabs = true
            motion.moved(0f, -1f)
            return
        }
        val before = listOf(seasonAt, episodeAt, chapterAt, personAt, goingAt)
        wrap()
        if (listOf(seasonAt, episodeAt, chapterAt, personAt, goingAt) != before) motion.moved(0f, -1f) else motion.bumped(0f, -1f)
    }

    /** The pills (gen_dialogs.seasons_bar SB_TAB_*): Left / Right move between them and show their list; Down goes in. */
    private fun tabsKey(k: Nav): Boolean {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val by = if (k == Nav.LEFT) -1 else 1
                val to = tabList.getOrNull(tabList.indexOf(tab) + by)
                if (to != null) {
                    tab = to
                    motion.moved(by.toFloat(), 0f)
                } else motion.bumped(by.toFloat(), 0f)
            }
            Nav.UP -> motion.bumped(0f, -1f)
            // Down (and OK): into the list shown; from Episodes, to the episodes, or the seasons while it has none
            Nav.DOWN, Nav.OK -> {
                val empty = when (tab) {
                    BarTab.CAST -> people.isNullOrEmpty()
                    BarTab.CONTINUE -> going.isNullOrEmpty()
                    else -> false
                }
                if (empty) motion.bumped(0f, 1f) else {
                    onTabs = false
                    if (tab == BarTab.EPISODES) onEpisodes = shown != null && episodes.isNotEmpty()
                    motion.moved(0f, 1f)
                }
            }
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    /** A list the width of the bar (chapters, people, titles): Up and Down go round it (Up from its top to the pills), OK picks. */
    private fun listKey(k: Nav, at: Int, n: Int, to: (Int) -> Unit, ok: () -> Unit): Boolean {
        when (k) {
            Nav.UP -> if (at > 0) {
                to(at - 1)
                motion.moved(0f, -1f)
            } else toTabsOr { if (n > 1) to(n - 1) }
            Nav.DOWN -> if (at < n - 1) {
                to(at + 1)
                motion.moved(0f, 1f)
            } else if (n > 1) {
                to(0)
                motion.moved(0f, 1f)
            } else motion.bumped(0f, 1f)
            Nav.LEFT -> motion.bumped(-1f, 0f)
            Nav.RIGHT -> motion.bumped(1f, 0f)
            Nav.OK -> ok()
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    companion object {
        /** A season the focus rests on this long has its episodes fetched (not every one passed): ms. */
        const val WAIT = 120L
    }
}
