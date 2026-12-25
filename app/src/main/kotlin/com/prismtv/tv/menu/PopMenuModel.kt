package com.prismtv.tv.menu

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.MenuPlace
import com.prismtv.core.browse.MenuWords
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** A row of a menu: its words, its symbol (a Material Symbols name) and colour, and what it does. */
data class PopRow(
    val words: String,
    val symbol: String? = null,
    val red: Boolean = false,
    /** Dim words at the row's right end (Kodi's second label in a list with details: "Current"). */
    val note: String = "",
    /** A profile's picture in the symbol's place ("preset:<n>"; empty: the plain picture). */
    val avatar: String? = null,
    val run: () -> Unit,
) {
    companion object {
        /** A row whose symbol and colour come from its words, as every menu of the add-on's ([MenuWords]). */
        fun of(words: String, run: () -> Unit): PopRow = MenuWords.of(words).let { (symbol, red) -> PopRow(words, symbol, red, run = run) }
    }
}

/**
 * Where the card in focus is on the screen, in dp (the cards write it as they are laid out), for a menu to open by it
 * (the add-on's spotturn.menu_place). Not drawn state: read only when a menu opens.
 */
class CardSpot {
    @Volatile var x = 0f
    @Volatile var y = 0f
    @Volatile var w = 0f
    @Volatile var h = 0f
    @Volatile var stamp = 0L

    /** The card's own picture and the width it was asked at (a card stage grows out of it when nothing larger is in memory). */
    @Volatile var picture: String? = null
    @Volatile var pictureWidth = 0

    fun set(x: Float, y: Float, w: Float, h: Float, picture: String? = null, pictureWidth: Int = 0) {
        this.x = x
        this.y = y
        this.w = w
        this.h = h
        this.picture = picture
        this.pictureWidth = pictureWidth
        stamp = System.nanoTime()
    }

    /** The place for a menu of [n] rows by the card, or null when no card has said where it is. */
    fun place(n: Int): MenuPlace? = if (stamp == 0L || w <= 0f) null else MenuPlace.near(x, y, w, h, n)
}

/**
 * Prism TV's own menus (the add-on's menus.choose): the long-press menu of a card, and the short lists it leads to
 * (Rate). Over whatever page opened it, by what opened it (else in the middle); Up and Down move, OK runs the row
 * (the menu closes first, so a row can open another), Back closes.
 */
class PopMenuModel(private val motion: FocusMotion) {
    var rows by mutableStateOf<List<PopRow>>(emptyList())
        private set
    var heading by mutableStateOf("")
        private set

    /** Words under the heading (a full synopsis); the menu is then wider, in the middle of the screen. */
    var note by mutableStateOf("")
        private set
    var place by mutableStateOf<MenuPlace?>(null)
        private set
    var at by mutableIntStateOf(0)
        private set
    var isOpen by mutableStateOf(false)
        private set

    /** A list of long lines in the middle (the skin's select list, as an Upcoming day's), not a card's menu. */
    var wide by mutableStateOf(false)
        private set

    /** What Back does after closing (a page of a pop-up going back to its first page), or nothing more. */
    private var onBack: (() -> Unit)? = null

    fun show(
        rows: List<PopRow>, place: MenuPlace? = null, heading: String = "", at: Int = 0, note: String = "", wide: Boolean = false,
        back: (() -> Unit)? = null,
    ) {
        if (rows.isEmpty()) return
        onBack = back
        this.rows = rows
        this.heading = heading
        this.note = note
        this.wide = wide
        this.place = if (note.isEmpty() && !wide) place else null
        this.at = at.coerceIn(0, rows.size - 1)
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    /** A short pick list in the middle: the design page's action sheet (menus.pick), not a card's menu. */
    val sheet: Boolean get() = sheetFits(rows, place, heading, note, wide)

    companion object {
        /** Choices an action sheet holds (gen_dialogs SHEET_MAX); a longer list is the menu as before. */
        const val SHEET_MAX = 6

        /** Words under a sheet's heading it can hold (a line or two); longer words keep the menu's wide panel. */
        const val SHEET_NOTE = 110

        /** Plain words only: a row with a symbol, a picture, a note or in red keeps the menu's look. */
        fun sheetFits(rows: List<PopRow>, place: MenuPlace?, heading: String, note: String, wide: Boolean): Boolean =
            place == null && !wide && heading.isNotEmpty() && rows.size in 1..SHEET_MAX && note.length <= SHEET_NOTE &&
                rows.all { it.symbol == null && it.avatar == null && it.note.isEmpty() && !it.red }
    }

    fun onKey(k: Nav): Boolean {
        when (k) {
            // the list goes round (Trung, 13 Dec 2026: "Most menus should be a rail"; the skin's lists do)
            Nav.UP, Nav.DOWN -> {
                val way = if (k == Nav.UP) -1 else 1
                if (rows.size > 1) {
                    at = (at + way + rows.size) % rows.size
                    motion.moved(0f, way.toFloat())
                } else {
                    motion.bumped(0f, way.toFloat())
                }
            }
            Nav.OK -> rows.getOrNull(at)?.let { r ->
                close()
                r.run()
            }
            Nav.BACK -> {
                close()
                onBack?.invoke()
            }
            Nav.MENU -> close()
            else -> Unit
        }
        return true
    }
}
