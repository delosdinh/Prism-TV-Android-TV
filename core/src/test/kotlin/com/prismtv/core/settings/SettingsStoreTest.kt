package com.prismtv.core.settings

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Rows
import com.prismtv.core.play.PlayerSetup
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

    // Trung, 27 Dec 2026: his friend's Xiaomi box (on previews) gets tunnelled playback off in the next update, his
    // own boxes keep their settings

    private fun box(maker: String, stored: Map<String, String>): Pair<MemoryBackend, SettingsStore> {
        val backend = MemoryBackend(stored)
        return backend to SettingsStore(backend, AndroidCatalogue.defaultsFor(maker)).also { it.once(AndroidCatalogue.onceFor(maker)) }
    }

    @Test
    fun aXiaomiBoxWithTunnellingTurnedOnHasItTurnedOffOnce() {
        val (backend, store) = box("Xiaomi", mapOf(PlayerSetup.TUNNELLING to "true"))
        assertFalse(store.bool(PlayerSetup.TUNNELLING))
        assertFalse(PlayerSetup.TUNNELLING in backend.readAll())
        // turned on again by hand, it stays on: the next start (or profile) doesn't turn it off again
        store[PlayerSetup.TUNNELLING] = "true"
        val again = SettingsStore(backend, AndroidCatalogue.defaultsFor("Xiaomi")).also { it.once(AndroidCatalogue.onceFor("Xiaomi")) }
        assertTrue(again.bool(PlayerSetup.TUNNELLING))
    }

    @Test
    fun aXiaomiBoxThatNeverHadItOnStaysOff() {
        val (_, store) = box("Xiaomi", emptyMap())
        assertFalse(store.bool(PlayerSetup.TUNNELLING))
        assertEquals(Once.DONE, store[AndroidCatalogue.ONCE_TUNNEL_OFF])
    }

    @Test
    fun theShieldAndTheAm9ProKeepWhatTheyHave() {
        assertTrue(box("NVIDIA", emptyMap()).second.bool(PlayerSetup.TUNNELLING))
        assertFalse(box("NVIDIA", mapOf(PlayerSetup.TUNNELLING to "false")).second.bool(PlayerSetup.TUNNELLING))
        for (maker in listOf("Ugoos", "Amlogic", "")) {
            val (backend, store) = box(maker, mapOf(PlayerSetup.TUNNELLING to "true"))
            assertTrue(store.bool(PlayerSetup.TUNNELLING))
            assertEquals(mapOf(PlayerSetup.TUNNELLING to "true"), backend.readAll())
        }
    }

    @Test
    fun discoversTop10RowsAsTheyWereSetUpBecomeNormalRowsOnce() {
        // a layout of before 27 Dec 2026: Discover's six Top 10 rows as posters, one of them changed to wide cards
        val before = Rows.DEFAULTS.getValue("discover").map { r ->
            if (r.id in Rows.DISCOVER_TOP10) r.copy(top10 = true, shape = com.prismtv.core.browse.Shape.POSTER) else r
        }.mapIndexed { i, r -> if (i == 1) r.copy(shape = com.prismtv.core.browse.Shape.LANDSCAPE) else r }
        // as the app wrote it then: no version in it
        val text = HomeLayout.write(HomeLayout.read("") + ("discover" to before)).replace("\"_v\":${HomeLayout.VERSION},", "")
        assertFalse(text.contains("_v"))
        val backend = MemoryBackend(mapOf(HomeLayout.ID to text))
        val store = SettingsStore(backend)
        val after = HomeLayout.read(store[HomeLayout.ID]).getValue("discover")
        assertFalse(after[0].top10)
        assertEquals(HomeLayout.defaultShape(after[0].id), after[0].shape)
        assertTrue("a row he changed stays as it is", after[1].top10)
        // a Top 10 made after the change stays
        val again = HomeLayout.setTop10(HomeLayout.read(store[HomeLayout.ID]), "discover", 0, true)
        store[HomeLayout.ID] = HomeLayout.write(again)
        assertTrue(HomeLayout.read(SettingsStore(backend)[HomeLayout.ID]).getValue("discover")[0].top10)
        // a new install: Discover starts on normal rows, and nothing is stored for it
        val fresh = MemoryBackend()
        assertTrue(HomeLayout.read(SettingsStore(fresh)[HomeLayout.ID]).getValue("discover").none { it.top10 })
        assertTrue(fresh.readAll().isEmpty())
    }

    @Test
    fun hideDolbyVisionWithoutHdr10MovesToItsSwitchOnce() {
        val store = SettingsStore(MemoryBackend(mapOf(com.prismtv.core.sources.SourceFilters.HIDE_DV to com.prismtv.core.sources.SourceFilters.DV_ALONE)))
        assertEquals("true", store[com.prismtv.core.sources.SourceFilters.HIDE_DV5])
        assertEquals("false", store[com.prismtv.core.sources.SourceFilters.HIDE_DV])
    }

    @Test
    fun linksAddedMovedAndRemovedAreThereAfterARestart() {
        // Trung's ask of 27 Dec 2026: check that links really save and survive a restart
        val backend = MemoryBackend()
        val store = SettingsStore(backend)
        val a = "https://a.example/manifest.json"
        val b = "https://b.example/x/manifest.json"
        val c = "https://c.example/manifest.json"
        store["addon_links"] = com.prismtv.core.phone.LinkLists.add(store["addon_links"], listOf(a, b, c), "addon_links")
        store["addon_links"] = com.prismtv.core.phone.LinkLists.move(store["addon_links"], "addon_links", 2, com.prismtv.core.phone.LinkLists.Move.TOP)
        store["addon_links"] = com.prismtv.core.phone.LinkLists.remove(store["addon_links"], 2, "addon_links")
        store["eclipse_links"] = com.prismtv.core.phone.LinkLists.add(store["eclipse_links"], listOf("https://e.example/manifest.json"), "eclipse_links")
        val reopened = SettingsStore(backend)
        assertEquals(listOf(c, a), com.prismtv.core.phone.LinkLists.linksOf("addon_links", reopened["addon_links"]))
        assertEquals(listOf("https://e.example/manifest.json"), com.prismtv.core.phone.LinkLists.linksOf("eclipse_links", reopened["eclipse_links"]))
    }
}
