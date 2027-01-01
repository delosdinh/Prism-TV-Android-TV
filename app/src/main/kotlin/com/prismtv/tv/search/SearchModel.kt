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
import com.prismtv.core.keyboard.RecentSearches
import com.prismtv.core.keyboard.WordPredictor
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.RecentList
import com.prismtv.tv.keyboard.SideKeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A line of the suggestions over the text: a title's name ("Movie · 2020") or a person ("Person"); while nothing is
 * typed a recent search ([recent], a clock), the last line Clear Recent Searches ([clear]).
 */
data class Suggestion(val label: String, val extra: String, val person: Title? = null, val recent: Boolean = false, val clear: Boolean = false)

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
    /** The side keyboard's word lists, once read. */
    predictor: () -> WordPredictor? = { null },
    /** Voice typing on or off (the side keyboard's microphone). */
    dictate: (Boolean) -> Unit = {},
    /** The profile's recent searches (the Kodi skin's 0.99.140). */
    private val recentSearches: () -> RecentSearches? = { null },
) {
    /**
     * Recent searches while nothing is typed (Trung, 29 Dec 2026: "Search history somewhere for everywhere search
     * is"): down the side page's right half where the results go ([recent]); on the bottom page as the suggestions over
     * the text, each with a clock, Clear Recent Searches last. OK on one puts it in the field with the focus on the
     * blue Search key (Trung, 30 Dec 2026); a hold offers Remove from Recents and Clear Recent Searches.
     */
    val recent = RecentList(recentSearches, motion)

    /** The page's own keyboard (not the one over other pages). */
    val keys = KeyboardModel(motion)

    /**
     * The side keyboard (Settings › Appearance › Keyboard in Search: ABC, the default; Trung, 13 Dec 2026): the keys
     * down the left, the results in a grid to their right ([sideAt]), chips for corrections and predictions.
     */
    val side = SideKeyboardModel(motion, predictor, dictate, toResults = ::sideToResults, search = ::page)

    /** Search has the side keyboard (else the bottom keyboard, or Android's). */
    var sideMode by mutableStateOf(false)

    /** The text being searched for, from whichever keyboard types. */
    val text: String get() = if (sideMode) side.text else keys.text

    /** The words of the titles found: the side keyboard never "corrects" them. */
    private var knownWords: Set<String> = emptySet()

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

    private var suggestionsState by mutableStateOf<List<Suggestion>>(emptyList())

    var suggestions: List<Suggestion>
        get() = suggestionsState
        private set(v) {
            if (v != suggestionsState) suggestFirst = 0
            suggestionsState = v
            // a shorter list (a search forgotten): the window ends at its last line
            suggestFirst = suggestFirst.coerceAtMost((v.size - SUGGEST_LINES).coerceAtLeast(0))
        }

    /** The focused suggestion, or -1 when the focus is elsewhere. */
    private var suggestAtState by mutableIntStateOf(-1)

    /** The suggestion in focus (-1: the keys or the results); the capsule's lines follow it ([suggestFirst]). */
    var suggestAt: Int
        get() = suggestAtState
        private set(v) {
            suggestAtState = v
            if (v < 0) return
            if (v < suggestFirst) suggestFirst = v
            if (v >= suggestFirst + SUGGEST_LINES) suggestFirst = v - SUGGEST_LINES + 1
        }

    /**
     * The first of the suggestions the capsule shows: it holds [SUGGEST_LINES] lines and scrolls with the focus (eight
     * recent searches and Clear Recent Searches: the Kodi skin's word bar scrolls the same way, 0.99.140).
     */
    var suggestFirst by mutableIntStateOf(0)
        private set

    /** What the last search found (the results page shows it whole). */
    private var found = Found.NONE

    /** Search was pressed (or a title's suggestion chosen) before the search was done: the results page opens when it is. */
    private var pageOnFind = false
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    fun open(autoCorrect: Boolean = true, predictive: Boolean = true, online: Boolean = false) {
        if (sideMode) side.open("", autoCorrect, predictive, online)
        keys.open(TextAsk("", hint = "Movies, shows and people", doneLabel = "Search", stays = true) { page() })
        side.knows { false }
        knownWords = emptySet()
        inResults = false
        results = emptyList()
        recent.show(RecentSearches.SEARCH)
        suggestions = recentSuggestions()
        suggestAt = -1
        pageOnFind = false
        found = Found.NONE
        searched = ""
        at = 0
        first = 0
    }

    /** Up from the keys: the lowest line the capsule shows, its first lines kept in view. */
    private fun suggestEnter() {
        suggestFirst = 0
        suggestAt = minOf(suggestions.size, SUGGEST_LINES) - 1
    }

    /** The bottom page's suggestions while nothing is typed: the recent searches, then Clear Recent Searches. */
    private fun recentSuggestions(): List<Suggestion> {
        if (sideMode || text.isNotBlank()) return emptyList()
        val found = runCatching { recentSearches()?.get(RecentSearches.SEARCH, RecentSearches.BAR_ROWS) }.getOrNull().orEmpty()
        if (found.isEmpty()) return emptyList()
        return found.map { Suggestion(it, "", recent = true) } + Suggestion(RecentSearches.CLEAR, "", clear = true)
    }

    /** A recent search taken out ([q]), or all of them forgotten (null): the list again, the focus on the keys if it went. */
    fun forget(q: String?) {
        if (q == null) recent.clear() else recent.remove(q)
        if (!sideMode) {
            suggestions = recentSuggestions()
            suggestAt = suggestAt.coerceAtMost(suggestions.size - 1)
        }
    }

    /** The recent search a hold would offer to remove: on the side page's list, or a line of the bottom page's. */
    fun recentHeld(): String? = when {
        sideMode -> recent.held
        else -> suggestions.getOrNull(suggestAt)?.takeIf { it.recent }?.label
    }

    /** The recent searches' Clear row has the focus (a hold offers Clear only). */
    val onRecentClear: Boolean
        get() = if (sideMode) recent.lit && recent.held == null else suggestions.getOrNull(suggestAt)?.clear == true

    /** A search that ran: its results page, and the search kept among the recent ones. */
    private fun showResults(text: String, got: Found) {
        recent.add(text)
        openResults(text, got)
    }

    /** A title or a person opened from the results: its name counts as searched for (recent.py). */
    private fun open(t: Title) {
        recent.add(t.title)
        openTitle(t)
    }

    /**
     * A recent search picked: its text in the field and the focus on the blue Search key; OK there runs it, or the text
     * is edited first (the Kodi skin's 0.99.141; Trung, 30 Dec 2026: "pressing on a recent search it populates the
     * current text field instead"). Until then its search's results show as for typed text.
     */
    private fun runRecent(q: String) {
        if (sideMode) {
            recent.leave()
            side.replaceText(q)
            side.focusSearch()
        } else {
            keys.takeRecent(q)
        }
        suggestAt = -1
        pageOnFind = false
    }

    /** Looks for [text] (the page asks a moment after the typing stops). */
    suspend fun search(text: String) {
        if (text.isBlank()) {
            // nothing typed: no results; the bottom page's suggestions are the recent searches again
            found = Found.NONE
            results = emptyList()
            searched = ""
            inResults = false
            suggestions = recentSuggestions()
            if (suggestAt >= suggestions.size) suggestAt = -1
            return
        }
        val source = feed()
        val got = withContext(Dispatchers.IO) { runCatching { source.search(text) }.getOrNull() } ?: Found.NONE
        if (this.text.trim() != text.trim()) return
        found = got
        // both names of a title in another language (TMDb's wording and the English one) are words left alone
        knownWords = WORD.findAll((got.titles.flatMap { listOf(it.title, it.titleEn) } + got.people.map { it.title }).joinToString(" ").lowercase())
            .map { it.value }.toSet()
        side.knows { it.lowercase() in knownWords }
        // the titles and people found, offered whole in the side keyboard's chips before the words
        side.heardFound(text, got.titles.map { it.title } + got.people.map { it.title })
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
            showResults(text, got)
        }
    }

    /** Search (the blue key): the results page for the text, once its search is done. */
    private fun page() {
        val text = this.text
        if (text.isBlank()) return
        if (searched.isNotEmpty() && searched.trim() == text.trim()) showResults(text, found) else pageOnFind = true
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

    /** Right from the side keyboard's last key: the results take the focus (true), where they were last. */
    private fun sideToResults(): Boolean {
        // nothing typed: the recent searches
        if (side.text.isBlank()) return recent.enter()
        if (results.isEmpty()) return false
        inResults = true
        at = at.coerceIn(0, results.size - 1)
        motion.moved(1f, 0f)
        return true
    }

    /** The side keyboard's page: the keys, or the results' grid (three across, Left from the first column to the keys). */
    private fun sideKey(k: Nav): Boolean {
        if (recent.lit) {
            recent.key(k)?.let(::runRecent)
            return true
        }
        if (!inResults) {
            if (k == Nav.BACK) {
                if (!side.closeAccents()) close()
                return true
            }
            side.onKey(k)
            return true
        }
        val n = results.size
        when (k) {
            Nav.LEFT -> if (at % GRID == 0) {
                inResults = false
                motion.moved(-1f, 0f)
            } else {
                at--
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> if (at % GRID < GRID - 1 && at + 1 < n) {
                at++
                motion.moved(1f, 0f)
            } else {
                // every edge wraps (the skin's side keyboard): past the last result, round to the keys' first column
                inResults = false
                side.fromTheRight()
                motion.moved(1f, 0f)
            }
            Nav.UP -> if (at >= GRID) {
                at -= GRID
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> when {
                at + GRID < n -> {
                    at += GRID
                    motion.moved(0f, 1f)
                }
                at / GRID < (n - 1) / GRID -> {
                    at = n - 1
                    motion.moved(0f, 1f)
                }
                else -> motion.bumped(0f, 1f)
            }
            Nav.BACK -> {
                inResults = false
                motion.moved(-1f, 0f)
            }
            Nav.OK -> results.getOrNull(at)?.let(::open)
            else -> Unit
        }
        val row = at / GRID
        first = when {
            row < first -> row
            row > first + GRID_ROWS - 1 -> row - GRID_ROWS + 1
            else -> first
        }
        return true
    }

    /** OK held: a result's menu on the results, the side keyboard's accents on its keys (not on the recent searches). */
    fun hold(): Boolean = sideMode && !inResults && !recent.lit && side.hold()

    fun onKey(k: Nav): Boolean {
        if (sideMode) return sideKey(k)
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
                    if (s.clear) {
                        forget(null)
                        suggestAt = -1
                    } else if (s.recent) {
                        runRecent(s.label)
                    } else if (s.person != null) {
                        open(s.person)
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
                    suggestEnter()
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
                    suggestEnter()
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
                // the row of results goes round at its ends
                val to = if (results.size > 1) (at + way + results.size) % results.size else at + way
                if (to in results.indices) {
                    at = to
                    first = when {
                        to < first -> to
                        to > first + FULL - 1 -> (to - FULL + 1).coerceAtLeast(0)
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
            Nav.OK -> results.getOrNull(at)?.let(::open)
            else -> Unit
        }
        return true
    }

    companion object {
        /** The bottom page's suggestion capsule: four lines (the skin's), scrolling with the focus. */
        const val SUGGEST_LINES = 4

        /** Wide cards wholly on the screen. */
        private const val FULL = 5

        /** The side keyboard's results: three across, three rows wholly on the screen. */
        private const val GRID = 3
        private const val GRID_ROWS = 3

        /** A word of a title (letters only), as the skin reads them. */
        private val WORD = Regex("[\\p{L}']+")
    }
}
