package com.prismtv.core.sync

import java.util.Locale

/** A bar on the page: its name, the count beside it and its length (0 to 100 in steps of 5). */
data class StatBar(val label: String, val count: String, val level: Int)

/** A row with a poster: a most-watched show, a recent film, a show in progress. */
data class StatRow(val title: String, val poster: String, val count: String, val level: Int = 0, val sub: String = "")

/** A person's row: the name, "12 titles", a face where TMDb has one. */
data class StatFace(val name: String, val count: String, val thumb: String = "")

/** Everything the viewing stats page writes, worked out from [ViewingStats] (the add-on's stats_window.properties). */
data class StatsLines(
    val source: String,
    val hours: String,
    val counts: String,
    val days: List<StatBar>,
    val dayMax: String,
    val hourLevels: List<Int>,
    val peak: String,
    val tv: String,
    val films: String,
    val shows: String,
    /** True: the most-watched shows with bars; false: the latest films with their year and when. */
    val mostShows: Boolean,
    val mostLabel: String,
    val most: List<StatRow>,
    val genres: List<StatBar>,
    val months: List<StatBar>,
    val monthMax: String,
    val filmGenres: List<StatBar>,
    val showGenres: List<StatBar>,
    val decades: List<StatBar>,
    val networks: List<StatBar>,
    val progress: List<StatRow>,
    val completion: String,
    val completionSub: String,
    val actors: List<StatFace>,
    val makers: List<StatFace>,
    val records: List<Pair<String, String>>,
    /** The pages with something on them (0 Overview, 1 Movies and shows, 2 People and records). */
    val pages: List<Int>,
)

/** The viewing stats page's words and bar lengths (the add-on's stats_window.py), shared by the app's page and tests. */
object StatsPage {
    val PAGES = listOf("Overview", "Movies and shows", "People and records")
    const val NO_HISTORY = "No viewing history yet. Sign in to Nuvio, Simkl or Trakt (Settings › Accounts)."
    const val ADDING_UP = "Adding up your viewing…"
    private val DAY_LETTERS = listOf("M", "Tu", "W", "Th", "F", "Sa", "Su")
    private val DAYS_FULL = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")
    private const val DOT = "  ·  "

    /** 0 to 100 in steps of 5 (the page's bars come in those sizes); at least 5 for anything above nothing. */
    fun level(value: Number, top: Number): Int {
        val v = value.toDouble()
        val t = top.toDouble()
        if (t == 0.0 || v == 0.0) return 0
        return maxOf(5, pyRound(100.0 * v / t / 5.0) * 5)
    }

    /** Python's round(): halves go to the even number. */
    private fun pyRound(x: Double): Int = Math.rint(x).toInt()

    fun clock(hour: Int): String = "${if (hour % 12 == 0) 12 else hour % 12} ${if (hour < 12) "am" else "pm"}"

    private fun n(v: Int) = String.format(Locale.ENGLISH, "%,d", v)

