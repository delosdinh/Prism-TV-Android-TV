package com.prismtv.tv

import com.prismtv.core.looks.MaterialColour
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.MenuColour
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.looks.SystemColour
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.Row
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.settings.Page
import com.prismtv.tv.settings.SettingsModel
import com.prismtv.tv.settings.StepsKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsModelTest {
    private val store = SettingsStore(MemoryBackend())
    private var closed = 0
    private val ran = mutableListOf<String>()
    private val model = SettingsModel(store, { ran += it; it == "android_settings" }, { closed++ })

    private fun keys(vararg k: Nav) = k.forEach { model.onKey(it) }

    private fun goToRow(predicate: (Row) -> Boolean) {
        val list = model.entries()
        val i = list.indexOfFirst { predicate(it.row) }
        check(i >= 0) { "no such row on ${model.tabs[model.tab].name}" }
        if (model.onSections) keys(Nav.OK)
        repeat((i - model.rowFocus() + list.size) % list.size) { keys(Nav.DOWN) }
        check(model.focusedEntry()?.row?.let(predicate) == true)
    }

    private fun goToTab(name: String) {
        if (!model.onSections) keys(Nav.BACK)
        check(model.onSections)
        repeat(model.tabs.size) { if (model.tabs[model.tab].name != name) keys(Nav.DOWN) }
        check(model.tabs[model.tab].name == name) { "no section $name" }
        keys(Nav.OK)
        check(!model.onSections)
    }

    @Test
    fun theListOfSectionsAndTheirPagesWrapAndBackGoesToTheListThenCloses() {
        assertTrue(model.onSections)                             // Settings opens on the list of sections
        keys(Nav.UP)                                             // round through Reset to Defaults, the list's foot
        assertTrue(model.onReset)
        keys(Nav.UP)
        assertFalse(model.onReset)
        assertEquals(model.tabs.size - 1, model.tab)
        keys(Nav.DOWN)
        assertTrue(model.onReset)
        keys(Nav.DOWN)
        assertFalse(model.onReset)
        assertEquals(0, model.tab)
        keys(Nav.LEFT, Nav.RIGHT)                                // no tabs: Right opens the section, as OK does
        assertFalse(model.onSections)
        assertEquals(0, model.tab)
        keys(Nav.UP)
        assertEquals(model.entries().size - 1, model.rowFocus())
        keys(Nav.DOWN)
        assertEquals(0, model.rowFocus())
        keys(Nav.BACK)
        assertTrue(model.onSections)
        assertEquals(0, model.tab)                               // back on the list, its section focused
        keys(Nav.DOWN, Nav.OK)
        assertFalse(model.onSections)
        assertEquals(1, model.tab)
        keys(Nav.BACK, Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun openingOnASectionShowsItsPageFromTheTop() {
        goToTab("Appearance")
        keys(Nav.DOWN, Nav.DOWN)
        model.openAt("Playback", null)
        assertFalse(model.onSections)
        assertEquals("Playback", model.tabs[model.tab].name)
        assertEquals(0, model.rowFocus())
        model.openAt("Appearance", null)
        assertEquals(0, model.rowFocus())
        model.openAt(SettingsModel.ROOT, null)
        assertTrue(model.onSections)
        assertEquals("Appearance", model.tabs[model.tab].name)
    }

    @Test
    fun theSixSectionsOfTheAddOn() {
        // (the add-on's 0.99.131) Sources and Media are one section, "Sources and media"
        assertEquals(listOf("Home", "Appearance", "Playback", "Sources and media", "Accounts", "System"), model.tabs.map { it.name })
    }

    @Test
    fun aSliderPageAppliesAsTheKnobMovesAndOkKeepsIt() {
        goToTab("Appearance")
        goToRow { it is Row.Action && it.action == "material_page" }
        keys(Nav.OK)
        assertEquals(Page.Steps(StepsKind.MATERIAL), model.page)
        assertEquals(MaterialDesign.entries.indexOf(MaterialDesign.DEFAULT), model.stepAt)
        keys(Nav.RIGHT, Nav.RIGHT, Nav.RIGHT, Nav.RIGHT)        // past the end stays on Opaque
        assertEquals("solid", store[MaterialDesign.ID])
        keys(Nav.OK)
        assertEquals(Page.Main, model.page)
    }

    @Test
    fun menuColourFollowingTheMaterialColourOpensOnItsOwnFirstStep() {
        // (Kodi 0.99.148, his "just clarify that in the settings") it used to open on the Material colour's step, so a
        // menu that followed the bar looked like one of its own
        store[MaterialColour.ID] = "dark"
        model.openSteps(StepsKind.MENUCOLOUR)
        assertEquals(0, model.stepAt)
        assertEquals(MenuColour.MATERIAL, MenuColour.STEPS[0])
        model.onKey(Nav.RIGHT)
        assertEquals("look", store[MenuColour.ID])
        model.onKey(Nav.LEFT)
        assertEquals("bar", store[MenuColour.ID])
        store[MenuColour.ID] = "dark"
        model.openSteps(StepsKind.MENUCOLOUR)
        assertEquals(MenuColour.STEPS.indexOf(MenuColour.DARK), model.stepAt)
    }

    @Test
    fun settingsBackgroundKeepsTheOlderSettingsInStep() {
        model.openSteps(StepsKind.BACKDROP)
        assertEquals(2, model.stepAt)                             // Blurred, the default (Trung, 9 Dec 2026)
        model.onKey(Nav.LEFT)
        assertEquals(SettingsBackground.LOW.stored, store[SettingsBackground.ID])
        assertEquals("true", store["glass_blur"])
        assertEquals("low", store["blur_level"])
        model.onKey(Nav.LEFT)
        assertEquals(SettingsBackground.PLAIN.stored, store[SettingsBackground.ID])
        assertEquals("false", store["glass_blur"])
    }

    @Test
    fun automaticIsTheFourthSystemColour() {
        model.openSteps(StepsKind.COLOUR)
        assertEquals(1, model.stepAt)                              // Balanced
        model.onKey(Nav.RIGHT)
        model.onKey(Nav.RIGHT)
        assertEquals(SystemColour.AUTOMATIC.stored, store[SystemColour.ID])
    }

    @Test
    fun aSwitchRowFlipsAndAListRowPicks() {
        val toggle = model.entries().first { it.row is Row.Toggle }.row as Row.Toggle
        goToRow { it == toggle }
        val before = store[toggle.id]
        keys(Nav.OK)
        assertTrue(store[toggle.id] != before)
        keys(Nav.BACK)
        val pick = model.entries().first { it.row is Row.Pick }.row as Row.Pick
        goToRow { it == pick }
        keys(Nav.OK)
        assertTrue(model.page is Page.Choices)
        val target = pick.choices.indexOfFirst { it.value != store[pick.id] }
        repeat(target - model.listAt + pick.choices.size) { if (model.listAt != target) keys(Nav.DOWN) }
        keys(Nav.OK)
        assertEquals(pick.choices[target].value, store[pick.id])
        assertEquals(Page.Main, model.page)
    }

    @Test
    fun anActionNotBuiltYetSaysSo() {
        goToTab("System")
        goToRow { it is Row.Action && it.action == "android_settings" }
        keys(Nav.OK)
        assertEquals(listOf("android_settings"), ran)
        assertEquals(null, model.notice)
        keys(Nav.BACK)
        goToRow { it is Row.Action && it.action == "software_update" }
        keys(Nav.OK)
        assertEquals("software_update", ran.last())
        assertEquals("This part of Prism TV comes in a later step.", model.notice)
    }

    @Test
    fun theSoftwareUpdateRowHidesInThePlayEdition() {
        val play = SettingsModel(store, { false }, {}, hiddenRows = setOf("software_update", "update_auto", "update_previews"))
        val system = play.tabs.indexOfFirst { it.name == "System" }
        val rows = play.entries(system).map { it.row }
        assertFalse(rows.any { it is Row.Action && it.action == "software_update" })
        assertFalse(rows.any { it is Row.Toggle && it.id == "update_auto" })
        assertFalse(rows.any { it is Row.Toggle && it.id == "update_previews" })
        assertFalse(play.entries(system).any { it.group.label == "Software update" })
        assertTrue(model.entries(system).any { it.row.let { r -> r is Row.Action && r.action == "software_update" } })
    }

    @Test
    fun theDesignRowsHideInStableBuilds() {
        // Trung, 21 Dec 2026: "hide the design rows in stable builds"
        val stable = SettingsModel(store, { false }, {}, hiddenRows = com.prismtv.core.settings.AndroidCatalogue.DESIGN_ROWS)
        val system = stable.tabs.indexOfFirst { it.name == "System" }
        val rows = stable.entries(system).map { it.row }
        assertFalse(rows.any { it is Row.Action && it.action == "design_samples" })
        assertFalse(rows.any { it is Row.SubMenu && it.menu == "design_choices" })
        assertTrue(model.entries(system).any { it.row.let { r -> r is Row.Action && r.action == "design_samples" } })
        assertTrue(model.entries(system).any { it.row.let { r -> r is Row.SubMenu && r.menu == "design_choices" } })
    }

    @Test
    fun softwareUpdateIsTheFirstGroupOfSystem() {
        val system = model.tabs.indexOfFirst { it.name == "System" }
        val first = model.entries(system).take(3)
        assertEquals("Software update", first[0].group.label)
        assertEquals("software_update", (first[0].row as Row.Action).action)
        assertEquals("update_auto", (first[1].row as Row.Toggle).id)
        assertEquals("true", store["update_auto"])
        // stable only unless asked for (Trung's card, 20 Dec 2026: "Stable, previews opt-in")
        assertEquals("update_previews", (first[2].row as Row.Toggle).id)
        assertEquals("false", store["update_previews"])
        assertEquals(null, model.valueOf(first[1].row))
        val shown = SettingsModel(store, { true }, {}, actionValue = { if (it == "software_update") "Version 1.2" else null })
        assertEquals("Version 1.2", shown.valueOf(first[0].row))
    }

    @Test
    fun aNumberIsASliderMovedWithLeftAndRight() {
        val tab = model.tabs.indexOfFirst { t -> model.entries(model.tabs.indexOf(t)).any { (it.row as? Row.Stored)?.id == "trailer_level" } }
        check(tab >= 0)
        goToTab(model.tabs[tab].name)
        goToRow { it is Row.Number && it.id == "trailer_level" }
        val row = model.focusedEntry()!!.row
        assertEquals(0.6f, model.sliderOf(row)!!, 0.001f)
        keys(Nav.RIGHT, Nav.RIGHT)
        assertEquals("70", store["trailer_level"])
        keys(Nav.LEFT)
        assertEquals("65", store["trailer_level"])
        // a value between steps goes back onto them; the ends hold
        store.set("trailer_level", "63")
        keys(Nav.RIGHT)
        assertEquals("65", store["trailer_level"])
        store.set("trailer_level", "63")
        keys(Nav.LEFT)
        assertEquals("60", store["trailer_level"])
        store.set("trailer_level", "100")
        keys(Nav.RIGHT)
        assertEquals("100", store["trailer_level"])
        // OK opens no list of numbers
        keys(Nav.OK)
        assertEquals(1, model.stack.size)
    }
}
