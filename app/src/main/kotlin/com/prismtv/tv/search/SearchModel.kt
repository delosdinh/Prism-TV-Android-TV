package com.prismtv.tv.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Found
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A line of the suggestions over the text: a title's name ("Movie · 2020") or a person ("Person"). */
data class Suggestion(val label: String, val extra: String, val person: Title? = null)

/**
 * Search (the add-on's search_ui): the keyboard at the foot, the top results above it as you type, and over the
 * text up to four suggestions (three titles, then the first person found). Up from the digits goes to the
 * suggestions, from the top one to the results. Search (the blue key) opens the results page (Movies, TV Shows and
 * People); so does OK on a title's suggestion, for that name; OK on a person's opens their page, on a result its
 * page. Back from the results or the suggestions goes to the keys, from the keys out of Search.
 *
 * With Android's keyboard ([KeyboardModel.system]) its Search key opens the results page; Back (or Up, if the
 * keyboard lets it through) puts it away and goes to the suggestions, or the results; Down from there brings it
 * back, and Back leaves Search, as on Google TV.
 */
class SearchModel(
    private val motion: FocusMotion,
    private val feed: () -> Feed,
    private val openTitle: (Title) -> Unit,
    private val close: () -> Unit,
    /** The results page for what was searched ("Results for ..."; Movies, TV Shows and People). */
    private val openResults: (String, Found) -> Unit = { _, _ -> },
) {
    /** The page's own keyboard (not the one over other pages). */
    val keys = KeyboardModel(motion)

    var results by mutableStateOf<List<Title>>(emptyList())
        private set

    /** The text the results are for. */
    var searched by mutableStateOf("")
        private set

    var trouble by mutableStateOf<TmdbTrouble?>(null)
        private set

    var inResults by mutableStateOf(false)
        private set

    /** The result in focus, for its long-press menu; null off the results. */
    fun held(): Title? = if (inResults) results.getOrNull(at) else null

    var suggestions by mutableStateOf<List<Suggestion>>(emptyList())
        private set

    /** The focused suggestion, or -1 when the focus is elsewhere. */
    var suggestAt by mutableIntStateOf(-1)
        private set

    /** What the last search found (the results page shows it whole). */
    private var found = Found.NONE

    /** Search was pressed (or a title's suggestion chosen) before the search was done: the results page opens when it is. */
    private var pageOnFind = false
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    fun open() {
        keys.open(TextAsk("", hint = "Movies, shows and people", doneLabel = "Search", stays = true) { page() })
        inResults = false
        results = emptyList()
        suggestions = emptyList()
        suggestAt = -1
        pageOnFind = false
        found = Found.NONE
        searched = ""
        at = 0
        first = 0
    }

    /** Looks for [text] (the page asks a moment after the typing stops). */
    suspend fun search(text: String) {
        val source = feed()
        val got = withContext(Dispatchers.IO) { runCatching { source.search(text) }.getOrNull() } ?: Found.NONE
        if (keys.text.trim() != text.trim()) return
        found = got
        results = got.titles
        searched = text
        trouble = source.trouble
        at = 0
        first = 0
        suggestions = suggest(got)
        if (suggestAt >= suggestions.size) suggestAt = -1
        if (got.titles.isEmpty()) inResults = false
        if (pageOnFind) {
            pageOnFind = false
            suggestAt = -1
            openResults(text, got)
        }
    }

    /** Search (the blue key): the results page for the text, once its search is done. */
    private fun page() {
        val text = keys.text
        if (text.isBlank()) return
        if (searched.isNotEmpty() && searched.trim() == text.trim()) openResults(text, found) else pageOnFind = true
    }

    /** The add-on's: the first three titles, each name once ("Movie · 2020", "TV Show · 2021"), then the first person. */
    private fun suggest(f: Found): List<Suggestion> {
        val seen = HashSet<String>()
        val out = ArrayList<Suggestion>()
        for (t in f.titles) {
            if (!seen.add(t.title.lowercase())) continue
            val kind = if (t.kind == Kind.TV) "TV Show" else "Movie"
            out += Suggestion(t.title, kind + (t.year?.let { " · $it" } ?: ""))
            if (out.size == 3) break
        }
        f.people.firstOrNull()?.let { out += Suggestion(it.title, "Person", it) }
        return out
    }

    private fun toResults() {
        inResults = true
        suggestAt = -1
        motion.moved(0f, -1f)
    }

    fun onKey(k: Nav): Boolean {
        if (suggestAt >= 0) {
            when (k) {
                Nav.UP -> if (suggestAt > 0) {
                    suggestAt--
                    motion.moved(0f, -1f)
                } else if (results.isNotEmpty()) {
                    toResults()
                } else {
                    motion.bumped(0f, -1f)
                }
                Nav.BACK -> if (keys.system) {
                    close()
                } else {
                    suggestAt = -1
                    motion.moved(0f, 1f)
                }
                Nav.DOWN -> {
                    suggestAt = if (suggestAt < suggestions.size - 1) suggestAt + 1 else -1
                    motion.moved(0f, 1f)
                }
                Nav.LEFT, Nav.RIGHT -> motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f)
                Nav.OK -> suggestions.getOrNull(suggestAt)?.let { s ->
                    if (s.person != null) {
                        openTitle(s.person)
                    } else {
                        keys.replace(s.label)
                        pageOnFind = true
                    }
                }
                else -> Unit
            }
            return true
        }
        if (!inResults && keys.system) {
            when {
                (k == Nav.UP || k == Nav.BACK) && suggestions.isNotEmpty() -> {
                    suggestAt = suggestions.size - 1
                    motion.moved(0f, -1f)
                }
                (k == Nav.UP || k == Nav.BACK) && results.isNotEmpty() -> toResults()
                k == Nav.BACK -> close()
                k == Nav.UP -> motion.bumped(0f, -1f)
                else -> keys.onKey(k)
            }
            return true
        }
        if (!inResults) {
            when {
                k == Nav.UP && keys.row == 0 && suggestions.isNotEmpty() -> {
                    suggestAt = suggestions.size - 1
                    motion.moved(0f, -1f)
                }
                k == Nav.UP && keys.row == 0 && results.isNotEmpty() -> toResults()
                k == Nav.BACK -> close()
                else -> keys.onKey(k)
            }
            return true
        }
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                val to = at + way
                if (to in results.indices) {
                    at = to
                    first = when {
                        to < first -> to
                        to > first + FULL - 1 -> to - FULL + 1
                        else -> first
                    }
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.BACK -> if (keys.system) {
                close()
            } else {
                inResults = false
                motion.moved(0f, 1f)
            }
            Nav.DOWN -> {
                inResults = false
                motion.moved(0f, 1f)
            }
            Nav.UP -> motion.bumped(0f, -1f)
            Nav.OK -> results.getOrNull(at)?.let(openTitle)
            else -> Unit
        }
        return true
    }

    private companion object {
        /** Wide cards wholly on the screen. */
        const val FULL = 5
    }
}
