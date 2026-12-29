package com.prismtv.core.keyboard

import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.body
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str

/**
 * Recent searches, for every search Prism TV has (the Kodi skin's 0.99.140 recent.py; Trung, 29 Dec 2026: "Search
 * history somewhere for everywhere search is"). Each search keeps its own list, newest first: Search (the bar's page),
 * Music, Live TV's series and channels, and Add a Row's person and studio. What is kept is what was searched for: the
 * text a search ran with, or the name of what was picked straight from the results as typed (a title, a person). The
 * same text again (case and spaces not counting) moves to the top.
 *
 * Kept in the profile's settings ([STORE], part of a backup) as `{kind: [{"q": text, "at": unix time}, ...]}`. A
 * search's words are never logged. Settings › Appearance › Keyboard › Recent searches off ([SETTING]) hides them and
 * keeps nothing new.
 */
class RecentSearches(private val keep: Keep, private val clock: () -> Long = { System.currentTimeMillis() / 1000 }) {
    /** Recent searches is on (the default). */
    val on: Boolean get() = keep.bool(SETTING, default = true)

    private fun key(text: String) = text.trim().split(Regex("\\s+")).joinToString(" ").lowercase()

    private fun clean(text: String) = text.trim().split(Regex("\\s+")).joinToString(" ").take(LONGEST)

    private fun load(): MutableMap<String, List<Pair<String, Long>>> {
        val o = parseJson(keep[STORE]).obj ?: return mutableMapOf()
        val out = mutableMapOf<String, List<Pair<String, Long>>>()
        for (kind in KINDS) {
            val list = o(kind).objs.mapNotNull { e -> e("q").str.takeIf { it.isNotBlank() }?.let { it to (e("at").str.toLongOrNull() ?: 0L) } }
            if (list.isNotEmpty()) out[kind] = list
        }
        return out
    }

    private fun save(data: Map<String, List<Pair<String, Long>>>) {
        val kept = data.filterValues { it.isNotEmpty() }
        keep[STORE] = if (kept.isEmpty()) "" else body(kept.mapValues { (_, list) -> list.map { (q, at) -> mapOf("q" to q, "at" to at) } })
    }

    /** The searches kept for [kind], newest first (none while Recent searches is off). */
    fun get(kind: String, most: Int = KEEP): List<String> {
        if (kind !in KINDS || !on) return emptyList()
        return load()[kind].orEmpty().map { it.first }.take(most.coerceAtLeast(0))
    }

    /** [text] searched for: to the top of its list (a search already there moves up). */
    @Synchronized
    fun add(kind: String, text: String) {
        val t = clean(text)
        if (kind !in KINDS || t.isEmpty() || !on) return
        val data = load()
        val kept = data[kind].orEmpty().filter { key(it.first) != key(t) }
        data[kind] = (listOf(t to clock()) + kept).take(KEEP)
        save(data)
    }

    /** [text] taken out of [kind]'s list; false when it wasn't there. */
    @Synchronized
    fun remove(kind: String, text: String): Boolean {
        val data = load()
        val kept = data[kind].orEmpty()
        val left = kept.filter { key(it.first) != key(text) }
        if (left.size == kept.size) return false
        data[kind] = left
        save(data)
        return true
    }

    /** [kind]'s searches forgotten, or every search's; true when there was something to forget. */
    @Synchronized
    fun clear(kind: String? = null): Boolean {
        val data = load()
        val had = if (kind == null) data.isNotEmpty() else data[kind].orEmpty().isNotEmpty()
        if (kind == null) data.clear() else data.remove(kind)
        save(data)
        return had
    }

    companion object {
        const val STORE = "recent_searches"
        const val SETTING = "search_history"

        /** Kept for each search. */
        const val KEEP = 20

        /** The side keyboard's list: six and the Clear row fill the right half over the keys' foot. */
        const val SIDE_ROWS = 6

        /** Search's bottom keyboard: the suggestions over the text, eight and Clear (the capsule scrolls; Kodi's bar too). */
        const val BAR_ROWS = 8

        /** Characters kept of one search. */
        const val LONGEST = 120

        const val SEARCH = "search"
        const val MUSIC = "music"
        const val LIVE_SERIES = "live_series"
        const val LIVE_CHANNELS = "live_channels"
        const val PERSON = "person"
        const val STUDIO = "studio"
        val KINDS = setOf(SEARCH, MUSIC, LIVE_SERIES, LIVE_CHANNELS, PERSON, STUDIO)

        const val HEADING = "Recent Searches"
        const val CLEAR = "Clear Recent Searches"
        const val REMOVE = "Remove from Recents"          // (Kodi's words: a menu row, the longer ones were cut off)
    }
}
