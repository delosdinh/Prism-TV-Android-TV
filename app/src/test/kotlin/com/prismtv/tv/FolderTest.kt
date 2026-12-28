package com.prismtv.tv

import com.prismtv.core.browse.Folder
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.SourceRows
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.folder.FolderModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTest {
    private val opened = mutableListOf<String>()
    private var closed = 0
    private val model = FolderModel(FocusMotion(), { SampleFeed }, { opened += it.title }, { closed++ })
    private val drama = Title(kind = Kind.FOLDER, title = "Drama", folder = Folder("genre", Kind.MOVIE, "18"))

    @Test
    fun tabsOverPostersMoreAsTheFocusNearsTheEnd() {
        model.open(drama)
        assertEquals(listOf("Popular", "Top Rated", "New"), model.tabs.map { it.name })
        runBlocking { model.more() }
        assertEquals(20, model.shown.size)
        assertTrue(model.onTabs)
        model.onKey(Nav.DOWN)
        assertFalse(model.onTabs)
        model.onKey(Nav.RIGHT)
        assertEquals(1, model.at)
        val before = model.wanted
        repeat(14) { model.onKey(Nav.RIGHT) }
        assertTrue("more is wanted near the end", model.wanted > before)
        assertEquals(15 - 9 + 1, model.first)
        runBlocking { model.more() }
        assertEquals(40, model.shown.size)
        model.onKey(Nav.OK)
        assertEquals(listOf(model.shown[15].title), opened)
        model.onKey(Nav.BACK)
        assertTrue(model.onTabs)
        model.onKey(Nav.RIGHT)
        assertEquals(1, model.tabAt)
        assertEquals(0, model.shown.size)
        model.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun leftAndRightSweepThePictureInAsOnHomeOtherMovesCrossFade() {
        model.open(drama)
        runBlocking { model.more() }
        model.onKey(Nav.DOWN)
        assertEquals(0, model.turnWay)
        model.onKey(Nav.RIGHT)
        assertEquals(1, model.turnWay)
        model.onKey(Nav.LEFT)
        assertEquals(-1, model.turnWay)
        model.onKey(Nav.UP)
        assertEquals(0, model.turnWay)
        model.onKey(Nav.RIGHT)                                  // another tab: its first title cross-fades in
        assertEquals(0, model.turnWay)
    }

    @Test
    fun viewAllOpensTheWholeRowHeadedByItsName() {
        model.open(com.prismtv.core.browse.Rows.viewAll("trending_movies"))
        assertEquals("Trending Movies", model.tile?.title)
        assertEquals(listOf("All"), model.tabs.map { it.name })
        runBlocking { model.more() }
        assertEquals(20, model.shown.size)
    }

    @Test
    fun aCollectionHasOneTabAndEnds() {
        model.open(Title(kind = Kind.FOLDER, title = "A collection", folder = Folder("collection", null, "1")))
        assertEquals(listOf("All"), model.tabs.map { it.name })
        runBlocking { repeat(5) { model.more() } }
        assertEquals(60, model.shown.size)
    }

    @Test
    fun aGroupsTileOpensItsCatalogueInOneTab() {
        model.open(Title(kind = Kind.FOLDER, title = "MCU Phase 1", folder = Folder(SourceRows.CATALOGUE, null, "sample0")))
        assertEquals(listOf("All"), model.tabs.map { it.name })
        runBlocking { model.more() }
        assertEquals(20, model.shown.size)
    }

    @Test
    fun aCollectionsFolderGetsItsTabsFromTheCollection() {
        val tile = Title(kind = Kind.FOLDER, title = "Networks", folder = Folder(SourceRows.FOLDER, null, "sample" + SourceRows.SEP + "f0"))
        model.open(tile)
        assertTrue(model.tabs.isEmpty())
        runBlocking { model.more() }
        assertEquals("Sample Collection", model.line)
        assertEquals(6, model.tabs.size)
        assertEquals(20, model.shown.size)
        // many tabs: Left from the first goes round to the last
        model.onKey(Nav.LEFT)
        assertEquals(5, model.tabAt)
    }

    @Test
    fun aSearchsResultsPageHasMoviesShowsAndPeopleTabs() {
        val found = runBlocking { SampleFeed.search("or") }
        model.openResults("or", found)
        assertEquals("Results for “or”", model.tile?.title)
        assertEquals(listOf("Movies", "People"), model.tabs.map { it.name })
        runBlocking { model.fill() }
        assertEquals(2, model.shown.size)
        // the first result has the focus (Trung, 28 Dec 2026), the tabs are Up
        assertFalse(model.onTabs)
        assertEquals(0, model.at)
        model.onKey(Nav.UP)
        assertTrue(model.onTabs)
        model.onKey(Nav.RIGHT)
        assertTrue(model.tabs[model.tabAt].people)
        assertEquals("Known for Northern Lights · Glass Harbour", model.focused?.meta)
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
        assertEquals(listOf("Ada North"), opened)
        model.openResults("zzz", runBlocking { SampleFeed.search("zzz") })
        assertEquals("No results. Try another title or name.", model.empty)
    }

    @Test
    fun aPersonsPageOpensOnTheirFirstTitle() {
        val found = runBlocking { SampleFeed.search("or") }
        model.open(found.people.first())
        assertTrue(model.onTabs)
        runBlocking { model.fill() }
        assertTrue(model.shown.isNotEmpty())
        assertFalse(model.onTabs)
        assertEquals(0, model.at)
    }

    @Test
    fun spreadOutLaysTheTabOutNineAcrossAndIsKeptForThePage() {
        val kept = mutableMapOf<String, Boolean>()
        val grid = FolderModel(FocusMotion(), { SampleFeed }, { opened += it.title }, { closed++ }, { kept[it] == true }, { k, on -> kept[k] = on })
        grid.open(drama)
        runBlocking { grid.more() }
        assertEquals("Spread out", grid.viewLabel)
        // Up from the tabs is the button; OK spreads the page out
        grid.onKey(Nav.UP)
        assertTrue(grid.onView)
        grid.onKey(Nav.OK)
        assertTrue(grid.grid)
        assertEquals("Single row", grid.viewLabel)
        assertEquals(true, kept["drama"])
        grid.onKey(Nav.DOWN)
        grid.onKey(Nav.DOWN)
        assertFalse(grid.onTabs)
        // Down a row is nine on (Home's posters, 0.99.116); Left at a row's start stays; Right along the row
        grid.onKey(Nav.DOWN)
        assertEquals(9, grid.at)
        grid.onKey(Nav.LEFT)
        assertEquals(9, grid.at)
        grid.onKey(Nav.RIGHT)
        assertEquals(10, grid.at)
        grid.onKey(Nav.DOWN)
        assertEquals(19, grid.at)
        assertEquals(1, grid.gridFirst)
        // Up twice is the top row, Up again the tabs
        grid.onKey(Nav.UP)
        grid.onKey(Nav.UP)
        assertEquals(1, grid.at)
        assertEquals(0, grid.gridFirst)
        grid.onKey(Nav.UP)
        assertTrue(grid.onTabs)
        // the page opens spread out again
        grid.open(drama)
        assertTrue(grid.grid)
    }
}
