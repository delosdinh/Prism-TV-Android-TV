package com.prismtv.tv.keyboard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.keyboard.RecentSearches
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/**
 * A search's recent searches while nothing is typed (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Search history
 * somewhere for everywhere search is"): down the side keyboard's empty right half, a clock and the search on each row,
 * "Clear Recent Searches" as the last. Right from the keys' last column goes to them; Up and Down along; Left or Back
 * to the keys again; OK on one hands that search to the keyboard (which puts it in the field, the focus on its blue key:
 * Trung, 30 Dec 2026), on Clear forgets them all and gives the focus back to the keys.
 * Over the bottom (QWERTY) keyboard they stand [across] in a bar instead, eight and Clear, [IN_BAR] in view: Up from
 * the digits reaches it, Left and Right along, Down or Back to the keys.
 */
class RecentList(
    private val store: () -> RecentSearches?,
    private val motion: FocusMotion,
) {
    /** How many searches show (the Clear row comes after them). */
    private var most = RecentSearches.SIDE_ROWS

    /** A bar over the bottom keyboard's keys rather than a list down the side keyboard's right half. */
    var across by mutableStateOf(false)
        private set

    /** The bar's first search in view ([IN_BAR] show; it scrolls with the focus). */
    var first by mutableIntStateOf(0)
        private set

    /** The search whose list this is ([RecentSearches.KINDS]); empty: none. */
    var kind by mutableStateOf("")
        private set

    var items by mutableStateOf<List<String>>(emptyList())
        private set

    /** The row in focus while [lit]; [items]'s size is the Clear row. */
    var at by mutableIntStateOf(0)
        private set

    /** The list has the focus. */
    var lit by mutableStateOf(false)
        private set

    /** The searches, then the Clear row; none when nothing is kept. */
    val rows: List<String> get() = if (items.isEmpty()) emptyList() else items + RecentSearches.CLEAR

    /** The search in focus (not the Clear row), for its menu. */
    val held: String? get() = if (lit) items.getOrNull(at) else null

    /** The list for [kind] (an ask opening); empty for an ask that keeps none. [across]: the bottom keyboard's bar. */
    fun show(kind: String, across: Boolean = false) {
        this.kind = kind
        this.across = across
        most = if (across) RecentSearches.BAR_ROWS else RecentSearches.SIDE_ROWS
        lit = false
        at = 0
        first = 0
        reload()
    }

    fun reload() {
        items = if (kind.isEmpty()) emptyList() else runCatching { store()?.get(kind, most) }.getOrNull().orEmpty()
        if (items.isEmpty()) lit = false
        at = at.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        follow()
    }

    /** The bar's view keeps the focused search in it. */
    private fun follow() {
        if (at < first) first = at
        if (at >= first + IN_BAR) first = at - IN_BAR + 1
        first = first.coerceIn(0, (rows.size - IN_BAR).coerceAtLeast(0))
    }

    /** Right from the side keys (Up from the bottom keys' digits): the first row takes the focus (true), if any. */
    fun enter(): Boolean {
        if (items.isEmpty()) return false
        lit = true
        at = 0
        first = 0
        if (across) motion.moved(0f, -1f) else motion.moved(1f, 0f)
        return true
    }

    fun leave() {
        lit = false
    }

    /** [text] searched for (a search that ran, or what was picked from its results). */
    fun add(text: String) {
        if (kind.isEmpty() || text.isBlank()) return
        runCatching { store()?.add(kind, text) }
        reload()
    }

    fun remove(text: String) {
        runCatching { store()?.remove(kind, text) }
        reload()
    }

    /** Every search of this list forgotten; the focus back on the keys. */
    fun clear() {
        runCatching { store()?.clear(kind) }
        reload()
        lit = false
    }

    /** A key while the list has the focus: the search OK chose, else null. */
    fun key(k: Nav): String? {
        val n = rows.size
        if (across) {
            when (k) {
                Nav.LEFT -> if (at > 0) {
                    at--
                    motion.moved(-1f, 0f)
                } else {
                    motion.bumped(-1f, 0f)
                }
                Nav.RIGHT -> if (at < n - 1) {
                    at++
                    motion.moved(1f, 0f)
                } else {
                    motion.bumped(1f, 0f)
                }
                Nav.DOWN, Nav.BACK -> {
                    lit = false
                    motion.moved(0f, 1f)
                }
                Nav.UP -> motion.bumped(0f, -1f)
                Nav.OK, Nav.PLAY_PAUSE -> if (at >= items.size) clear() else return items.getOrNull(at)
                else -> Unit
            }
            follow()
            return null
        }
        when (k) {
            Nav.UP -> if (at > 0) {
                at--
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (at < n - 1) {
                at++
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.LEFT, Nav.BACK -> {
                lit = false
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> motion.bumped(1f, 0f)
            Nav.OK, Nav.PLAY_PAUSE -> {
                if (at >= items.size) clear() else return items.getOrNull(at)
            }
            else -> Unit
        }
        return null
    }

    companion object {
        /** Searches in view in the bottom keyboard's bar (the Kodi skin's word bar: four, 415 px each). */
        const val IN_BAR = 4
    }
}
