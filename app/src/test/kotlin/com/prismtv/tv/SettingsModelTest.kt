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
        if (model.onTabs) keys(Nav.DOWN)
        repeat((i - model.rowFocus() + list.size) % list.size) { keys(Nav.DOWN) }
        check(model.focusedEntry()?.row?.let(predicate) == true)
    }

    private fun goToTab(name: String) {
        if (!model.onTabs) keys(Nav.BACK)
        check(model.onTabs)
        repeat(model.tabs.size) { if (model.tabs[model.tab].name != name) keys(Nav.RIGHT) }
        check(model.tabs[model.tab].name == name) { "no tab $name" }
    }

    @Test
    fun tabsAndRowsWrapAndBackGoesToTheTabsThenCloses() {
        assertTrue(model.onTabs)
        keys(Nav.LEFT)
        assertEquals(model.tabs.size - 1, model.tab)
        keys(Nav.RIGHT)
        assertEquals(0, model.tab)
        keys(Nav.DOWN)
        assertFalse(model.onTabs)
        keys(Nav.UP)
        assertEquals(model.entries().size - 1, model.rowFocus())
        keys(Nav.DOWN)
        assertEquals(0, model.rowFocus())
        keys(Nav.BACK)
        assertTrue(model.onTabs)
        keys(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun theSevenTabsOfTheAddOn() {
        assertEquals(listOf("Home", "Appearance", "Playback", "Sources", "Media", "Accounts", "System"), model.tabs.map { it.name })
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
    fun menuColourOpensOnTheStepOfTheMaterialColour() {
        store[MaterialColour.ID] = "dark"
        model.openSteps(StepsKind.MENUCOLOUR)
        assertEquals(MenuColour.STEPS.indexOf(MenuColour.DARK), model.stepAt)
        assertEquals("bar", store[MenuColour.ID])                 // nothing stored until the knob moves
        model.onKey(Nav.RIGHT)
        assertEquals("clear", store[MenuColour.ID])
    }

    @Test
    fun settingsBackgroundKeepsTheOlderSettingsInStep() {
        model.openSteps(StepsKind.BACKDROP)
        assertEquals(0, model.stepAt)
        model.onKey(Nav.RIGHT)
        assertEquals(SettingsBackground.LOW.stored, store[SettingsBackground.ID])
        assertEquals("true", store["glass_blur"])
        assertEquals("low", store["blur_level"])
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
        val play = SettingsModel(store, { false }, {}, hiddenActions = setOf("software_update"))
        val system = play.tabs.indexOfFirst { it.name == "System" }
        val rows = play.entries(system).map { it.row }
        assertFalse(rows.any { it is Row.Action && it.action == "software_update" })
        assertTrue(model.entries(system).any { it.row.let { r -> r is Row.Action && r.action == "software_update" } })
    }
}
