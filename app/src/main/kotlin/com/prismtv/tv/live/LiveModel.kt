package com.prismtv.tv.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.live.Cell
import com.prismtv.core.live.Channel
import com.prismtv.core.live.SeriesCategory
import com.prismtv.core.live.SeriesEpisode
import com.prismtv.core.live.SeriesEpisodes
import com.prismtv.core.live.SeriesShow
import com.prismtv.core.live.Channels
import com.prismtv.core.live.Guide
import com.prismtv.core.live.LiveGrid
import com.prismtv.core.live.LiveTv
import com.prismtv.core.live.Programme
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.core.keyboard.Matching
import com.prismtv.tv.keyboard.PreviewCard
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.menu.PopRow

/** What the Live TV page shows: every channel of every source, and what the guides say is on them. */
class LiveData(val channels: List<Channel>, val guide: Guide)

/** A category: its name, how many channels it has (-1: not counted), and the source it comes from ("" for none). */
data class LiveCategory(val name: String, val count: Int, val source: String = "")

/** A line of the Series page's list: a series (its year and genres) or an episode (its number, code and date). */
data class SeriesRow(val title: String, val line: String, val thumb: String, val number: String = "")

/**
 * The guide's Series page (the rail's Series button; the add-on's guide._series): what it reads from your add-ons
 * (network; kept copies first), and what OK on a series or an episode does.
 */
interface LiveSeries {
    suspend fun categories(): List<SeriesCategory>
    suspend fun shows(cat: SeriesCategory): List<SeriesShow>
    suspend fun episodes(show: SeriesShow): SeriesEpisodes

    /** A series with an IMDb or TMDb id: its own title page; [otherwise] when TMDb doesn't know it. */
    fun openTitle(show: SeriesShow, otherwise: () -> Unit)

    fun play(show: SeriesShow, episode: SeriesEpisode)
}

/**
 * The lines beside the small screen: the focused channel's programme on now (the red live dot), or the programme
 * of the grid in focus when that is a later one; what follows it, or the channel's own description.
 */
data class LivePanel(
    val logo: String,
    val art: String,
    val live: Boolean,
    val meta: String,
    val title: String,
    val sub: String,
    /** When it runs (seconds), null when no guide knows. */
    val runs: Programme?,
    /** How far it is (0..1), for the one on now. */
    val progress: Float?,
    val after: List<Programme>,
    val description: String,
)

/**
 * The Live TV page (the add-on's guide.GuideWindow, the skin's prismtv-guide.xml): the rail (Home, Search,
 * Channels, No guide, Recently watched, Add sources), the categories in a glass sidebar, the focused channel's
 * picture and programme, and the channel list under the time ruler with each channel's programmes as blocks.
 *
 * With the grid, Left and Right walk the focused row's programmes (the time picked is the same for every row, so
 * Up and Down keep it); past the last one in view the grid itself moves on, past the end of the guide What's On
 * opens. While a channel of the grid has the focus the categories fold away and the grid takes their room. OK plays
 * the channel; a long press adds it to the favourites or takes it out, or opens What's On.
 */
