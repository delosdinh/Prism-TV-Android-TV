package com.prismtv.core.sync

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A named count (a genre, a decade, a network, a month). */
data class StatCount(val label: String, val count: Int)

/** A title on the page: a most-watched show, a recent film, a show in progress. */
data class StatTitle(
    val title: String,
    val poster: String,
    val count: Int = 0,
    val of: Int = 0,
    val percent: Int = 0,
    val year: String = "",
    val whenText: String = "",
)

/** A person and in how many titles of the history they are. */
data class StatPerson(val name: String, val count: Int, val thumb: String = "")

/** What the viewing stats page shows (the add-on's stats.compute). */
data class ViewingStats(
    val source: String,
    val movies: Int,
    val episodes: Int,
    val shows: Int,
    val hours: Int,
    val byHour: List<Int>,
    val byDay: List<Int>,
    val busiestDay: Int?,
    val genres: List<StatCount>,
    val topShows: List<StatTitle>,
    val recentFilms: List<StatTitle>,
    val months: List<StatCount>,
    val streak: Int,
    val last30: Int,
    val thisMonth: Int,
    val filmGenres: List<StatCount>,
    val showGenres: List<StatCount>,
    val decades: List<StatCount>,
    val networks: List<StatCount>,
    val actors: List<StatPerson>,
    val makers: List<StatPerson>,
    val progress: List<StatTitle>,
    val finished: Int,
    val completion: Int,
    val perDay: Double,
    val busiestDate: Pair<String, Int>?,
    val first: String,
    val daysWatched: Double,
    val filmRuntime: Int,
    val filmRating: Double,
    val oldestFilm: Pair<Int, String>?,
    val longestFilm: Pair<Int, String>?,
) {
    val empty: Boolean get() = movies == 0 && episodes == 0
}

/**
 * Viewing stats from the watch history (the add-on's stats.py, the same numbers as its phone app): when you watch
 * (hour of day, day of week), films against TV, genres, the most-watched shows, the last twelve months; genres by kind,
 * decades, people, networks, how far along the shows are, and a few records. Genres, run times and people come from
 * TMDb for the 40 most-watched shows and the 120 latest films ([details], kept answers), as the add-on asks.
 */
object Stats {
    const val SHOWS_LOOKED_UP = 40
    const val FILMS_LOOKED_UP = 120
    private const val AT_ONCE = 6
    private const val FILM_MINUTES = 110
    private const val EPISODE_MINUTES = 45

    // English month names as Python's strftime writes them ("Sep", not the UK locale's "Sept")
    private val DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val MONTH = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

    /** A local time from an account's ISO time ("2026-11-04T10:15:00.000Z"), or null. */
    fun local(text: String, zone: ZoneId): LocalDateTime? {
        if (text.length < 19) return null
        return runCatching { LocalDateTime.parse(text.substring(0, 19)).atZone(ZoneOffset.UTC).withZoneSameInstant(zone).toLocalDateTime() }.getOrNull()
    }

