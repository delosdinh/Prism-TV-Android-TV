package com.prismtv.core.settings

import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.LookState
import com.prismtv.core.looks.MaterialColour
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.MenuColour
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.looks.SystemColour
import com.prismtv.core.looks.TextSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueTest {
    @Test
    fun theSixSectionsInTheAddonsOrder() {
        // Sources and Media as one (the Kodi add-on's 0.99.131, Trung's notes of 27 Dec 2026)
        assertEquals(listOf("Home", "Appearance", "Playback", "Sources and media", "Accounts", "System"), AndroidCatalogue.tabs.map { it.name })
        val groups = AndroidCatalogue.tabs.first { it.name == "Sources and media" }.groups.map { it.label }
        assertEquals(listOf("Add-ons", "Sources", "Info and artwork", "Video quality", "Live TV", "Music"), groups.filter { it in setOf("Add-ons", "Sources", "Info and artwork", "Video quality", "Live TV", "Music") })
        assertTrue(groups.indexOf("Video quality") > groups.indexOf("Info and artwork"))
    }

    @Test
    fun theLooksDefaultsAreTheAddons() {
        val d = AndroidCatalogue.defaults
        assertEquals("middle", d[SystemColour.ID])          // Balanced
        assertEquals("glass", d[MaterialDesign.ID])         // Liquid Glass
        assertEquals("clear", d[MaterialColour.ID])         // Clear Glass
        assertEquals("bar", d[MenuColour.ID])               // follows the Material colour until moved
        assertEquals("medium", d[SettingsBackground.ID])   // Android: Blurred (Trung, 9 Dec 2026); Kodi's is Plain
        assertEquals("true", d["glass_blur"])
        assertEquals("medium", d[BlurLevel.ID])
        assertEquals("default", d[TextSize.ID])
        assertEquals("panel", d["osd_layout"])              // Player controls: Glass panel (Trung, 21 Dec 2026)
        // every stored value a slider writes is one of its row's choices in the Kodi list
        val choices = { id: String -> (AndroidCatalogue.rows.getValue(id) as Row.Pick).choices.map { it.value }.toSet() }
        assertEquals(SystemColour.entries.map { it.stored }.toSet(), choices(SystemColour.ID))
        assertEquals(MaterialDesign.entries.map { it.stored }.toSet(), choices(MaterialDesign.ID))
        assertEquals(MaterialColour.entries.map { it.stored }.toSet(), choices(MaterialColour.ID))
        assertEquals(MenuColour.entries.map { it.stored }.toSet(), choices(MenuColour.ID))
        assertEquals(SettingsBackground.entries.map { it.stored }.toSet(), choices(SettingsBackground.ID))
    }

    @Test
    fun defaultsResolveToTheHandoversDefaultLook() {
        val store = SettingsStore(MemoryBackend())
        val looks = LookState.of(store.reader()) { com.prismtv.core.looks.AutoLook.resolve(it, 12 * 60) }
        assertEquals(com.prismtv.core.looks.Appearance.BALANCED, looks.appearance)
        assertEquals(MaterialDesign.LIQUID, looks.material)
        assertEquals(MaterialColour.CLEAR, looks.materialColour)
        assertTrue(looks.focusSway && looks.backdropMotion)
        assertFalse(looks.lite || looks.cardRing)
    }

    @Test
    fun kodiOnlyRowsAreLeftOutOnAndroid() {
        val actions = AndroidCatalogue.tabs.flatMap { t -> t.groups.flatMap { g -> g.rows.filterIsInstance<Row.Action>().map { it.action } } }
        assertFalse("tmdbhelper_player" in actions)
        assertFalse(actions.any { it.startsWith("kodi:") })
        assertTrue("android_settings" in actions)
        assertTrue("profiles" in actions)
    }

    @Test
    fun aRowHidesWhileItsParentIsOff() {
        val store = SettingsStore(MemoryBackend())
        val home = AndroidCatalogue.tabs.first { it.name == "Home" }
        fun shownIds() = AndroidCatalogue.shown(home, store.reader()).flatMap { it.second }.filterIsInstance<Row.Stored>().map { it.id }
        assertTrue("spotlight_count" in shownIds())
        store["spotlight_row"] = "off"
        assertFalse("spotlight_count" in shownIds())
        assertFalse("spotlight_movies" in shownIds())        // kept by its menu, never a row of its own
    }

    @Test
    fun onlyChangedValuesAreStoredAndTheBlurSettingsKeepInStep() {
        val backend = MemoryBackend()
        val store = SettingsStore(backend)
        store[MaterialDesign.ID] = "glass"                      // the default: nothing stored
        assertTrue(backend.readAll().isEmpty())
        store.setSettingsBackground("high")
        assertEquals("true", store["glass_blur"])
        assertEquals("high", store["blur_level"])
        store.setSettingsBackground("plain")
        assertEquals("false", store["glass_blur"])
        assertEquals("high", store["blur_level"])                // kept for the glass, as merged.py leaves it
    }

    @Test
    fun noYouTubeHubOnAndroid() {
        val groups = AndroidCatalogue.tabs.flatMap { it.groups }.map { it.label }
        assertFalse("YouTube" in groups)
        val switches = AndroidCatalogue.switchMenus.values.flatMap { it.switches }.map { it.id }
        assertFalse("hub_youtube" in switches)
        assertFalse("hub_addons" in switches)
        assertTrue("hub_movies" in switches)
    }

    @Test
    fun everySectionHasItsTileAndLine() {
        AndroidCatalogue.tabs.forEach { t ->
            assertTrue(t.name, AndroidCatalogue.sectionHelp(t)?.isNotBlank() == true)
            assertTrue(t.name, AndroidCatalogue.sectionGlyph(t) != Catalogue.defaultGlyph)
        }
    }

    @Test
    fun homeLayoutAndRowGuideFollowEditHomeRowsSpotlightAndOffByDefault() {
        val home = AndroidCatalogue.tabs.first { it.name == "Home" }
        val group = home.groups.first { it.label == "Rows and cards" }
        val keys = group.rows.map { r -> if (r is Row.Action) r.action else (r as Row.Stored).id }
        val hides = listOf("bar_hide_spotlight", "bar_hide_peek", "bar_hide_more", "bar_hide_rows")
        assertEquals(listOf("edit_home", AndroidCatalogue.HOME_LAYOUT) + hides + listOf(AndroidCatalogue.ROWS_BACKGROUND, AndroidCatalogue.ROW_GUIDE), keys.take(8))
        assertEquals(AndroidCatalogue.HOME_SPOTLIGHT, AndroidCatalogue.defaults[AndroidCatalogue.HOME_LAYOUT])
        // Rows only (23 Dec 2026): its background row shows only with it, blurred by default; Peek (27 Dec 2026) second,
        // the order the Kodi skin has too
        assertEquals(listOf("spotlight", "peek", "more", "rows"), AndroidCatalogue.HOME_LAYOUT_ROW.choices.map { it.value })
        assertEquals(listOf("Spotlight", "Peek", "More rows", "Rows only"), AndroidCatalogue.HOME_LAYOUT_ROW.choices.map { it.name })
        assertFalse(AndroidCatalogue.HOME_LAYOUT_ROW.help.contains("Applify", ignoreCase = true))
        assertEquals(AndroidCatalogue.ROWS_BG_BLURRED, AndroidCatalogue.defaults[AndroidCatalogue.ROWS_BACKGROUND])
        assertTrue(AndroidCatalogue.ROWS_BACKGROUND_ROW.visible?.let { v -> (v as Visible.All).conds.single().holds { AndroidCatalogue.HOME_ROWS_ONLY } } == true)
        assertTrue(AndroidCatalogue.glyph(AndroidCatalogue.ROWS_BACKGROUND_ROW, group.label) != Catalogue.defaultGlyph)
        assertEquals("false", AndroidCatalogue.defaults[AndroidCatalogue.ROW_GUIDE])
        assertTrue(AndroidCatalogue.rows[AndroidCatalogue.HOME_LAYOUT] is Row.Pick)
        assertTrue(AndroidCatalogue.glyph(AndroidCatalogue.HOME_LAYOUT_ROW, group.label) != Catalogue.defaultGlyph)
        // Hide the bar in the rows: one per layout, shown only with its layout, each starting as its bar already did
        // (only More rows' bar went in the rows)
        assertEquals(hides, AndroidCatalogue.BAR_HIDE_ROWS.map { it.id })
        assertEquals(listOf("false", "false", "true", "false"), hides.map { AndroidCatalogue.defaults[it] })
        for ((row, layout) in AndroidCatalogue.BAR_HIDE_ROWS.zip(AndroidCatalogue.HOME_LAYOUT_ROW.choices.map { it.value })) {
            assertEquals(AndroidCatalogue.barHideId(layout), row.id)
            val cond = (row.visible as Visible.All).conds.single()
            for (other in AndroidCatalogue.HOME_LAYOUT_ROW.choices.map { it.value }) assertEquals(row.id + " " + other, other == layout, cond.holds { other })
            assertTrue(AndroidCatalogue.rows[row.id] is Row.Toggle)
            assertTrue(AndroidCatalogue.glyph(row, group.label) != Catalogue.defaultGlyph)
        }
        // nothing is stored until it is changed
        val backend = MemoryBackend()
        val store = SettingsStore(backend)
        store[AndroidCatalogue.HOME_LAYOUT] = AndroidCatalogue.HOME_SPOTLIGHT
        assertTrue(backend.readAll().isEmpty())
    }

    @Test
    fun resetToDefaultsPutsBackSwitchesListsAndLooksButNotLinksOrKeys() {
        val ids = AndroidCatalogue.resetIds
        assertTrue(SystemColour.ID in ids && MaterialDesign.ID in ids && TextSize.ID in ids)
        assertTrue(com.prismtv.core.play.DvMode.ID in ids)
        val typed = AndroidCatalogue.tabs.flatMap { t -> t.groups.flatMap { it.rows } }.filterIsInstance<Row.Text>().map { it.id }
        assertTrue(typed.isNotEmpty())
        assertTrue(typed.none { it in ids })
        assertFalse("addon_links" in ids)
        assertFalse(com.prismtv.core.browse.HomeLayout.ID in ids)
    }

    @Test
    fun theSourcesMenuShowsEachPagesSourcesWhileThePageIsOn() {
        val menu = AndroidCatalogue.subMenus.getValue(AndroidCatalogue.SOURCES_MENU_ID)
        fun shown(values: Map<String, String>) = menu.items.filterIsInstance<SubMenuItem.Action>()
            .filter { it.visible?.holds { id -> values[id] ?: AndroidCatalogue.defaults[id].orEmpty() } ?: true }.map { it.label }
        assertEquals(listOf("Films and shows…"), shown(mapOf("hub_iptv" to "false", "hub_music" to "false", "hub_photos" to "false")))
        assertEquals(
            listOf("Films and shows…", "Live TV sources…", "Music sources…", "Eclipse Music add-ons…", "Photo sources…"),
            shown(mapOf("hub_iptv" to "true", "hub_music" to "true", "hub_photos" to "true", "music_eclipse" to "true")),
        )
        assertFalse("Eclipse Music add-ons…" in shown(mapOf("hub_music" to "true", "music_eclipse" to "false")))
        // the menus of switches it opens are there, without Kodi's own sources
        val music = AndroidCatalogue.switchMenus.getValue("music_sources").switches.map { it.id }
        assertTrue("music_eclipse" in music && "music_kodi" !in music)
        assertTrue("photos_kodi" !in AndroidCatalogue.switchMenus.getValue("photo_sources").switches.map { it.id })
    }

    @Test
    fun hdr10AsDolbyVisionShowsOnlyWhereTheTvShowsDolbyVision() {
        val row = AndroidCatalogue.rows.getValue(com.prismtv.core.play.DvPlan.HDR10_TO_DV)
        assertEquals("false", row.defaultText)
        val auto = com.prismtv.core.play.DvMode.AUTO.stored
        assertTrue(row.visible!!.holds { mapOf(com.prismtv.core.play.BoxCaps.HDR10_CONVERT to "true", com.prismtv.core.play.DvMode.ID to auto)[it].orEmpty() })
        assertFalse(row.visible!!.holds { mapOf(com.prismtv.core.play.BoxCaps.HDR10_CONVERT to "false", com.prismtv.core.play.DvMode.ID to auto)[it].orEmpty() })
        // the phone's Behind the screensaver row is kept under the phone app
        assertTrue(AndroidCatalogue.PHONE_BEHIND in AndroidCatalogue.rows)
    }
}

