package com.prismtv.tv

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.edit.EditHomeModel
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
    )

    private fun pick(words: String) = shown.first { it.words.startsWith(words) }.run()

    private fun addARow() {
        model.open("movies")
        repeat(3) { model.onKey(Nav.LEFT) }
        model.onKey(Nav.OK)
        assertEquals(listOf("Built in", "Collections", "Your add-ons"), shown.map { it.words })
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
    fun aCollectionIsARowOfItsFolders() {
        addARow()
        pick("Collections")
        pick("Sample Collection")
        val last = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").last()
        assertTrue(last.collection)
        assertEquals("Sample Collection", last.title)
    }
}
