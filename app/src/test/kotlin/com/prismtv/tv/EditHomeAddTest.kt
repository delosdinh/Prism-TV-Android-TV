package com.prismtv.tv

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.edit.AddKind
import com.prismtv.tv.edit.AddRowModel
import com.prismtv.tv.edit.EditHomeModel
import com.prismtv.tv.edit.RowBuilder
import com.prismtv.tv.edit.RowFinder
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edit Home's Add a Row: the add-on's page with its four tabs, the rows on the right and a preview on the left. */
class EditHomeAddTest {
    private val store = SettingsStore(MemoryBackend())
    private var shown: List<PopRow> = emptyList()
    private var heading = ""
    private val notes = mutableListOf<String>()
    private val previewed = mutableListOf<String>()
    private val model = EditHomeModel(
        store, FocusMotion(),
        menu = { rows, h, _ -> shown = rows; heading = h },
        changed = {}, close = {},
        choices = { collections -> SampleFeed.rowChoices(collections) },
        background = { f -> runBlocking { f() } },
        notice = { notes += it },
        builder = RowBuilder(
            menu = { rows, h, _ -> shown = rows; heading = h },
            ask = { it.done(typed) },
            background = { f -> runBlocking { f() } },
            notice = { notes += it },
            finder = {
                object : RowFinder {
                    override fun genres(kind: Kind) = listOf(18 to "Drama", 35 to "Comedy")
                    override fun people(text: String) = listOf(Triple(287, "Brad Pitt", "Acting"))
                }
            },
        ),
        ask = { asked += it.text; it.done(typed) },
        preview = { spec -> previewed += spec.title; (0 until 8).map { SampleFeed.title(it) } },
    )
    private val page: AddRowModel get() = model.adding
    private var typed = ""
    private val asked = mutableListOf<String>()

    /** A list over the page (a field's choices, the group's ticks): the row starting with these words. */
    private fun pick(words: String) = shown.first { it.words.startsWith(words) }.run()

    private fun addARow() {
        model.open("movies")
        repeat(3) { model.onKey(Nav.LEFT) }
        model.onKey(Nav.OK)
        assertTrue(page.isOpen)
        assertEquals("Add a Row to Movies", page.heading)
        assertEquals(listOf("Built In", "Collections", "Your Add-ons", "Make Your Own"), page.tabs)
    }

    /** The tab [n] (moving along the tabs opens them), then down into its lines. */
    private fun tab(n: Int) {
        model.onKey(Nav.BACK)
        assertTrue(page.onTabs)
        while (page.tabAt != n) model.onKey(Nav.RIGHT)
        model.onKey(Nav.DOWN)
    }

    /** OK on the line starting with these words. */
    private fun line(words: String) {
        val i = page.lines.indexOfFirst { it.label.startsWith(words) }
        assertTrue("no line $words in ${page.lines.map { it.label }}", i >= 0)
        while (page.at != i) model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
    }

    @Test
    fun builtInRowsSayWhereTheyComeFromAndShowAPreview() {
        addARow()
        assertEquals(AddRowModel.BUILT, page.tabAt)
        val trending = page.lines.first { it.label == "Trending Movies" }
        assertEquals("From TMDb", trending.sub)
        assertTrue(trending.added)          // already on Movies
        assertEquals("From what you watch", page.lines.first().sub)
        // the focus stays a moment: the row's first titles on the left, six at most
        model.onKey(Nav.DOWN)
        assertEquals(6, page.preview.size)
        assertEquals(page.lines[1].label, page.previewName)
        line("Trending Shows")
        assertTrue(page.lines.first { it.label == "Trending Shows" }.added)
        assertEquals("trending_tv", HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last().id)
        assertEquals("Added to Movies: Trending Shows", notes.last())
        // again: it is there already
        model.onKey(Nav.OK)
        assertEquals("Already on Movies", notes.last())
        // Back: up to the tabs, then the page closes
        model.onKey(Nav.BACK)
        model.onKey(Nav.BACK)
        assertFalse(page.isOpen)
    }

    @Test
    fun anAddOnsRowIsAddedFromItsSourcesList() {
        addARow()
        tab(AddRowModel.ADDONS)
        assertEquals(listOf("Nuvio", "Stremio"), page.lines.map { it.label })
        assertEquals("4", page.lines[0].value)
        line("Nuvio")
        assertEquals("‹  All sources", page.lines[0].label)
        assertEquals(AddKind.GROUP, page.lines[1].kind)
        line("Trending (Movies & Shows)")
        val last = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertEquals(RowSpec.ADDON, last.id)
        assertEquals("Trending", last.title)
        assertEquals("Sample Add-on", last.srcName)
        assertTrue(page.lines.first { it.label == "Trending (Movies & Shows)" }.added)
        // Back inside a source: to all the sources
        model.onKey(Nav.BACK)
        assertEquals(listOf("Nuvio", "Stremio"), page.lines.map { it.label })
    }

