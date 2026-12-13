package com.prismtv.tv.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.BarOrder
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.RowChoice
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Rows
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.SourceRows
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.menu.PopRow

/** Where the focus is on Edit Home: the hubs' tabs, the rows, or the buttons under the hub. */
enum class EditArea { TABS, ROWS, BUTTONS }

/**
 * Edit Home (the add-on's edithome.EditHomeWindow, the skin's prismtv-edithome.xml): the hubs as tabs, the open
 * hub's rows on the right. OK on a row picks it up, Up / Down move it, OK (or Back) drops it there; hold OK (or
 * Menu) for a row's options (show or hide, card style, Top 10, move, remove). Left from the rows reaches Add a row,
 * Reset and Done. Hold OK on a hub's tab switches the hub on or off. Each change is kept at once.
 */
class EditHomeModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    /** A list over the page: its rows, heading and the row focused first. */
    private val menu: (List<PopRow>, String, Int) -> Unit,
    /** After a change is kept: Home follows. */
    private val changed: () -> Unit,
    private val close: () -> Unit,
    /**
     * Add a Row's rows from the person's add-ons (false) or from collections (true): network, so asked on a worker.
     * None where there is no web (tests).
     */
    private val choices: suspend (Boolean) -> List<RowChoice> = { emptyList() },
    /** Runs a job off the keys (the app's lifecycle scope). */
    private val background: (suspend () -> Unit) -> Unit = {},
    /** A short note at the top of the screen. */
    private val notice: (String) -> Unit = {},
    /** Make Your Own: the builder for a hub's new row, or for a made row ([RowSpec] given); null where there is none. */
    private val builder: RowBuilder? = null,
    /** The keyboard, for a group's name. */
    private val ask: (com.prismtv.tv.keyboard.TextAsk) -> Unit = {},
    /** A row's titles for Add a Row's preview; null when they could not be had. */
    private val preview: suspend (RowSpec) -> List<com.prismtv.core.browse.Title>? = { null },
) {
    val hubs = HomeLayout.HUBS

    /** Add a Row's page (over Edit Home), and Edit… on a made row. */
    val adding = AddRowModel(
        motion, choices, preview, background, notice, builder,
        present = { h -> layout[h].orEmpty().map { it.uid }.toSet() },
        add = { h, row ->
            keep(if (row.id == RowSpec.ADDON || row.id == RowSpec.CUSTOM) HomeLayout.addRow(layout, h, row) else HomeLayout.add(layout, h, row.id))
            rowAt = rows.size - 1
            area = EditArea.ROWS
        },
        group = { list -> chooseGroup(list, emptySet()) },
        replace = { at, row -> keep(HomeLayout.replace(layout, hub, at, row)) },
        closed = {},
    )

    var layout by mutableStateOf(HomeLayout.read(""))
        private set
    var area by mutableStateOf(EditArea.ROWS)
        private set
    var hubAt by mutableIntStateOf(0)
        private set
    var rowAt by mutableIntStateOf(0)
        private set
    var buttonAt by mutableIntStateOf(0)
        private set

    /**
     * Edit the Bar (the add-on's baredit.py: the same page with one list): every page in its order, the bar's first,
     * then the menu tab's, then the ones off. OK picks a page up; Up and Down carry it along the bar, over its end
     * into the menu, over the menu's end to Off; OK drops it. Hold OK puts a page straight into a place.
     */
    var bar by mutableStateOf(false)
        private set

    /** The bar's pages in order, each where it sits (Edit the Bar's list). */
    var pages by mutableStateOf(BarOrder.defaults())
        private set

    /** The row being moved, or null. */
    var moving by mutableStateOf<Int?>(null)
        private set

    val hub: String get() = hubs[hubAt]
    val rows: List<RowSpec> get() = layout[hub].orEmpty()

    /** How many rows the list has (Edit the Bar: pages). */
    private val count: Int get() = if (bar) pages.size else rows.size

    /** The menu tab's name (Prism, More, Extras or Explore). */
    val menuName: String get() = BarOrder.moreName(store[BarOrder.MORE_NAME])

    /** "8 of 10 rows shown"; Edit the Bar: "5 in the bar  ·  3 in the Prism menu  ·  1 off". */
    val info: String
        get() = if (bar) BarOrder.summary(pages, menuName)
        else "${rows.count { !it.hidden }} of ${rows.size} rows shown"

    val hint: String
        get() = when {
            moving != null -> "Move with up and down. Press OK to drop it here."
            bar -> "OK picks a page up  ·  Up and Down carry it along the bar, into the $menuName menu, and to Off  ·  OK drops it. Watch Now is always first."
            else -> "OK moves a row  ·  Hold OK on a row for its options  ·  Back goes up to the hubs  ·  Hold OK on a hub to switch it on or off"
        }

    val buttons: List<String> get() = if (bar) BAR_BUTTONS else BUTTONS

    fun hubOn(id: String): Boolean = id == "watch" || store[HUB + id].ifEmpty { "true" } == "true"

    /** Edit the Bar (Settings › Home › Edit the bar). */
    fun openBar() {
        bar = true
        pages = BarOrder.pages(BarOrder.read(store[BarOrder.ID]), ::hubOn) { store.bool(BarOrder.menuId(it)) }
        rowAt = 0
        buttonAt = 0
        moving = null
        area = EditArea.ROWS
    }

    fun open(hubId: String? = null) {
        if (adding.isOpen) adding.close()
        bar = false
        layout = HomeLayout.read(store[HomeLayout.ID])
        hubAt = hubs.indexOf(hubId).coerceAtLeast(0)
        rowAt = 0
        buttonAt = 0
        moving = null
        area = EditArea.ROWS
    }

    private fun keep(now: Map<String, List<RowSpec>>) {
        layout = now
        store[HomeLayout.ID] = HomeLayout.write(now)
        changed()
    }

    fun onKey(k: Nav): Boolean {
        if (adding.isOpen) return adding.onKey(k)
        moving?.let { return onMoving(k, it) }
        when (area) {
            EditArea.TABS -> onTabs(k)
            EditArea.ROWS -> onRows(k)
            EditArea.BUTTONS -> onButtons(k)
        }
        return true
    }

    /** Hold OK (the add-on's long-press): a row's options, or a hub switched on or off. */
    fun onHold() {
        if (adding.isOpen) return
        when (area) {
            EditArea.ROWS -> if (moving == null) { if (bar) pageMenu() else rowMenu() }
            EditArea.TABS -> toggleHub()
            EditArea.BUTTONS -> Unit
        }
    }

    private fun onTabs(k: Nav) {
        when (k) {
            // the tabs go round (Trung, 13 Dec 2026: "Most menus should be a rail")
            Nav.LEFT, Nav.RIGHT -> {
                val to = if (hubs.size > 1) (hubAt + (if (k == Nav.LEFT) -1 else 1) + hubs.size) % hubs.size else -1
                if (to in hubs.indices) {
                    hubAt = to
                    rowAt = 0
                    motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                } else {
                    motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                }
            }
            Nav.DOWN, Nav.OK -> {
                area = if (rows.isEmpty()) EditArea.BUTTONS else EditArea.ROWS
                motion.moved(0f, 1f)
            }
            Nav.MENU -> toggleHub()
            Nav.BACK -> close()
            else -> Unit
        }
    }

    private fun onRows(k: Nav) {
        val n = count
        when (k) {
            // the list wraps round, as the add-on's: Up on the first row goes to the last one
            Nav.UP, Nav.DOWN -> if (n > 1) {
                rowAt = (rowAt + (if (k == Nav.UP) -1 else 1) + n) % n
                motion.moved(0f, if (k == Nav.UP) -1f else 1f)
            }
            Nav.LEFT -> {
                area = EditArea.BUTTONS
                buttonAt = buttons.size - 1
                motion.moved(-1f, 0f)
            }
            Nav.OK -> if (rowAt in 0 until n) moving = rowAt
            Nav.MENU -> if (bar) pageMenu() else rowMenu()
            Nav.BACK -> if (bar) close() else {
                area = EditArea.TABS
                motion.moved(0f, -1f)
            }
            else -> Unit
        }
    }

    private fun onButtons(k: Nav) {
        when (k) {
            Nav.LEFT -> if (buttonAt > 0) {
                buttonAt--
                motion.moved(-1f, 0f)
            } else if (count > 0) {
                // round to the list on the far right (Trung, 13 Dec 2026: "Most menus should be a rail")
                area = EditArea.ROWS
                motion.moved(-1f, 0f)
            } else {
                motion.bumped(-1f, 0f)
            }
            Nav.RIGHT -> if (buttonAt < buttons.size - 1) {
                buttonAt++
                motion.moved(1f, 0f)
            } else if (count > 0) {
                area = EditArea.ROWS
                motion.moved(1f, 0f)
            }
            Nav.UP -> if (!bar) {
                area = EditArea.TABS
                motion.moved(0f, -1f)
            }
            Nav.OK -> when (buttons.getOrNull(buttonAt)) {
                "Add a row" -> addRow()
                "Reset" -> askReset()
                else -> close()
            }
            Nav.BACK -> if (bar) close() else {
                area = EditArea.TABS
                motion.moved(0f, -1f)
            }
            else -> Unit
        }
    }

    private fun onMoving(k: Nav, at: Int): Boolean {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                val step = if (k == Nav.UP) -1 else 1
                val to = at + step
                if (bar) {
                    // along its place, or over its end into the next place (the list's end: nothing)
                    val (now, there) = BarOrder.moved(pages, at, step)
                    if (now == pages) motion.bumped(0f, step.toFloat()) else {
                        keepBar(now)
                        moving = there
                        rowAt = there
                        motion.moved(0f, step.toFloat())
                    }
                } else if (to in 0 until count) {
                    keep(HomeLayout.move(layout, hub, at, step))
                    moving = to
                    rowAt = to
                    motion.moved(0f, step.toFloat())
                } else {
                    motion.bumped(0f, step.toFloat())
                }
            }
            Nav.OK, Nav.BACK -> moving = null
            else -> Unit
        }
        return true
    }

    private fun rowMenu() {
        val at = rowAt
        val row = rows.getOrNull(at) ?: return
        val others = Shape.entries.filter { it != row.shape }
        val list = buildList {
            add(PopRow.of(if (row.hidden) "Show this row" else "Hide this row") { keep(HomeLayout.toggleHidden(layout, hub, at)) })
            others.forEach { s -> add(PopRow.of(HomeLayout.SHAPE_USE.getValue(s)) { keep(HomeLayout.setShape(layout, hub, at, s)) }) }
            if (row.id == RowSpec.CUSTOM && builder != null) {
                add(PopRow("Edit…", "tune") { adding.open(hub, at to row) })
            }
            add(PopRow.of("Move") { moving = at })
            add(PopRow("Remove from ${HomeLayout.HUB_NAMES[hub]}", "delete", red = true) {
                keep(HomeLayout.remove(layout, hub, at))
                rowAt = rowAt.coerceAtMost((rows.size - 1).coerceAtLeast(0))
            })
            if (HomeLayout.canTop10(row)) {
                add(PopRow.of(if (row.top10) "Show as a normal row" else "Show as Top 10") { keep(HomeLayout.setTop10(layout, hub, at, !row.top10)) })
            }
            if (row.group) {
                add(PopRow(if (row.posters) "Show as catalogue tiles" else "Show all titles as posters", if (row.posters) "view_carousel" else "grid_view") {
                    keep(HomeLayout.setGroupPosters(layout, hub, at, !row.posters))
                })
            }
        }
        menu(list, row.title, 0)
    }

    /** Add a Row (the add-on's addrow.py page): Built In, Collections, Your Add-ons and Make Your Own. */
    private fun addRow() = adding.open(hub)

    /**
     * Group catalogues into one row: tick the catalogues (each a tile in the row, opening its titles), then name the
     * row; the shared words of their names to start (Add a Row's _add_group: a multi-select, then the keyboard).
     */
    private fun chooseGroup(list: List<RowChoice>, picked: Set<Int>, at: Int = 0) {
        val many = list.map { it.addon }.distinct().size > 1
        val ticks = list.mapIndexed { i, c ->
            val on = i in picked
            PopRow(c.title + if (many) "  ·  ${c.addon}" else "", if (on) "check_circle" else "radio_button_unchecked") {
                chooseGroup(list, if (on) picked - i else picked + i, i)
            }
        }
        val next = PopRow(if (picked.isEmpty()) "Pick the catalogues first" else "Next: name the row", "arrow_forward") {
            if (picked.isEmpty()) chooseGroup(list, picked, list.size) else nameGroup(picked.sorted().map { list[it] })
        }
        menu(ticks + next, "Choose the catalogues for this row", at)
    }

    private fun nameGroup(chosen: List<RowChoice>) {
        val entries = chosen.map { RowSpec.entryOf(it.row) }
        ask(com.prismtv.tv.keyboard.TextAsk("Row name", text = RowSpec.groupName(entries.map { it[2] })) { typed ->
            val name = typed.trim()
            if (name.isEmpty()) return@TextAsk
            val row = RowSpec.group(entries, name)
            val where = HomeLayout.HUB_NAMES[hub]
            if (rows.any { it.uid == row.uid }) {
                notice("That row is already on $where")
                return@TextAsk
            }
            keep(HomeLayout.addRow(layout, hub, row))
            rowAt = rows.size - 1
            area = EditArea.ROWS
            notice("Added to $where: $name")
        })
    }

    /** The settings the bar reads (bar_order, hub_<page>, more_<page>), only those that changed. */
    private fun keepBar(now: List<BarOrder.Page>) {
        pages = now
        BarOrder.changes(now).forEach { (id, value) -> if (store[id] != value) store[id] = value }
        changed()
    }

    /** Hold OK on a page: put it in the bar, in the menu tab or off, or move it. */
    private fun pageMenu() {
        val at = rowAt
        val page = pages.getOrNull(at) ?: return
        val places = BarOrder.Place.entries.filter { it != page.place }.map { place ->
            val words = when (place) {
                BarOrder.Place.BAR -> "Put it in the bar"
                BarOrder.Place.MENU -> "Put it in the $menuName menu"
                BarOrder.Place.OFF -> "Switch it off"
            }
            PopRow(words, when (place) { BarOrder.Place.BAR -> "view_carousel"; BarOrder.Place.MENU -> "menu_open"; BarOrder.Place.OFF -> "do_not_disturb_on" }) {
                val now = BarOrder.placed(pages, at, place)
                keepBar(now)
                rowAt = now.indexOfFirst { it.id == page.id }.coerceAtLeast(0)
            }
        }
        menu(places + PopRow.of("Move") { moving = at }, BarOrder.NAMES[page.id].orEmpty(), 0)
    }

    private fun askReset() {
        if (bar) {
            menu(
                listOf(
                    PopRow("Reset", "replay", red = true) {
                        keepBar(BarOrder.defaults())
                        rowAt = 0
                    },
                    PopRow.of("Cancel") {},
                ),
                "Put the bar and the $menuName menu back to their default pages and order?", 1,
            )
            return
        }
        menu(
            listOf(
                PopRow("Reset", "replay", red = true) {
                    keep(HomeLayout.reset(layout, hub))
                    rowAt = 0
                },
                PopRow.of("Cancel") {},
            ),
            "Put ${HomeLayout.HUB_NAMES[hub]} back to its default rows?", 1,
        )
    }

    private fun toggleHub() {
        val id = hub
        if (id == "watch") return
        store[HUB + id] = (!hubOn(id)).toString()
        changed()
    }

    companion object {
        val BUTTONS = listOf("Add a row", "Reset", "Done")
        val BAR_BUTTONS = listOf("Reset", "Done")
        private const val HUB = "hub_"
    }
}
