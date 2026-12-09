package com.prismtv.core.sync

import com.prismtv.core.browse.Browse
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.browse.parallel
import com.prismtv.core.net.int
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import java.time.LocalDate

/**
 * The rows that follow what you watch (the add-on's library.py): Continue Watching (films, episodes), Next Episodes,
 * Recently Watched (films, series). Their titles come from TMDb; where they were stopped from [WatchData].
 */
class WatchRows(private val data: WatchData, private val browse: Browse, private val today: () -> LocalDate = LocalDate::now) {
    private fun tmdbId(kind: Kind, ids: Map<String, String>): Int? {
        ids["tmdb"]?.toIntOrNull()?.let { return it }
        val imdb = ids["imdb"] ?: return null
        val found = browse.tmdb.findImdb(imdb) ?: return null
        return found.second.takeIf { found.first == kind }
    }

    /** A film's card from its details (kept by TMDb's cache). Blocking. */
    private fun film(ids: Map<String, String>): Title? =
        tmdbId(Kind.MOVIE, ids)?.let { id -> browse.tmdb.movie(id)?.let { Titles.movie(it, null, browse.tmdb.backdropSize) } }

    private fun show(ids: Map<String, String>): Title? =
        tmdbId(Kind.TV, ids)?.let { id -> browse.tmdb.tv(id)?.let { Titles.show(it, null, browse.tmdb.backdropSize, today()) } }

    private fun episode(showIds: Map<String, String>, season: Int, number: Int): Title? {
        val s = show(showIds) ?: return null
        val ep = browse.tmdb.season(s.tmdb, season)?.get("episodes").objs.firstOrNull { it["episode_number"].int == number } ?: return null
        return Titles.episode(s, ep)
    }

    /** Films stopped part-way (2 to 95 %), most recently first. */
    suspend fun continueMovies(limit: Int = 20): List<Title> {
        val rows = data.playback().filter { it.ref.film && it.percent >= 2 && it.percent < 95 }.sortedByDescending { it.pausedAt }.take(limit)
        val found = parallel(rows) { p -> film(p.ref.ids) }
        return rows.zip(found).mapNotNull { (p, t) ->
            t?.copy(progress = p.percent.toInt(), subtitle = Titles.remainingText(t.runtime, p.percent.toInt()).ifEmpty { "Resume" })
        }.distinctBy { it.key }
    }

    /** The newest stopped episode of each show (2 to 95 %), most recently first. */
    suspend fun continueEpisodes(limit: Int = 20): List<Title> {
        val seen = HashSet<String>()
        val picked = data.playback().filter { !it.ref.film && it.percent >= 2 && it.percent < 95 }.sortedByDescending { it.pausedAt }
            .filter { seen.add(it.ref.showKey().orEmpty()) }.take(limit)
        val found = parallel(picked) { p -> episode(p.ref.showIds, p.ref.season!!, p.ref.episode!!) }
        return picked.zip(found).mapNotNull { (p, t) ->
            t ?: return@mapNotNull null
            val left = Titles.remainingText(t.runtime, p.percent.toInt())
            t.copy(progress = p.percent.toInt(), subtitle = "S${t.season} E${t.episode}" + if (left.isNotEmpty()) " · $left" else "")
        }
    }

    /**
     * The next episode of each show, most recently watched show first, with anything that aired today in front.
     * Episodes not out yet are left out. A show whose stopped episode comes after the last one finished waits in
     * Continue Watching instead.
     */
    suspend fun nextUp(limit: Int = 20): List<Title> {
        val watched = data.watched()
        val paused = HashMap<String, MutableList<Pair<Int, Int>>>()
        for (p in data.playback()) {
            if (!p.ref.film && p.percent >= 2 && p.percent < 95) paused.getOrPut(p.ref.showKey().orEmpty()) { ArrayList() } += (p.ref.season ?: 0) to (p.ref.episode ?: 0)
        }
        val order = compareBy<Pair<Int, Int>>({ it.first }, { it.second })
        val shows = watched.episodes.mapNotNull { (key, eps) ->
            val regular = eps.keys.filter { it.first > 0 }
            if (regular.isEmpty()) return@mapNotNull null
            val last = regular.maxWith(order)
            if (paused[key].orEmpty().any { order.compare(it, last) > 0 }) return@mapNotNull null
            Triple(eps.values.max(), key, last)
        }.sortedWith(compareByDescending<Triple<String, String, Pair<Int, Int>>> { it.first }.thenByDescending { it.second }).take(limit * 2)
        val day = today().toString()
        val found = parallel(shows) { row -> nextEpisode(watched, row.second, row.third, day) }
        val out = found.filterNotNull()
        return (out.filter { it.airDate.take(10) == day } + out.filter { it.airDate.take(10) != day }).take(limit)
    }

    private fun nextEpisode(watched: Watched, key: String, last: Pair<Int, Int>, day: String): Title? {
        val s = show(watched.showIds[key].orEmpty()) ?: return null
        val seen = watched.episodes[key].orEmpty()
        for ((season, after) in listOf(last.first to last.second, last.first + 1 to 0)) {
            if (s.seasonList.none { it.number == season }) continue
            val eps = browse.tmdb.season(s.tmdb, season)?.get("episodes").objs
            for (ep in eps) {
                val n = ep["episode_number"].int ?: 0
                if (n <= after || (season to n) in seen) continue
                val air = ep["air_date"].str
                if (air.isEmpty() || air > day) return null
                val t = Titles.episode(s, ep)
                return t.copy(subtitle = "S$season E$n" + if (t.title.isNotEmpty()) " · ${t.title}" else "")
            }
        }
        return null
    }

    /** Films in the order last watched. */
    suspend fun recentMovies(limit: Int = 20): List<Title> {
        val refs = data.watched().recentMovies(limit)
        return parallel(refs) { r -> film(r.ids) }.filterNotNull().distinctBy { it.key }
    }

    /** Shows in the order last watched, counting episodes stopped part-way. */
    suspend fun recentShows(limit: Int = 20): List<Title> {
        val watched = data.watched()
        val latest = HashMap<String, String>()
        val ids = HashMap<String, Map<String, String>>()
        for ((key, eps) in watched.episodes) {
            if (eps.isEmpty()) continue
            latest[key] = eps.values.max()
            ids[key] = watched.showIds[key].orEmpty()
        }
        for (p in data.playback()) {
            if (p.ref.film) continue
            val key = p.ref.showKey() ?: continue
            if (p.pausedAt > latest[key].orEmpty()) {
                latest[key] = p.pausedAt
                ids.putIfAbsent(key, p.ref.showIds)
            }
        }
        val order = latest.keys.sortedByDescending { latest[it] }.take(limit)
        return parallel(order) { k -> show(ids[k].orEmpty()) }.filterNotNull().distinctBy { it.key }
    }

    /** A row's titles by its id (on an IO thread: the account may be asked); null for a row that isn't one of these. */
    suspend fun load(id: String): List<Title>? = if (id !in IDS) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        when (id) {
            "continue_movies" -> continueMovies()
            "continue_episodes" -> continueEpisodes()
            "next_up" -> nextUp()
            "recent_movies" -> recentMovies()
            else -> recentShows()
        }
    }

    companion object {
        val IDS = setOf("continue_movies", "continue_episodes", "next_up", "recent_movies", "recent_shows")
    }
}
