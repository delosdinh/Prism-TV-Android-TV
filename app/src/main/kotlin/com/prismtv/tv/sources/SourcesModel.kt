package com.prismtv.tv.sources

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.play.Playing
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.accounts.CardAction
import com.prismtv.tv.accounts.Worker

/**
 * What Play is for: a film, or one episode of a show ([title] is the film or the show, with its pictures).
 */
data class PlayItem(
    val title: Title,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String = "",
    val still: String = "",
    /** Where an account says it was stopped (a Continue Watching card), per cent; this box's own place comes first. */
    val resumePercent: Double = 0.0,
    /** Play from the beginning (a card's menu): no place, this box's or an account's, is gone back to. */
    val fromStart: Boolean = false,
    /** A trailer: from the start, no place kept, nothing sent to an account or a party, no subtitles, no Up Next. */
    val trailer: Boolean = false,
    /** A media server's file (its [Title.server]): where its server says it was stopped, ms. */
    val startAtMs: Long? = null,
    /** A live channel (the IPTV tab): no place kept, nothing sent to an account or a party, no Up Next. */
    val live: Boolean = false,
    /**
     * An episode of an add-on's own series (the guide's Series page: no TMDb or IMDb id): no place kept, nothing sent
     * to an account or a party, no Up Next; it can be seeked like any file.
     */
    val untracked: Boolean = false,
    /** The episode's own synopsis (the paused screen's, as Kodi's VideoPlayer.Plot); a film's is its title's. */
    val episodePlot: String = "",
    /** The episode's length (minutes) and the day it aired, when known (the end screen's next episode). */
    val episodeRuntime: Int = 0,
    val airDate: String = "",
    /**
     * A music video of a Jellyfin or Emby server's ([com.prismtv.tv.music.MusicVideoModel]): no place kept, nothing sent
     * to an account or a party, no end screen; at its end the next music video plays, and the Episodes button is the
     * list of the videos to come.
     */
    val musicVideo: Boolean = false,
) {
    /** A title of Prism TV's: its place is kept, accounts and the party hear of it, Up Next and Skip intro apply. */
    val tracked: Boolean get() = !trailer && !live && !untracked && !musicVideo && title.server == null

    val isEpisode: Boolean get() = season != null && episode != null
    val type: String get() = if (isEpisode || title.kind == Kind.TV) "series" else "movie"
    val playing: Playing get() = Playing(title.tmdb, title.imdb, season, episode, title.title, title.poster)

    /** The paused screen's synopsis: the episode's own, or the film's. */
    val plot: String get() = if (isEpisode) episodePlot else title.plot

    /** The player's first line: the film's name, or the show's. */
    val heading: String get() = title.title

    /** Under it: "S1 E2 · The episode's name", or the film's year, run time and age rating. */
    val line: String
        get() = if (live) {
            episodeName
        } else if (isEpisode) {
            "S$season E$episode" + if (episodeName.isNotEmpty()) "  ·  $episodeName" else ""
        } else {
            listOf(title.year?.toString().orEmpty(), Titles.runtimeText(title.runtime), title.cert).filter { it.isNotEmpty() }.joinToString("  ·  ")
        }
}

/** Where the focus is on the source list: the add-on tabs, the Filters button, or the sources. */
enum class SourcesZone { TABS, FILTER, LIST }

/**
 * The source list (the add-on's SourcesWindow, prismtv-sources.xml): the title at the top with the add-on tabs
 * under it (All, then each add-on that answered, its count beside it), the poster and the focused source's details
 * on the left with the Filters button under them, the sources on the right, best first. OK plays the source; Back
 * goes back to the title's page.
 */
