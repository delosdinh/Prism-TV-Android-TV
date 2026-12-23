package com.prismtv.core.settings

import com.prismtv.core.browse.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home layout and Edit Home's rows (his friend's box on 305, 23 Dec 2026): both were kept under "home_layout", so
 * editing the rows put Home back on Spotlight, and choosing More rows (or Spotlight) wiped the added rows.
 */
class SettingsStoreTest {
    private val withRow: String = HomeLayout.write(HomeLayout.add(HomeLayout.read(""), "movies", "trending_tv"))

    private fun rows(store: SettingsStore) = HomeLayout.read(store[HomeLayout.ID]).getValue("movies").map { it.id }

    @Test
    fun theLayoutChoiceAndTheRowsHaveKeysOfTheirOwn() {
        assertNotEquals(HomeLayout.ID, AndroidCatalogue.HOME_LAYOUT)
        assertFalse(HomeLayout.ID in AndroidCatalogue.defaults)
    }

    @Test
    fun editingTheRowsThenChoosingALayoutKeepsBoth() {
        val store = SettingsStore(MemoryBackend())
        store[HomeLayout.ID] = withRow
        store[AndroidCatalogue.HOME_LAYOUT] = AndroidCatalogue.HOME_MORE_ROWS
        assertEquals("trending_tv", rows(store).last())
        store[AndroidCatalogue.HOME_LAYOUT] = AndroidCatalogue.HOME_SPOTLIGHT
        assertEquals("trending_tv", rows(store).last())
    }

    @Test
    fun choosingALayoutThenEditingTheRowsKeepsBoth() {
        val store = SettingsStore(MemoryBackend())
        store[AndroidCatalogue.HOME_LAYOUT] = AndroidCatalogue.HOME_MORE_ROWS
        store[HomeLayout.ID] = withRow
        assertEquals(AndroidCatalogue.HOME_MORE_ROWS, store[AndroidCatalogue.HOME_LAYOUT])
        assertEquals("trending_tv", rows(store).last())
    }

    @Test
    fun aChoiceThat305KeptUnderTheRowsKeyMovesToItsOwn() {
        val backend = MemoryBackend(mapOf(HomeLayout.ID to AndroidCatalogue.HOME_MORE_ROWS))
        val store = SettingsStore(backend)
        assertEquals(AndroidCatalogue.HOME_MORE_ROWS, store[AndroidCatalogue.HOME_LAYOUT])
        assertFalse(HomeLayout.ID in backend.readAll())
        // the rows are the defaults again (the ones kept there were overwritten in 305), not an empty Home
        assertEquals(HomeLayout.read("").getValue("movies").map { it.id }, rows(store))
    }

    @Test
    fun rowsThat305KeptStayAndTheLayoutStartsOnSpotlight() {
        val backend = MemoryBackend(mapOf(HomeLayout.ID to withRow))
        val store = SettingsStore(backend)
        assertEquals("trending_tv", rows(store).last())
        assertEquals(AndroidCatalogue.HOME_SPOTLIGHT, store[AndroidCatalogue.HOME_LAYOUT])
        assertTrue(HomeLayout.ID in backend.readAll())
    }

    @Test
    fun aBackupFrom305IsMendedOnceItIsPutBack() {
        val store = SettingsStore(MemoryBackend())
        store[HomeLayout.ID] = AndroidCatalogue.HOME_MORE_ROWS
        store.tidy()
        assertEquals(AndroidCatalogue.HOME_MORE_ROWS, store[AndroidCatalogue.HOME_LAYOUT])
        assertEquals(HomeLayout.read("").getValue("movies").map { it.id }, rows(store))
    }
}
