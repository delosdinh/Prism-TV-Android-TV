package com.prismtv.tv.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Search (the add-on's search_ui): the keyboard at the foot, the results above it as you type. Search (the blue key)
 * or Up from the digits goes to the results; Down from them back to the keys; OK on a result opens its page. Back
 * from the results goes to the keys, from the keys out of Search.
 */
class SearchModel(
    private val motion: FocusMotion,
    private val feed: () -> Feed,
    private val openTitle: (Title) -> Unit,
    private val close: () -> Unit,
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
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    fun open() {
        keys.open(TextAsk("Search", hint = "Films and shows", doneLabel = "Search", stays = true) { if (results.isNotEmpty()) toResults() })
        inResults = false
        results = emptyList()
        searched = ""
        at = 0
        first = 0
    }

    /** Looks for [text] (the page asks a moment after the typing stops). */
    suspend fun search(text: String) {
        val source = feed()
        val got = withContext(Dispatchers.IO) { runCatching { source.search(text) }.getOrDefault(emptyList()) }
        if (keys.text.trim() != text.trim()) return
        results = got
        searched = text
        trouble = source.trouble
        at = 0
        first = 0
        if (got.isEmpty()) inResults = false
    }

    private fun toResults() {
        inResults = true
        motion.moved(0f, -1f)
    }

    fun onKey(k: Nav): Boolean {
        if (!inResults) {
            when {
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
            Nav.DOWN, Nav.BACK -> {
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
