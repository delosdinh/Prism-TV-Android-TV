package com.prismtv.tv.stats

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.sync.StatsLines
import com.prismtv.core.sync.StatsPage
import com.prismtv.core.sync.ViewingStats
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/**
 * The viewing stats page (Settings › Viewing stats; the add-on's stats_window.StatsWindow, the skin's
 * prismtv-stats.xml): "Adding up your viewing…" while the history is read and TMDb asked, then up to three pages
 * that Left and Right turn (Overview, Movies and shows, People and records; a page with nothing on it is left out).
 * Back closes it. What was added up is kept for an hour, as the add-on keeps it.
 */
class StatsModel(
    private val motion: FocusMotion,
    /** The stats from the watch history (network; null when they could not be added up). */
    private val compute: suspend () -> ViewingStats?,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What the page shows, or null while adding up or with no history ([message] says which). */
    var lines by mutableStateOf<StatsLines?>(null)
        private set

    var message by mutableStateOf("")
        private set

    /** Which of [pages] is shown. */
    var at by mutableIntStateOf(0)
        private set

    val pages: List<Int> get() = lines?.pages?.takeIf { it.isNotEmpty() } ?: listOf(0)

    /** The page shown: 0 Overview, 1 Movies and shows, 2 People and records. */
    val page: Int get() = pages.getOrElse(at) { 0 }

    val pageName: String get() = if (pages.size > 1) StatsPage.PAGES[page] else ""

    val pageNumber: String get() = StatsPage.pageNumber(at, pages.size)

    private var kept: ViewingStats? = null
    private var keptAt = 0L
    private var asking = false

    fun open() {
        at = 0
        val had = kept?.takeIf { clock() - keptAt < KEEP_MS }
        if (had != null) {
            show(had)
            return
        }
        lines = null
        message = StatsPage.ADDING_UP
        if (asking) return
        asking = true
        background {
            val s = try {
                compute()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                asking = false
            }
            if (s != null && !s.empty) {
                kept = s
                keptAt = clock()
            }
            show(s)
        }
    }

    private fun show(s: ViewingStats?) {
        if (s == null || s.empty) {
            lines = null
            message = StatsPage.NO_HISTORY
            return
        }
        message = ""
        lines = StatsPage.of(s)
        at = at.coerceIn(0, pages.size - 1)
    }

    /** Accounts or the history changed (a sign-in, Refresh): added up again next time. */
    fun forget() {
        kept = null
    }

    fun onKey(k: Nav): Boolean {
        when (k) {
            // Left / Right turn the pages and stop at the first and the last (the add-on's _page)
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                val to = (at + way).coerceIn(0, pages.size - 1)
                if (to == at) motion.bumped(way.toFloat(), 0f) else {
                    at = to
                    motion.moved(way.toFloat(), 0f)
                }
            }
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    companion object {
        const val KEEP_MS = 60 * 60 * 1000L
    }
}
