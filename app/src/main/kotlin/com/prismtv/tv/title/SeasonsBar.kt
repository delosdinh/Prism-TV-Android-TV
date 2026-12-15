package com.prismtv.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.SeasonInfo
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.sync.EpisodeMarks
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A show's seasons and episodes in a floating side bar (the add-on's windows.SeasonsBar, prismtv-seasons.xml, 0.99.115
 * to 0.99.117; Trung: "Switching seasons is a bit clunky also instead of sub menu of seasons and episodes, maybe a
 * floating side bar", then "Episode panel too in playing shows"). The seasons on the left; the episodes of the season
 * the focus rests on ([WAIT]) on the right. On a show's page OK on a season shows that season on the page, OK on an
 * episode puts the page's focus on it; over the video ([episodesOnly]) OK on a season opens its episodes and OK on
 * an episode plays it. Back on the episodes goes back to the seasons, Back there closes.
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

    private val cache = HashMap<Int, List<Title>>()
    private var pick: (Int, Title?) -> Unit = { _, _ -> }
    private var pageSeason: Int? = null
    private var pageEpisode: Int? = null

    /**
     * Opens the bar on [season] (the page's, or the one playing). [pageEpisode]: the episode the page has in focus
     * there. [pick]: a season (episode null) or an episode chosen.
     */
    fun openFor(
        show: Title, season: Int?, pageEpisode: Int? = null, marks: EpisodeMarks = EpisodeMarks(),
        playing: Pair<Int, Int>? = null, upNext: Pair<Int, Int>? = null, spoilers: String = "show",
        episodesOnly: Boolean = false, known: Pair<Int, List<Title>>? = null, pick: (Int, Title?) -> Unit,
    ) {
        if (show.seasonList.isEmpty()) return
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

    fun close() {
        open = false
        onEpisodes = false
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

    /** Under the show's name: how many seasons and episodes. */
    val sub: String
        get() {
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
        if (onEpisodes) {
            when (k) {
                Nav.UP -> if (episodeAt > 0) {
                    episodeAt--
                    motion.moved(0f, -1f)
                } else motion.bumped(0f, -1f)
                Nav.DOWN -> if (episodeAt < episodes.size - 1) {
                    episodeAt++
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
            } else motion.bumped(0f, -1f)
            Nav.DOWN -> if (seasonAt < seasons.size - 1) {
                seasonAt++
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

    companion object {
        /** A season the focus rests on this long has its episodes fetched (not every one passed): ms. */
        const val WAIT = 120L
    }
}
