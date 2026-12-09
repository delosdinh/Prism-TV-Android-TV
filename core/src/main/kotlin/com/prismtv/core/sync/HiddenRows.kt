package com.prismtv.core.sync

import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.HideMark
import com.prismtv.core.net.obj
import com.prismtv.core.net.str

/**
 * Titles removed by hand from Continue Watching and Next Episodes (the add-on's hidden.py). Each remembers where it
 * was removed (the pause point, or the next episode); when that changes (you watch more) the title comes back by
 * itself. Kept per profile in the settings, as JSON: {"continue": {key: mark}, "next_up": {key: mark}}.
 */
class HiddenRows(private val keep: Keep) {
    /** {row: {key: mark}} as kept now. */
    fun snapshot(): Map<String, Map<String, String>> {
        val o = keep.json(ID)
        return ROWS.associateWith { row -> o[row].obj.orEmpty().mapValues { it.value.str } }
    }

    fun hide(h: HideMark) {
        if (h.row !in ROWS || h.key.isEmpty()) return
        val now = snapshot().mapValues { it.value.toMutableMap() }.toMutableMap()
        now.getOrPut(h.row) { mutableMapOf() }[h.key] = h.mark
        keep.putJson(ID, now.filterValues { it.isNotEmpty() })
    }

    companion object {
        const val ID = "hidden_rows"
        val ROWS = listOf("continue", "next_up")

        fun isHidden(data: Map<String, Map<String, String>>, row: String, key: String, mark: String): Boolean =
            data[row]?.get(key) == mark
    }
}
