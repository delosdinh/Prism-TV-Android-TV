package com.prismtv.tv.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.RowChoice
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Rows
import com.prismtv.core.browse.SourceRows
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import kotlinx.coroutines.delay

/** What a line on Add a Row's right side is. */
enum class AddKind { BUILT, ADDON, GROUP, MENU, FIELD, ACTION, NONE }

/** One line on Add a Row's right side: its words, the line under them, the value on the right, "✓ Added". */
data class AddLine(
    val label: String,
    val sub: String = "",
    val value: String = "",
    val kind: AddKind,
    val added: Boolean = false,
    val id: String = "",
    val choice: RowChoice? = null,
    /** A source's menu (Your Add-ons): the source it opens, "" for back to all of them. */
    val menu: String? = null,
    val run: (() -> Unit)? = null,
)

/**
 * Add a Row (the add-on's addrow.AddRowWindow, gen_addrow.py's tvOS Settings layout): the tabs Built In, Collections,
 * Your Add-ons and Make Your Own; the rows (or the builder's fields) as pills on the right; a preview of the focused
 * row's first titles on the left, once the focus has stayed a moment. OK on a row adds it ("✓ Added"); moving along
 * the tabs opens them. Back goes up to the tabs (or back to all sources), then closes the page.
 */
class AddRowModel(
    private val motion: FocusMotion,
    /** Collections' (true) or the add-ons' (false) rows: network, asked on a worker. */
    private val choices: suspend (Boolean) -> List<RowChoice>,
    /** A row's titles for the preview; null when they could not be had. */
    private val load: suspend (RowSpec) -> List<Title>?,
    private val background: (suspend () -> Unit) -> Unit,
    private val notice: (String) -> Unit,
    /** Make Your Own's fields; null where there is none (no TMDb). */
    private val builder: RowBuilder?,
    /** The uids of the rows in the hub now. */
    private val present: (String) -> Set<String>,
    /** Puts a row in the hub (a built-in one by its id). */
    private val add: (String, RowSpec) -> Unit,
    /** Group Catalogues Into One Row: Edit Home's ticks, then the name. */
    private val group: (List<RowChoice>) -> Unit,
    /** A made row being edited is saved (its place in the hub, the row). */
    private val replace: (Int, RowSpec) -> Unit,
    /** The page has closed. */
    private val closed: () -> Unit,
) {
    var isOpen by mutableStateOf(false)
        private set
    var heading by mutableStateOf("")
        private set
    var tabAt by mutableIntStateOf(0)
        private set
    var onTabs by mutableStateOf(false)
        private set
    var at by mutableIntStateOf(0)
        private set
    var lines by mutableStateOf<List<AddLine>>(emptyList())
        private set

    /** The preview: the first titles, the row's name, where it comes from, and a note (Loading…, nothing here). */
    var preview by mutableStateOf<List<Title>>(emptyList())
        private set
    var previewName by mutableStateOf("")
        private set
    var previewFrom by mutableStateOf("")
        private set
    var previewNote by mutableStateOf("")
        private set

    private var hub = "watch"
    private var editing: Int? = null
    private val found = HashMap<Int, List<RowChoice>>()
    private val asking = HashSet<Int>()
    private var menu: String? = null

    /** Make Your Own's builder has been started on this opening (its choices stay while other tabs are looked at). */
    private var made = false
    private var previewKey: String? = null
    private var focusTurn = 0

    val tabs: List<String> get() = TABS

    fun open(hubId: String, edit: Pair<Int, RowSpec>? = null) {
        hub = hubId
        editing = edit?.first
        heading = if (edit != null) "Edit Row" else "Add a Row to ${HomeLayout.HUB_NAMES[hubId]}"
        tabAt = if (edit != null) MAKE else BUILT
        onTabs = false
        menu = null
        found.clear()
        made = false
        isOpen = true
        if (edit != null) {
            made = true
            builder?.start(hubId, edit.second, ::builderShown) { row -> saveEdit(row) }
        } else fill()
    }

    fun close() {
        isOpen = false
        focusTurn++
        closed()
    }

    // -- the right side

    private fun fill(select: Int = 0) {
        when (tabAt) {
            MAKE -> {
                val b = builder
                if (b == null) show(listOf(AddLine("Make Your Own needs your TMDb key", "Add it in Settings › Accounts.", kind = AddKind.NONE)))
                else if (!made) {
                    made = true
                    b.start(hub, null, ::builderShown) { row -> addMade(row) }
                } else b.refresh(select)
            }
            BUILT -> show(builtLines(), select)
            else -> {
                val collections = tabAt == COLLECTIONS
                val list = found[tabAt]
                if (list == null) {
                    show(listOf(AddLine("Loading…", kind = AddKind.NONE)))
                    ask(tabAt, collections)
                    return
                }
                val lines = if (collections) list.map(::catalogueLine) else sourceLines(list)
                show(lines.ifEmpty {
                    listOf(AddLine("Nothing to add here", if (collections) "Sign in to Nuvio, or add a Collections link (Settings › Sources)."
                    else "None of your add-ons has a movie or series catalogue for Home.", kind = AddKind.NONE))
                }, select)
            }
        }
    }

    private fun ask(tab: Int, collections: Boolean) {
        if (!asking.add(tab)) return
        background {
            val got = try {
                choices(collections)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            } finally {
                asking.remove(tab)
            }
            found[tab] = got
            if (isOpen && tabAt == tab) fill()
        }
    }

    private fun builtLines(): List<AddLine> {
        val here = present(hub)
        return Rows.NAMES.map { (id, title) ->
            AddLine(title, Rows.whereFrom(id), kind = AddKind.BUILT, added = id in here, id = id)
        }
    }

    private fun catalogueLine(c: RowChoice) =
        AddLine(c.title, "From ${c.addon}", kind = AddKind.ADDON, added = c.row.uid in present(hub), choice = c)

    /**
     * Your Add-ons: a line per source (Nuvio, Stremio, typed links) with its add-ons' names, then that source's
     * catalogues with a way back on top; one source only: its catalogues at once (addrow._source_rows).
     */
    private fun sourceLines(list: List<RowChoice>): List<AddLine> {
        val groups = list.groupBy { it.source }.toList()
            .sortedBy { SourceRows.SOURCE_ORDER.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
        if (groups.isEmpty()) return emptyList()
        if (groups.size == 1) menu = groups[0].first
        val open = menu
        if (open == null) {
            return groups.map { (source, rows) ->
                val names = rows.map { it.addon }.distinct()
                AddLine(source, names.take(4).joinToString(", ") + if (names.size > 4) " and ${names.size - 4} more" else "",
                    value = rows.size.toString(), kind = AddKind.MENU, menu = source)
            }
        }
        val rows = groups.firstOrNull { it.first == open }?.second.orEmpty()
        return buildList {
            if (groups.size > 1) add(AddLine("‹  All sources", "You are in: $open", kind = AddKind.MENU, menu = ""))
            if (rows.size > 1) add(AddLine("Group Catalogues Into One Row", "One tile per catalogue, e.g. every MCU phase in one row", kind = AddKind.GROUP))
            rows.forEach { add(catalogueLine(it)) }
        }
    }

    /** The builder's fields, as Make Your Own's lines. */
    private fun builderShown(rows: List<BuilderRow>, select: Int) {
        if (!isOpen || tabAt != MAKE) return
        show(rows.map { r -> AddLine(r.label, r.sub, r.value, if (r.action) AddKind.ACTION else AddKind.FIELD, run = r.run) }, select)
    }

    private fun show(rows: List<AddLine>, select: Int = 0) {
        lines = rows
        at = select.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        previewKey = null
        settle()
    }

    // -- the preview: once the focus has stayed a moment (addrow._watch_focus: 0.35 s)

    private fun keyAt(): String {
        if (tabAt == MAKE) return "make:" + (builder?.current()?.uid ?: "none")
        val l = lines.getOrNull(at) ?: return "tab:$tabAt"
        return "$tabAt:${l.kind}:${l.id.ifEmpty { l.choice?.row?.uid ?: l.label }}"
    }

    private fun settle() {
        val turn = ++focusTurn
        background {
            delay(SETTLE_MS)
            if (turn != focusTurn || !isOpen) return@background
            val key = keyAt()
            if (key == previewKey) return@background
            previewKey = key
            loadPreview(key)
        }
    }

    private suspend fun loadPreview(key: String) {
        val l = lines.getOrNull(at)
        val make = tabAt == MAKE
        val (name, from) = if (make) builder?.previewWords() ?: ("" to "") else (l?.label.orEmpty() to l?.sub.orEmpty())
        fun set(list: List<Title>, n: String, f: String, note: String) {
            preview = list.take(PREVIEW_MAX)
            previewName = n
            previewFrom = f
            previewNote = note
        }
        when {
            l?.kind == AddKind.GROUP -> return set(emptyList(), name, from, "Pick the catalogues next: each one becomes a tile in the row and opens its titles.")
            l?.kind == AddKind.MENU -> return set(emptyList(), name, from, "")
            make && builder?.current() == null ->
                return set(emptyList(), name, from, "Pick a genre, service, language or the like and a preview appears here.")
            !make && (l == null || l.kind == AddKind.NONE) -> return set(emptyList(), "", "", "")
        }
        val spec = when {
            make -> builder?.current()
            l?.kind == AddKind.BUILT -> RowSpec(l.id, HomeLayout.defaultShape(l.id))
            else -> l?.choice?.row
        } ?: return set(emptyList(), name, from, "")
        set(emptyList(), name, from, "Loading…")
        val got = try {
            load(spec)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (!isOpen || previewKey != key) return
        when {
            got == null -> set(emptyList(), name, from, "Couldn’t load this row right now.")
            else -> set(got.filterNot { Rows.isViewAll(it) }, name, from, if (got.isEmpty()) "Nothing in this row right now." else "")
        }
    }

    // -- keys

    fun onKey(k: Nav): Boolean {
        if (onTabs) onTabsKey(k) else onLinesKey(k)
        return true
    }

    private fun onTabsKey(k: Nav) {
        when (k) {
            // moving along the tabs opens them, as the hub bar (no OK needed); they go round (his rail rule)
            Nav.LEFT, Nav.RIGHT -> {
                if (editing != null) return motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                tabAt = (tabAt + (if (k == Nav.LEFT) -1 else 1) + TABS.size) % TABS.size
                motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                fill()
            }
            Nav.DOWN, Nav.OK -> {
                onTabs = false
                motion.moved(0f, 1f)
            }
            Nav.BACK -> close()
            else -> Unit
        }
    }

    private fun onLinesKey(k: Nav) {
        val n = lines.size
        when (k) {
            // the list goes round: Up on the first line is the last one
            Nav.UP, Nav.DOWN -> if (n > 1) {
                at = (at + (if (k == Nav.UP) -1 else 1) + n) % n
                motion.moved(0f, if (k == Nav.UP) -1f else 1f)
                settle()
            } else {
                motion.bumped(0f, if (k == Nav.UP) -1f else 1f)
            }
            Nav.OK -> lines.getOrNull(at)?.let(::press)
            Nav.BACK -> {
                // inside a source's catalogues: back to all the sources; else up to the tabs
                if (tabAt == ADDONS && menu != null && lines.any { it.kind == AddKind.MENU }) {
                    menu = null
                    fill()
                } else if (editing != null) {
                    close()
                } else {
                    onTabs = true
                    motion.moved(0f, -1f)
                }
            }
            else -> Unit
        }
    }

    private fun press(l: AddLine) {
        when (l.kind) {
            AddKind.FIELD, AddKind.ACTION -> l.run?.invoke()
            AddKind.BUILT, AddKind.ADDON -> addLine(l)
            AddKind.GROUP -> group(lines.mapNotNull { it.choice })
            AddKind.MENU -> {
                menu = l.menu?.ifEmpty { null }
                fill()
            }
            AddKind.NONE -> Unit
        }
    }

    private fun addLine(l: AddLine) {
        val where = HomeLayout.HUB_NAMES[hub]
        if (l.added) return notice("Already on $where")
        val spec = if (l.kind == AddKind.BUILT) RowSpec(l.id, HomeLayout.defaultShape(l.id)) else l.choice?.row ?: return
        add(hub, spec)
        lines = lines.map { if (it === l) it.copy(added = true) else it }
        notice("Added to $where: ${l.label}")
    }

    private fun addMade(row: RowSpec): Boolean {
        if (row.uid in present(hub)) {
            notice("That row is already on ${HomeLayout.HUB_NAMES[hub]}")
            return false
        }
        add(hub, row)
        return true
    }

    private fun saveEdit(row: RowSpec): Boolean {
        editing?.let { replace(it, row) }
        close()
        return true
    }

    companion object {
        val TABS = listOf("Built In", "Collections", "Your Add-ons", "Make Your Own")
        const val BUILT = 0
        const val COLLECTIONS = 1
        const val ADDONS = 2
        const val MAKE = 3
        const val PREVIEW_MAX = 6
        const val SETTLE_MS = 350L
    }
}
