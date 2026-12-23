package com.prismtv.core.sync

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.Title
import com.prismtv.core.net.arr
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/**
 * The notifications (the add-on's alerts): new and coming-this-week episodes of the shows you watch, as rows under the
 * Control Centre, counted by the bell on the bar. Made from Next Episodes with those not out yet ([WatchRows.nextUp]
 * with includeUpcoming), kept to the ones out in the last week or coming in the next. One cleared stays away (the
 * last [KEEP] cleared are remembered, by show, season and episode).
 */
object Alerts {
    /** The cleared ones, a JSON list of [key]s (the add-on's dismissed_alerts.json), kept with the profile's settings. */
    const val DISMISSED = "dismissed_alerts"

    /** Rows under the Control Centre (actions.ALERT_ROWS: the most the skin's ids allow); the bell counts them all. */
    const val ROWS = 9

    /** Next Episodes asked for. */
    const val ASK = 40

    /** The list is made again after this (the service kept it 6 hours). */
    const val FRESH_MS = 6 * 60 * 60 * 1000L

    private const val KEEP = 400
    private const val WEEK = 7L

    /** "tmdb:season:episode". */
    fun key(t: Title): String = "${t.tmdb}:${t.season}:${t.episode}"

    /** Those out in the last week or coming in the next. */
    fun pick(next: List<Title>, today: LocalDate): List<Title> {
        val from = today.minusDays(WEEK).toString()
        val to = today.plusDays(WEEK).toString()
        return next.filter { t ->
            val air = t.airDate.take(10)
            air.isNotEmpty() && air >= from && air <= to
        }
    }

    fun dismissed(stored: String): List<String> = parseJson(stored).arr.map { it.str }.filter { it.isNotEmpty() }

    /** [list] without the cleared ones. */
    fun shown(list: List<Title>, stored: String): List<Title> {
        val gone = dismissed(stored).toHashSet()
        return list.filter { key(it) !in gone }
    }

    /** What [DISMISSED] holds once [items] are cleared too. */
    fun dismiss(stored: String, items: List<Title>): String {
        val keys = dismissed(stored).toMutableList()
        for (t in items) key(t).let { if (it !in keys) keys += it }
        return JsonArray(keys.takeLast(KEEP).map(::JsonPrimitive)).toString()
    }

    /** The row's first line: "Show  ·  S1 E2". */
    fun title(t: Title): String = "${t.showTitle.ifEmpty { t.title }}  ·  S${t.season ?: 0} E${t.episode ?: 0}"

    /** Its second: Today, Out now, or the day it comes ("Sat 19 Dec"). */
    fun whenWords(t: Title, today: LocalDate): String {
        val air = t.airDate.take(10)
        val day = today.toString()
        return when {
            air == day -> "Today"
            air < day -> "Out now"
            else -> UpcomingCalendar.niceDate(air)
        }
    }

    /** Its picture: the episode's still, else the show's backdrop, else its poster. */
    fun picture(t: Title): String = t.landscape.ifEmpty { t.poster }

    /**
     * Where the focus goes after the one in [row] (0 = the first) was cleared and [left] remain (actions.alert_focus):
     * the same row (it holds the next one now), else the last row there is; -1 for none (the Control Centre's Power).
     */
    fun focusAfter(row: Int, left: Int): Int {
        val shown = minOf(left, ROWS)
        return if (shown > 0) minOf(row, shown - 1) else -1
    }

    /** Made-up notifications for the debug build's pictures (two out, one today, two coming). */
    fun sample(today: LocalDate): List<Title> = listOf(-3L, 0L, -1L, 2L, 5L).mapIndexed { i, ahead ->
        val show = SampleFeed.title(1 + 3 * i, Kind.TV)
        Title(
            kind = Kind.EPISODE, tmdb = show.tmdb, title = "Episode ${2 + i}", showTitle = show.title,
            season = 1 + i % 2, episode = 2 + i, airDate = today.plusDays(ahead).toString(), landscape = show.landscape,
            poster = show.poster, fanart = show.fanart,
        )
    }
}
