package com.prismtv.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.looks.MaterialColour
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.MenuColour
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.looks.SystemColour
import com.prismtv.core.looks.TextSize
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Choice
import com.prismtv.core.settings.Glyph
import com.prismtv.core.settings.Group
import com.prismtv.core.settings.Row
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.settings.SubMenuItem
import com.prismtv.tv.Nav

/** One step of a slider page: its stored value, name and the line under the preview. */
data class StepItem(val stored: String, val title: String, val note: String)

/**
 * The slider pages with a preview (the Kodi add-on's prismtv/steps.py and textsize.py): Left and Right move the
 * knob, OK or Back keep the step it is on. Here the step applies as the knob moves, so the page and its preview
 * show it at once.
 */
enum class StepsKind(val title: String, val blurb: String, val first: String, val last: String) {
    COLOUR("System colour", "The colour of Settings, pop-ups, the source list and the keyboard.", "Light", "Automatic"),
    MATERIAL("Material design", "How see-through the bar, the buttons and the pills are.", "Clear", "Opaque"),
    // (Kodi 0.99.148, his "just clarify that in the settings": which steps change with the System colour)
    MATCOLOUR("Material colour", "The tint of the bar, the buttons and the pills. Light, Balanced and Dark never change; Clear Glass takes a tint from the System colour, except with Frosted Glass.", "System", "Clear"),
    BACKDROP("Settings background", "What Settings and the pages like it stand on.", "Plain", "See-through"),
    MENUCOLOUR("Menu colour", "The colour of the menu a long press opens. Light, Balanced and Dark never change; Clear Glass takes a tint from the System colour.", "Material", "Clear"),
    TEXTSIZE("Text size", "Prism TV will adjust its text to the size you choose below.", "A", "A"),
    HOMEVIEW("Home layout", "Spotlight: one row at a time under the title. Peek: the row under the title, the next one peeking in below. More rows: the title moves up and two or three rows show under it. Rows only: rows fill the screen under the bar.", "Spotlight", "Rows only");

    val items: List<StepItem>
        get() = when (this) {
            COLOUR -> SystemColour.entries.map { StepItem(it.stored, it.title, it.note) }
            MATERIAL -> MaterialDesign.entries.map { StepItem(it.stored, it.title, it.note) }
            MATCOLOUR -> MaterialColour.entries.map { StepItem(it.stored, it.title, it.note) }
            BACKDROP -> SettingsBackground.entries.map { StepItem(it.stored, it.title, it.note) }
            MENUCOLOUR -> MenuColour.STEPS.map { StepItem(it.stored, it.title, it.note) }
            TEXTSIZE -> TextSize.entries.map { StepItem(it.stored, it.title, "") }
            HOMEVIEW -> AndroidCatalogue.HOME_LAYOUT_ROW.choices.map { StepItem(it.value, it.name, "") }
        }

    companion object {
        /** The add-on's actions that open these pages. */
        fun forAction(action: String): StepsKind? = when (action) {
            "colour_page" -> COLOUR
            "material_page" -> MATERIAL
            "matcolour_page" -> MATCOLOUR
            "backdrop_page" -> BACKDROP
            "menucolour_page" -> MENUCOLOUR
            "textsize" -> TEXTSIZE
            "home_view_page" -> HOMEVIEW
            else -> null
        }
    }
}

/** What Settings shows: the list of sections or a section's rows, or a page opened from a row. */
sealed interface Page {
    data object Main : Page

    /** A list of choices for a row (a list setting, or a number's values); the chosen one has a tick. */
    data class Choices(val id: String, val title: String, val choices: List<Choice>) : Page

    /** A menu of switches (Hubs and pages, Spotlight titles...). */
    data class Switches(val menu: String) : Page

    /** A menu of rows. */
    data class Sub(val menu: String) : Page

    data class Steps(val kind: StepsKind) : Page
}

