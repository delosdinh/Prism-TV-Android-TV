package com.prismtv.tv

import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.HubFeed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.home.HomeArea
import com.prismtv.tv.home.HomeModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelTest {
    private val store = SettingsStore(MemoryBackend())
    private val said = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private var cc = 0
    private var source: Feed = SampleFeed
    private val model = HomeModel(
        store, FocusMotion(), openSettings = {}, back = { cc++ }, capsule = { cc++ }, say = { said += it },
        feed = { source }, openTitle = { opened += it.title },
    )

    private fun keys(vararg k: Nav) = k.forEach { model.onKey(it) }

    private fun load() = runBlocking { model.load(model.shownHub) }

    @Test
    fun downGoesFromTheBarToTheSpotlightThenTheRowsOneAtATime() {
        load()
        keys(Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        val spot = model.spotTitle
        assertEquals(spot, model.focused)
        keys(Nav.DOWN)
        assertEquals(HomeArea.ROWS, model.area)
        assertEquals(0, model.rowAt)
        assertEquals(model.rows[0].titles[0], model.focused)
        // the backdrop follows the focused card
        assertEquals(model.rows[0].titles[0].fanart, model.backdrop)
        keys(Nav.DOWN, Nav.DOWN)
        assertEquals(2, model.rowAt)
        keys(Nav.UP, Nav.UP, Nav.UP)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        keys(Nav.DOWN, Nav.BACK)
        assertEquals(HomeArea.BAR, model.area)
        keys(Nav.BACK)
        assertEquals(1, cc)
    }

    @Test
    fun aRowScrollsOnlyWhenTheFocusWouldLeaveTheScreenAndRemembersItsPlace() {
        load()
        keys(Nav.DOWN, Nav.DOWN)
        // Watch Now's rows are wide cards: five on the screen
        repeat(6) { keys(Nav.RIGHT) }
        assertEquals(6, model.cardAt(0))
        assertEquals(2, model.firstAt(0))
        repeat(3) { keys(Nav.LEFT) }
        assertEquals(3, model.cardAt(0))
        assertEquals(2, model.firstAt(0))
        keys(Nav.LEFT, Nav.LEFT)
        assertEquals(1, model.firstAt(0))
        keys(Nav.DOWN, Nav.UP)
        assertEquals(1, model.cardAt(0))
        keys(Nav.OK)
        assertEquals(listOf(model.rows[0].titles[1].title), opened)
    }

    @Test
    fun leftOnPlayAndRightOnMoreInfoTurnTheSpotlightRoundItsEnds() {
        load()
        keys(Nav.DOWN)
        val n = model.spotlight.size
        keys(Nav.LEFT)
        assertEquals(n - 1, model.spotAt)
        assertEquals(-1, model.turnWay)
        keys(Nav.RIGHT, Nav.RIGHT)
        assertEquals(0, model.spotAt)
        assertEquals(1, model.turnWay)
        keys(Nav.OK)
        assertEquals(listOf(model.spotlight[0].title), opened)
    }

    @Test
    fun eachTabShowsItsHubAndSearchKeepsTheOneBefore() {
        keys(Nav.RIGHT)
        assertEquals("movies", model.shownHub)
        assertNull(model.loaded)
        load()
        assertEquals(SampleFeed.title(3).title, model.spotTitle?.title)
        repeat(model.hubs.size - 1) { keys(Nav.RIGHT) }
        assertEquals(HomeArea.CAPSULE, model.area)
        // the bar is a rail: Right on the capsule goes round to the first tab, Left there back to the capsule
        keys(Nav.RIGHT)
        assertEquals(HomeArea.BAR, model.area)
        assertEquals(0, model.barAt)
        keys(Nav.LEFT)
        assertEquals(HomeArea.CAPSULE, model.area)
        keys(Nav.LEFT)
        assertEquals(HomeModel.SEARCH, model.hubs[model.barAt].id)
        assertTrue(model.shownHub != HomeModel.SEARCH)
    }

    @Test
    fun downFromSearchOrTheClockLightsTheOpenHubsTab() {
        // box test of preview 509 (2 Jan 2027): the bar lit Search over the hub's rows, and Back went to Search
        repeat(model.hubs.size - 1) { keys(Nav.RIGHT) }
        assertEquals(HomeModel.SEARCH, model.hubs[model.barAt].id)
        // the hub before Search shows, its titles loaded
        load()
        val open = model.shownHub
        keys(Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        assertEquals(open, model.hubs[model.barAt].id)
        keys(Nav.BACK)
        assertEquals(HomeArea.BAR, model.area)
        assertEquals(open, model.hubs[model.barAt].id)
        // the same from the clock past Search
        repeat(model.hubs.size - model.barAt) { keys(Nav.RIGHT) }
        assertEquals(HomeArea.CAPSULE, model.area)
        keys(Nav.DOWN)
        assertEquals(open, model.hubs[model.barAt].id)
    }

    @Test
    fun aTitleWithNoPictureLetsThePictureBeforeItGo() {
        // box test of preview 509: a channel with no picture kept the show's picture before it
        val bare = SampleFeed.title(1).copy(fanart = "", landscape = "")
        source = object : Feed by SampleFeed {
            override suspend fun hub(id: String) = SampleFeed.hub(id).let { f -> f.copy(spotlight = emptyList(), rows = listOf(f.rows[0].copy(titles = listOf(f.rows[0].titles[0], bare)))) }
        }
        load()
        keys(Nav.DOWN)
        assertTrue(model.backdrop!!.isNotEmpty())
        keys(Nav.RIGHT)
        assertNull(model.backdrop)
    }

    @Test
    fun theMenuTabHoldsThePagesKeptInItAndItsHubsShowAsTheirRowsTakeTheFocus() {
        val pages = mutableListOf<String>()
        val m = HomeModel(store, FocusMotion(), openSettings = {}, back = {}, capsule = {}, say = {}, openPage = { id -> (id in setOf("upcoming", "iptv", "music")).also { if (it) pages += id } })
        // his bar: Watch Now, Movies, TV Shows, Discover, Music, then the menu tab (Upcoming, Servers, IPTV, Photos) and Search
        assertEquals(listOf("watch", "movies", "tv", "discover", "music", HomeModel.MORE, HomeModel.SEARCH), m.hubs.map { it.id })
        assertEquals("Prism", m.hubs[5].title)
        assertEquals(listOf("upcoming", "servers", "iptv", "photos"), m.menuHubs.map { it.id })
        // a page's tab leaves the hub on show; the menu tab shows its drop-down as it takes the focus
        repeat(3) { m.onKey(Nav.RIGHT) }
        assertEquals("discover", m.shownHub)
        m.onKey(Nav.RIGHT)
        assertEquals("discover", m.shownHub)
        assertFalse(m.menuOpen)
        m.onKey(Nav.RIGHT)
        assertTrue(m.menuOpen)
        assertEquals(-1, m.menuAt)
        // Down goes in; Servers shows as its row takes the focus (Upcoming, a page, does not)
        m.onKey(Nav.DOWN)
        assertEquals(0, m.menuAt)
        assertEquals("discover", m.shownHub)
        m.onKey(Nav.DOWN)
        assertEquals("servers", m.shownHub)
        assertTrue(m.menuHubOpen)
        // OK goes into its rows; Up comes back to the tab with the menu shut, so Down goes to the rows again
        runBlocking { m.load(m.shownHub) }
        m.onKey(Nav.OK)
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        m.onKey(Nav.UP)
        assertEquals(HomeArea.BAR, m.area)
        assertEquals(HomeModel.MORE, m.hubs[m.barAt].id)
        assertFalse(m.menuOpen)
        m.onKey(Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        // OK on the tab opens it again; a page opens on OK; Back in the menu shuts it
        m.onKey(Nav.UP)
        m.onKey(Nav.OK)
        assertEquals(0, m.menuAt)
        m.onKey(Nav.OK)
        assertEquals(listOf("upcoming"), pages)
        m.onKey(Nav.OK)
        m.onKey(Nav.BACK)
        assertEquals(-1, m.menuAt)
        assertFalse(m.menuOpen)
        // Up from the first row and Left go back to the tab; its name is the person's
        m.onKey(Nav.OK)
        m.onKey(Nav.UP)
        assertEquals(-1, m.menuAt)
        assertTrue(m.menuOpen)
        store["more_name"] = "Extras"
        assertEquals("Extras", m.hubs[m.barAt].title)
        // with nothing kept in it the tab is not there
        listOf("upcoming", "servers", "iptv", "photos").forEach { store["more_$it"] = "false" }
        assertFalse(m.hubs.any { it.id == HomeModel.MORE })
    }

    @Test
    fun theSideMenuHoldsSearchTheHubsAndTheMenuTabAndTucksAwayBesideTheContent() {
        store["nav_position"] = "side"
        val went = mutableListOf<String>()
        val m = HomeModel(
            store, FocusMotion(), openSettings = {}, back = { went += "power" }, up = { went += "profile" },
            capsule = { went += "capsule" }, say = {}, feed = { source }, openTitle = {},
            openSearch = { went += "search" }, openPage = { id -> (id in setOf("upcoming", "music")).also { if (it) went += id } },
        )
        runBlocking { m.load(m.shownHub) }
        // Search first, then Watch Now, the bar's pages and the menu tab; Home opens on the content, the menu tucked away
        assertEquals(listOf(HomeModel.SEARCH, "watch", "movies", "tv", "discover", "music", HomeModel.MORE), m.sideItems.map { it.id })
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        // Back goes to the menu on the open hub's row; Down shows the next hub; Right goes to its content
        m.onKey(Nav.BACK)
        assertEquals(HomeArea.BAR, m.area)
        assertEquals("watch", m.sideItems[m.sideAt].id)
        m.onKey(Nav.DOWN)
        assertEquals("movies", m.shownHub)
        runBlocking { m.load(m.shownHub) }
        m.onKey(Nav.RIGHT)
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        // Up from the top of the content: the Control Centre on the profile; Back on the menu: on Power
        m.onKey(Nav.UP)
        assertEquals(listOf("profile"), went)
        m.onKey(Nav.BACK)
        assertEquals("movies", m.sideItems[m.sideAt].id)
        m.onKey(Nav.BACK)
        assertEquals(listOf("profile", "power"), went)
        // Back in the Control Centre comes back to the content, not the menu
        m.afterControlCentre()
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        // Left on a row's first card goes to the menu (a row goes round only at its other end)
        m.onKey(Nav.DOWN)
        assertEquals(HomeArea.ROWS, m.area)
        m.onKey(Nav.LEFT)
        assertEquals(HomeArea.BAR, m.area)
        // the menu tab's row shows its fly-out; Right goes in, Servers shows as its row takes the focus
        repeat(4) { m.onKey(Nav.DOWN) }
        assertEquals(HomeModel.MORE, m.sideItems[m.sideAt].id)
        assertTrue(m.menuOpen)
        m.onKey(Nav.RIGHT)
        assertEquals(0, m.menuAt)
        m.onKey(Nav.UP)
        assertEquals(0, m.menuAt)
        m.onKey(Nav.DOWN)
        assertEquals("servers", m.shownHub)
        // Right in the fly-out goes on to Servers' content; Back comes back to the menu tab's row, the fly-out shut
        runBlocking { m.load(m.shownHub) }
        m.onKey(Nav.RIGHT)
        assertTrue(m.area != HomeArea.BAR)
        m.onKey(Nav.BACK)
        assertEquals(HomeModel.MORE, m.sideItems[m.sideAt].id)
        assertFalse(m.menuOpen)
        // OK on a page's row opens it; at the top Search opens on OK and Up goes no further
        m.onKey(Nav.UP)
        m.onKey(Nav.OK)
        assertEquals("music", went.last())
        repeat(6) { m.onKey(Nav.UP) }
        assertEquals(0, m.sideAt)
        m.onKey(Nav.OK)
        assertEquals("search", went.last())
        assertFalse("capsule" in went)
    }

    @Test
    fun withoutAKeyTheSpotlightShowsTheMadeUpTitlesAndTheRowsStayEmpty() {
        source = object : Feed {
            override suspend fun hub(id: String) = HubFeed(emptyList(), emptyList())
            override val trouble = TmdbTrouble.NO_KEY
        }
        load()
        assertEquals(SampleFeed.spotlight, model.spotlight)
        assertTrue(model.rows.isEmpty())
        keys(Nav.DOWN, Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        // a refused key: nothing made up, Home says why
        source = object : Feed {
            override suspend fun hub(id: String) = HubFeed(emptyList(), emptyList())
            override val trouble = TmdbTrouble.KEY_REFUSED
        }
        model.reload()
        load()
        assertTrue(model.spotlight.isEmpty())
        assertNull(model.focused)
        assertEquals(TmdbTrouble.KEY_REFUSED, model.trouble)
    }

    @Test
    fun watchedFilmsAreFadedOrLeftOutOfTheRowsAndCardTitlesFollowTheSetting() {
        var seen = emptySet<Int>()
        val m = HomeModel(
            store, FocusMotion(), openSettings = {}, back = {}, capsule = {}, say = {}, feed = { source }, openTitle = {},
            watchedFilms = { seen },
        )
        runBlocking { m.load(m.shownHub) }
        val films = m.rows.flatMap { it.titles }.filter { it.kind == Kind.MOVIE && it.tmdb != 0 }
        assertTrue(films.isNotEmpty())
        val film = films.first()
        seen = setOf(film.tmdb)
        // Normal: as they are
        assertFalse(m.rows.flatMap { it.titles }.any { it.seen })
        store["watched_display"] = "faded"
        m.reload(); runBlocking { m.load(m.shownHub) }
        val faded = m.rows.flatMap { it.titles }.filter { it.tmdb == film.tmdb && it.kind == Kind.MOVIE }
        assertTrue(faded.isNotEmpty() && faded.all { it.seen })
        assertTrue(m.rows.flatMap { it.titles }.filter { it.seen }.all { it.tmdb == film.tmdb })
        store["watched_display"] = "hidden"
        m.reload(); runBlocking { m.load(m.shownHub) }
        assertFalse(m.rows.flatMap { it.titles }.any { it.tmdb == film.tmdb && it.kind == Kind.MOVIE })
        // card titles and the banner's plot
        assertEquals("below", m.cardTitles)
        store["card_titles"] = "none"; store["hide_plot"] = "true"
        m.settingsChanged()
        assertEquals("none", m.cardTitles)
        assertTrue(m.hidePlot)
    }

    @Test
    fun viewAllEndsATmdbRowTheHeroGoesQuietAndThePictureStays() {
        keys(Nav.RIGHT)
        assertEquals("movies", model.shownHub)
        load()
        val r = model.rows.indexOfFirst { com.prismtv.core.browse.Rows.isViewAll(it.titles.lastOrNull()) }
        assertTrue("a sample row ends in View All", r >= 0)
        assertTrue(model.rows.none { it.spec.id.startsWith("continue_") && com.prismtv.core.browse.Rows.isViewAll(it.titles.lastOrNull()) })
        keys(Nav.DOWN, Nav.DOWN)
        repeat(r) { keys(Nav.DOWN) }
        val row = model.rows[r].titles
        repeat(row.size - 1) { keys(Nav.RIGHT) }
        assertTrue(com.prismtv.core.browse.Rows.isViewAll(model.focused))
        // the picture stays the card's before it
        assertEquals(row[row.size - 2].fanart, model.backdrop)
        keys(Nav.OK)
        assertEquals(listOf("View All"), opened)
    }

    @Test
    fun aCutSynopsisTakesTheFocusAboveTheButtonsAndOpensInFull() {
        val full = mutableListOf<String>()
        val m = HomeModel(store, FocusMotion(), openSettings = {}, back = {}, capsule = {}, say = {}, feed = { source }, fullText = { full += it.title })
        runBlocking { m.load(m.shownHub) }
        m.onKey(Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        // not cut: Up goes to the bar
        m.cut(false)
        m.onKey(Nav.UP)
        assertEquals(HomeArea.BAR, m.area)
        // cut ("… MORE"): Up from the buttons is the synopsis; OK shows it all; Down back to the buttons
        m.onKey(Nav.DOWN)
        m.cut(true)
        m.onKey(Nav.UP)
        assertTrue(m.plotFocused)
        assertEquals(HomeArea.SPOTLIGHT, m.area)
        m.onKey(Nav.OK)
        assertEquals(listOf(m.spotTitle!!.title), full)
        m.onKey(Nav.DOWN)
        assertFalse(m.plotFocused)
        assertEquals(0, m.buttonAt)
        // Up from the synopsis: the bar
        m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertEquals(HomeArea.BAR, m.area)
        assertFalse(m.plotFocused)
    }

    @Test
    fun homeLayoutAndRowGuideFollowTheirSettings() {
        model.settingsChanged()
        assertFalse(model.moreRows)
        assertFalse(model.rowGuide)
        store[com.prismtv.core.settings.AndroidCatalogue.HOME_LAYOUT] = com.prismtv.core.settings.AndroidCatalogue.HOME_MORE_ROWS
        store[com.prismtv.core.settings.AndroidCatalogue.ROW_GUIDE] = "true"
        model.settingsChanged()
        assertTrue(model.moreRows)
        assertTrue(model.rowGuide)
    }

    @Test
    fun peekAndHideTheBarFollowTheLayoutInUse() {
        val c = com.prismtv.core.settings.AndroidCatalogue
        model.settingsChanged()
        // Spotlight's bar has always stayed in the rows; More rows' has always gone
        assertFalse(model.peek)
        assertFalse(model.barHides)
        store[c.HOME_LAYOUT] = c.HOME_MORE_ROWS
        model.settingsChanged()
        assertTrue(model.barHides)
        // Peek starts with its bar kept; each layout keeps its own switch
        store[c.HOME_LAYOUT] = c.HOME_PEEK
        model.settingsChanged()
        assertTrue(model.peek)
        assertFalse(model.moreRows)
        assertFalse(model.barHides)
        store[c.barHideId(c.HOME_PEEK)] = "true"
        model.settingsChanged()
        assertTrue(model.barHides)
        store[c.HOME_LAYOUT] = c.HOME_ROWS_ONLY
        model.settingsChanged()
        assertFalse(model.peek)
        assertFalse(model.barHides)
        store[c.barHideId(c.HOME_MORE_ROWS)] = "false"
        store[c.HOME_LAYOUT] = c.HOME_MORE_ROWS
        model.settingsChanged()
        assertFalse(model.barHides)
    }

    @Test
    fun rowsOnlyHasNoSpotlightDownGoesStraightToTheRowsAndThePictureIsTheRowsCard() {
        store[com.prismtv.core.settings.AndroidCatalogue.HOME_LAYOUT] = com.prismtv.core.settings.AndroidCatalogue.HOME_ROWS_ONLY
        model.settingsChanged()
        load()
        assertTrue(model.rowsOnly)
        assertFalse(model.moreRows)
        assertFalse(model.rowsDark)
        assertTrue(model.spotlight.isEmpty())
        // on the bar, the page is about the first row's card (its picture, blurred, behind the rows)
        assertEquals(model.rows[0].titles[0], model.focused)
        keys(Nav.DOWN)
        assertEquals(HomeArea.ROWS, model.area)
        keys(Nav.RIGHT)
        assertEquals(model.rows[0].titles[1], model.focused)
        assertEquals(model.rows[0].titles[1].fanart, model.backdrop)
        // Up from the first row: the bar (no Spotlight on the way)
        keys(Nav.UP)
        assertEquals(HomeArea.BAR, model.area)
        store[com.prismtv.core.settings.AndroidCatalogue.ROWS_BACKGROUND] = com.prismtv.core.settings.AndroidCatalogue.ROWS_BG_DARK
        model.settingsChanged()
        assertTrue(model.rowsDark)
    }

    @Test
    fun rowsOnlysHeadingWordsAreTheCardsNameYearLengthAndRating() {
        val t = com.prismtv.core.browse.Title(Kind.MOVIE, 438631, "Dune", year = 2021, runtime = 155, rating = 7.83)
        assertEquals("Dune  ·  2021  ·  2h 35m  ·  ★ 7.8", com.prismtv.tv.home.RowStack.facts(t))
        assertEquals("Short  ·  45m", com.prismtv.tv.home.RowStack.facts(t.copy(title = "Short", year = null, runtime = 45, rating = 0.0)))
        assertEquals("Two  ·  2h", com.prismtv.tv.home.RowStack.facts(t.copy(title = "Two", year = null, runtime = 120, rating = 0.0)))
    }

    @Test
    fun theRowGuideCountsMovesFromRowToRowAndIntoTheRowsOnly() {
        load()
        keys(Nav.DOWN)
        assertEquals(0, model.rowMoves)          // the Spotlight is not a row
        keys(Nav.DOWN)
        assertEquals(1, model.rowMoves)          // into the rows
        keys(Nav.RIGHT, Nav.LEFT)
        assertEquals(1, model.rowMoves)          // along a row
        keys(Nav.DOWN, Nav.UP)
        assertEquals(3, model.rowMoves)
        repeat(model.rows.size) { keys(Nav.DOWN) }
        assertEquals(model.rows.size - 1, model.rowAt)
        assertEquals(3 + model.rows.size, model.rowMoves)   // a bump at the last row shows the guide too
    }

    @Test
    fun rowsOnlyLooksUpALengthOnceForACardWhoseRowBroughtNone() {
        var asked = 0
        val m = HomeModel(
            store, FocusMotion(), openSettings = {}, back = {}, capsule = {}, say = {},
            feed = {
                object : Feed {
                    override suspend fun hub(id: String) = HubFeed(emptyList(), emptyList())
                    override suspend fun details(t: com.prismtv.core.browse.Title) = t.copy(runtime = 155).also { asked++ }
                }
            },
        )
        val film = com.prismtv.core.browse.Title(Kind.MOVIE, 438631, "Dune", year = 2021)
        assertEquals(0, m.withLength(film).runtime)
        runBlocking { m.lookUpLength(film) }
        runBlocking { m.lookUpLength(film) }
        assertEquals(155, m.withLength(film).runtime)
        assertEquals(1, asked)
        assertEquals("Dune  ·  2021  ·  2h 35m", com.prismtv.tv.home.RowStack.facts(m.withLength(film)))
        // a card that came with its length: nothing asked
        runBlocking { m.lookUpLength(film.copy(tmdb = 1, runtime = 90)) }
        assertEquals(1, asked)
    }
}