class SourcesModel(
    private val motion: FocusMotion,
    private val worker: Worker,
    /** Every add-on link to ask (network). */
    private val links: () -> List<String>,
    /** Asks the add-ons (network): the add-on's own sources.find. */
    private val find: (List<String>, PlayItem) -> List<Sources.Found>,
    /** OK on a source: [list] is the sources in the order shown, [at] the one chosen. */
    private val play: (PlayItem, List<Source>, Int) -> Unit,
    private val close: () -> Unit,
    /** The list's order (the add-on's, with what played last time and the servers that failed lately). */
    private val order: (PlayItem, List<Source>) -> List<Source> = { _, l -> Sources.arrange(l) },
    /** Sort by (setting source_sort): its value, and a change of it. */
    private val sort: () -> String = { "recommended" },
    private val setSort: (String) -> Unit = {},
    /**
     * A title's IMDb id when Play came before its page had one (its details not in yet, or a row's card): the
     * details asked (network); empty when there is none.
     */
    private val imdbOf: suspend (Title) -> String = { "" },
) {
    var item by mutableStateOf<PlayItem?>(null)
        private set

    /** Every source found, in the recommended order. */
    var all by mutableStateOf<List<Source>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set

    /** What the page says when there is nothing to show (no add-ons, none answered, nothing found). */
    var empty by mutableStateOf("")
        private set

    /** The add-on tabs: (key, name). The first is All. */
    var tabs by mutableStateOf(listOf("all" to "All"))
        private set
    var tabAt by mutableIntStateOf(0)
        private set
    var filter by mutableStateOf("all")
        private set
    var zone by mutableStateOf(SourcesZone.LIST)
        private set
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    /** The Filters menu while it is open. */
    var menu by mutableStateOf<List<CardAction>?>(null)
        private set
    var menuAt by mutableIntStateOf(0)
        private set

    /** Bumped with each search, so an old answer arriving late is dropped. */
    private var asked = 0

    val shown: List<Source>
        get() = all.filter { inTab(it, tabs.getOrNull(tabAt)?.first ?: "all") && Sources.matches(it, filter) }

    val focused: Source? get() = shown.getOrNull(at)

    fun count(tab: String): Int = all.count { inTab(it, tab) && Sources.matches(it, filter) }

    /**
     * Why the source picked last didn't play, in the line of counts' place until another is picked (as Kodi's 0.99.143:
     * his box, 30 Dec 2026, where all he got was a banner).
     */
    var note by mutableStateOf("")
        private set

    /** "2 add-ons · 34 sources · best first" (the skin's line under the details). */
    val summary: String
        get() {
            val n = all.map { addonOf(it) }.distinct().size
            val how = when (sort()) {
                "size" -> "largest first"
                "quality" -> "by quality"
                "addon" -> "in add-on order"
                else -> "best first"
            }
            return if (all.isEmpty()) "" else "$n add-on${if (n == 1) "" else "s"}  ·  ${all.size} sources  ·  $how"
        }

    val filterLabel: String get() = if (filter == "all") "Filters" else "Filters  ·  " + (Sources.FILTERS.toMap()[filter] ?: filter)

    /** Opens the list for [p] and asks every add-on (or shows [given], already found). */
    fun open(p: PlayItem, given: List<Source>? = null) {
        item = p
        tabAt = 0
        filter = "all"
        zone = SourcesZone.LIST
        at = 0
        first = 0
        menu = null
        note = ""
        if (given != null) {
            fill(given)
            return
        }
        all = emptyList()
        tabs = listOf("all" to "All")
        empty = ""
        val canLookUp = p.title.imdb.isEmpty() && p.title.tmdb > 0
        if (p.title.imdb.isEmpty() && !canLookUp) {
            empty = NO_IMDB
            return
        }
        searching = true
        val ask = ++asked
        worker.launch {
            val p = if (!canLookUp) p else {
                // Play pressed before the page's details were in (seen on his boxes): their IMDb id asked first
                val id = try {
                    imdbOf(p.title)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ""
                }
                if (ask != asked) return@launch
                if (id.isEmpty()) {
                    searching = false
                    empty = NO_IMDB
                    return@launch
                }
                p.copy(title = p.title.copy(imdb = id)).also { item = it }
            }
            val found = io {
                val l = links()
                if (l.isEmpty()) null else find(l, p)
            }
            if (ask != asked) return@launch
            searching = false
            when {
                found == null -> empty = "No add-ons to ask. Add your add-ons on the Add-ons card (Settings › Accounts › Accounts and sync), or sign in to Nuvio or Stremio."
                found.none { it.answered } -> empty = "No add-on answered. Check the box’s network, or your add-on links."
                else -> {
                    fill(order(p, found.flatMap { it.sources }))
                    if (all.isEmpty()) empty = "No sources found for this."
                }
            }
        }
    }

    private fun fill(list: List<Source>) {
        all = list
        val names = list.map { addonOf(it) }.filter { it.isNotEmpty() }.distinct()
        tabs = listOf("all" to "All") + names.take(4).map { it to shortName(it) }
        zone = if (list.isEmpty()) SourcesZone.TABS else SourcesZone.LIST
    }

    private fun addonOf(s: Source): String = Sources.clean(s.stream.addon).ifEmpty { s.service }

    private fun inTab(s: Source, key: String) = key == "all" || addonOf(s) == key

    fun onKey(k: Nav): Boolean {
        menu?.let { m ->
            when (k) {
                Nav.UP -> if (menuAt > 0) menuAt-- else motion.bumped(0f, -1f)
                Nav.DOWN -> if (menuAt < m.size - 1) menuAt++ else motion.bumped(0f, 1f)
                Nav.OK -> {
                    menu = null
                    m.getOrNull(menuAt)?.run?.invoke()
                }
                Nav.BACK -> menu = null
                else -> Unit
            }
            return true
        }
        when (zone) {
            SourcesZone.LIST -> list(k)
            SourcesZone.TABS -> tabsKey(k)
            SourcesZone.FILTER -> when (k) {
                Nav.RIGHT -> if (shown.isNotEmpty()) go(SourcesZone.LIST, 1f, 0f) else motion.bumped(1f, 0f)
                Nav.UP -> go(SourcesZone.TABS, 0f, -1f)
                Nav.OK -> openFilters()
                Nav.BACK -> leave()
                else -> motion.bumped(0f, if (k == Nav.DOWN) 1f else 0f)
            }
        }
        return true
    }

    private fun go(z: SourcesZone, dx: Float, dy: Float) {
        zone = z
        motion.moved(dx, dy)
    }

    private fun list(k: Nav) {
        val n = shown.size
        when (k) {
            Nav.UP -> if (at > 0) move(at - 1, -1f) else go(SourcesZone.TABS, 0f, -1f)
            Nav.DOWN -> if (at < n - 1) move(at + 1, 1f) else motion.bumped(0f, 1f)
            Nav.LEFT -> go(SourcesZone.FILTER, -1f, 0f)
            Nav.OK, Nav.PLAY_PAUSE -> item?.let { p ->
                if (n > 0) {
                    note = ""
                    play(p, shown, at)
                }
            }
            Nav.BACK -> leave()
            else -> Unit
        }
    }

    private fun move(to: Int, dy: Float) {
        place(to)
        motion.moved(0f, dy)
    }

    private fun place(to: Int) {
        at = to
        first = when {
            to < first -> to
            to > first + ROWS - 1 -> to - ROWS + 1
            else -> first
        }
    }

    private fun tabsKey(k: Nav) {
        when (k) {
            // the tabs go round (Trung, 13 Dec 2026: "Most menus should be a rail")
            Nav.LEFT, Nav.RIGHT -> {
                val to = if (tabs.size > 1) (tabAt + (if (k == Nav.LEFT) -1 else 1) + tabs.size) % tabs.size else -1
                if (to in tabs.indices) {
                    tabAt = to
                    at = 0
                    first = 0
                    motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                } else {
                    motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                }
            }
            Nav.DOWN, Nav.OK -> if (shown.isNotEmpty()) go(SourcesZone.LIST, 0f, 1f) else go(SourcesZone.FILTER, 0f, 1f)
            Nav.BACK -> leave()
            else -> motion.bumped(0f, -1f)
        }
    }

    /** One menu with the quality filters that have sources, each with its count (the skin's Filters menu). */
    private fun openFilters() {
        val pool = all.filter { inTab(it, tabs.getOrNull(tabAt)?.first ?: "all") }
        val rows = Sources.FILTERS.mapNotNull { (key, label) ->
            val n = pool.count { Sources.matches(it, key) }
            if (key != "all" && n == 0) null
            else CardAction((if (key == filter) "✓  " else "") + (if (key == "all") "All qualities" else label) + "  ($n)") {
                filter = key
                at = 0
                first = 0
                zone = if (shown.isNotEmpty()) SourcesZone.LIST else SourcesZone.FILTER
            }
        }
        // Sort by (the add-on's Filters menu): each OK moves to the next order, kept in Settings › Sources
        val now = sort()
        val sorts = Sources.SORTS
        val next = sorts[(sorts.indexOfFirst { it.first == now }.coerceAtLeast(0) + 1) % sorts.size]
        val sortRow = CardAction("Sort by: " + (sorts.toMap()[now] ?: "Recommended") + "  ›") {
            setSort(next.first)
            item?.let { all = order(it, all) }
            at = 0
            first = 0
            zone = if (shown.isNotEmpty()) SourcesZone.LIST else SourcesZone.FILTER
        }
        menuAt = rows.indexOfFirst { it.label.startsWith("✓") }.coerceAtLeast(0)
        menu = rows + sortRow
    }

    private fun leave() {
        asked++
        searching = false
        menu = null
        close()
    }

    /** [s] plays: the list, behind the player, waits on it (another one was chosen if that one didn't play). */
    fun playingNow(s: Source) {
        val i = shown.indexOfFirst { it.stream == s.stream }
        if (i >= 0) place(i)
    }

    /** Back on the list from the player's Streams button, on the source that was playing. */
    fun reopenAt(playing: Source) {
        note = ""
        val i = shown.indexOf(playing)
        if (i >= 0) move(i, 1f)
        zone = SourcesZone.LIST
    }

    /** [s]'s server sent another episode's file: tagged so in the list, and after the others. */
    fun otherEpisode(s: Source) {
        if (all.none { it.stream == s.stream }) return
        val at = all.indexOfFirst { it.stream == s.stream }
        all = all.filterIndexed { i, _ -> i != at } + s
    }

    /**
     * After [failed] didn't play, and [why]: the list again, on the source that came after it. It stays in the list with
     * its tag; a server that didn't answer, a file not cached after all and another episode's file go last at once.
     */
    fun reopenAfter(failed: Source, why: String = "") {
        val before = shown
        val i = before.indexOfFirst { it.stream == failed.stream }
        // the next one down; one put last already ([otherEpisode]) has left its place in focus to it
        val next = before.drop(i + 1).firstOrNull { !it.holdsOther } ?: before.getOrNull(at)?.takeIf { !it.holdsOther } ?: failed
        item?.let { all = order(it, all) }
        val to = shown.indexOfFirst { it.stream == next.stream }
        if (to >= 0) move(to, 1f)
        zone = SourcesZone.LIST
        note = why
    }

    companion object {
        const val NO_IMDB = "This title has no IMDb ID, so the add-ons can’t be asked for it."

        /** Rows on the screen at once (57 dp each from 100 dp down). */
        const val ROWS = 7

        /** A tab-sized add-on name: "AIOStreams | ElfHosted (TB)" → "AIOStreams" (the skin's _short_addon). */
        fun shortName(name: String): String {
            var short = name.split(Regex("""\s*[|–—(\[]\s*|\s+-\s+"""))[0].trim().ifEmpty { name }
            if (short.length > 14 && ' ' in short) short = short.substringBefore(' ')
            return if (short.length <= 14) short else short.take(13).trimEnd() + "…"
        }
    }
}
