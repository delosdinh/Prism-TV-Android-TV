package com.prismtv.core.sync

import com.prismtv.core.browse.Browse
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.browse.parallel
import kotlinx.serialization.json.JsonObject
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.str
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A title on the Upcoming calendar: the day it airs or comes out, and what airs ("S1 E4 · New Season", "Film"). */
data class UpcomingCard(val title: Title, val day: String, val airs: String)

/** One column of the calendar: the day ("Wed 25 Nov"), the stretch it opens ("" after the first), its titles. */
data class UpcomingDay(val day: String, val label: String, val stretch: String, val cards: List<UpcomingCard>)

/**
 * The Upcoming calendar's rules (the add-on's upcoming.py): what is coming for the shows you watch and the titles on
 * your watchlist, by the day, soonest first.
 */
object UpcomingCalendar {
    /** How far ahead an episode is looked for. */
    const val DAYS = 120L

    /** The shows you watch that are asked about: the newest by when you last watched. */
    const val SHOWS = 60

    /** Titles shown in a day's column; more are behind "+N more". */
    const val SLOTS = 3

    /** What was worked out is shown at once, and worked out again behind it when older than this. */
    const val FRESH_MS = 30 * 60 * 1000L

    /** "Wed 25 Nov" (library._nice_date). */
    fun niceDate(iso: String): String {
        val d = runCatching { LocalDate.parse(iso.take(10)) }.getOrNull() ?: return iso
        return "${d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
    }

    /** The stretch of time a day falls in, from today: Today, Tomorrow, This Week, Next Week, else its month. */
    fun stretch(day: LocalDate, today: LocalDate): String {
        val ahead = ChronoUnit.DAYS.between(today, day)
        if (ahead <= 0) return "Today"
        if (ahead == 1L) return "Tomorrow"
        val weeks = ChronoUnit.DAYS.between(monday(today), monday(day)) / 7
        if (weeks == 0L) return "This Week"
        if (weeks == 1L) return "Next Week"
        val month = day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return if (day.year == today.year) month else "$month ${day.year}"
    }

    private fun monday(d: LocalDate) = d.minusDays((d.dayOfWeek.value - 1).toLong())

    /** The calendar's columns from its titles, by day; each stretch named on its first day only. */
    fun days(cards: List<UpcomingCard>, today: LocalDate): List<UpcomingDay> {
        val out = ArrayList<UpcomingDay>()
        var last: String? = null
        for ((day, those) in cards.groupBy { it.day }.toSortedMap()) {
            val d = runCatching { LocalDate.parse(day) }.getOrNull() ?: continue
            val name = stretch(d, today)
            out += UpcomingDay(day, niceDate(day), if (name != last) name else "", those.sortedBy { it.title.title })
            last = name
        }
        return out
    }

    /** How many places the focus has in a day: its titles shown, and "+N more" when there are more. */
    fun stops(day: UpcomingDay): Int = minOf(day.cards.size, SLOTS) + if (day.cards.size > SLOTS) 1 else 0

    /** The focus (1 is the first title) after Up (-1) / Down (+1), or after changing to [day] (0): kept inside it. */
    fun moved(slot: Int, step: Int, day: UpcomingDay): Int = maxOf(1, minOf(slot + step, maxOf(1, stops(day))))

    /** A show's next episode as a card, when it airs from [today] to [last] (TMDb's next_episode_to_air). */
    fun episodeCard(data: JsonObject, today: LocalDate, last: LocalDate, backdrop: String = "w1280"): UpcomingCard? {
        val next = data["next_episode_to_air"].obj ?: return null
        val air = next["air_date"].str.take(10)
        val day = runCatching { LocalDate.parse(air) }.getOrNull() ?: return null
        if (day.isBefore(today) || day.isAfter(last)) return null
        val season = next["season_number"].int ?: 0
        val number = next["episode_number"].int ?: 0
        val tag = when {
            number == 1 && season > 1 -> "New Season"
            number == 1 -> "Coming Soon"
            else -> "New Episode"
        }
        val show = Titles.show(data, null, backdrop, today)
        val plot = next["overview"].str
        val card = show.copy(tag = tag, plot = plot.ifEmpty { show.plot })
        val code = "S$season E$number"
        return UpcomingCard(card, air, if (tag != "New Episode") "$code · $tag" else code)
    }

    /** A watchlist film as a card, when it is still to come out. */
    fun filmCard(film: Title, today: LocalDate): UpcomingCard? {
        val out = runCatching { LocalDate.parse(film.premiered.take(10)) }.getOrNull() ?: return null
        if (!out.isAfter(today)) return null
        return UpcomingCard(film.copy(tag = "Coming Soon"), out.toString(), "Film")
    }

    /** Titles in the order the calendar takes them: by day, then by name. */
    fun sorted(cards: List<UpcomingCard>): List<UpcomingCard> = cards.sortedWith(compareBy({ it.day }, { it.title.title }))
}

/**
 * Gathers the calendar's titles: the next episode of every show you have watched an episode of (the newest
 * [UpcomingCalendar.SHOWS]) and of every show on the watchlist, then the watchlist's films still to come out.
 * Blocking (network); TMDb's answers are kept by its cache.
 */
class Upcoming(
    private val data: WatchData,
    private val browse: Browse,
    /** The watchlist's keys ("movie:603", "tv:1399"), read fresh. */
    private val watchlist: () -> Set<String>,
    private val today: () -> LocalDate = LocalDate::now,
) {
    private fun tmdbId(ids: Map<String, String>): Int? {
        ids["tmdb"]?.toIntOrNull()?.let { return it }
        val imdb = ids["imdb"] ?: return null
        val found = browse.tmdb.findImdb(imdb) ?: return null
        return found.second.takeIf { found.first == Kind.TV }
    }

    suspend fun gather(): List<UpcomingCard> {
        val day = today()
        val last = day.plusDays(UpcomingCalendar.DAYS)
        val listed = runCatching { watchlist() }.getOrDefault(emptySet())
        val watched = data.watched()
        val recent = watched.episodes.entries.filter { it.value.isNotEmpty() }
            .sortedByDescending { e -> e.value.values.maxOrNull().orEmpty() }.take(UpcomingCalendar.SHOWS)
        val shows = LinkedHashSet<Int>()
        for ((key, _) in recent) tmdbId(watched.showIds[key].orEmpty())?.let { shows += it }
        val films = LinkedHashSet<Int>()
        for (k in listed.sorted()) {
            val id = k.substringAfter(':').toIntOrNull() ?: continue
            when (k.substringBefore(':')) {
                "tv" -> shows += id
                "movie" -> films += id
            }
        }
        val size = browse.tmdb.backdropSize
        val eps = parallel(shows.toList()) { id -> browse.tmdb.tvCard(id)?.let { UpcomingCalendar.episodeCard(it, day, last, size) } }
        val outs = parallel(films.toList()) { id ->
            browse.tmdb.movie(id)?.let { UpcomingCalendar.filmCard(Titles.movie(it, null, size), day) }
        }
        return UpcomingCalendar.sorted(eps.filterNotNull()) + UpcomingCalendar.sorted(outs.filterNotNull())
    }
}
