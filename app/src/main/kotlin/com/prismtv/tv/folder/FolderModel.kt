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
) {
    var tile by mutableStateOf<Title?>(null)
        private set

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

    /** A search's results: its titles open the whole page at once (the add-on's FULL_PAGE), no card stage. */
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
            to > first + FULL - 1 -> (to - FULL + 1).coerceAtLeast(0)
            else -> first
        }
        if (to >= shown.size - 6) wanted++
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
        titles.clear()
        pages.clear()
        ended.clear()
        at = 0
        first = 0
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

    fun onKey(k: Nav): Boolean {
        if (onTabs) {
            when (k) {
                // the tabs and the row go round at their ends (Trung, 13 Dec 2026: "Most menus should be a rail")
                Nav.LEFT, Nav.RIGHT -> {
                    val to = if (tabs.size > 1) (tabAt + (if (k == Nav.LEFT) -1 else 1) + tabs.size) % tabs.size else -1
                    if (to in tabs.indices) {
                        tabAt = to
                        at = 0
                        first = 0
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
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                // round the ends once the whole list is in (a page still to come: Right at the end waits for it)
                val to = if (tabAt in ended && shown.size > 1) (at + way + shown.size) % shown.size else at + way
                if (to in shown.indices) {
                    at = to
                    first = when {
                        to < first -> to
                        to > first + FULL - 1 -> (to - FULL + 1).coerceAtLeast(0)
                        else -> first
                    }
                    if (to >= shown.size - 6) wanted++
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

    /** The page as it stands, to come back to after a page opened from it. */
    class Kept internal constructor(
        val tile: Title?, val line: String, val empty: String, val tabs: List<FolderTab>, val tabAt: Int, val onTabs: Boolean,
        val titles: Map<Int, List<Title>>, val pages: Map<Int, Int>, val ended: Set<Int>, val at: Int, val first: Int,
    )

    fun keep() = Kept(tile, line, empty, tabs, tabAt, onTabs, titles.toMap(), pages.toMap(), ended.toSet(), at, first)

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
        served = wanted
    }

    private companion object {
        /** Posters wholly on the screen (eight, 226 px apart from 110 px). */
        const val FULL = 8
    }
}