    /** "Trakt" from "trakt" (Python's capitalize: the first letter up, the rest down). */
    private fun capitalise(s: String) = s.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }

    private fun bars(rows: List<StatCount>, most: Int): List<StatBar> {
        val r = rows.take(most)
        val top = r.maxOfOrNull { it.count } ?: 0
        return r.map { StatBar(it.label, n(it.count), level(it.count, top)) }
    }

    /** Python's str() of a float the add-on rounded to one place ("2.5", "3.0"). */
    private fun one(x: Double) = String.format(Locale.ENGLISH, "%.1f", x)

    fun of(s: ViewingStats): StatsLines {
        val from = if (s.source.isNotEmpty()) "From your ${capitalise(s.source)} history" else ""
        val extra = buildList {
            if (s.thisMonth > 0) add("${n(s.thisMonth)} this month")
            if (s.last30 > 0) add("${n(s.last30)} in the last 30 days")
            if (s.streak > 1) add("longest run ${s.streak} days in a row")
        }
        val dayTop = s.byDay.maxOrNull() ?: 0
        val hourTop = s.byHour.maxOrNull() ?: 0
        val peak = if (hourTop > 0) {
            val full = s.busiestDay?.let { DAYS_FULL[it] }
            "You watch most around ${clock(s.byHour.indexOf(hourTop))}${if (full != null) ", mostly on $full" else ""}."
        } else ""
        val total = (s.movies + s.episodes).toDouble().takeIf { it > 0 } ?: 1.0
        val shows = s.topShows.take(6)
        val showTop = shows.maxOfOrNull { it.count } ?: 0
        val most = if (shows.isNotEmpty()) shows.map { StatRow(it.title, it.poster, "${it.count} episodes", level(it.count, showTop)) }
        else s.recentFilms.take(6).map { StatRow(it.title, it.poster, it.year, sub = it.whenText) }
        val months = s.months.takeLast(12)
        val monthTop = months.maxOfOrNull { it.count } ?: 0
        val records = buildList {
            if (s.daysWatched > 0) add("Time watched" to "${one(s.daysWatched)} days")
            if (s.perDay > 0) add("A day, last 30 days" to "${one(s.perDay)} hrs")
            if (s.streak > 1) add("Longest run" to "${s.streak} days in a row")
            s.busiestDate?.let { (day, count) -> add("Busiest day" to "$day$DOT$count watched") }
            if (s.first.isNotEmpty()) add("History starts" to s.first)
            if (s.filmRuntime > 0) add("Average movie" to "${s.filmRuntime} min" + if (s.filmRating > 0) "${DOT}rated ${one(s.filmRating)}" else "")
            s.longestFilm?.let { (minutes, title) -> if (title.isNotEmpty()) add("Longest movie" to "$title$DOT$minutes min") }
            s.oldestFilm?.let { (year, title) -> if (title.isNotEmpty()) add("Oldest movie" to "$title$DOT$year") }
        }.take(8)
        // a page with nothing on it is left out
        val have = listOf(
            true,
            monthTop > 0 || s.filmGenres.isNotEmpty() || s.decades.isNotEmpty() || s.progress.isNotEmpty(),
            s.actors.isNotEmpty() || s.makers.isNotEmpty() || s.networks.isNotEmpty() || records.isNotEmpty(),
        )
        return StatsLines(
            source = (listOf(from) + extra).filter { it.isNotEmpty() }.joinToString(DOT),
            hours = "${n(s.hours)} hrs",
            counts = "${n(s.movies)} movies$DOT${n(s.episodes)} episodes",
            days = s.byDay.take(7).mapIndexed { i, c -> StatBar(DAY_LETTERS[i], c.toString(), level(c, dayTop)) },
            dayMax = if (dayTop > 0) dayTop.toString() else "",
            hourLevels = s.byHour.take(24).map { level(it, hourTop) },
            peak = peak,
            tv = "${pyRound(100 * s.episodes / total)}%$DOT${n(s.episodes)}",
            films = "${pyRound(100 * s.movies / total)}%$DOT${n(s.movies)}",
            shows = n(s.shows),
            mostShows = shows.isNotEmpty(),
            mostLabel = if (shows.isNotEmpty()) "Most watched shows" else "Recently watched movies",
            most = most,
            genres = bars(s.genres, 5),
            months = months.map { StatBar(it.label.take(1), it.count.toString(), level(it.count, monthTop)) },
            monthMax = if (monthTop > 0) monthTop.toString() else "",
            filmGenres = bars(s.filmGenres, 5),
            showGenres = bars(s.showGenres, 5),
            decades = bars(s.decades, 7),
            networks = bars(s.networks, 5),
            progress = s.progress.take(6).map { StatRow(it.title, it.poster, "${it.count} of ${it.of}", level(it.percent, 100)) },
            completion = if (s.completion > 0) "${s.completion}%" else "",
            completionSub = if (s.completion > 0) "seen on average" + if (s.finished > 0) "$DOT${n(s.finished)} finished" else "" else "",
            actors = s.actors.take(6).map { StatFace(it.name, "${it.count} titles", it.thumb) },
            makers = s.makers.take(6).map { StatFace(it.name, "${it.count} titles") },
            records = records,
            pages = have.indices.filter { have[it] },
        )
    }

    /** "‹   2 of 3   ›" under the page's name; nothing with one page. */
    fun pageNumber(at: Int, count: Int): String =
        if (count <= 1) "" else (if (at > 0) "‹   " else "") + "${at + 1} of $count" + (if (at < count - 1) "   ›" else "")
}
