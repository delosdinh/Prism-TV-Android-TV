package com.prismtv.tv.folder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Found
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SourceRows
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A tab of a browse page: its name and how its titles are sorted (the add-on's Popular, Top Rated, New); [people]:
 * its cards are people (round pictures), as a search's People tab.
 */
data class FolderTab(val name: String, val sort: String?, val people: Boolean = false)

private const val NOTHING = "Nothing here right now (it may need an add-on you don’t have)."

/**
 * A browse page (the add-on's RowsWindow: "tabs over one row of posters, more as you scroll"): a genre's, a streaming
 * service's or a collection's titles, or a person's films and shows. The tabs on top, Down to the posters, more
 * loaded as the focus nears the end; the picture and words are the focused title's, as on Home. OK on a poster opens
 * its page; Back from the posters goes to the tabs, from the tabs out.
 */
class FolderModel(
    private val motion: FocusMotion,
    private val feed: () -> Feed,
    private val openTitle: (Title) -> Unit,
    private val close: () -> Unit,
    /** Whether a page (by its key: its name, lower case) was left in Spread out, and keeping that. */
    private val isSpread: (String) -> Boolean = { false },
    private val keepSpread: (String, Boolean) -> Unit = { _, _ -> },
) {
    var tile by mutableStateOf<Title?>(null)
        private set

    /**
     * Spread out (the add-on's RowsWindow "view"): the open tab as a grid of rows, nine across (people eight), the focused title's
     * name under it and the page veiled near-black; kept per page.
     */
    var grid by mutableStateOf(false)
        private set

    /** The Spread out / Single row button top right has the focus (Up from the tabs). */
    var onView by mutableStateOf(false)
        private set

    /** The grid's first row in view. */
    var gridFirst by mutableIntStateOf(0)
        private set

    /** The button's word: "Spread out" or "Single row"; "" when the page has nothing to lay out. */
    val viewLabel: String get() = if (tabs.isEmpty() || empty.isNotEmpty()) "" else if (grid) "Single row" else "Spread out"

    private fun viewKey(): String = tile?.title.orEmpty().trim().lowercase().take(80)

    /** The line under the page's name (a person's: what they are known for, the year they were born). */
    var line by mutableStateOf("")
        private set

    /** Set when the page has nothing to show (a person with no films or shows with pictures). */
    var empty by mutableStateOf("")
        private set
    var tabs by mutableStateOf<List<FolderTab>>(emptyList())
        private set
    var tabAt by mutableIntStateOf(0)
        private set
    var onTabs by mutableStateOf(true)
        private set

    private val titles = mutableStateMapOf<Int, List<Title>>()
    private val pages = HashMap<Int, Int>()
    private val ended = HashSet<Int>()
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    /**
     * How the focused title's picture comes in, as on Home (Trung, 21 Dec 2026: "it's not sweeping the backdrop page
     * like the home hub, it's just cross fading ... make sure each page uses the same animation principles"): 1 or -1
     * after Left or Right from title to title, the Spotlight's turn from that side; 0 (a cross-fade) after any other
     * change (a tab, a row up or down in Spread out, the page opened).
     */
    var turnWay by mutableIntStateOf(0)
        private set

    /** Bumped when a page more is wanted (the screen loads it). */
    var wanted by mutableIntStateOf(0)
        private set

    val shown: List<Title> get() = titles[tabAt].orEmpty()

    /** The tab on show has come back with nothing (a collection's source that needs an add-on the person hasn't got). */
    val tabEmpty: String get() = when {
        !empty.isEmpty() || tabAt !in ended || shown.isNotEmpty() -> ""
        tile?.folder?.target.let { it == SourceRows.FOLDER || it == SourceRows.CATALOGUE } -> NOTHING
        // View All (actions.view_all's empty words)
        com.prismtv.core.browse.Rows.isViewAll(tile) -> "Nothing here right now."
        else -> ""
    }

    val focused: Title? get() = shown.getOrNull(if (onTabs) 0 else at)

    /**
     * A search's results (the confirmed search's page). Its titles open as a card stage with their neighbours, as a
     * collection's do (the Kodi skin's 0.99.139: that page is a browse page; FULL_PAGE is the Search page's own cards).
     */
    var results by mutableStateOf(false)
        private set

    /** The cards beside the focused one (a title's card stage shows their pictures at its sides). */
    fun focusedSides(): Pair<Title?, Title?> =
        if (onTabs) null to null else shown.getOrNull(at - 1) to shown.getOrNull(at + 1)

    /** Left / Right on a title's card stage: the row moves one card along under it (no going round). */
    fun slideCard(way: Int): Title? {
        if (onTabs) return null
        val to = at + way
        if (to !in shown.indices) return null
        at = to
        first = when {
            to < first -> to
            to > first + full - 1 -> (to - full + 1).coerceAtLeast(0)
            else -> first
        }
        if (to >= shown.size - AHEAD) wanted++
        return shown[to]
    }

    /** The card in focus, for its long-press menu; null on the tabs. */
    fun held(): Title? = if (onTabs) null else shown.getOrNull(at)

    fun open(t: Title) {
        // View All: the whole row, headed by its name (actions.view_all's RowsWindow), one tab
        val whole = com.prismtv.core.browse.Rows.isViewAll(t)
        tile = if (whole) t.copy(title = com.prismtv.core.browse.Rows.pageName(t)) else t
        results = false
        line = ""
        empty = ""
        tabs = when {
            t.kind == Kind.PERSON -> emptyList()
            // a collection's folder: its tabs come with the collection (more() asks for them)
            t.folder?.target == SourceRows.FOLDER -> emptyList()
            t.folder?.target == "collection" -> listOf(FolderTab("All", null))
            // a group's tile: its catalogue, one page of posters (addon_rows.open_catalogue)
            t.folder?.target == SourceRows.CATALOGUE -> listOf(FolderTab("All", null))
            whole -> listOf(FolderTab("All", null))
            else -> listOf(FolderTab("Popular", null), FolderTab("Top Rated", "top"), FolderTab("New", "new"))
        }
        served = -1
        tabAt = 0
        onTabs = true
        // a person's page: the focus goes to their first title once their titles come (Trung, 28 Dec 2026)
        toFirst = t.kind == Kind.PERSON
        logoAsked.clear()
        titles.clear()
        pages.clear()
        ended.clear()
        at = 0
        first = 0
        onView = false
        grid = isSpread(viewKey())
        gridFirst = 0
        wanted++
    }

    /** A search's results (the add-on's search_page): Movies, TV Shows and People, each a tab, all there at once. */
    fun openResults(text: String, found: Found) {
        open(Title(kind = Kind.FOLDER, title = "Results for “${text.trim()}”"))
        val kinds = listOf(FolderTab("Movies", null) to found.movies, FolderTab("TV Shows", null) to found.shows,
            FolderTab("People", null, people = true) to found.people).filter { it.second.isNotEmpty() }
        tabs = kinds.map { it.first }
        kinds.forEachIndexed { i, k -> titles[i] = k.second; ended += i }
        if (kinds.isEmpty()) empty = "No results. Try another title or name."
        // the focus on the first result, not the tabs (Trung, 28 Dec 2026: "when I search ... the focus is still on the
        // search bar and not the first item"); Up goes to the tabs
        if (kinds.isNotEmpty()) onTabs = false
        results = true
        served = wanted
    }

    /** The page's own look for more, once for each time more is [wanted] (not again when the page is shown again). */
    suspend fun fill() {
        if (served == wanted) return
        served = wanted
        more()
    }
    private var served = -1

    /** The next page of the tab on show, unless it has ended; a person's films and shows all at once. */
    suspend fun more() {
        val t = tile ?: return
        if (t.kind == Kind.PERSON) {
            if (titles.isNotEmpty() || empty.isNotEmpty()) return
            val page = withContext(Dispatchers.IO) { runCatching { feed().person(t) }.getOrNull() }
            if (tile != t) return
            line = page?.line.orEmpty()
            val kinds = listOf("Movies" to page?.movies.orEmpty(), "TV Shows" to page?.shows.orEmpty()).filter { it.second.isNotEmpty() }
            tabs = kinds.map { FolderTab(it.first, null) }
            kinds.forEachIndexed { i, k -> titles[i] = k.second; ended += i }
            if (kinds.isEmpty()) empty = if (page == null) "Couldn’t load this person." else "Nothing found for this person."
            // still on the tabs as the page opened: the first title takes the focus
            if (toFirst && kinds.isNotEmpty() && onTabs && !onView && tabAt == 0) onTabs = false
            toFirst = false
            return
        }
        val f = t.folder ?: return
        if (f.target == SourceRows.FOLDER && tabs.isEmpty()) {
            if (empty.isNotEmpty()) return
            val got = runCatching { feed().folderTabs(f) }.getOrNull()
            if (tile?.folder != f) return
            if (got == null) {
                empty = "This collection has changed: open it again from Home."
                return
            }
            line = got.second
            tabs = got.first.mapIndexed { i, name -> FolderTab(name, i.toString()) }
            if (tabs.isEmpty()) {
                empty = NOTHING
                return
            }
        }
        val tab = tabAt
        if (tab in ended) return
        val page = (pages[tab] ?: 0) + 1
        val got = withContext(Dispatchers.IO) { runCatching { feed().folder(f, page, tabs[tab].sort) }.getOrDefault(emptyList()) }
        if (tile?.folder != f) return
        pages[tab] = page
        if (got.isEmpty()) ended += tab
        val have = titles[tab].orEmpty()
        titles[tab] = (have + got).distinctBy { it.key }
    }

    /**
     * (the add-on's 0.99.120, Trung of a collection's page: "why is there only text instead of the artwork? Pretty
     * artwork are available for these titles") Pages bring logos for their first cards only, so further along the row
     * a title stood as text: the cards round the focus are looked up as it moves, each once, [LOGO_BEHIND] behind and
     * [LOGO_AHEAD] ahead, the focused one and those beside it first (the screen asks after each move).
     */
    suspend fun logosNear() {
        val t = tile ?: return
        if (t.kind == Kind.PERSON || tabs.getOrNull(tabAt)?.people == true) return
        val list = shown
        val pos = if (onTabs) 0 else at
        val want = list.subList((pos - LOGO_BEHIND).coerceAtLeast(0), (pos + LOGO_AHEAD + 1).coerceAtMost(list.size))
            .filter { it.logo.isEmpty() && it.tmdb > 0 && (it.kind == Kind.MOVIE || it.kind == Kind.TV) && logoAsked.add(it.key) }
            .sortedBy { kotlin.math.abs(list.indexOf(it) - pos) > 1 }
        if (want.isEmpty()) return
        val tab = tabAt
        // not cancelled by the next move: each card is asked for once
        withContext(NonCancellable) {
            val got = withContext(Dispatchers.IO) { runCatching { feed().logos(want) }.getOrNull() } ?: return@withContext
            if (tile != t) return@withContext
            val found = got.filter { it.logo.isNotEmpty() }.associateBy { it.key }
            if (found.isNotEmpty()) titles[tab] = titles[tab].orEmpty().map { found[it.key] ?: it }
        }
    }
    private val logoAsked = HashSet<String>()

    /** The page opened on a person: their first title takes the focus when it comes, unless it was moved first. */
    private var toFirst = false

    fun onKey(k: Nav): Boolean {
        turnWay = 0
        if (onView) {
            when (k) {
                Nav.OK -> spread(!grid)
                Nav.DOWN, Nav.BACK -> {
                    onView = false
                    onTabs = true
                    motion.moved(0f, 1f)
                }
                Nav.LEFT, Nav.RIGHT -> motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                Nav.UP -> motion.bumped(0f, -1f)
                else -> Unit
            }
            return true
        }
        if (onTabs) {
            when (k) {
                Nav.UP -> if (viewLabel.isNotEmpty()) {
                    onView = true
                    motion.moved(0f, -1f)
                } else {
                    motion.bumped(0f, -1f)
                }
                // the tabs and the row go round at their ends (Trung, 13 Dec 2026: "Most menus should be a rail")
                Nav.LEFT, Nav.RIGHT -> {
                    val to = if (tabs.size > 1) (tabAt + (if (k == Nav.LEFT) -1 else 1) + tabs.size) % tabs.size else -1
                    if (to in tabs.indices) {
                        tabAt = to
                        at = 0
                        first = 0
                        gridFirst = 0
                        if (titles[to] == null) wanted++
                        motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                    } else {
                        motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                    }
                }
                Nav.DOWN, Nav.OK -> if (shown.isNotEmpty()) {
                    onTabs = false
                    motion.moved(0f, 1f)
                }
                Nav.BACK -> close()
                else -> Unit
            }
            return true
        }
        if (grid) return gridKey(k)
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                // round the ends once the whole list is in (a page still to come: Right at the end waits for it)
                val to = if (tabAt in ended && shown.size > 1) (at + way + shown.size) % shown.size else at + way
                if (to in shown.indices) {
                    at = to
                    turnWay = way
                    first = when {
                        to < first -> to
                        to > first + full - 1 -> (to - full + 1).coerceAtLeast(0)
                        else -> first
                    }
                    if (to >= shown.size - AHEAD) wanted++
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.UP, Nav.BACK -> {
                onTabs = true
                motion.moved(0f, -1f)
            }
            Nav.OK -> shown.getOrNull(at)?.let(openTitle)
            else -> Unit
        }
        return true
    }

    /** Spread out on or off: the same title keeps the focus; the choice is kept for this page. */
    private fun spread(on: Boolean) {
        grid = on
        keepSpread(viewKey(), on)
        val row = at / across
        gridFirst = (row - 1).coerceAtLeast(0).coerceAtMost(row)
        first = (at - full + 1).coerceAtLeast(0).coerceAtMost(at)
    }

    /** Keys in Spread out: Left and Right along a row (not past its ends), Up and Down a row, Up from the top to the tabs. */
    private fun gridKey(k: Nav): Boolean {
        val n = shown.size
        val col = at % across
        when (k) {
            Nav.LEFT -> if (col > 0) go(at - 1, -1f, 0f).also { turnWay = -1 } else motion.bumped(-1f, 0f)
            Nav.RIGHT -> if (col < across - 1 && at + 1 < n) go(at + 1, 1f, 0f).also { turnWay = 1 } else {
                if (tabAt !in ended) wanted++
                motion.bumped(1f, 0f)
            }
            Nav.UP -> if (at >= across) go(at - across, 0f, -1f) else {
                onTabs = true
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> when {
                at + across < n -> go(at + across, 0f, 1f)
                // the last row is short: its last title
                (at / across + 1) * across < n -> go(n - 1, 0f, 1f)
                else -> {
                    if (tabAt !in ended) wanted++
                    motion.bumped(0f, 1f)
                }
            }
            Nav.BACK -> {
                onTabs = true
                motion.moved(0f, -1f)
            }
            Nav.OK -> shown.getOrNull(at)?.let(openTitle)
            else -> Unit
        }
        return true
    }

    private fun go(to: Int, dx: Float, dy: Float) {
        at = to
        val row = to / across
        // two rows in sight: the grid moves a row when the focus would leave them
        gridFirst = when {
            row < gridFirst -> row
            row > gridFirst + 1 -> row - 1
            else -> gridFirst
        }
        first = (to - full + 1).coerceAtLeast(0).coerceAtMost(to)
        if (to >= shown.size - GRID_AHEAD) wanted++
        motion.moved(dx, dy)
    }

    /** The page as it stands, to come back to after a page opened from it. */
    class Kept internal constructor(
        val tile: Title?, val line: String, val empty: String, val tabs: List<FolderTab>, val tabAt: Int, val onTabs: Boolean,
        val titles: Map<Int, List<Title>>, val pages: Map<Int, Int>, val ended: Set<Int>, val at: Int, val first: Int,
        val grid: Boolean = false, val gridFirst: Int = 0,
    )

    fun keep() = Kept(tile, line, empty, tabs, tabAt, onTabs, titles.toMap(), pages.toMap(), ended.toSet(), at, first, grid, gridFirst)

    fun restore(k: Kept) {
        tile = k.tile
        line = k.line
        empty = k.empty
        tabs = k.tabs
        tabAt = k.tabAt
        onTabs = k.onTabs
        titles.clear()
        titles.putAll(k.titles)
        pages.clear()
        pages.putAll(k.pages)
        ended.clear()
        ended.addAll(k.ended)
        at = k.at
        first = k.first
        grid = k.grid
        gridFirst = k.gridFirst
        onView = false
        served = wanted
    }

    private val peopleTab: Boolean get() = tabs.getOrNull(tabAt)?.people == true

    /** Titles to a row in Spread out, and wholly on the screen in the single row, for the open tab. */
    val across: Int get() = if (peopleTab) PEOPLE_ACROSS else ACROSS
    private val full: Int get() = if (peopleTab) PEOPLE_FULL else FULL

    companion object {
        /** More titles are asked for this many cards before the row's end, or the grid's (windows.RowsWindow.AHEAD). */
        const val AHEAD = 16
        const val GRID_AHEAD = 27

        /** Logos looked up round the focus (windows.RowsWindow LOGO_BEHIND, LOGO_AHEAD). */
        const val LOGO_BEHIND = 4
        const val LOGO_AHEAD = 16

        /** Posters wholly on the screen (nine, Home's, 186 px apart from 110 px); people (eight, 230 px apart). */
        const val FULL = 9
        const val PEOPLE_FULL = 8

        /** Spread out: nine posters to a row, eight people (windows.GRID_PER_ROW, GRID_PEOPLE_PER_ROW, 0.99.116). */
        const val ACROSS = 9
        const val PEOPLE_ACROSS = 8
    }
}
