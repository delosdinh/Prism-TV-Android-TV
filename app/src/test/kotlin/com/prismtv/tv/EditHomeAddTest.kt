package com.prismtv.tv

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.edit.EditHomeModel
import com.prismtv.tv.edit.RowBuilder
import com.prismtv.tv.edit.RowFinder
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edit Home's Add a Row: Built in, Collections and Your add-ons (a list per source), as the add-on's Add a Row. */
class EditHomeAddTest {
    private val store = SettingsStore(MemoryBackend())
    private var shown: List<PopRow> = emptyList()
    private var heading = ""
    private val notes = mutableListOf<String>()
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
    )
    private var typed = ""
    private val asked = mutableListOf<String>()

    private fun pick(words: String) = shown.first { it.words.startsWith(words) }.run()

    private fun addARow() {
        model.open("movies")
        repeat(3) { model.onKey(Nav.LEFT) }
        model.onKey(Nav.OK)
        assertEquals(listOf("Built in", "Collections", "Your add-ons", "Make your own"), shown.map { it.words })
    }

    @Test
    fun anAddOnsRowIsAddedFromItsSourcesList() {
        addARow()
        pick("Your add-ons")
        assertEquals("Looking at your add-ons…", notes.last())
        assertEquals("Your add-ons", heading)
        assertEquals(listOf("Nuvio  ·  4 rows", "Stremio  ·  1 row"), shown.map { it.words })
        pick("Nuvio")
        assertEquals("Nuvio", heading)
        pick("Trending (Movies & Shows)")
        val last = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertEquals(RowSpec.ADDON, last.id)
        assertEquals("Trending", last.title)
        assertEquals("Sample Add-on", last.srcName)
        // offered again, it says it is there already
        addARow()
        pick("Your add-ons")
        pick("Nuvio")
        assertTrue(shown.first { it.words.startsWith("Trending (Movies & Shows)") }.words.endsWith("Added"))
    }

    @Test
    fun catalogueTicksBecomeAGroupRowWhoseTilesOrPostersCanBeChosen() {
        addARow()
        pick("Your add-ons")
        pick("Nuvio")
        assertEquals("Group catalogues into one row…", shown.first().words)
        pick("Group catalogues")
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
        // its options: all titles as posters, and back
        model.onKey(Nav.MENU)
        assertTrue(shown.none { it.words.contains("Top 10") })
        pick("Show all titles as posters")
        assertTrue(HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last().posters)
        model.onKey(Nav.MENU)
        pick("Show as catalogue tiles")
        assertEquals(false, HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last().posters)
    }

    @Test
    fun aRowIsMadeFromFiltersAndFromAPersonAndCanBeEdited() {
        addARow()
        pick("Make your own")
        assertEquals("Make your own row", heading)
        pick("Genre")
        assertEquals(listOf("Any", "Drama", "Comedy"), shown.map { it.words })
        pick("Drama")
        pick("Order")
        pick("Top Rated")
        assertTrue(shown.any { it.words == "Name  ·  Top Rated Drama Movies" })
        pick("Add this row")
        val made = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertEquals(RowSpec.CUSTOM, made.id)
        assertEquals("Top Rated Drama Movies", made.title)
        assertEquals(18, made.q?.genre)
        assertEquals("Added to Movies: Top Rated Drama Movies", notes.last())
        // a person: typed, found, picked
        addARow()
        pick("Make your own")
        pick("Make a row from")
        pick("A person")
        pick("Add this row")
        assertEquals("Choose a person first", notes.last())
        typed = "brad"
        pick("Person")
        pick("Brad Pitt")
        assertTrue(shown.any { it.words == "Person  ·  Brad Pitt" })
        pick("Add this row")
        val rows = HomeLayout.read(store[HomeLayout.ID]).getValue("movies")
        assertEquals("Brad Pitt", rows.last().title)
        // Edit… on a made row: its choices, saved in its place
        model.open("movies")
        repeat(rows.size - 2) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.MENU)
        pick("Edit…")
        assertEquals("Edit row", heading)
        typed = "Dramas"
        pick("Name")
        pick("Save changes")
        val after = HomeLayout.read(store[HomeLayout.ID]).getValue("movies")
        assertEquals(rows.size, after.size)
        assertEquals("Dramas", after[rows.size - 2].title)
    }

    @Test
    fun aCollectionIsARowOfItsFolders() {
        addARow()
        pick("Collections")
        pick("Sample Collection")
        val last = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertTrue(last.collection)
        assertEquals("Sample Collection", last.title)
    }
}