/** A row on the Main page, with the group it is in (the heading above it when it is the group's first). */
data class Entry(val row: Row, val group: Group, val headed: Boolean)

/**
 * Settings laid out as the launcher has it (Trung's answer of 9 Dec 2026, item 14 A): it opens on one list of its
 * sections (the add-on's seven tabs); OK opens a section's own page of rows; Back there returns to the list with
 * that section focused; Back on the list closes Settings. Every page: the focused row's tile and what it does on the
 * left, the rows on the right. Lists wrap. Settings reopens on the page it was on. Keys come in through [onKey];
 * nothing here draws.
 */
class SettingsModel(
    private val store: SettingsStore,
    /** Runs an action Settings does not handle itself; returns false where it is not built yet. */
    private val runAction: (String) -> Boolean,
    private val close: () -> Unit,
    /** Rows this edition leaves out, by action name or setting id (the Play edition: Software update's rows). */
    private val hiddenRows: Set<String> = emptySet(),
    /** What an action's row shows on its right (Check for updates: the version you have, or the one ready). */
    private val actionValue: (String) -> String? = { null },
    /** What the box and TV can do, for rows shown only where they can be used ("cap.*" ids; null: not one). */
    private val caps: (String) -> String? = { null },
    /** Opens Prism TV's keyboard for a typed setting (links, logins, a key). */
    private val type: (com.prismtv.tv.keyboard.TextAsk) -> Unit = {},
) {
    /** The sections (the add-on's tabs). */
    val tabs = AndroidCatalogue.tabs

    /** The section focused on the list, or open. */
    var tab by mutableIntStateOf(0)
        private set

    /** On the list of sections (true), or on a section's own page. */
    var onSections by mutableStateOf(true)
        private set

    /**
     * Reset to Defaults, the list's last row, has the focus (the Kodi add-on's 0.99.125, kept by Trung's notes of 27 Dec
     * 2026: "Keep Reset to Defaults"). The list goes round through it: Up on the first section lands here.
     */
    var onReset by mutableStateOf(false)
        private set

    private val rowAt = mutableStateMapOf<Int, Int>()
    val stack = mutableStateListOf<Page>(Page.Main)

    /** Focus on a list page (choices, switches, a menu). */
    var listAt by mutableIntStateOf(0)
        private set

    /** The step a slider page's knob is on. */
    var stepAt by mutableIntStateOf(0)
        private set

    /** A line shown for a moment at the bottom (something not built yet, typing that needs the keyboard). */
    var notice by mutableStateOf<String?>(null)

    /** Bumped on every notice, so the same line shown twice still stays its full time. */
    var noticeTick by mutableIntStateOf(0)
        private set

    val page: Page get() = stack.last()

    private fun value(id: String) = store[id]

    /** A setting's value (stored, or its default), for the pages that draw it. */
    fun storeValue(id: String): String = store[id]

    /** The stored values as they change: the screen watches them, as the store itself is not Compose state. */
    val stored: kotlinx.coroutines.flow.StateFlow<Map<String, String>> get() = store.values

    fun switchTitle(p: Page.Switches): String = AndroidCatalogue.switchMenus[p.menu]?.heading.orEmpty()

    fun subTitle(p: Page.Sub): String = AndroidCatalogue.subMenus[p.menu]?.heading.orEmpty()

    /** The rows of a tab that show now, with their groups. */
    fun entries(t: Int = tab): List<Entry> =
        AndroidCatalogue.shown(tabs[t], store.reader().let { read -> { id: String -> caps(id) ?: read(id) } }).flatMap { (group, rows) ->
            rows.filter { r -> ((r as? Row.Action)?.action ?: (r as? Row.Stored)?.id ?: (r as? Row.SubMenu)?.menu) !in hiddenRows }
                .mapIndexed { i, r -> Entry(r, group, headed = i == 0) }
        }

    fun rowFocus(): Int = (rowAt[tab] ?: 0).coerceIn(0, (entries().size - 1).coerceAtLeast(0))

    fun focusedEntry(): Entry? = if (onSections) null else entries().getOrNull(rowFocus())

    fun glyphOf(e: Entry): Glyph = AndroidCatalogue.glyph(e.row, e.group.label)

    /** What a row shows on its right. */
    fun valueOf(row: Row): String? = when (row) {
        is Row.Pick -> row.nameOf(value(row.id))
        is Row.Number -> value(row.id)
        is Row.Text -> when {
            value(row.id).isEmpty() -> "Not set"
            row.secret -> "Set"
            else -> value(row.id)
        }
        is Row.Action -> actionValue(row.action)
        else -> null
    }

    fun toggleOf(row: Row): Boolean? = (row as? Row.Toggle)?.let { value(it.id) == "true" }

    /**
     * A number's place on its slider, 0..1 (his word of 14 Dec 2026: "Some settings like trailer sound should be a
     * slider"; Kodi draws these as sliders): Left and Right move it a step while the row has the focus.
     */
    fun sliderOf(row: Row): Float? = (row as? Row.Number)?.let { n ->
        if (n.max <= n.min) null else ((value(n.id).toIntOrNull() ?: n.default) - n.min).toFloat() / (n.max - n.min)
    }

    /** Moves a number one step ([way] -1 or 1), kept on its steps and inside its ends; false at an end. */
    private fun nudge(n: Row.Number, way: Int): Boolean {
        val step = n.step.coerceAtLeast(1)
        val now = value(n.id).toIntOrNull() ?: n.default
        // back on its steps first (a value kept from another edition can fall between them)
        val onStep = n.min + ((now - n.min).coerceAtLeast(0) / step) * step
        val next = if (way > 0) (if (onStep < now) onStep + step else now + step) else (if (onStep < now) onStep else now - step)
        val kept = next.coerceIn(n.min, n.max)
        if (kept == now) return false
        store.set(n.id, kept.toString())
        return true
    }

    fun opensPage(row: Row): Boolean = row is Row.SwitchMenu || row is Row.SubMenu ||
        (row is Row.Action && row.label.endsWith("…"))

    // ---------------------------------------------------------------------------------------------- keys

    fun onKey(k: Nav): Boolean {
        when (val p = page) {
            Page.Main -> main(k)
            is Page.Choices -> choices(k, p)
            is Page.Switches -> switches(k, p)
            is Page.Sub -> sub(k, p)
            is Page.Steps -> steps(k, p)
        }
        return true
    }

    private fun main(k: Nav) {
        if (onSections) {
            when (k) {
                Nav.UP -> when {
                    onReset -> {
                        onReset = false
                        tab = tabs.size - 1
                    }
                    tab == 0 -> onReset = true
                    else -> tab -= 1
                }
                Nav.DOWN -> when {
                    onReset -> {
                        onReset = false
                        tab = 0
                    }
                    tab == tabs.size - 1 -> onReset = true
                    else -> tab += 1
                }
                Nav.OK -> if (onReset) action(RESET) else if (entries().isNotEmpty()) onSections = false
                Nav.RIGHT -> if (!onReset && entries().isNotEmpty()) onSections = false
                Nav.BACK -> close()
                else -> Unit
            }
            return
        }
        val list = entries()
        if (list.isEmpty()) {
            onSections = true
            return
        }
        val at = rowFocus()
        when (k) {
            Nav.UP -> rowAt[tab] = (at - 1 + list.size) % list.size
            Nav.DOWN -> rowAt[tab] = (at + 1) % list.size
            Nav.OK -> activate(list[at].row)
            Nav.LEFT, Nav.RIGHT -> (list[at].row as? Row.Number)?.let { nudge(it, if (k == Nav.RIGHT) 1 else -1) }
            Nav.BACK -> onSections = true
            else -> Unit
        }
    }

    private fun push(p: Page, focus: Int = 0) {
        stack.add(p)
        listAt = focus
    }

    private fun pop() {
        if (stack.size > 1) stack.removeAt(stack.size - 1)
        listAt = 0
    }

    fun show(text: String) {
        notice = text
        noticeTick++
    }

    private fun activate(row: Row) {
        when (row) {
            is Row.Toggle -> store.set(row.id, value(row.id) != "true")
            // Home layout: a page with a preview, as Appearance's (his ask, 23 Dec 2026)
            is Row.Pick -> if (row.id == AndroidCatalogue.HOME_LAYOUT) openSteps(StepsKind.HOMEVIEW)
            else push(Page.Choices(row.id, row.label, row.choices), row.choices.indexOfFirst { it.value == value(row.id) }.coerceAtLeast(0))
            is Row.Number -> show("Left and Right move the slider.")
            // the keyboard (Android's own where the box has one, so a phone or the remote's voice can type); a
            // secret is never shown again, and an empty answer for it keeps what was there
            is Row.Text -> type(
                com.prismtv.tv.keyboard.TextAsk(row.label, text = if (row.secret) "" else value(row.id), secret = row.secret, doneLabel = "Save") { typed ->
                    val t = typed.trim()
                    if (!(row.secret && t.isEmpty())) store.set(row.id, t)
                },
            )
            is Row.SwitchMenu -> push(Page.Switches(row.menu))
            is Row.SubMenu -> push(Page.Sub(row.menu))
            is Row.Action -> action(row.action)
            is Row.Status -> Unit
        }
    }

    private fun action(name: String) {
        val kind = StepsKind.forAction(name)
        if (kind != null) {
            openSteps(kind)
            return
        }
        // a menu row that opens a menu of switches (Sources › Music sources…, Photo sources…)
        if (name.startsWith(AndroidCatalogue.OPEN_SWITCHES)) {
            push(Page.Switches(name.removePrefix(AndroidCatalogue.OPEN_SWITCHES)))
            return
        }
        if (!runAction(name)) show("This part of Prism TV comes in a later step.")
    }

    fun openSteps(kind: StepsKind) {
        stack.add(Page.Steps(kind))
        val stored = when (kind) {
            StepsKind.COLOUR -> value(SystemColour.ID)
            StepsKind.MATERIAL -> value(MaterialDesign.ID)
            StepsKind.MATCOLOUR -> value(MaterialColour.ID)
            StepsKind.BACKDROP -> value(SettingsBackground.ID)
            StepsKind.MENUCOLOUR -> MenuColour.of(value(MenuColour.ID)).stored
            StepsKind.TEXTSIZE -> value(TextSize.ID)
            StepsKind.HOMEVIEW -> value(AndroidCatalogue.HOME_LAYOUT)
        }
        stepAt = kind.items.indexOfFirst { it.stored == stored }.coerceAtLeast(0)
    }

    private fun applyStep(kind: StepsKind, item: StepItem) {
        when (kind) {
            StepsKind.COLOUR -> store[SystemColour.ID] = item.stored
            StepsKind.MATERIAL -> store[MaterialDesign.ID] = item.stored
            StepsKind.MATCOLOUR -> store[MaterialColour.ID] = item.stored
            StepsKind.BACKDROP -> store.setSettingsBackground(item.stored)
            StepsKind.MENUCOLOUR -> store[MenuColour.ID] = item.stored
            StepsKind.TEXTSIZE -> store[TextSize.ID] = item.stored
            StepsKind.HOMEVIEW -> store[AndroidCatalogue.HOME_LAYOUT] = item.stored
        }
    }

    private fun steps(k: Nav, p: Page.Steps) {
        val items = p.kind.items
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val next = (stepAt + if (k == Nav.LEFT) -1 else 1).coerceIn(0, items.size - 1)
                if (next != stepAt) {
                    stepAt = next
                    applyStep(p.kind, items[next])
                }
            }
            Nav.OK, Nav.BACK -> pop()
            else -> Unit
        }
    }

    private fun choices(k: Nav, p: Page.Choices) {
        val n = p.choices.size
        when (k) {
            Nav.UP -> listAt = (listAt - 1 + n) % n
            Nav.DOWN -> listAt = (listAt + 1) % n
            Nav.OK -> {
                store[p.id] = p.choices[listAt].value
                pop()
            }
            Nav.BACK -> pop()
            else -> Unit
        }
    }

    /** The switches of a menu that show now: a switch whose parent is off hides. */
    /** A menu's switches; one whose "parent" is a box answer ("cap.*") shows only when the box can use it. */
    fun switchesOf(p: Page.Switches) = AndroidCatalogue.switchMenus[p.menu]?.switches.orEmpty()
        .filter { s -> s.parent.let { it == null || (caps(it) ?: value(it)) == "true" } }

    private fun switches(k: Nav, p: Page.Switches) {
        val list = switchesOf(p)
        if (list.isEmpty()) {
            if (k == Nav.BACK || k == Nav.OK) pop()
            return
        }
        val n = list.size
        when (k) {
            Nav.UP -> listAt = (listAt - 1 + n) % n
            Nav.DOWN -> listAt = (listAt + 1) % n
            Nav.OK -> {
                val s = list[listAt.coerceIn(0, n - 1)]
                store.set(s.id, value(s.id) != "true")
                listAt = listAt.coerceIn(0, switchesOf(p).size - 1)
            }
            Nav.BACK -> pop()
            else -> Unit
        }
    }

    /** A menu's rows that show now (the Sources menu's, each while its page is on). */
    fun itemsOf(p: Page.Sub): List<SubMenuItem> {
        val read = store.reader()
        return AndroidCatalogue.subMenus[p.menu]?.items.orEmpty()
            .filter { (it as? SubMenuItem.Action)?.visible?.holds { id -> caps(id) ?: read(id) } ?: true }
    }

    private fun sub(k: Nav, p: Page.Sub) {
        val list = itemsOf(p)
        if (list.isEmpty()) {
            if (k == Nav.BACK || k == Nav.OK) pop()
            return
        }
        val n = list.size
        when (k) {
            Nav.UP -> listAt = (listAt - 1 + n) % n
            Nav.DOWN -> listAt = (listAt + 1) % n
            Nav.OK -> when (val item = list[listAt]) {
                is SubMenuItem.Pick -> push(Page.Choices(item.id, item.label, item.choices), item.choices.indexOfFirst { it.value == value(item.id) }.coerceAtLeast(0))
                is SubMenuItem.Switch -> store.set(item.id, value(item.id) != "true")
                is SubMenuItem.Action -> action(item.action)
            }
            Nav.BACK -> pop()
            else -> Unit
        }
    }

    /**
     * Opens Settings (from Home, the Control Centre, or CI's pictures). No [tabName]: where it was. A section's name:
     * that section's page, its first row focused. [ROOT]: the list of sections. [steps]: that slider page over it.
     */
    fun openAt(tabName: String?, steps: StepsKind?) {
        if (tabName != null) {
            while (stack.size > 1) stack.removeAt(stack.size - 1)
            val i = tabs.indexOfFirst { it.name.equals(tabName, ignoreCase = true) }
            if (i >= 0) {
                tab = i
                rowAt[i] = 0
                onReset = false
                onSections = entries().isEmpty()
            } else if (tabName.equals(ROOT, ignoreCase = true)) {
                onSections = true
            }
        }
        if (steps != null) {
            while (stack.size > 1) stack.removeAt(stack.size - 1)
            onSections = false
            openSteps(steps)
        }
    }

    companion object {
        /** [openAt]'s name for the list of sections. */
        const val ROOT = "root"

        /** The action Reset to Defaults runs: it asks first ([runAction]'s owner shows the question). */
        const val RESET = "reset_defaults"
    }
}