    suspend fun compute(
        watched: Watched,
        source: String,
        /** A title's full TMDb details from its numbers (tmdb, or imdb found on TMDb), or null. */
        details: suspend (Kind, Map<String, String>) -> Title?,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): ViewingStats {
        val zone = now.zone
        val hours = IntArray(24)
        val days = IntArray(7)
        val months = HashMap<String, Int>()
        val dates = HashMap<LocalDate, Int>()
        fun count(whenText: String) {
            val dt = local(whenText, zone) ?: return
            hours[dt.hour]++
            days[dt.dayOfWeek.value - 1]++
            months.merge("%04d-%02d".format(dt.year, dt.monthValue), 1, Int::plus)
            dates.merge(dt.toLocalDate(), 1, Int::plus)
        }
        val movieRefs = watched.movies.values.map { (ref, whenText) -> count(whenText); whenText to ref }.sortedByDescending { it.first }
        val showEps = watched.episodes.map { (key, eps) -> eps.values.forEach(::count); eps.size to key }
            .sortedWith(compareByDescending<Pair<Int, String>> { it.first }.thenByDescending { it.second })
        val episodes = showEps.sumOf { it.first }

        // TMDb's answers for the most-watched shows and the latest films, six at a time (the add-on's parallel)
        val gate = Semaphore(AT_ONCE)
        suspend fun look(kind: Kind, ids: Map<String, String>): Title? =
            gate.withPermit { withContext(Dispatchers.IO) { runCatching { details(kind, ids) }.getOrNull() } }
        val (shows, films) = coroutineScope {
            val s = showEps.take(SHOWS_LOOKED_UP).map { (_, key) -> async { look(Kind.TV, watched.showIds[key].orEmpty()) } }
            val f = movieRefs.take(FILMS_LOOKED_UP).map { (_, ref) -> async { look(Kind.MOVIE, ref.ids) } }
            s.awaitAll() to f.awaitAll()
        }

        val genres = Counter()
        val filmGenres = Counter()
        val showGenres = Counter()
        val decades = HashMap<Int, Int>()
        val networks = Counter()
        val actors = Counter()
        val makers = Counter()
        val faces = HashMap<String, String>()
        var minutes = 0
        val top = ArrayList<StatTitle>()
        val progress = ArrayList<StatTitle>()
        var finished = 0
        val completion = ArrayList<Double>()
        fun people(t: Title, weight: Int) {
            t.cast.take(6).forEach { c ->
                if (c.name.isNotEmpty()) {
                    actors.add(c.name, weight)
                    faces.putIfAbsent(c.name, c.thumb)
                }
            }
            t.directors.take(2).forEach { if (it.isNotEmpty()) makers.add(it, weight) }
        }
        fun decade(t: Title, weight: Int) {
            val y = t.year ?: return
            if (y > 1900) decades.merge(y / 10 * 10, weight, Int::plus)
        }
        for ((i, show) in shows.withIndex()) {
            show ?: continue
            val n = showEps[i].first
            show.genres.forEach { genres.add(it, n); showGenres.add(it, n) }
            show.studios.forEach { networks.add(it, n) }
            people(show, 1)
            decade(show, n)
            val aired = show.seasonList.filter { it.number > 0 }.sumOf { it.episodes }
            if (aired > 0) {
                val share = minOf(1.0, n / aired.toDouble())
                completion += share
                if (share >= 0.999) finished++
                else if (progress.size < 6) progress += StatTitle(show.title, show.poster, n, aired, (share * 100).roundToInt())
            }
            minutes += n * (show.runtime.takeIf { it > 0 } ?: EPISODE_MINUTES)
            if (top.size < 10) top += StatTitle(show.title, show.poster, n)
        }
        val recentFilms = ArrayList<StatTitle>()
        val filmMinutes = ArrayList<Int>()
        val filmRatings = ArrayList<Double>()
        val filmYears = ArrayList<Pair<Int, String>>()
        var longest: Pair<Int, String>? = null
        for ((i, film) in films.withIndex()) {
            film ?: continue
            film.genres.forEach { genres.add(it, 1); filmGenres.add(it, 1) }
            people(film, 1)
            decade(film, 1)
            if (film.runtime > 0) {
                filmMinutes += film.runtime
                if (longest == null || film.runtime > longest.first) longest = film.runtime to film.title
            }
            if (film.rating > 0) filmRatings += film.rating
            film.year?.let { filmYears += it to film.title }
            minutes += film.runtime.takeIf { it > 0 } ?: FILM_MINUTES
            if (recentFilms.size < 6) {
                val dt = local(movieRefs[i].first, zone)
                recentFilms += StatTitle(film.title, film.poster, year = film.year?.toString().orEmpty(), whenText = dt?.format(DAY).orEmpty())
            }
        }
        minutes += maxOf(0, watched.movies.size - movieRefs.take(FILMS_LOOKED_UP).size) * FILM_MINUTES
        minutes += showEps.drop(SHOWS_LOOKED_UP).sumOf { it.first } * EPISODE_MINUTES

        val last12 = (11 downTo 0).map { k ->
            val m = now.toLocalDate().withDayOfMonth(1).minusMonths(k.toLong())
            StatCount(m.format(MONTH), months["%04d-%02d".format(m.year, m.monthValue)] ?: 0)
        }
        var streak = 0
        var best = 0
        var last: LocalDate? = null
        for (day in dates.keys.sorted()) {
            streak = if (last != null && last.plusDays(1) == day) streak + 1 else 1
            best = maxOf(best, streak)
            last = day
        }
        val today = now.toLocalDate()
        val month30 = dates.entries.sumOf { (day, n) -> if (!day.isAfter(today) && day.isAfter(today.minusDays(30))) n else 0 }
        val plays = watched.movies.size + episodes
        val perPlay = if (plays > 0) minutes / plays.toDouble() else 0.0
        val busiest = dates.maxByOrNull { it.value }
        return ViewingStats(
            source = source,
            movies = watched.movies.size,
            episodes = episodes,
            shows = showEps.size,
            hours = (minutes / 60.0).roundToInt(),
            byHour = hours.toList(),
            byDay = days.toList(),
            busiestDay = days.indices.maxByOrNull { days[it] }?.takeIf { days[it] > 0 },
            genres = genres.top(8),
            topShows = top,
            recentFilms = recentFilms,
            months = last12,
            streak = best,
            last30 = month30,
            thisMonth = months["%04d-%02d".format(today.year, today.monthValue)] ?: 0,
            filmGenres = filmGenres.top(5),
            showGenres = showGenres.top(5),
            decades = decades.keys.sortedDescending().take(7).map { StatCount("${it}s", decades[it] ?: 0) },
            networks = networks.top(5),
            actors = actors.top(6).filter { it.count > 1 }.map { StatPerson(it.label, it.count, faces[it.label].orEmpty()) },
            makers = makers.top(6).filter { it.count > 1 }.map { StatPerson(it.label, it.count) },
            progress = progress,
            finished = finished,
            completion = if (completion.isEmpty()) 0 else (100 * completion.sum() / completion.size).roundToInt(),
            perDay = ((month30 * perPlay / 60.0 / 30.0) * 10).roundToInt() / 10.0,
            busiestDate = busiest?.let { it.key.format(DAY) to it.value },
            first = dates.keys.minOrNull()?.format(DAY).orEmpty(),
            daysWatched = ((minutes / 60.0 / 24.0) * 10).roundToInt() / 10.0,
            filmRuntime = if (filmMinutes.isEmpty()) 0 else (filmMinutes.sum() / filmMinutes.size.toDouble()).roundToInt(),
            filmRating = if (filmRatings.isEmpty()) 0.0 else ((filmRatings.sum() / filmRatings.size) * 10).roundToInt() / 10.0,
            oldestFilm = filmYears.minWithOrNull(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second }),
            longestFilm = longest,
        )
    }

    /** Counts kept in the order first seen, so equal counts keep the add-on's order (Python's most_common). */
    private class Counter {
        private val counts = LinkedHashMap<String, Int>()
        fun add(key: String, n: Int) = counts.merge(key, n, Int::plus)
        fun top(n: Int): List<StatCount> = counts.entries.sortedByDescending { it.value }.take(n).map { StatCount(it.key, it.value) }
    }
}