    @Test
    fun catalogueTicksBecomeAGroupRowWhoseTilesOrPostersCanBeChosen() {
        addARow()
        tab(AddRowModel.ADDONS)
        line("Nuvio")
        line("Group Catalogues Into One Row")
        assertEquals("Choose the catalogues for this row", heading)
        // nothing ticked: Next waits; two ticked, then named (their shared words to start)
        pick("Pick the catalogues first")
        assertEquals("Choose the catalogues for this row", heading)
        pick("Trending (Movies)")
        pick("Trending (Shows)")
        assertEquals(listOf("check_circle", "check_circle"), shown.filter { it.words.startsWith("Trending (") && !it.words.contains("&") }.map { it.symbol })
        typed = "Trending Now"
        pick("Next: name the row")
        assertEquals("Trending", asked.last())
        val row = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertTrue(row.isGroup)
        assertEquals("Trending Now", row.title)
        assertEquals(listOf("Trending", "Trending"), row.cats.map { it[2] })
        assertEquals("Added to Movies: Trending Now", notes.last())
        // its options on Edit Home: all titles as posters (Back: all sources, the tabs, then Edit Home)
        repeat(3) { model.onKey(Nav.BACK) }
        assertFalse(page.isOpen)
        model.onKey(Nav.MENU)
        assertTrue(shown.none { it.words.contains("Top 10") })
        pick("Show all titles as posters")
        assertTrue(HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last().posters)
    }

    @Test
    fun aRowIsMadeFromFiltersAndFromAPersonAndCanBeEdited() {
        addARow()
        tab(AddRowModel.MAKE)
        assertEquals("Make a row from", page.lines[0].label)
        assertEquals("Filters", page.lines[0].value)
        assertEquals("Add This Row", page.lines.last().label)
        // plain filters already make a row (popular films): its preview
        assertEquals("Your filters", page.previewFrom)
        assertEquals(6, page.preview.size)
        line("Genre")
        assertEquals(listOf("Any", "Drama", "Comedy"), shown.map { it.words })
        pick("Drama")
        assertEquals("Drama", page.lines.first { it.label == "Genre" }.value)
        line("Order")
        pick("Top Rated")
        assertEquals("Top Rated Drama Movies", page.lines.first { it.label == "Name" }.value)
        // a row can be made now: its preview
        model.onKey(Nav.DOWN)
        model.onKey(Nav.UP)
        assertEquals("Top Rated Drama Movies", page.previewName)
        assertEquals("Your filters", page.previewFrom)
        line("Add This Row")
        val made = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertEquals(RowSpec.CUSTOM, made.id)
        assertEquals("Top Rated Drama Movies", made.title)
        assertEquals(18, made.q?.genre)
        assertEquals("Added to Movies: Top Rated Drama Movies", notes.last())
        // the page stays, ready for the next row
        assertTrue(page.isOpen)
        assertEquals("Any", page.lines.first { it.label == "Genre" }.value)
        // a person: typed, found, picked (no preview until then)
        line("Make a row from")
        pick("A person")
        assertEquals("Pick a genre, service, language or the like and a preview appears here.", page.previewNote)
        line("Add This Row")
        assertEquals("Choose a person first", notes.last())
        typed = "brad"
        line("Person")
        pick("Brad Pitt")
        assertEquals("Brad Pitt", page.lines.first { it.label == "Person" }.value)
        line("Add This Row")
        val rows = HomeLayout.read(store[HomeLayout.ID]).getValue("movies")
        assertEquals("Brad Pitt", rows.last().title)
        // Edit… on a made row: the page on Make Your Own, saved in its place
        model.open("movies")
        repeat(rows.size - 2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.MENU)
        pick("Edit…")
        assertEquals("Edit Row", page.heading)
        assertEquals("Save Changes", page.lines.last().label)
        typed = "Dramas"
        line("Name")
        line("Save Changes")
        assertFalse(page.isOpen)
        val after = HomeLayout.read(store[HomeLayout.ID]).getValue("movies")
        assertEquals(rows.size, after.size)
        assertEquals("Dramas", after[rows.size - 2].title)
    }

    @Test
    fun aCollectionIsARowOfItsFolders() {
        addARow()
        tab(AddRowModel.COLLECTIONS)
        line("Sample Collection")
        val last = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertTrue(last.collection)
        assertEquals("Sample Collection", last.title)
    }
}
