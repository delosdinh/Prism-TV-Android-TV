package com.prismtv.tv.upcoming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Title
import com.prismtv.core.sync.UpcomingCalendar
import com.prismtv.core.sync.UpcomingCard
import com.prismtv.core.sync.UpcomingDay
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import java.time.LocalDate

/**
 * The Upcoming calendar (the add-on's upcoming.CalendarWindow, the skin's prismtv-upcoming.xml): a row of days, each
 * a column with up to three titles. The focus is one title: Left / Right change the day, Up / Down the title in it;
 * OK opens its page, on "+N more" a list of the whole day. What was worked out is shown at once next time, and
 * worked out again behind it when older than half an hour.
 */
class UpcomingModel(
    private val motion: FocusMotion,
    /** The calendar's titles (network; called on a worker thread by [background]'s caller). */
    private val gather: suspend () -> List<UpcomingCard>,
    private val openTitle: (Title) -> Unit,
    /** A list of the whole day: its heading and (words, what OK does) rows. */
    private val dayList: (String, List<Pair<String, () -> Unit>>) -> Unit,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
) {
    var days by mutableStateOf<List<UpcomingDay>>(emptyList())
        private set

    /** Looking up what is dated, with nothing to show yet. */
    var loading by mutableStateOf(false)
        private set

    /** What the page says when nothing is dated. */
    var empty by mutableStateOf("")
        private set

    /** The focused day, and the title in it (1 is the first; [UpcomingCalendar.SLOTS] + 1 is "+N more"). */
    var at by mutableIntStateOf(0)
        private set
    var slot by mutableIntStateOf(1)
        private set

    /** The first day on the screen (a Kodi list's scroll: the focus stays among the days shown). */
    var first by mutableIntStateOf(0)
        private set

    private var kept: List<UpcomingCard>? = null
    private var keptAt = 0L
    private var keptDay = ""
    private var asking = false

    fun open() {
        val day = today().toString()
        val had = kept?.takeIf { keptDay == day }
        empty = ""
        if (had != null) show(had, keep = true) else {
            days = emptyList()
            at = 0
            slot = 1
            first = 0
            loading = true
        }
        if (had != null && clock() - keptAt < UpcomingCalendar.FRESH_MS) return
        if (asking) return
        asking = true
        background {
            val found = try {
                gather()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                asking = false
            }
            loading = false
            if (found == null) {
                if (had == null) empty = NOTHING
                return@background
            }
            val same = had != null && had.map { listOf(it.title.key, it.day, it.airs) } == found.map { listOf(it.title.key, it.day, it.airs) }
            kept = found
            keptAt = clock()
            keptDay = day
            if (!same) show(found, keep = had != null)
        }
    }

    private fun show(found: List<UpcomingCard>, keep: Boolean) {
        val now = UpcomingCalendar.days(found, today())
        days = now
        loading = false
        empty = if (now.isEmpty()) NOTHING else ""
        if (now.isEmpty()) return
        if (!keep) {
            at = 0
            first = 0
        }
        at = at.coerceIn(0, now.size - 1)
        slot = UpcomingCalendar.moved(slot, 0, now[at])
        scroll()
    }

    private fun scroll() {
        if (at < first) first = at
        if (at > first + SHOWN - 1) first = at - SHOWN + 1
    }

    fun onKey(k: Nav): Boolean {
        val day = days.getOrNull(at)
        when (k) {
            // the days go round at their ends (Trung, 13 Dec 2026: "Most menus should be a rail")
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                if (days.size > 1) {
                    at = (at + way + days.size) % days.size
                    slot = UpcomingCalendar.moved(slot, 0, days[at])
                    scroll()
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.UP, Nav.DOWN -> if (day != null) {
                val step = if (k == Nav.UP) -1 else 1
                val to = UpcomingCalendar.moved(slot, step, day)
                if (to == slot) motion.bumped(0f, step.toFloat()) else {
                    slot = to
                    motion.moved(0f, step.toFloat())
                }
            }
            Nav.OK -> day?.let(::press)
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    private fun press(day: UpcomingDay) {
        val pick = slot - 1
        if (slot > UpcomingCalendar.SLOTS || pick >= day.cards.size) {
            dayList(day.label, day.cards.map { c -> "${c.title.title} · ${c.airs}" to { openTitle(c.title) } })
            return
        }
        openTitle(day.cards[pick].title)
    }

    companion object {
        /** Days wholly on the screen (the skin's columns: 350 px apart from 74 px). */
        const val SHOWN = 5
        const val NOTHING = "Nothing dated yet for the shows you watch or your watchlist."
    }
}
