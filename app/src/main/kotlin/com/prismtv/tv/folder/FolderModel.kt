package com.prismtv.tv.folder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A tab of a folder's page: its name and how its titles are sorted (the add-on's Popular, Top Rated, New). */
data class FolderTab(val name: String, val sort: String?)

/**
 * A genre's, a streaming service's or a collection's page (the add-on's folder(): "tabs over one row of posters,
 * more as you scroll"). The tabs on top, Down to the posters, more loaded as the focus nears the end; the picture
 * and words are the focused title's, as on Home. OK on a poster opens its page; Back from the posters goes to the
 * tabs, from the tabs out.
 */
class FolderModel(
    private val motion: FocusMotion,
    private val feed: () -> Feed,
    private val openTitle: (Title) -> Unit,
    private val close: () -> Unit,
) {
    var tile by mutableStateOf<Title?>(null)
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

    val focused: Title? get() = shown.getOrNull(if (onTabs) 0 else at)

    fun open(t: Title) {
        tile = t
        tabs = if (t.folder?.target == "collection") listOf(FolderTab("All", null))
        else listOf(FolderTab("Popular", null), FolderTab("Top Rated", "top"), FolderTab("New", "new"))
        tabAt = 0
        onTabs = true
        titles.clear()
        pages.clear()
        ended.clear()
        at = 0
        first = 0
        wanted++
    }

    /** The next page of the tab on show, unless it has ended. */
    suspend fun more() {
        val f = tile?.folder ?: return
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
                Nav.LEFT, Nav.RIGHT -> {
                    val to = tabAt + if (k == Nav.LEFT) -1 else 1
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
                val to = at + way
                if (to in shown.indices) {
                    at = to
                    first = when {
                        to < first -> to
                        to > first + FULL - 1 -> to - FULL + 1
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

    private companion object {
        /** Posters wholly on the screen. */
        const val FULL = 9
    }
}
