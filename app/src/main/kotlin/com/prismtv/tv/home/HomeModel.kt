package com.prismtv.tv.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.BarOrder
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.HubFeed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Rows
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.prismtv.core.diag.Busy

/** A page on the hub bar. */
data class Hub(val id: String, val title: String)

/** Where focus is on Home. */
enum class HomeArea { BAR, CAPSULE, SPOTLIGHT, ROWS }

/**
 * Home: the hub bar, the right capsule, the Spotlight and each hub's rows (the Kodi skin's Home). Keys as the skin
 * has them: Left and Right along the bar (each tab shows its hub at once), Right past Search to the right capsule,
 * Down to the Spotlight's buttons and Down again to the rows, one row at a time; Left on Play and Right on More Info
 * turn the Spotlight. Back on a row or on the Spotlight goes to the bar; Back on the bar (or OK on the right capsule)
 * opens Prism TV's own Control Centre (Trung, 9 Dec 2026: "it should open within the app"). Menu opens Settings.
 */
class HomeModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    private val openSettings: () -> Unit,
    /** Back on the bar. */
    private val back: () -> Unit,
    /** Beside the side menu, Up from the top of the content: the Control Centre on the profile (the skin's 9241). */
    private val up: () -> Unit = back,
    /** OK on the right capsule. */
    private val capsule: () -> Unit,
    private val say: (String) -> Unit,
    /** Where the titles come from (TMDb with the profile's key, or the made-up ones). */
    private val feed: () -> Feed = { SampleFeed },
    /** OK on a card or More Info: the title's page. */
    private val openTitle: (Title) -> Unit = { say("Title pages come next.") },
    /** OK on Search. */
    private val openSearch: () -> Unit = { say("Search comes next.") },
    /** OK (or Down) on a tab that is a page, not rows (Upcoming): opens it and answers true. */
    private val openPage: (String) -> Boolean = { false },
    /**
     * Play (or OK on a card of Continue Watching or an episode, as the add-on's cards do): plays it, from where it
     * was stopped. False when it can't be played from here (the title's page opens instead).
     */
    private val playCard: (Title) -> Boolean = { false },
    /** Spotlight's Play: as Play on the title's page (Resume where it was stopped; a show's next episode). */
    private val playSpot: (Title) -> Unit = { openTitle(it) },
    /** The TMDb ids of the films watched (for Watched movies: Faded or Hidden); empty with no watch source. */
    private val watchedFilms: () -> Set<Int> = { emptySet() },
    /** A hub this profile's restrictions take away (left off the bar). */
    private val hubHidden: (String) -> Boolean = { false },
    /** OK on the Spotlight's cut synopsis: all of it (the add-on's fulltext). */
    private val fullText: (Title) -> Unit = {},
) {
    /** The Spotlight's synopsis was cut to its three lines ("… MORE"): it can take the focus (the skin's 8110). */
    var plotCut by mutableStateOf(false)
        private set

    private var onPlot by mutableStateOf(false)

    /** The cut synopsis has the focus (Up from the Spotlight's buttons). */
    val plotFocused: Boolean get() = area == HomeArea.SPOTLIGHT && onPlot && plotCut && !hidePlot

    /** What the synopsis on show turned out to be (drawn three lines at most). */
    fun cut(on: Boolean) {
        plotCut = on
        if (!on) onPlot = false
    }

    /** Settings › Home › Card titles: below (the default), on (the picture) or none. */
    var cardTitles by mutableStateOf("below")
        private set

    /** Settings › Home › Spoilers › Hide plot summaries: Home's synopsis left out. */
    var hidePlot by mutableStateOf(false)
        private set

    /** Bar labels (the skin's pt_nav_icons / pt_nav_notext): "text", "icons" or "both". */
    var navStyle by mutableStateOf("text")
        private set

    /**
     * Settings › Home › Home layout: More rows (the title's words at the top while the rows have the focus, two or three
     * rows under them) instead of Spotlight's one row at a time.
     */
    var moreRows by mutableStateOf(false)
        private set

    /**
     * Settings › Home › Home layout: Rows only (the hub bar stays, the rows fill the screen under it, no Spotlight and
     * no title's words; the focused title's name and facts by its row's name). [rowsDark]: plain dark behind them.
     */
    var rowsOnly by mutableStateOf(false)
        private set
    var rowsDark by mutableStateOf(false)
        private set

    /**
     * Settings › Home › Home layout: Peek (Spotlight's page above the rows; in the rows the title's words at the top
     * left, the focused row under them and the next one peeking in at the foot).
     */
    var peek by mutableStateOf(false)
        private set

    /** Settings › Home › Hide the bar in the rows, as the layout in use keeps it: the bar slides away in the rows. */
    var barHides by mutableStateOf(false)
        private set

    /** Settings › Home › Row guide: the hub's rows listed at the right edge while the focus moves up and down them. */
    var rowGuide by mutableStateOf(false)
        private set

    /** Counts the moves from row to row, and into the rows: the row guide shows for a while after each. */
    var rowMoves by mutableIntStateOf(0)
        private set

    /** Settings changed: how Home's cards and words show follows (the rows themselves reload by the feed's stamp). */
    fun settingsChanged() {
        cardTitles = store["card_titles"].ifEmpty { "below" }
        hidePlot = store["hide_plot"] == "true"
        navStyle = store["nav_style"].ifEmpty { "text" }
        moreRows = store[AndroidCatalogue.HOME_LAYOUT] == AndroidCatalogue.HOME_MORE_ROWS
        rowsOnly = store[AndroidCatalogue.HOME_LAYOUT] == AndroidCatalogue.HOME_ROWS_ONLY
        peek = store[AndroidCatalogue.HOME_LAYOUT] == AndroidCatalogue.HOME_PEEK
        barHides = store.bool(AndroidCatalogue.barHideId(store[AndroidCatalogue.HOME_LAYOUT]))
        rowsDark = store[AndroidCatalogue.ROWS_BACKGROUND] == AndroidCatalogue.ROWS_BG_DARK
        rowGuide = store.bool(AndroidCatalogue.ROW_GUIDE)
    }

    /**
     * Watched movies (the add-on's _apply_watched_style): Faded dims and ticks a watched film's card, Hidden leaves
     * it out of the rows (a row left empty goes); Normal and no watch source leave the rows as they are.
     */
    private fun styled(f: HubFeed): HubFeed {
        val style = store["watched_display"].ifEmpty { "normal" }
        if (style == "normal") return f
        val seen = runCatching { watchedFilms() }.getOrDefault(emptySet())
        if (seen.isEmpty()) return f
        fun watched(t: Title) = t.kind == Kind.MOVIE && t.tmdb in seen
        val rows = f.rows.map { r ->
            r.copy(titles = if (style == "hidden") r.titles.filterNot(::watched) else r.titles.map { if (watched(it)) it.copy(seen = true) else it })
        }.filter { it.titles.isNotEmpty() }
        return f.copy(rows = rows)
    }

    /** The pages switched on in Settings › Home › Hubs and pages, in Edit the Bar's order (not those taken away). */
    private fun pagesOn(): List<String> = BarOrder.read(store[BarOrder.ID]).filter { store.bool(BarOrder.onId(it)) && !hubHidden(it) }

    private fun inMenu(page: String) = store.bool(BarOrder.menuId(page))

    /**
     * The hub bar: Watch Now, the pages kept in the bar, the menu tab (the skin's Prism tab) while it holds a page,
     * Search.
     */
    val hubs: List<Hub>
        get() {
            val on = pagesOn()
            val tab = if (on.any(::inMenu)) listOf(Hub(MORE, menuName)) else emptyList()
            return listOf(Hub("watch", "Watch Now")) + on.filterNot(::inMenu).map { Hub(it, BarOrder.NAMES.getValue(it)) } + tab + Hub(SEARCH, "Search")
        }

    /** The menu tab's rows: the pages kept in it, in Edit the Bar's order (kodi_env.more_hubs). */
    val menuHubs: List<Hub> get() = pagesOn().filter(::inMenu).map { Hub(it, BarOrder.NAMES.getValue(it)) }

    /** The menu tab's name: Prism, More, Extras or Explore (Settings › Home). */
    val menuName: String get() = BarOrder.moreName(store[BarOrder.MORE_NAME])

    /** The menu row in focus, or -1 (the focus is not in the menu). */
    var menuAt by mutableIntStateOf(-1)
        private set

    /**
     * Back in the menu shuts it, the focus on its tab (Down then goes to the hub's rows); it stays shut until the
     * tab loses the focus, or OK on the tab opens it again (the skin's pt.more.shut, 0.99.5).
     */
    private var menuShut by mutableStateOf(false)

    /** The menu tab's drop-down (the side menu's fly-out) shows: its tab in focus (unless shut), or the focus in it. */
    val menuOpen: Boolean
        get() = area == HomeArea.BAR && (if (side) sideItems.getOrNull(sideAt) else hubs.getOrNull(barAt))?.id == MORE && (menuAt >= 0 || !menuShut)

    /**
     * Settings › Home › Bar position: a bar across the top, or a menu down the left side (the skin's side menu,
     * 0.80.0 / 0.99.14): the bar on its side, which tucks away to the left while the content has the focus.
     */
    val side: Boolean get() = store["nav_position"] == "side"

    /** The side menu's rows: Search, Watch Now, the bar's pages, then the menu tab (the bar on its side). */
    val sideItems: List<Hub> get() = hubs.let { h -> h.filter { it.id == SEARCH } + h.filter { it.id != SEARCH } }

    private var sideAtRaw by mutableIntStateOf(1)

    /** The side menu's row in focus (or, off it, the open hub's). */
    val sideAt: Int get() = sideAtRaw.coerceIn(0, (sideItems.size - 1).coerceAtLeast(0))

    /** How many rows down the side menu's fly-out stands: beside the menu tab's row where it fits (kodi_env.side_fly_row). */
    val flyRow: Int
        get() {
            val inBar = hubs.count { it.id != "watch" && it.id != SEARCH && it.id != MORE }
            return maxOf(0, minOf(2 + inBar, 12 - menuHubs.size))
        }

    /** Home opens with the focus on the content in side mode (the skin's onload); a key on the menu ends that. */
    private var sideTouched = false

    /** The open hub is one kept in the menu tab: the tab is then the selected one. */
    val menuHubOpen: Boolean get() = menuHubs.any { it.id == shownHub }

    var area by mutableStateOf(HomeArea.BAR)
        private set

    private var barAtRaw by mutableIntStateOf(0)

    /** The focused (or, off the bar, the active) tab. */
    val barAt: Int get() = barAtRaw.coerceIn(0, hubs.size - 1)

    /** The hub whose Spotlight and rows show: the focused tab's, or the one before Search while Search is focused. */
    var shownHub by mutableStateOf("watch")
        private set

    /** Each hub's titles once loaded; [epoch] changes when they must be loaded again (a new key). */
    private val feeds = mutableStateMapOf<String, HubFeed>()

    /** [hub]'s titles as loaded here, or null (the phone app's Home reads them rather than loading them again). */
    fun keptFeed(hub: String): HubFeed? = feeds[hub]
    var epoch by mutableIntStateOf(0)
        private set

    /** What went wrong on the last look, said on Home; null when all is well. */
    var trouble by mutableStateOf<TmdbTrouble?>(null)
        private set

    /** Play (0) or More Info (1). */
    var buttonAt by mutableIntStateOf(0)
        private set

    /** The Spotlight's title on show; it turns every [TURN_MS] ms, and any move restarts the wait. */
    var spotAt by mutableIntStateOf(0)
        private set

    /** The last turn's way: 1 to the next title, -1 to the one before, 0 a change of hub or row (a cross-fade). */
    var turnWay by mutableIntStateOf(0)
        private set

    var lastMove = 0L
        private set

    /** The focused row and, per row, its focused card. */
    var rowAt by mutableIntStateOf(0)
        private set
    private val cardAts = mutableStateMapOf<String, Int>()

    /** Per row, its first card on the screen: a row scrolls only when the focus would leave it (a Kodi list). */
    private val firsts = mutableStateMapOf<String, Int>()

    /** Debug builds (CI's pictures): one picture held behind Home whatever the Spotlight shows; null: its own. */
    var pinnedPicture by mutableStateOf<Int?>(null)

    val loaded: HubFeed? get() = feeds[shownHub]

    /**
     * The other hubs with rows (in the bar or its menu tab): their Spotlights are got ready while the focus is above
     * the rows, so a change of hub shows its Spotlight at once (the add-on's spotwarm, 0.99.116).
     */
    val otherHubs: List<String>
        get() = (hubs + menuHubs).map { it.id }.distinct().filter { it != shownHub && (it == "watch" || it in HomeLayout.HUBS) }

    fun hasFeed(hub: String): Boolean = hub in feeds

    /** [hub]'s Spotlight titles, once its titles are loaded. */
    fun spotlightOf(hub: String): List<Title> = feeds[hub]?.spotlight.orEmpty()

    val rows: List<FilledRow> get() = loaded?.rows.orEmpty()

    /** The Spotlight's titles; the made-up three over the app's own pictures while there is no TMDb key; none in Rows only. */
    val spotlight: List<Title>
        get() = if (rowsOnly) emptyList() else loaded?.spotlight.orEmpty().ifEmpty { if (trouble == TmdbTrouble.NO_KEY) SampleFeed.spotlight else emptyList() }

    val spotTitle: Title? get() = spotlight.getOrNull(spotAt.coerceAtMost(spotlight.size - 1))

    fun cardAt(row: Int): Int = cardAts[rowKey(row)] ?: 0

    fun firstAt(row: Int): Int = firsts[rowKey(row)] ?: 0

    private fun rowKey(row: Int) = "$shownHub/${rows.getOrNull(row)?.spec?.uid}"

    /** The title the page is about: the focused card in the rows, else the Spotlight's (Rows only: the row's card). */
    val focused: Title?
        get() = if (area == HomeArea.ROWS || rowsOnly) rows.getOrNull(rowAt)?.titles?.getOrNull(cardAt(rowAt)) else spotTitle

    /** Rows only: lengths looked up for focused cards whose row brought none (TMDb's lists don't), by kind and id. */
    private val lengths = mutableStateMapOf<String, Int>()

    private fun lengthKey(t: Title) = "${t.kind}/${t.tmdb}"

    /** [t] with its length where one has been looked up. */
    fun withLength(t: Title): Title = if (t.runtime > 0) t else lengths[lengthKey(t)]?.let { t.copy(runtime = it) } ?: t

    /** Looks up [t]'s length once (Rows only's heading line) when its card has none: a film's or a show's episodes'. */
    suspend fun lookUpLength(t: Title) {
        if (t.runtime > 0 || t.tmdb <= 0 || t.kind == Kind.EPISODE || lengthKey(t) in lengths) return
        val found = runCatching { feed().details(t)?.runtime }.getOrNull() ?: return
        lengths[lengthKey(t)] = found
    }

    /** The cards beside the focused one in its row (a title's card stage shows their pictures at its sides). */
    fun focusedSides(): Pair<Title?, Title?> {
        if (area != HomeArea.ROWS) return null to null
        val r = rows.getOrNull(rowAt) ?: return null to null
        val i = cardAt(rowAt)
        return r.titles.getOrNull(i - 1) to r.titles.getOrNull(i + 1)
    }

    /**
     * Left / Right on a title's card stage: the row moves one card along under it (no going round: the stage has no
     * card past the row's ends). The new focused title, or null at an end.
     */
    fun slideCard(way: Int): Title? {
        if (area != HomeArea.ROWS) return null
        val row = rows.getOrNull(rowAt) ?: return null
        val to = cardAt(rowAt) + way
        if (to !in row.titles.indices) return null
        cardAts[rowKey(rowAt)] = to
        val full = FULL.getValue(row.spec.shape)
        val first = firstAt(rowAt)
        firsts[rowKey(rowAt)] = when {
            to < first -> to
            to > first + full - 1 -> (to - full + 1).coerceAtLeast(0)
            else -> first
        }
        lastMove = FocusMotion.now()
        return row.titles[to]
    }

    /**
     * Home's picture: the focused title's backdrop. "View All" at a row's end is not a title: the picture stays the
     * card's before it (the skin's hero goes quiet there). A title with no picture (a channel with no logo) is null, not
     * "": Home then lets the picture before it go (box test of preview 509: a channel kept the show's picture before it).
     */
    val backdrop: String?
        get() = pinnedPicture?.let { "local:$it" } ?: pictured?.let { it.fanart.ifEmpty { it.landscape } }?.takeIf { it.isNotEmpty() }

    /**
     * The pictures Home may show next, to load ahead (the Kodi skin's 0.99.140, his "There's a delay in the blur effect
     * of the bar when navigating from the spotlight to the rows"): in the rows the cards either side of the one in
     * focus; above them the card Down lands on. The bar's glass blurs the picture on show live, so it never keeps an
     * old one; this only lets the next picture (and its blur) come at once.
     */
    val backdropsAhead: List<String>
        get() {
            if (pinnedPicture != null) return emptyList()
            fun art(t: Title?) = t?.takeUnless { Rows.isViewAll(it) }?.let { it.fanart.ifEmpty { it.landscape } }?.takeIf { it.isNotEmpty() }
            val inRows = area == HomeArea.ROWS || rowsOnly
            val row = if (inRows) rowAt else 0
            val titles = rows.getOrNull(row)?.titles ?: return emptyList()
            val at = cardAt(row)
            return (if (inRows) listOf(titles.getOrNull(at - 1), titles.getOrNull(at + 1)) else listOf(titles.getOrNull(at)))
                .mapNotNull(::art).distinct()
        }

    private val pictured: Title?
        get() {
            val t = focused
            if (!Rows.isViewAll(t)) return t
            return rows.getOrNull(rowAt)?.titles?.getOrNull(cardAt(rowAt) - 1)
        }

    /** Nothing open and the remote left alone a while: a moment Automatic may change the colours in. */
    val quiet: Boolean get() = FocusMotion.now() - lastMove > 20_000

    /** Loads [hub]'s titles (Home asks for the hub on show, again after [epoch] changes). */
    suspend fun load(hub: String) {
        val source = feed()
        // off the main thread: TMDb's genres and logos are looked up as the titles are made
        val got = withContext(Dispatchers.IO) { Busy.run("home: load a hub") { styled(source.hub(hub)) } }
        stale -= hub
        feeds[hub] = got
        trouble = source.trouble
        if (hub == shownHub) {
            if (spotAt >= spotlight.size) spotAt = 0
            if (rowAt >= rows.size) rowAt = 0
            if (area == HomeArea.ROWS && rows.isEmpty()) area = HomeArea.BAR
            // side mode opens on the content, the menu tucked away (the skin's onload: the Spotlight, else the rows)
            if (side && !sideTouched && area == HomeArea.BAR) {
                if (spotlight.isNotEmpty()) area = HomeArea.SPOTLIGHT else if (rows.isNotEmpty()) area = HomeArea.ROWS
            }
        }
    }

    /** Hubs loaded before the last [refresh] and not again since: brought up to date when next shown ([refreshIfStale]). */
    private val stale = HashSet<String>()

    private var refreshing = false
    private var refreshAgain = false

    /**
     * What you watch changed (something was played, or an account brought news): the hub on show is loaded again in
     * place (no empty moment, the focus on the same row and card where they still are), the others when next shown.
     * Until 22 Dec 2026 every hub loaded so far was loaded again at once, each a burst of work and memory (the
     * Shield froze for a second at a time, Trung's "a bit laggy"). A refresh asked for while one runs runs once
     * after it, not alongside.
     */
    suspend fun refresh() {
        if (refreshing) {
            refreshAgain = true
            return
        }
        refreshing = true
        try {
            do {
                refreshAgain = false
                stale += feeds.keys.filter { it != shownHub }
                refreshHub(shownHub)
            } while (refreshAgain)
        } finally {
            refreshing = false
        }
    }

    /** [hub] is on show: loaded again in place if a [refresh] passed it by. */
    suspend fun refreshIfStale(hub: String) {
        if (hub in stale && hub in feeds && !refreshing) {
            stale -= hub
            refreshHub(hub)
        }
    }

    private suspend fun refreshHub(hub: String) {
        if (hub !in feeds) return
        val source = feed()
        val keepRow = if (hub == shownHub && area == HomeArea.ROWS) rows.getOrNull(rowAt)?.spec?.uid else null
        val got = try {
            withContext(Dispatchers.IO) { Busy.run("home: refresh a hub") { styled(source.hub(hub)) } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        if (hub !in feeds) return           // reloaded meanwhile (the key changed)
        feeds[hub] = got
        for (r in got.rows) {
            val key = "$hub/${r.spec.uid}"
            cardAts[key]?.let { if (it >= r.titles.size) cardAts[key] = (r.titles.size - 1).coerceAtLeast(0) }
            firsts[key]?.let { if (it >= r.titles.size) firsts[key] = 0 }
        }
        if (hub == shownHub) {
            keepRow?.let { id -> rows.indexOfFirst { it.spec.uid == id }.takeIf { it >= 0 }?.let { rowAt = it } }
            if (spotAt >= spotlight.size) spotAt = 0
            if (rowAt >= rows.size) rowAt = (rows.size - 1).coerceAtLeast(0)
            if (area == HomeArea.ROWS && rows.isEmpty()) area = HomeArea.BAR
        }
    }

    /** The key changed (or the source did): everything is loaded again. */
    fun reload() {
        feeds.clear()
        stale.clear()
        epoch++
    }

    fun onKey(k: Nav): Boolean {
        lastMove = FocusMotion.now()
        if (k == Nav.MENU) {
            openSettings()
            return true
        }
        when (area) {
            HomeArea.BAR -> if (side) sideKey(k) else bar(k)
            HomeArea.CAPSULE -> onCapsule(k)
            HomeArea.SPOTLIGHT -> spot(k)
            HomeArea.ROWS -> row(k)
        }
        return true
    }

    private fun focusTab(i: Int) {
        if (i != barAtRaw) menuShut = false
        barAtRaw = i
        menuAt = -1
        val id = hubs[i].id
        // a hub with rows shows as its tab takes the focus; a page (Music, Upcoming...) opens on OK, the menu tab
        // shows its drop-down: the rows on show stay (the skin's TOP changes only for hubs)
        if (id != SEARCH && id != MORE && (id in HomeLayout.HUBS || id == "watch")) showHub(id)
    }

    private fun showHub(id: String) {
        if (id == shownHub) return
        shownHub = id
        spotAt = 0
        rowAt = 0
        turnWay = 0
    }

    /**
     * The menu tab's drop-down (the skin's menu_drop): a hub with rows shows as its row takes the focus, and OK goes
     * into its rows; a page opens on OK. Up from the first row, Left, Right and Back go back to the tab; Back shuts it.
     */
    private fun menu(k: Nav) {
        val list = menuHubs
        if (list.isEmpty()) {
            menuAt = -1
            return
        }
        when (k) {
            Nav.UP -> if (menuAt > 0) focusMenu(menuAt - 1) else if (side) motion.bumped(0f, -1f) else {
                menuAt = -1
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> if (menuAt < list.size - 1) focusMenu(menuAt + 1) else motion.bumped(0f, 1f)
            // the side menu's fly-out: Right goes on to the open hub's content, Left back to the menu tab's row
            Nav.RIGHT -> if (side) {
                menuAt = -1
                menuShut = true
                down()
            } else {
                menuAt = -1
                motion.moved(1f, 0f)
            }
            Nav.LEFT -> {
                menuAt = -1
                motion.moved(-1f, 0f)
            }
            Nav.BACK -> {
                menuAt = -1
                menuShut = true
                motion.moved(0f, -1f)
            }
            Nav.OK -> {
                val id = list[menuAt.coerceIn(0, list.size - 1)].id
                menuAt = -1
                menuShut = true
                if (!openPage(id)) {
                    showHub(id)
                    down()
                }
            }
            else -> Unit
        }
    }

    /**
     * The side menu (the skin's group 9300): Up and Down along its rows; a hub shows as its row takes the focus, Right
     * or OK goes to its content; a page opens on OK; the menu tab's row shows its fly-out, Right or OK goes in;
     * Back opens the Control Centre.
     */
    private fun sideKey(k: Nav) {
        sideTouched = true
        if (menuAt >= 0) return menu(k)
        val items = sideItems
        val id = items.getOrNull(sideAt)?.id ?: return
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (sideAt + way in items.indices) focusSide(sideAt + way) else motion.bumped(0f, way.toFloat())
            }
            Nav.RIGHT -> if (id == MORE && !menuShut && menuHubs.isNotEmpty()) focusMenu(0) else down()
            Nav.OK -> when (id) {
                SEARCH -> openSearch()
                MORE -> {
                    menuShut = false
                    if (menuHubs.isNotEmpty()) focusMenu(0)
                }
                else -> if (!openPage(id)) down()
            }
            Nav.BACK -> back()
            Nav.LEFT -> motion.bumped(-1f, 0f)
            else -> Unit
        }
    }

    private fun focusSide(i: Int) {
        val way = if (i > sideAtRaw) 1f else -1f
        if (i != sideAtRaw) menuShut = false
        sideAtRaw = i
        menuAt = -1
        val id = sideItems[i].id
        if (id in HomeLayout.HUBS) showHub(id)
        motion.moved(0f, way)
    }

    /**
     * The Control Centre closed. Beside the side menu, Back there goes to the content, as the skin's (the Spotlight,
     * else the rows); with the bar across the top, the focus is where it was.
     */
    fun afterControlCentre() {
        if (!side || area != HomeArea.BAR) return
        menuAt = -1
        if (spotlight.isNotEmpty()) {
            area = HomeArea.SPOTLIGHT
            buttonAt = 0
        } else if (rows.isNotEmpty()) {
            area = HomeArea.ROWS
        }
    }

    /** Back to the bar (in side mode, the side menu on the open hub's row: the menu tab's when it is one of its). */
    private fun toBar() {
        area = HomeArea.BAR
        onPlot = false
        if (side) {
            val items = sideItems
            val at = items.indexOfFirst { it.id == shownHub }.takeIf { it >= 0 } ?: items.indexOfFirst { it.id == MORE && menuHubOpen }
            if (at >= 0) sideAtRaw = at
            menuAt = -1
        }
        motion.moved(if (side) -1f else 0f, if (side) 0f else -1f)
    }

    private fun focusMenu(n: Int) {
        val step = if (n > menuAt) 1f else -1f
        menuAt = n
        val id = menuHubs.getOrNull(n)?.id ?: return
        if (id in HomeLayout.HUBS) showHub(id)
        motion.moved(0f, step)
    }

    /** Down from the bar or the capsule: the Spotlight's buttons, else the rows. */
    /**
     * Off the bar, the tab lit is the open hub's (or the menu tab's, for a hub in its menu): not Search, the clock or a
     * page's tab the focus only passed over (box test of preview 509: the bar lit Search over Watch Now's rows, and
     * Back went to Search).
     */
    private fun barToShown() {
        val i = hubs.indexOfFirst { it.id == shownHub }.takeIf { it >= 0 }
            ?: hubs.indexOfFirst { it.id == MORE }.takeIf { it >= 0 && menuHubOpen } ?: return
        barAtRaw = i
    }

    private fun down() {
        barToShown()
        when {
            spotlight.isNotEmpty() -> {
                area = HomeArea.SPOTLIGHT
                buttonAt = 0
                motion.moved(0f, 1f)
            }
            rows.isNotEmpty() -> toRows(0)
            else -> motion.bumped(0f, 1f)
        }
    }

    private fun toRows(row: Int) {
        area = HomeArea.ROWS
        onPlot = false
        rowAt = row
        turnWay = 0
        rowMoves++
        motion.moved(0f, 1f)
    }

    private fun bar(k: Nav) {
        if (menuAt >= 0) return menu(k)
        val n = hubs.size
        if (hubs.getOrNull(barAt)?.id == MORE) {
            // the menu tab: Down goes in while its drop-down shows (else to the open hub), OK opens it again
            when (k) {
                Nav.DOWN -> if (!menuShut && menuHubs.isNotEmpty()) return focusMenu(0) else return down()
                Nav.OK -> {
                    menuShut = false
                    if (menuHubs.isNotEmpty()) focusMenu(0)
                    return
                }
                else -> Unit
            }
        }
        when (k) {
            // the bar is a rail (Trung, 13 Dec 2026): Left on the first tab goes round to the capsule at the far right
            Nav.LEFT -> if (barAt > 0) {
                focusTab(barAt - 1)
                motion.moved(-1f, 0f)
            } else {
                area = HomeArea.CAPSULE
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> if (barAt < n - 1) {
                focusTab(barAt + 1)
                motion.moved(1f, 0f)
            } else {
                area = HomeArea.CAPSULE
                motion.moved(1f, 0f)
            }
            Nav.DOWN -> if (!openPage(hubs[barAt].id)) down()
            Nav.OK -> if (hubs[barAt].id == SEARCH) openSearch() else if (!openPage(hubs[barAt].id)) down()
            Nav.BACK -> back()
            else -> Unit
        }
    }

    private fun onCapsule(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.BACK -> {
                area = HomeArea.BAR
                barAtRaw = hubs.size - 1
                motion.moved(-1f, 0f)
            }
            // ...and Right on the capsule round to the first tab
            Nav.RIGHT -> if (hubs.isNotEmpty()) {
                area = HomeArea.BAR
                focusTab(0)
                motion.moved(1f, 0f)
            } else {
                motion.bumped(1f, 0f)
            }
            Nav.DOWN -> down()
            Nav.OK -> capsule()
            else -> Unit
        }
    }

    /** Turns the Spotlight one title along ([way] 1 or -1), round from the last to the first. */
    private fun turnSpot(way: Int) {
        val n = spotlight.size
        if (n < 2) {
            motion.bumped(way.toFloat(), 0f)
            return
        }
        spotAt = (spotAt + way + n) % n
        turnWay = way
        motion.moved(way.toFloat(), 0f)
    }

    private fun spot(k: Nav) {
        // the cut synopsis: OK shows all of it, Down goes back to the buttons, Up and Back as from them
        if (plotFocused) {
            when (k) {
                Nav.UP -> {
                    onPlot = false
                    if (side) up() else toBar()
                }
                Nav.DOWN -> {
                    onPlot = false
                    motion.moved(0f, 1f)
                }
                Nav.OK -> spotTitle?.let(fullText)
                Nav.BACK -> toBar()
                Nav.LEFT -> motion.bumped(-1f, 0f)
                Nav.RIGHT -> motion.bumped(1f, 0f)
                else -> Unit
            }
            return
        }
        onPlot = false
        when (k) {
            Nav.LEFT -> if (buttonAt > 0) {
                buttonAt--
                motion.moved(-1f, 0f)
            } else {
                turnSpot(-1)
            }
            Nav.RIGHT -> if (buttonAt < 1) {
                buttonAt++
                motion.moved(1f, 0f)
            } else {
                turnSpot(1)
            }
            // Up: the synopsis when it was cut (the skin's 8110), else in side mode the Control Centre (9241), else the bar
            Nav.UP -> if (plotCut && !hidePlot) {
                onPlot = true
                motion.moved(0f, -1f)
            } else if (side) up() else toBar()
            Nav.BACK -> toBar()
            Nav.DOWN -> if (rows.isNotEmpty()) toRows(0) else motion.bumped(0f, 1f)
            Nav.PLAY_PAUSE -> spotTitle?.let(playSpot)
            Nav.OK -> if (buttonAt == 0) spotTitle?.let(playSpot) else spotTitle?.let(openTitle)
            else -> Unit
        }
    }

    private fun row(k: Nav) {
        val row = rows.getOrNull(rowAt) ?: return
        val at = cardAt(rowAt)
        when (k) {
            // beside the side menu, Left on a row's first card goes to the menu (the skin's onleft 9300)
            Nav.LEFT, Nav.RIGHT -> if (side && k == Nav.LEFT && at == 0) toBar() else {
                val way = if (k == Nav.LEFT) -1 else 1
                val n = row.titles.size
                if (n > 1) {
                    val to = (at + way + n) % n
                    cardAts[rowKey(rowAt)] = to
                    val full = FULL.getValue(row.spec.shape)
                    val first = firstAt(rowAt)
                    firsts[rowKey(rowAt)] = when {
                        to < first -> to
                        to > first + full - 1 -> (to - full + 1).coerceAtLeast(0)
                        else -> first
                    }
                    turnWay = way
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.UP -> when {
                rowAt > 0 -> {
                    rowAt--
                    turnWay = 0
                    rowMoves++
                    motion.moved(0f, -1f)
                }
                spotlight.isNotEmpty() -> {
                    area = HomeArea.SPOTLIGHT
                    buttonAt = 0
                    motion.moved(0f, -1f)
                }
                side -> up()
                else -> toBar()
            }
            Nav.DOWN -> if (rowAt < rows.size - 1) {
                rowAt++
                turnWay = 0
                rowMoves++
                motion.moved(0f, 1f)
            } else {
                rowMoves++
                motion.bumped(0f, 1f)
            }
            Nav.BACK -> toBar()
            Nav.OK -> row.titles.getOrNull(at)?.let { t ->
                if (!((t.progress > 0 || t.kind == Kind.EPISODE) && playCard(t))) openTitle(t)
            }
            Nav.PLAY_PAUSE -> row.titles.getOrNull(at)?.let { t -> if (!playCard(t)) openTitle(t) }
            else -> Unit
        }
    }

    /** The card in focus in the rows, for its long-press menu; null off the rows. */
    fun held(): Title? = if (area == HomeArea.ROWS) rows.getOrNull(rowAt)?.titles?.getOrNull(cardAt(rowAt)) else null

    /**
     * The Spotlight's clock: turns to the next title when [TURN_MS] have passed since the last turn or move, while the
     * focus is on the bar or the capsule. Not while it is on the Spotlight's own buttons: there Left and Right turn it,
     * and a turn on its own under the focus made OK open the next title instead of the one chosen (three times in a
     * night's test on his Shield, 21 Dec 2026).
     */
    fun turn(now: Long, since: Long): Boolean {
        if (now - maxOf(since, lastMove) < TURN_MS) return false
        if (area == HomeArea.ROWS || area == HomeArea.SPOTLIGHT || spotlight.size < 2) return false
        spotAt = (spotAt + 1) % spotlight.size
        turnWay = 1
        return true
    }

    companion object {
        const val SEARCH = "search"

        /** The menu tab at the bar's end (the skin's Prism tab, "more"). */
        const val MORE = "more"
        const val TURN_MS = 9_000L

        /** Cards wholly on the screen in a row (the skin's list: 1840 px wide from 80, the first card 30 in). */
        val FULL = mapOf(Shape.POSTER to 9, Shape.LANDSCAPE to 5, Shape.BIG to 3)
    }
}