class LiveModel(
    private val motion: FocusMotion,
    /** Every channel of every source (network; kept copies first). Null when nothing could be read. */
    private val loadChannels: suspend () -> List<Channel>?,
    /** What the guides say is on (network; kept copies first), read once the channels are shown. */
    private val loadGuide: suspend () -> Guide?,
    /** What the last read of your add-ons found, in words (said under "No live channels yet"). */
    private val why: () -> String = { "" },
    private val setting: (String) -> String,
    private val put: (String, String) -> Unit,
    /** OK on a channel: it plays, with the programme that is on now ("" for none). */
    private val play: (Channel, String) -> Unit,
    private val menu: (List<PopRow>, String) -> Unit,
    private val type: (TextAsk) -> Unit,
    private val say: (String) -> Unit,
    private val addSources: () -> Unit,
    private val close: () -> Unit,
    /** The rail's Sports button: the Sport page (scores, and the sport channels of your guide). */
    private val sport: () -> Unit = {},
    /** The rail's Series button: your add-ons' series (none: the button isn't there). */
    private val series: LiveSeries? = null,
    private val background: (suspend () -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Area { RAIL, CATS, CHANNELS, SCHEDULE }

    /** What the page lists: channels, or (the rail's Series) a category's series or a series' episodes. */
    enum class Mode { LIVE, SHOWS, EPISODES }

    enum class RailButton(val label: String) {
        HOME("Home"), SEARCH("Search"), ALL("Channels"), NOGUIDE("No guide"), RECENT("Recently watched"), SERIES("Series"), SPORT("Sports"), ADD("Add sources")
    }

    var loading by mutableStateOf(false)
        private set

    /** What the page says when there is nothing to list. */
    var empty by mutableStateOf("")
        private set

    var area by mutableStateOf(Area.CHANNELS)
        private set
    var railAt by mutableIntStateOf(0)
        private set

    /** The channels with programmes, and the rest, are each a view of the rail (only when there are both). */
    var split by mutableStateOf(false)
        private set
    var scope by mutableStateOf<String?>(null)
        private set

    var categories by mutableStateOf<List<LiveCategory>>(emptyList())
        private set

    /** "12 categories", or "With guide  ·  12 categories". */
    var categoriesLine by mutableStateOf("")
        private set
    var catAt by mutableIntStateOf(0)
        private set

    /** The categories' first row on the screen. */
    var catFirst by mutableIntStateOf(0)
        private set

    /** The category listed (-1: a search's results). */
    var open by mutableIntStateOf(-1)
        private set

    var rows by mutableStateOf<List<Channel>>(emptyList())
        private set
    var listName by mutableStateOf("")
        private set
    var listInfo by mutableStateOf("")
        private set
    var chanAt by mutableIntStateOf(0)
        private set

    /** The list's first row on the screen. */
    var chanFirst by mutableIntStateOf(0)
        private set

    /** The programme grid: on when the channels listed have programmes. */
    var gridOn by mutableStateOf(false)
        private set

    /** The categories folded away, the grid the full width. */
    var wide by mutableStateOf(false)
        private set

    /** Seconds the grid's window stands after the half hour that runs. */
    var gridShift by mutableLongStateOf(0L)
        private set

    /** The time the programme in focus is picked by (seconds); null: what is on now. */
    var cursor by mutableStateOf<Long?>(null)
        private set

    /** Now, in seconds (moved on by [tick]). */
    var now by mutableLongStateOf(clock() / 1000)
        private set

    /** What's On: the channel, its programmes from the one on now, and the line in focus. */
    var sched by mutableStateOf<Channel?>(null)
        private set
    var schedRows by mutableStateOf<List<Programme>>(emptyList())
        private set
    var schedNow by mutableStateOf(false)
        private set
    var schedAt by mutableIntStateOf(0)
        private set
    var schedFirst by mutableIntStateOf(0)
        private set

    var mode by mutableStateOf(Mode.LIVE)
        private set

    /** The Series page's list: a category's series, or a series' episodes. */
    var seriesRows by mutableStateOf<List<SeriesRow>>(emptyList())
        private set

    /** The categories' heading. */
    val heading: String get() = if (mode == Mode.LIVE) "Live TV" else "Series"

    /** The list (with its heading and the panel) is shown. */
    val listShown: Boolean get() = if (mode == Mode.LIVE) rows.isNotEmpty() else listName.isNotEmpty()

    private var seriesCats: List<SeriesCategory> = emptyList()
    private var shows: List<SeriesShow> = emptyList()
    private var episodes: List<SeriesEpisode> = emptyList()
    private var showing: SeriesShow? = null
    private var showPos = 0
    private var showsName = ""
    private var showsInfo = ""
    private var seriesAsk = 0
    private var liveKeep: String? = null

    private var chans: List<Channel> = emptyList()
    var guide: Guide = Guide.NONE
        private set
    private var byId: Map<String, Channel> = emptyMap()
    private var guided: Set<String> = emptySet()
    private var scoped: List<Channel> = emptyList()
    private var inScope: Set<String> = emptySet()
    private var byGroup: Map<String, List<Channel>> = emptyMap()
    private var groups: List<String> = emptyList()
    private var asking = false
    private var shown = false

    /** A long press: the focused channel's menu. */
    val canHold: Boolean get() = mode == Mode.LIVE && area == Area.CHANNELS && rows.isNotEmpty()

    val rail: List<RailButton>
        get() = RailButton.entries.filter { (it != RailButton.NOGUIDE || split) && (it != RailButton.SERIES || series != null) }

    /** The rail's view that is open (its button on a faint disc). */
    val railTab: RailButton
        get() = when {
            mode != Mode.LIVE -> RailButton.SERIES
            groups.getOrNull(open) == RECENT_KEY -> RailButton.RECENT
            scope == UNGUIDED -> RailButton.NOGUIDE
            else -> RailButton.ALL
        }

    val width: Int get() = if (wide) LiveGrid.W_WIDE else LiveGrid.W
    val span: Long get() = LiveGrid.span(width)
    val gridStart: Long get() = LiveGrid.halfHour(now) + gridShift

    /** A channel's blocks in the grid's window as it stands. */
    fun cellsOf(ch: Channel): List<Cell> = LiveGrid.row(guide.of(ch.tvgId), gridStart, width)

    /** Where the time picked is across the grid (px). */
    val cursorX: Int get() = LiveGrid.xOf(cursor ?: now, gridStart, width)

    /** Every channel of every source (the Sport page matches games to them). */
    val channels: List<Channel> get() = chans

    /** The programme on [ch] now, and the next one. */
    fun nowNext(ch: Channel): Pair<Programme?, Programme?> = guide.nowNext(ch.tvgId, now)

    // ---- opening ---------------------------------------------------------------------------------------------

    fun open() {
        now = clock() / 1000
        sched = null
        // Live TV opens on its channels
        if (mode != Mode.LIVE) leaveSeries()
        if (!shown) {
            loading = true
            empty = ""
            area = Area.CHANNELS
        } else {
            // where it was left, with the time moved on to now
            relist()
        }
        reload()
    }

    /**
     * Read every source again (kept copies first) and show the channels, then the guides: a guide can take a while
     * the first time (some are tens of megabytes), and the channels are listed meanwhile.
     */
    fun reload() {
        if (asking) return
        asking = true
        background {
            try {
                val got = guarded { loadChannels() }
                loading = false
                if (got == null) {
                    if (!shown) showNothing(COULD_NOT)
                    return@background
                }
                if (got.isEmpty()) {
                    showNothing(why().takeIf { it.isNotBlank() }?.let { "$NO_CHANNELS\n\n$it" } ?: NO_CHANNELS)
                    return@background
                }
                val same = shown && got.map { it.id } == chans.map { it.id }
                // the guide shown so far stays while the new one is read
                if (!same) take(LiveData(got, guide))
                val g = guarded { loadGuide() } ?: return@background
                if (g.size != guide.size || !same) take(LiveData(got, g))
            } finally {
                asking = false
            }
        }
    }

    private suspend fun <T> guarded(work: suspend () -> T?): T? = try {
        work()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Made-up channels and programmes (debug pictures), shown at once. */
    fun show(data: LiveData) {
        loading = false
        take(data)
    }

    private fun take(data: LiveData) {
        if (data.channels.isEmpty()) {
            showNothing(NO_CHANNELS)
            return
        }
        val had = shown
        empty = ""
        shown = true
        index(data.channels, data.guide)
        if (had) relist() else {
            live(keep = null)
            area = if (rows.isNotEmpty()) Area.CHANNELS else Area.CATS
            wide = gridOn && area == Area.CHANNELS
        }
    }

    private fun showNothing(words: String) {
        shown = false
        chans = emptyList()
        guide = Guide.NONE
        rows = emptyList()
        categories = emptyList()
        categoriesLine = ""
        groups = emptyList()
        listName = ""
        listInfo = ""
        gridOn = false
        wide = false
        empty = words
        // the rail's Add sources has the focus: the one thing to do
        area = Area.RAIL
        railAt = rail.indexOf(RailButton.ADD)
    }

    /** Every 15 seconds while shown: the "now" line moves, the half hour rolls over. */
    fun tick() {
        now = clock() / 1000
        settle()
    }

    // ---- the channels and their categories (guide._index, _live, _fill, _show) --------------------------------

    private fun index(list: List<Channel>, g: Guide) {
        chans = list
        guide = g
        byId = list.associateBy { it.id }
        val t = clock() / 1000
        now = t
        guided = list.filter { c -> g.of(c.tvgId).any { it.stop > t } }.map { it.id }.toSet()
        split = guided.isNotEmpty() && guided.size < list.size
        // the view open stays open when the channels are read again
        scope = if (split) scope ?: GUIDED else null
        scopeIndex()
    }

    private fun scopeIndex() {
        scoped = when (scope) {
            null -> chans
            else -> chans.filter { (it.id in guided) == (scope == GUIDED) }
        }
        inScope = scoped.map { it.id }.toSet()
        byGroup = scoped.groupBy { it.group }
    }

    private fun favouriteIds() = LiveTv.ids(setting(LiveTv.FAVOURITES))
    private fun recentIds() = LiveTv.ids(setting(LiveTv.RECENT))

    private fun favourites(): List<Channel> = favouriteIds().filter { it in inScope }.mapNotNull { byId[it] }
    private fun recent(everywhere: Boolean = false): List<Channel> =
        recentIds().filter { if (everywhere) it in byId else it in inScope }.mapNotNull { byId[it] }

    private fun live(keep: String?) {
        groups = listOf("") + (if (favourites().isNotEmpty()) listOf(FAV_KEY) else emptyList()) +
            (if (recent().isNotEmpty()) listOf(RECENT_KEY) else emptyList()) + Channels.groups(scoped)
        categories = groups.map { g ->
            when (g) {
                RECENT_KEY -> LiveCategory("Recently Watched", recent().size)
                FAV_KEY -> LiveCategory("Favourites", favourites().size)
                "" -> LiveCategory("All Channels", scoped.size)
                else -> splitGroup(g).let { (name, source) -> LiveCategory(name, byGroup[g]?.size ?: 0, source) }
            }
        }
        val n = (groups.size - 1).coerceAtLeast(0)
        val cats = "$n categor${if (n == 1) "y" else "ies"}"
        categoriesLine = when (scope) {
            null -> cats
            GUIDED -> "With guide  ·  $cats"
            else -> "No guide  ·  $cats"
        }
        // Favourites, else Recently Watched, else the first category, when there is one (the add-on's)
        val start = if (keep != null) groups.indexOf(keep).coerceAtLeast(0) else if (groups.size > 1) 1 else 0
        catAt = start
        catScroll()
        open = -1
        fill(start)
    }

    private fun catScroll() {
        if (catAt < catFirst) catFirst = catAt
        if (catAt > catFirst + CAT_ROWS - 1) catFirst = catAt - CAT_ROWS + 1
        catFirst = catFirst.coerceIn(0, (categories.size - CAT_ROWS).coerceAtLeast(0))
    }

    private fun fill(index: Int) {
        if (index == open) return
        open = index
        when (val key = groups.getOrElse(index) { "" }) {
            RECENT_KEY -> showRows(recent(), "Recently Watched")
            FAV_KEY -> showRows(favourites(), "Favourites")
            "" -> showRows(scoped, "All Channels")
            else -> splitGroup(key).let { (name, source) -> showRows(byGroup[key].orEmpty(), name, source) }
        }
    }

    private fun showRows(list: List<Channel>, name: String, source: String = "") {
        rows = list
        chanAt = 0
        chanFirst = 0
        listName = name
        listInfo = "${list.size} channel${if (list.size == 1) "" else "s"}" + if (source.isNotEmpty()) "  ·  $source" else ""
        gridShift = 0
        now = clock() / 1000
        val start = LiveGrid.halfHour(now)
        gridOn = list.any { LiveGrid.cells(guide.of(it.tvgId), start, LiveGrid.span(LiveGrid.W), LiveGrid.W, most = 1).isNotEmpty() }
        wide = gridOn && area == Area.CHANNELS
        cursor = null
    }

    /** The categories and the list again (a favourite changed, a channel was watched), staying where it was. */
    private fun relist() {
        if (!shown || mode != Mode.LIVE) return
        val key = groups.getOrNull(open)
        val pos = chanAt
        val first = chanFirst
        val was = if (area == Area.SCHEDULE) Area.CHANNELS else area
        live(keep = key ?: "")
        if (key != null && groups.getOrNull(open) == key) {
            chanAt = pos.coerceAtMost((rows.size - 1).coerceAtLeast(0))
            chanFirst = first.coerceAtMost(chanAt)
            scroll()
        }
        area = if (was == Area.CHANNELS && rows.isEmpty()) Area.CATS else was
        wide = gridOn && area == Area.CHANNELS
    }

    /** After the player: Recently Watched has the channel first. */
    fun returned() {
        sched = null
        now = clock() / 1000
        relist()
    }

    private fun setScope(s: String?, keep: String) {
        scope = s
        scopeIndex()
        live(keep)
    }

    // ---- keys ----------------------------------------------------------------------------------------------------

    fun onKey(k: Nav): Boolean {
        when (area) {
            Area.RAIL -> railKey(k)
            Area.CATS -> if (mode == Mode.LIVE) catsKey(k) else seriesCatsKey(k)
            Area.CHANNELS -> if (mode == Mode.LIVE) channelsKey(k) else seriesListKey(k)
            Area.SCHEDULE -> schedKey(k)
        }
        return true
    }

    private fun focusOn(a: Area) {
        area = a
        if (a != Area.SCHEDULE) wide = gridOn && a == Area.CHANNELS
    }

    private fun railKey(k: Nav) {
        val buttons = rail
        when (k) {
            Nav.UP, Nav.DOWN -> {
                // the rail goes round at its ends (Trung, 13 Dec 2026: "Most menus should be a rail")
                val way = if (k == Nav.UP) -1 else 1
                railAt = (railAt + way + buttons.size) % buttons.size
                motion.moved(0f, way.toFloat())
                // its views open as the focus reaches them (the YouTube page's rail does the same)
                buttons[railAt].takeIf { shown && it in TABS }?.let { openTab(it, focus = false) }
            }
            Nav.RIGHT -> if (shown) {
                focusOn(Area.CATS)
                motion.moved(1f, 0f)
            } else {
                motion.bumped(1f, 0f)
            }
            Nav.LEFT -> motion.bumped(-1f, 0f)
            Nav.OK -> press(buttons[railAt.coerceIn(0, buttons.size - 1)])
            Nav.BACK -> close()
            else -> Unit
        }
    }

    private fun press(b: RailButton) {
        when (b) {
            RailButton.HOME -> close()
            RailButton.SEARCH -> if (mode != Mode.LIVE) searchSeries() else if (shown) search() else say(NO_CHANNELS)
            RailButton.ADD -> addSources()
            RailButton.SPORT -> sport()
            RailButton.SERIES -> if (shown) openSeries(focus = true)
            else -> if (shown) openTab(b, focus = true)
        }
    }

    private fun openTab(b: RailButton, focus: Boolean) {
        if (b == RailButton.SERIES) {
            openSeries(focus)
            return
        }
        if (b == RailButton.NOGUIDE && !split) return
        // the channels again, on the view asked for
        if (mode != Mode.LIVE) toLive(focusList = false)
        val want = if (b == RailButton.RECENT) RECENT_KEY else ""
        var other: String? = null
        if (split && (b == RailButton.ALL || b == RailButton.NOGUIDE)) {
            val s = if (b == RailButton.NOGUIDE) UNGUIDED else GUIDED
            other = s.takeIf { it != scope }
        } else if (split && b == RailButton.RECENT && want !in groups && recent(everywhere = true).isNotEmpty()) {
            // what was watched is all on the other side
            other = if (scope == GUIDED) UNGUIDED else GUIDED
        }
        if (other != null) {
            setScope(other, want)
            if (focus && rows.isNotEmpty()) focusOn(Area.CHANNELS)
            return
        }
        if (b == RailButton.RECENT && want !in groups) {
            if (focus) say("No channels watched yet")
            return
        }
        val index = groups.indexOf(want).coerceAtLeast(0)
        open = -1
        catAt = index
        catScroll()
        fill(index)
        if (focus && rows.isNotEmpty()) focusOn(Area.CHANNELS)
    }

    private fun catsKey(k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (groups.size > 1) {
                    catAt = (catAt + way + groups.size) % groups.size
                    catScroll()
                    fill(catAt)
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.RIGHT, Nav.OK -> {
                fill(catAt)
                if (rows.isNotEmpty()) {
                    focusOn(Area.CHANNELS)
                    motion.moved(1f, 0f)
                } else {
                    motion.bumped(1f, 0f)
                }
            }
            Nav.LEFT -> {
                focusOn(Area.RAIL)
                railAt = 0
                motion.moved(-1f, 0f)
            }
            Nav.BACK -> close()
            else -> Unit
        }
    }

    private fun channelsKey(k: Nav) {
        val ch = rows.getOrNull(chanAt)
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (rows.size > 1) {
                    chanAt = (chanAt + way + rows.size) % rows.size
                    scroll()
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.RIGHT -> {
                // no grid, or past the row's last programme: what is on the channel for the hours the guide covers
                if (!(gridOn && cellStep(1)) && !schedule()) motion.bumped(1f, 0f)
            }
            Nav.LEFT -> {
                if (!(gridOn && cellStep(-1))) {
                    focusOn(Area.CATS)
                    motion.moved(-1f, 0f)
                }
            }
            Nav.OK -> ch?.let(::playChannel)
            Nav.MENU -> ch?.let(::favouriteMenu)
            Nav.BACK -> if (timelineMoved) {
                // the timeline goes back to now and the focus to the categories (Trung, Kodi: "navigating back
                // should bring you back to the categories")
                gridTo(gridStart - gridShift, null)
                focusOn(Area.CATS)
            } else {
                close()
            }
            else -> Unit
        }
    }

    private fun scroll() {
        if (chanAt < chanFirst) chanFirst = chanAt
        if (chanAt > chanFirst + LiveGrid.ROWS - 1) chanFirst = chanAt - LiveGrid.ROWS + 1
    }

    private fun schedKey(k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (schedRows.size > 1) {
                    schedAt = (schedAt + way + schedRows.size) % schedRows.size
                    if (schedAt < schedFirst) schedFirst = schedAt
                    if (schedAt > schedFirst + SCHED_ROWS - 1) schedFirst = schedAt - SCHED_ROWS + 1
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.OK -> sched?.let(::playChannel)
            Nav.BACK, Nav.LEFT -> {
                sched = null
                area = Area.CHANNELS
            }
            else -> Unit
        }
    }

    // ---- the programme in focus (guide._cell_step, _grid_turn, _grid_to) ------------------------------------------

    private val timelineMoved: Boolean get() = gridOn && (gridShift != 0L || cursor != null)

    /** The grid's rules after a move or a tick: a time picked that the window passed is dropped. */
    private fun settle() {
        val start = gridStart
        val c = cursor
        if (c != null && (c < start || c >= start + span)) cursor = null
        if (gridShift != 0L && cursor == null) cursor = start + 1
    }

    /** Right (1) / Left (-1) on a channel with the grid: false at the row's end (Right then opens What's On). */
    private fun cellStep(way: Int): Boolean {
        val ch = rows.getOrNull(chanAt) ?: return false
        val cells = cellsOf(ch)
        val k = LiveGrid.cellAt(cells, cursorX)
        if (k + way !in cells.indices) return gridTurn(way, ch, cells, k)
        val next = cells[k + way]
        next.prog?.let { e ->
            // a programme the grid's edge cuts off is shown from its beginning: the timeline scrolls to its half hour
            val start = gridStart
            val base = start - gridShift
            val to = maxOf(base, LiveGrid.halfHour(e.start))
            if ((way > 0 && e.stop > start + span && to > start) || (way < 0 && e.start < start && to < start)) return gridTo(to, e)
        }
        cursor = gridStart + ((next.x + 2) / width.toDouble() * span).toLong()
        motion.moved(way.toFloat(), 0f)
        return true
    }

    /** Right past the last programme in view, Left before the first: true when the grid's window moved. */
    private fun gridTurn(way: Int, ch: Channel, cells: List<Cell>, k: Int): Boolean {
        if (way < 0 && gridShift == 0L) return false
        val entries = guide.of(ch.tvgId).sortedWith(compareBy({ it.start }, { it.stop }))
        val here = cells.getOrNull(k)?.prog
        val start = gridStart
        val base = start - gridShift
        val wanted = when {
            way > 0 -> {
                val after = here?.stop ?: (start + span)
                entries.filter { it.start >= after - 1 }
            }
            here != null && here.start < start -> listOf(here)
            else -> {
                val before = here?.start ?: start
                entries.reversed().filter { it.stop <= before + 1 }
            }
        }
        for (e in wanted) {
            val to = maxOf(base, LiveGrid.halfHour(e.start))
            if ((to - start) * way <= 0) continue
            if (LiveGrid.cells(entries, to, span, width).none { it.prog == e }) continue
            return gridTo(to, e)
        }
        if (way > 0) return false
        return gridTo(base, null)
    }

    private fun gridTo(to: Long, e: Programme?): Boolean {
        val way = if (to >= gridStart) 1f else -1f
        val base = gridStart - gridShift
        gridShift = to - base
        cursor = if (e != null) maxOf(e.start, to) + 1 else null
        settle()
        motion.moved(way, 0f)
        return true
    }

    /** The programme in focus on the focused row when it is not the one on now. */
    private fun picked(): Programme? {
        if (!gridOn) return null
        val ch = rows.getOrNull(chanAt) ?: return null
        val cells = cellsOf(ch)
        val e = cells.getOrNull(LiveGrid.cellAt(cells, cursorX))?.prog ?: return null
        return if (e.start <= now && now < e.stop) null else e
    }

    /** The lines beside the small screen for the focused channel. */
    val panel: LivePanel?
        get() {
            if (mode != Mode.LIVE) return seriesPanel()
            val ch = rows.getOrNull(chanAt) ?: return null
            val art = ch.art.takeIf { it.isNotEmpty() && it != ch.logo }.orEmpty()
            val group = splitGroup(ch.group).first
            picked()?.let { e ->
                return LivePanel(
                    ch.logo, art, live = false, meta = listOf(ch.name, group).filter { it.isNotEmpty() }.joinToString("  ·  "),
                    title = e.title.ifEmpty { "Programme" }, sub = e.line, runs = e, progress = null,
                    after = guide.of(ch.tvgId).filter { it.start >= e.stop }.sortedBy { it.start }.take(LATER), description = "",
                )
            }
            val (current, _) = nowNext(ch)
            val named = current != null && current.title.isNotEmpty()
            return LivePanel(
                ch.logo, art, live = true,
                meta = listOf(if (named) ch.name else "Live", group).filter { it.isNotEmpty() }.joinToString("  ·  "),
                title = if (named) current!!.title else ch.name, sub = current?.line.orEmpty(), runs = current,
                progress = current?.let { ((now - it.start).toFloat() / maxOf(1L, it.stop - it.start)).coerceIn(0f, 1f) },
                after = guide.later(ch.tvgId, now + 1, LATER), description = ch.description,
            )
        }

    // ---- What's On, favourites, search, playing ----------------------------------------------------------------

    /** What is on the focused channel for the hours the guide covers: false when the guide has nothing. */
    private fun schedule(): Boolean {
        val ch = rows.getOrNull(chanAt) ?: return false
        val (current, _) = nowNext(ch)
        val entries = listOfNotNull(current) + guide.later(ch.tvgId, now + 1, SCHEDULE_MOST)
        if (entries.isEmpty()) return false
        sched = ch
        schedRows = entries
        schedNow = current != null
        schedAt = 0
        schedFirst = 0
        area = Area.SCHEDULE
        motion.moved(1f, 0f)
        return true
    }

    private fun favouriteMenu(ch: Channel) {
        val isOne = ch.id in favouriteIds()
        val options = ArrayList<PopRow>()
        options += PopRow.of(if (isOne) "Remove from Favourites" else "Add to Favourites") {
            put(LiveTv.FAVOURITES, LiveTv.toggled(favouriteIds(), ch.id).joinToString(","))
            relist()
        }
        if (guide.later(ch.tvgId, now + 1, 1).isNotEmpty()) options += PopRow.of("What’s On") { schedule() }
        menu(options, ch.name)
    }

    /**
     * Search channels: words in any order, the last half typed, accents and case not counting ("bbc on" finds BBC One
     * HD; Matching), the best matches first. The channels found show beside the keys as typed, with what is on now
     * (Trung, 21 Dec 2026: "make sure the regular search and IPTV search is also smart"); OK on one plays it.
     */
    private fun search() {
        type(TextAsk(
            "Search channels", doneLabel = "Search",
            preview = { q -> Matching.best(q, chans) { it.name }.map(::channelCard) },
            recent = com.prismtv.core.keyboard.RecentSearches.LIVE_CHANNELS,
            pick = { card, text ->
                showFound(text)
                (card.item as? Channel)?.let(::playChannel)
            },
        ) { typed -> showFound(typed) })
    }

    /** The channels matching [typed] in the list (the search's results), or a word that none does. */
    private fun showFound(typed: String) {
        val text = typed.trim()
        if (text.isEmpty()) return
        val found = Matching.best(text, chans) { it.name }
        if (found.isEmpty()) {
            say("No channels match “$text”")
            return
        }
        open = -1
        showRows(found, "Search", "“$text”")
        focusOn(Area.CHANNELS)
    }

    private fun channelCard(ch: Channel): PreviewCard =
        PreviewCard(ch.name, nowNext(ch).first?.title.orEmpty().ifEmpty { ch.group }, ch.logo, fit = true, item = ch)

    private fun playChannel(ch: Channel) {
        play(ch, nowNext(ch).first?.title.orEmpty())
    }

    /**
     * A channel that had something to play: first in Recently Watched (iptv.remember). Only once its streams are found:
     * a channel with nothing to play went into the list on his boxes (21 Dec 2026).
     */
    fun remember(ch: Channel) {
        put(LiveTv.RECENT, LiveTv.remembered(recentIds(), ch.id).joinToString(","))
    }

    // ---- the Series page (guide._series, _fill_shows, _open_show, _back_to_shows; iptv.play_episode) -------------

    /**
     * The rail's Series: the series catalogues of your add-ons as categories, the first one's series listed. As the
     * focus passes over the button it opens if it can (nothing said when there are none); OK goes into it.
     */
    private fun openSeries(focus: Boolean) {
        val src = series ?: return
        if (mode != Mode.LIVE) {
            if (focus) focusOn(Area.CATS)
            return
        }
        val ask = ++seriesAsk
        background {
            val cats = guarded { src.categories() }.orEmpty()
            if (ask != seriesAsk || mode != Mode.LIVE) return@background
            if (cats.isEmpty()) {
                if (focus) say(NO_SERIES)
                return@background
            }
            // only while it is still wanted: OK was pressed, or the focus is still on the button
            if (!focus && !(area == Area.RAIL && rail.getOrNull(railAt) == RailButton.SERIES)) return@background
            liveKeep = groups.getOrNull(open) ?: ""
            mode = Mode.SHOWS
            seriesCats = cats
            val multi = cats.map { it.addon }.distinct().size > 1
            categories = cats.map { LiveCategory(it.label, -1, if (multi) it.addonName else "") }
            val n = cats.size
            categoriesLine = "$n categor${if (n == 1) "y" else "ies"}"
            gridOn = false
            wide = false
            cursor = null
            catAt = 0
            catFirst = 0
            open = -1
            fillShows(0)
            if (focus) focusOn(Area.CATS)
        }
    }

    private fun fillShows(index: Int) {
        val src = series ?: return
        val cat = seriesCats.getOrNull(index) ?: return
        if (mode == Mode.SHOWS && open == index) return
        mode = Mode.SHOWS
        showing = null
        open = index
        listName = cat.label
        listInfo = "Finding series…"
        shows = emptyList()
        seriesRows = emptyList()
        chanAt = 0
        chanFirst = 0
        val ask = ++seriesAsk
        background {
            val found = guarded { src.shows(cat) }.orEmpty()
            if (ask != seriesAsk || mode != Mode.SHOWS || open != index) return@background
            showShows(found, cat.label, "${found.size} series" + if (cat.addonName.isNotEmpty()) "  ·  ${cat.addonName}" else "")
        }
    }

    private fun showRow(s: SeriesShow) = SeriesRow(s.name, s.line.ifEmpty { s.description.lineSequence().firstOrNull().orEmpty().take(90) }, s.poster.ifEmpty { s.logo })

    private fun showShows(found: List<SeriesShow>, name: String, info: String) {
        shows = found
        showsName = name
        showsInfo = info
        seriesRows = found.map(::showRow)
        listName = name
        listInfo = info
        chanAt = 0
        chanFirst = 0
        // an empty list can't hold the focus
        if (found.isEmpty() && area == Area.CHANNELS) focusOn(Area.CATS)
    }

    /** OK on a series: a series TMDb knows opens its own title page; the others list their episodes here. */
    private fun openShow(pos: Int) {
        val src = series ?: return
        val show = shows.getOrNull(pos) ?: return
        if (show.standard) src.openTitle(show) { listEpisodes(show, pos) } else listEpisodes(show, pos)
    }

    private fun listEpisodes(show: SeriesShow, pos: Int) {
        val src = series ?: return
        val ask = ++seriesAsk
        background {
            val data = guarded { src.episodes(show) } ?: SeriesEpisodes(emptyList())
            if (ask != seriesAsk || mode != Mode.SHOWS) return@background
            if (data.episodes.isEmpty()) {
                say("No episodes for ${show.name.ifEmpty { "this series" }}")
                return@background
            }
            val full = show.copy(description = show.description.ifEmpty { data.description }, art = show.art.ifEmpty { data.art })
            shows = shows.map { if (it.id == show.id) full else it }
            showing = full
            showPos = pos
            episodes = data.episodes
            mode = Mode.EPISODES
            seriesRows = data.episodes.map { e ->
                SeriesRow(e.title, listOf(e.code, e.released).filter { it.isNotEmpty() }.joinToString("  ·  "), e.thumb.ifEmpty { full.poster }, "${e.episode}")
            }
            val seasons = data.episodes.map { it.season }.distinct().size
            listName = full.name
            listInfo = "${data.episodes.size} episodes" + if (seasons > 1) "  ·  $seasons seasons" else ""
            chanAt = 0
            chanFirst = 0
            focusOn(Area.CHANNELS)
        }
    }

    private fun backToShows() {
        seriesAsk++
        mode = Mode.SHOWS
        showing = null
        episodes = emptyList()
        seriesRows = shows.map(::showRow)
        listName = showsName
        listInfo = showsInfo
        chanAt = showPos.coerceIn(0, (shows.size - 1).coerceAtLeast(0))
        chanFirst = 0
        scroll()
        focusOn(if (shows.isNotEmpty()) Area.CHANNELS else Area.CATS)
    }

    /** The Series page's state put away (the channels' own come back with [live] or [relist]). */
    private fun leaveSeries() {
        seriesAsk++
        mode = Mode.LIVE
        seriesRows = emptyList()
        shows = emptyList()
        episodes = emptyList()
        showing = null
        seriesCats = emptyList()
        open = groups.indexOf(liveKeep ?: "")
    }

    /** Back to the channels, on the category open before (the add-on's _live). */
    private fun toLive(focusList: Boolean) {
        leaveSeries()
        if (!shown) return
        live(keep = liveKeep ?: "")
        if (focusList) focusOn(if (rows.isNotEmpty()) Area.CHANNELS else Area.CATS)
    }

    private fun seriesCatsKey(k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (seriesCats.size > 1) {
                    catAt = (catAt + way + seriesCats.size) % seriesCats.size
                    catScroll()
                    fillShows(catAt)
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.RIGHT, Nav.OK -> {
                if (mode == Mode.EPISODES && open != catAt) fillShows(catAt)
                if (seriesRows.isNotEmpty()) {
                    focusOn(Area.CHANNELS)
                    motion.moved(1f, 0f)
                } else {
                    motion.bumped(1f, 0f)
                }
            }
            Nav.LEFT -> {
                focusOn(Area.RAIL)
                railAt = rail.indexOf(RailButton.SERIES).coerceAtLeast(0)
                motion.moved(-1f, 0f)
            }
            Nav.BACK -> if (mode == Mode.EPISODES) backToShows() else toLive(focusList = true)
            else -> Unit
        }
    }

    private fun seriesListKey(k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                val n = seriesRows.size
                if (n > 1) {
                    chanAt = (chanAt + way + n) % n
                    scroll()
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.LEFT -> {
                focusOn(Area.CATS)
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> motion.bumped(1f, 0f)
            Nav.OK -> when (mode) {
                Mode.SHOWS -> openShow(chanAt)
                Mode.EPISODES -> {
                    val show = showing
                    val e = episodes.getOrNull(chanAt)
                    if (show != null && e != null) series?.play(show, e)
                }
                Mode.LIVE -> Unit
            }
            Nav.BACK -> if (mode == Mode.EPISODES) backToShows() else toLive(focusList = true)
            else -> Unit
        }
    }

    /** The lines beside the small screen for the series or the episode in focus. */
    private fun seriesPanel(): LivePanel? {
        if (mode == Mode.EPISODES) {
            val s = showing ?: return null
            val e = episodes.getOrNull(chanAt) ?: return null
            return LivePanel(
                s.logo, e.thumb.ifEmpty { s.art.ifEmpty { s.poster } }, live = false, meta = "${e.code}  ·  ${e.title}", title = s.name,
                sub = "", runs = null, progress = null, after = emptyList(), description = e.plot.ifEmpty { s.description },
            )
        }
        val s = shows.getOrNull(chanAt) ?: return null
        return LivePanel(
            s.logo, s.art.ifEmpty { s.poster }, live = false,
            meta = listOf("Series", s.year, s.genres.joinToString(", ")).filter { it.isNotEmpty() }.joinToString("  ·  "),
            title = s.name, sub = "", runs = null, progress = null, after = emptyList(), description = s.description,
        )
    }

    /** Search on the Series page: the series of the category open whose names hold the words. */
    private fun searchSeries() {
        val among = shows
        type(TextAsk(
            "Search series", doneLabel = "Search",
            preview = { q -> Matching.best(q, among) { it.name }.map { PreviewCard(it.name, it.year, it.poster.ifEmpty { it.art }, item = it) } },
            recent = com.prismtv.core.keyboard.RecentSearches.LIVE_SERIES,
            pick = { card, _ ->
                val show = card.item as? SeriesShow
                val pos = shows.indexOfFirst { it.id == show?.id }
                if (show != null && pos >= 0 && mode == Mode.SHOWS) openShow(pos)
            },
        ) { typed ->
            val text = typed.trim()
            if (text.isEmpty()) return@TextAsk
            val found = Matching.best(text, shows) { it.name }
            if (found.isEmpty()) {
                say("No series match “${typed.trim()}” here")
                return@TextAsk
            }
            seriesAsk++
            mode = Mode.SHOWS
            showing = null
            open = -1
            showShows(found, "Search", "“${typed.trim()}”")
            focusOn(Area.CHANNELS)
        })
    }

    companion object {
        const val GUIDED = "guide"
        const val UNGUIDED = "noguide"
        const val RECENT_KEY = "\u0000recent"
        const val FAV_KEY = "\u0000fav"

        /** Programmes after the one in the panel; lines in What's On at most. */
        const val LATER = 3
        const val SCHEDULE_MOST = 40

        /** Rows on the screen: categories (830 px of 58), What's On (820 px of 82). */
        const val CAT_ROWS = 14
        const val SCHED_ROWS = 10

        private val TABS = setOf(RailButton.ALL, RailButton.NOGUIDE, RailButton.RECENT, RailButton.SERIES)

        const val NO_CHANNELS = "No live channels yet. Add an IPTV playlist, an Xtream login or an add-on with live TV: Add sources, on the left."
        const val COULD_NOT = "Your live TV sources didn’t answer. Try again in a moment."
        const val NO_SERIES = "None of your add-ons has TV series for this page"

        /** "Sports · My add-on" is the category Sports from the source My add-on. */
        fun splitGroup(group: String): Pair<String, String> {
            val parts = group.split(" · ")
            return if (parts.size > 1) parts.dropLast(1).joinToString(" · ") to parts.last() else group to ""
        }
    }
}
