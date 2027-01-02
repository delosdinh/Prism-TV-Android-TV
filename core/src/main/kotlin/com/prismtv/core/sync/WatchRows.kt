package com.prismtv.core.sync

import com.prismtv.core.browse.Browse
import com.prismtv.core.browse.HideMark
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.browse.parallel
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import java.time.LocalDate

/**
 * The rows that follow what you watch (the add-on's library.py): Continue Watching (films, episodes), Next Episodes,
 * Recently Watched (films, series). Their titles come from TMDb; where they were stopped from [WatchData].
 */
class WatchRows(
    private val data: WatchData,
    private val browse: Browse,
    private val today: () -> LocalDate = LocalDate::now,
    /** Titles removed by hand ([HiddenRows.snapshot]). */
    private val hidden: () -> Map<String, Map<String, String>> = { emptyMap() },
    /** Shows watched again ([Rewatches.snapshot]). */
    private val rewatches: () -> Map<String, String> = { emptyMap() },
) {
    private fun filmKey(p: Position) = "movie:" + (p.ref.ids["tmdb"] ?: p.ref.ids["imdb"].orEmpty())
    private fun showKey(p: Position) = "tv:" + p.ref.showKey().orEmpty()

    private fun tmdbId(kind: Kind, ids: Map<String, String>): Int? {
        ids["tmdb"]?.toIntOrNull()?.let { return it }
        val imdb = ids["imdb"] ?: return null
        val found = browse.tmdb.findImdb(imdb) ?: return null
        return found.second.takeIf { found.first == kind }
    }

    /** A film's card from its details' card copy ([com.prismtv.core.browse.Tmdb.movieCard]). Blocking. */
    private fun film(ids: Map<String, String>): Title? =
        tmdbId(Kind.MOVIE, ids)?.let { id -> browse.tmdb.movieCard(id)?.let { Titles.movie(it, null, browse.tmdb.backdropSize) } }

    private fun show(ids: Map<String, String>): Title? =
        tmdbId(Kind.TV, ids)?.let { id -> browse.tmdb.tvCard(id)?.let { Titles.show(it, null, browse.tmdb.backdropSize, today()) } }

    private fun episode(showIds: Map<String, String>, season: Int, number: Int): Title? {
        val s = show(showIds) ?: return null
        val ep = browse.tmdb.seasonCard(s.tmdb, season)?.get("episodes").objs.firstOrNull { it["episode_number"].int == number } ?: return null
        return Titles.episode(s, ep)
    }

    /** Films stopped part-way (2 to 95 %), most recently first. */
    suspend fun continueMovies(limit: Int = 20): List<Title> {
        val gone = hidden()
        val rows = data.playback().filter { it.ref.film && it.percent >= 2 && it.percent < 95 }
            .filterNot { HiddenRows.isHidden(gone, "continue", filmKey(it), it.pausedAt) }
            .sortedByDescending { it.pausedAt }.take(limit)
        val found = parallel(rows) { p -> film(p.ref.ids) }
        return rows.zip(found).mapNotNull { (p, t) ->
            t?.copy(
                progress = p.percent.toInt(), subtitle = Titles.remainingText(t.runtime, p.percent.toInt()).ifEmpty { "Resume" },
                hide = HideMark("continue", filmKey(p), p.pausedAt),
            )
        }.distinctBy { it.key }
    }

    /** The newest stopped episode of each show (2 to 95 %), most recently first. */
    suspend fun continueEpisodes(limit: Int = 20): List<Title> {
        val seen = HashSet<String>()
        val gone = hidden()
        val picked = data.playback().filter { !it.ref.film && it.percent >= 2 && it.percent < 95 }.sortedByDescending { it.pausedAt }
            .filter { seen.add(it.ref.showKey().orEmpty()) }
            .filterNot { HiddenRows.isHidden(gone, "continue", showKey(it), it.pausedAt) }.take(limit)
        val found = parallel(picked) { p -> episode(p.ref.showIds, p.ref.season!!, p.ref.episode!!) }
        return picked.zip(found).mapNotNull { (p, t) ->
            t ?: return@mapNotNull null
            val left = Titles.remainingText(t.runtime, p.percent.toInt())
            t.copy(
                progress = p.percent.toInt(), subtitle = "S${t.season} E${t.episode}" + if (left.isNotEmpty()) " · $left" else "",
                hide = HideMark("continue", showKey(p), p.pausedAt),
            )
        }
    }

    /** Films and episodes together (the newest of each show), most recently stopped first: the launcher's Continue Watching. */
    fun continueAll(limit: Int = 20): List<Title> = stopped(limit).mapNotNull(::stoppedTitle)

    /** The same for the player's side panel: every title looked up at once, not one after another. */
    suspend fun continueTogether(limit: Int = 20): List<Title> = parallel(stopped(limit)) { stoppedTitle(it) }.filterNotNull()

    private fun stopped(limit: Int): List<Position> {
        val seen = HashSet<String>()
        val gone = hidden()
        return data.playback().filter { it.percent >= 2 && it.percent < 95 }.sortedByDescending { it.pausedAt }
            .filter { it.ref.film || seen.add(it.ref.showKey().orEmpty()) }
            .filterNot { HiddenRows.isHidden(gone, "continue", if (it.ref.film) filmKey(it) else showKey(it), it.pausedAt) }.take(limit)
    }

    private fun stoppedTitle(p: Position): Title? {
        val t = runCatching { if (p.ref.film) film(p.ref.ids) else episode(p.ref.showIds, p.ref.season!!, p.ref.episode!!) }.getOrNull()
        return t?.copy(progress = p.percent.toInt())
    }

    /**
     * The next episode of each show, most recently watched show first, with anything that aired today in front.
     * Episodes not out yet are left out ([includeUpcoming]: those out within [UPCOMING_DAYS] stay, for the
     * notifications, their line "S2 E5 · Sat 19 Dec"). A show whose stopped episode comes after the last one finished
     * waits in Continue Watching instead.
     */
    suspend fun nextUp(limit: Int = 20, includeUpcoming: Boolean = false): List<Title> {
        val watched = data.watched()
        val paused = HashMap<String, MutableList<Pair<Int, Int>>>()
        for (p in data.playback()) {
            if (!p.ref.film && p.percent >= 2 && p.percent < 95) paused.getOrPut(p.ref.showKey().orEmpty()) { ArrayList() } += (p.ref.season ?: 0) to (p.ref.episode ?: 0)
        }
        val order = compareBy<Pair<Int, Int>>({ it.first }, { it.second })
        val again = rewatches()
        val seen = HashMap<String, Set<Pair<Int, Int>>>()
        val shows = watched.episodes.mapNotNull { (key, all) ->
            // a show watched again counts only this round's episodes: the next one follows the last of those
            val eps = Rewatches.round(all, again[key])
            val regular = eps.keys.filter { it.first > 0 }
            if (regular.isEmpty()) return@mapNotNull null
            val last = regular.maxWith(order)
            if (paused[key].orEmpty().any { order.compare(it, last) > 0 }) return@mapNotNull null
            seen[key] = eps.keys
            Triple(all.values.max(), key, last)
        }.sortedWith(compareByDescending<Triple<String, String, Pair<Int, Int>>> { it.first }.thenByDescending { it.second }).take(limit * 2)
        val day = today().toString()
        val gone = hidden()
        val found = parallel(shows) { row -> nextEpisode(watched, row.second, row.third, day, includeUpcoming, seen[row.second]) }
        val out = shows.zip(found).mapNotNull { (row, t) ->
            t ?: return@mapNotNull null
            val mark = HideMark("next_up", "tv:${row.second}", "${t.season}:${t.episode}")
            if (HiddenRows.isHidden(gone, mark.row, mark.key, mark.mark)) null else t.copy(hide = mark)
        }
        return (out.filter { it.airDate.take(10) == day } + out.filter { it.airDate.take(10) != day }).take(limit)
    }

    private fun nextEpisode(
        watched: Watched, key: String, last: Pair<Int, Int>, day: String, upcoming: Boolean = false,
        seen: Set<Pair<Int, Int>>? = null,
    ): Title? {
        val s = show(watched.showIds[key].orEmpty()) ?: return null
        val seen = seen ?: watched.episodes[key].orEmpty().keys
        for ((season, after) in listOf(last.first to last.second, last.first + 1 to 0)) {
            if (s.seasonList.none { it.number == season }) continue
            val eps = browse.tmdb.seasonCard(s.tmdb, season)?.get("episodes").objs
            for (ep in eps) {
                val n = ep["episode_number"].int ?: 0
                if (n <= after || (season to n) in seen) continue
                val air = ep["air_date"].str
                if (air.isEmpty()) return null
                val t = Titles.episode(s, ep)
                if (air <= day) return t.copy(subtitle = "S$season E$n" + if (t.title.isNotEmpty()) " · ${t.title}" else "")
                if (upcoming && air <= today().plusDays(UPCOMING_DAYS).toString()) return t.copy(subtitle = "S$season E$n · ${UpcomingCalendar.niceDate(air)}")
                return null
            }
        }
        return null
    }

    /** Where a film's Play starts (TitleWindow._setup_movie): where it was stopped, 2 to 95 %; else from the start. */
    fun movieTarget(tmdb: Int): PlayTarget {
        val key = MediaRef.movie(mapOf("tmdb" to tmdb))?.key() ?: return PlayTarget()
        val p = data.playback().firstOrNull { it.ref.film && it.ref.key() == key && it.percent >= 2 && it.percent < 95 }
        return PlayTarget(percent = p?.percent ?: 0.0)
    }

    /**
     * Where a show's Play starts (TitleWindow._setup_show): the episode stopped part-way most recently ("Resume S2 E4"),
     * else the one after the last watched, aired ("Play S2 E5"); null for neither (Play S1 E1). Blocking.
     */
    fun showTarget(tmdb: Int): PlayTarget? {
        val showKey = MediaRef.ep(mapOf("tmdb" to tmdb), 1, 1)?.showKey() ?: return null
        val part = data.playback().filter { !it.ref.film && it.ref.showKey() == showKey && it.percent >= 2 && it.percent < 95 }
            .maxByOrNull { it.pausedAt }
        if (part != null) return PlayTarget(part.ref.season, part.ref.episode, part.percent)
        val watched = data.watched()
        val eps = Rewatches.round(watched.episodes[showKey].orEmpty(), rewatches()[showKey])
        val regular = eps.keys.filter { it.first > 0 }
        if (regular.isEmpty()) return null
        val last = regular.maxWith(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
        if (watched.showIds[showKey] == null) watched.showIds[showKey] = mapOf("tmdb" to tmdb.toString())
        val next = nextEpisode(watched, showKey, last, today().toString(), seen = eps.keys) ?: return null
        return PlayTarget(next.season, next.episode)
    }

    /** A show's episodes as watched here: those finished, and those stopped part-way with how far (episode cards). */
    fun episodeMarks(tmdb: Int): EpisodeMarks {
        val showKey = MediaRef.ep(mapOf("tmdb" to tmdb), 1, 1)?.showKey() ?: return EpisodeMarks()
        val done = data.watched().episodes[showKey].orEmpty().keys
        val part = data.playback().filter { !it.ref.film && it.ref.showKey() == showKey && it.percent >= 2 && it.percent < 95 }
            .associate { (it.ref.season!! to it.ref.episode!!) to it.percent.toInt() }
        return EpisodeMarks(done.toSet(), part)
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

    /**
     * "Because you watched" for your latest films and shows (four of each), taking turns so one title doesn't fill
     * the row, and leaving out what you've watched (library.recommended). [kind]: Kind.MOVIE or Kind.TV for one kind.
     */
    fun recommended(kind: Kind? = null, limit: Int = 30): List<Title> {
        val watched = data.watched()
        val seeds = buildList {
            if (kind == null || kind == Kind.MOVIE) watched.recentMovies(4).forEach { add(Kind.MOVIE to it.ids) }
            if (kind == null || kind == Kind.TV) watched.recentShows(4).forEach { add(Kind.TV to it) }
        }
        val pools = seeds.mapNotNull { (k, ids) ->
            val id = tmdbId(k, ids) ?: return@mapNotNull null
            val details = (if (k == Kind.MOVIE) browse.tmdb.movie(id) else browse.tmdb.tv(id)) ?: return@mapNotNull null
            ArrayDeque(details["recommendations"].obj?.get("results").objs.map { k to it })
        }.toMutableList()
        val seen = HashSet<Pair<Kind, Int>>()
        watched.movies.values.forEach { (r, _) -> r.ids["tmdb"]?.toIntOrNull()?.let { seen += Kind.MOVIE to it } }
        watched.showIds.values.forEach { ids -> ids["tmdb"]?.toIntOrNull()?.let { seen += Kind.TV to it } }
        val out = ArrayList<Title>()
        while (pools.isNotEmpty() && out.size < limit) {
            val it = pools.iterator()
            while (it.hasNext() && out.size < limit) {
                val pool = it.next()
                val next = pool.removeFirstOrNull()
                if (next == null) {
                    it.remove()
                    continue
                }
                val (k, r) = next
                val id = r["id"].int ?: continue
                if (!seen.add(k to id)) continue
                val t = if (k == Kind.MOVIE) Titles.movie(r, browse.genreMap(Kind.MOVIE), browse.tmdb.backdropSize)
                else Titles.show(r, browse.genreMap(Kind.TV), browse.tmdb.backdropSize, today())
                if (Titles.pictured(t)) out += t
            }
        }
        return out
    }

    /** A row's titles by its id (on an IO thread: the account may be asked); null for a row that isn't one of these. */
    suspend fun load(id: String): List<Title>? = if (id !in IDS) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        when (id) {
            "continue_movies" -> continueMovies()
            "continue_episodes" -> continueEpisodes()
            "next_up" -> nextUp()
            "recent_movies" -> recentMovies()
            "recent_shows" -> recentShows()
            "recommended" -> browse.addLogos(recommended())
            "recommended_movies" -> browse.addLogos(recommended(Kind.MOVIE))
            else -> browse.addLogos(recommended(Kind.TV))
        }
    }

    companion object {
        val IDS = setOf("continue_movies", "continue_episodes", "next_up", "recent_movies", "recent_shows", "recommended", "recommended_movies", "recommended_shows")
    }
}

/** Where a title's Play starts: an episode ([season], [episode]) for a show, and where it was stopped ([percent], 0 for none). */
/** How far ahead Next Episodes looks for an episode not out yet, for the notifications (library.UPCOMING_DAYS). */
const val UPCOMING_DAYS = 45L

data class PlayTarget(val season: Int? = null, val episode: Int? = null, val percent: Double = 0.0)

/** A show's episodes as watched: (season, episode) finished, and those stopped part-way with their per cent. */
data class EpisodeMarks(val watched: Set<Pair<Int, Int>> = emptySet(), val part: Map<Pair<Int, Int>, Int> = emptyMap())
