package com.prismtv.core.sync

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.KeyCheck
import com.prismtv.core.accounts.Nuvio
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.accounts.body
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * One title for a write: a film ("movie"), a show ("tv") or one of its episodes ("episode"), by TMDb number (an
 * episode's is its show's), with the IMDb id when known (Nuvio keys by it) and its name.
 */
data class WriteRef(
    val kind: String,
    val tmdb: Int,
    val imdb: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val title: String = "",
) {
    val film: Boolean get() = kind == "movie"
    val ids: Map<String, Any?> get() = buildMap {
        put("tmdb", tmdb)
        if (imdb.startsWith("tt")) put("imdb", imdb)
    }
}

/** What a title's page tells Nuvio's Library when it is added (its card there). */
data class LibraryCard(val name: String, val poster: String = "", val fanart: String = "", val plot: String = "", val year: Int? = null, val genres: List<String> = emptyList())

/**
 * Writes to your accounts (the add-on's SyncHub writes, sync/trakt.py, simkl.py, mdblist.py, nuvio.py): watched and
 * unwatched marks, the watchlist (Trakt's, Simkl's Plan to Watch, MDBList's, Nuvio's Library) and your own rating
 * (Trakt, Simkl, MDBList, 1 to 10). They go to every signed-in account the Sync page sends to; one that fails never
 * stops the rest, and its name comes back. Blocking: call off the main thread. Stremio takes the marks and its Library
 * as the watchlist ([StremioLibrary]); it has no ratings.
 */
class SyncWrites(
    private val accounts: Accounts,
    /** An IMDb id's TMDb number (Nuvio's Library holds IMDb ids). */
    private val toTmdb: (String) -> Int? = { null },
    /** A title's IMDb id (Nuvio keys watched marks and its Library by it). */
    private val toImdb: (String, Int) -> String? = { _, _ -> null },
    private val clock: () -> Long = System::currentTimeMillis,
    /** A series' episodes (Cinemeta's): Stremio's watched marks need them. */
    videos: (String) -> List<JsonObject>? = { null },
) {
    private val http get() = accounts.http
    private val stremio = StremioLibrary(accounts.stremio, videos, clock)

    /** The accounts written to: the main source and those progress is sent to, signed in. */
    fun targets(): List<String> = accounts.sync.rows().filter { it.send && it.id in WRITERS }.map { it.id }

    fun watchlistTargets(): List<String> = targets().filter { it in WATCHLISTS }

    fun ratingTargets(): List<String> = targets().filter { it in RATERS }

    /** Marks [refs] watched or unwatched everywhere sent to. Returns the names of the accounts it failed on. */
    fun watched(refs: List<WriteRef>, watched: Boolean): List<String> = each(targets()) { id ->
        val history = historyBody(refs, if (watched) iso(clock()) else null)
        when (id) {
            "trakt" -> post("${Trakt.API}/sync/history" + if (watched) "" else "/remove", history, accounts.trakt.headers())
            "simkl" -> post(simkl("/sync/history" + if (watched) "" else "/remove"), history, accounts.simkl.headers())
            "mdblist" -> post(mdblist("/sync/watched" + if (watched) "" else "/remove"), history)
            "nuvio" -> nuvioWatched(refs, watched)
            "stremio" -> stremio.watched(refs.map { StremioLibrary.Mark(imdbOf(it), it.film, it.season, it.episode, it.title) }, watched)
            else -> Unit
        }
    }

    /** Adds a film or a show to every watchlist sent to (or takes it off). Returns the names it failed on. */
    fun watchlist(ref: WriteRef, add: Boolean, card: LibraryCard? = null): List<String> = each(watchlistTargets()) { id ->
        val list = watchlistBody(ref)
        when (id) {
            "trakt" -> post("${Trakt.API}/sync/watchlist" + if (add) "" else "/remove", list, accounts.trakt.headers())
            "simkl" -> simklWatchlist(ref, add)
            "mdblist" -> post(mdblist("/watchlist/items/" + if (add) "add" else "remove"), list)
            "nuvio" -> nuvioLibrary(ref, add, card)
            "stremio" -> stremio.library(imdbOf(ref), ref.film, add, card?.name?.ifEmpty { null } ?: ref.title, card?.poster.orEmpty())
            else -> Unit
        }
    }

    /** Your rating (1 to 10; null takes it away) to every account sent to that takes one. Failed names back. */
    fun rate(ref: WriteRef, rating: Int?): List<String> = each(ratingTargets()) { id ->
        val row = buildMap<String, Any?> {
            put("ids", mapOf("tmdb" to ref.tmdb))
            if (rating != null) put("rating", rating)
        }
        val text = body(mapOf((if (ref.film) "movies" else "shows") to listOf(row)))
        val path = if (rating != null) "/sync/ratings" else "/sync/ratings/remove"
        when (id) {
            "trakt" -> post(Trakt.API + path, text, accounts.trakt.headers())
            "simkl" -> post(simkl(path), text, accounts.simkl.headers())
            "mdblist" -> post(mdblist(path), text)
            else -> Unit
        }
    }

    /**
     * What's on the watchlist ("movie:603", "tv:1399"): with every account combined, all their lists as one; else
     * read from the main source when it has one, then Trakt, Simkl, Nuvio, MDBList (whose free plan counts
     * requests). Null when none could be read.
     */
    fun readWatchlist(): Set<String>? {
        val targets = watchlistTargets()
        if (targets.isEmpty()) return null
        if (accounts.sync.combined) {
            val all = targets.mapNotNull { runCatching { readOne(it) }.getOrNull() }
            return if (all.isEmpty()) null else all.flatten().toSet()
        }
        val main = accounts.sync.mainId
        val order = targets.sortedBy { if (it == main) -1 else READ_ORDER.indexOf(it) }
        for (id in order) runCatching { readOne(id) }.getOrNull()?.let { return it }
        return null
    }

    // ---- each account ------------------------------------------------------------------------------------------------

    private fun each(ids: List<String>, call: (String) -> Unit): List<String> = ids.filter { id ->
        runCatching { call(id) }.isFailure
    }

    private fun post(url: String, text: String, headers: Map<String, String> = emptyMap()) = check(http.post(url, text, headers))

    private fun check(a: HttpAnswer): HttpAnswer {
        if (!a.ok) throw SyncTrouble("answered ${a.status}")
        return a
    }

    private fun simkl(path: String, extra: Map<String, Any?> = emptyMap()) = withQuery(
        Simkl.API + path, mapOf("client_id" to accounts.simkl.clientId, "app-name" to Simkl.APP_NAME, "app-version" to Simkl.APP_VERSION) + extra,
    )

    private fun mdblist(path: String, extra: Map<String, Any?> = emptyMap()): String {
        val key = accounts.keep[KeyCheck.MDBLIST].trim()
        if (key.isEmpty()) throw SyncTrouble("no MDBList key")
        return withQuery(MdblistSource.API + path, mapOf("apikey" to key) + extra)
    }

    /**
     * Simkl's watchlist is "Plan to Watch", one of five lists every title sits in exactly one of: adding moves a title
     * there only when it is in none, and taking it off (which wipes its history there too) only from Plan to Watch.
     */
    private fun simklWatchlist(ref: WriteRef, add: Boolean) {
        val bucket = simklBucket(ref)
        if (add) {
            if (bucket != null) return
            val row = mapOf("ids" to mapOf("tmdb" to ref.tmdb), "to" to "plantowatch")
            post(simkl("/sync/add-to-list"), body(mapOf((if (ref.film) "movies" else "shows") to listOf(row))), accounts.simkl.headers())
        } else if (bucket == "plantowatch") {
            post(simkl("/sync/history/remove"), watchlistBody(ref), accounts.simkl.headers())
        }
    }

    private fun simklBucket(ref: WriteRef): String? {
        for (name in if (ref.film) listOf("movies") else listOf("shows", "anime")) {
            val data = parseJson(check(http.get(simkl("/sync/all-items/$name"), accounts.simkl.headers())).body).obj
            for (row in data(name).objs) {
                val item = row("movie").obj ?: row("show").obj ?: row("anime").obj
                if (item("ids").obj("tmdb").int == ref.tmdb) return row("status").str.ifEmpty { "unknown" }
            }
        }
        return null
    }

    private fun nuvioRpc(call: String, ask: Map<String, Any?>) {
        val h = accounts.nuvio.headers() ?: throw SyncTrouble("Nuvio is not signed in")
        val origin = accounts.keep.json(Nuvio.TOKEN)("client_id").str
        post(accounts.nuvio.url + "/rest/v1/rpc/" + call, body(ask + mapOf("p_profile_id" to accounts.nuvio.profile, "p_origin_client_id" to origin)), h)
    }

    private fun imdbOf(ref: WriteRef): String =
        ref.imdb.takeIf { it.startsWith("tt") } ?: toImdb(if (ref.film) "movie" else "tv", ref.tmdb) ?: throw SyncTrouble("no IMDb id")

    private fun nuvioWatched(refs: List<WriteRef>, watched: Boolean) {
        if (watched) {
            val items = refs.map { r ->
                mapOf(
                    "content_id" to imdbOf(r), "content_type" to if (r.film) "movie" else "series", "title" to r.title,
                    "season" to r.season, "episode" to r.episode, "watched_at" to clock(),
                )
            }
            if (items.isNotEmpty()) nuvioRpc("sync_push_watched_items", mapOf("p_items" to items))
        } else {
            val keys = refs.map { r ->
                buildMap<String, Any?> {
                    put("content_id", imdbOf(r))
                    if (!r.film) {
                        put("season", r.season)
                        put("episode", r.episode)
                    }
                }
            }
            if (keys.isNotEmpty()) nuvioRpc("sync_delete_watched_items", mapOf("p_keys" to keys))
        }
    }

    /** Nuvio's Library (its "+" on a title) is its watchlist: the calls Nuvio's TV app makes. */
    private fun nuvioLibrary(ref: WriteRef, add: Boolean, card: LibraryCard?) {
        val type = if (ref.film) "movie" else "series"
        if (!add) return nuvioRpc("sync_delete_library_items", mapOf("p_keys" to listOf(mapOf("content_id" to imdbOf(ref), "content_type" to type))))
        val c = card ?: LibraryCard(ref.title)
        val item = mapOf(
            "content_id" to imdbOf(ref), "content_type" to type, "name" to c.name,
            "poster" to c.poster.ifEmpty { null }, "poster_shape" to "POSTER", "background" to c.fanart.ifEmpty { null },
            "description" to c.plot.ifEmpty { null }, "release_info" to c.year?.toString(), "imdb_rating" to null,
            "genres" to c.genres, "addon_base_url" to null, "added_at" to clock(),
        )
        nuvioRpc("sync_push_library_items", mapOf("p_items" to listOf(item)))
    }

    private fun readOne(id: String): Set<String>? = when (id) {
        "trakt" -> buildSet {
            for ((path, field, kind) in listOf(Triple("movies", "movie", "movie"), Triple("shows", "show", "tv"))) {
                val rows = parseJson(check(http.get("${Trakt.API}/sync/watchlist/$path", accounts.trakt.headers())).body).objs
                rows.forEach { r -> r(field).obj("ids").obj("tmdb").int?.let { add("$kind:$it") } }
            }
        }
        "simkl" -> buildSet {
            for ((name, kind) in listOf("movies" to "movie", "shows" to "tv", "anime" to "tv")) {
                val data = parseJson(check(http.get(simkl("/sync/all-items/$name/plantowatch"), accounts.simkl.headers())).body).obj
                data(name).objs.forEach { r ->
                    (r("movie").obj ?: r("show").obj ?: r("anime").obj)("ids").obj("tmdb").int?.let { add("$kind:$it") }
                }
            }
        }
        "mdblist" -> buildSet {
            var cursor: String? = null
            repeat(50) {
                val data = parseJson(check(http.get(mdblist("/watchlist/items", mapOf("limit" to 1000, "cursor" to cursor)))).body)
                val o = data.obj
                if (o == null) {
                    data.objs.forEach { r -> tmdbOfRow(r)?.let { add((if (r("mediatype").str == "movie") "movie" else "tv") + ":$it") } }
                    return@buildSet
                }
                o("movies").objs.forEach { r -> tmdbOfRow(r)?.let { add("movie:$it") } }
                o("shows").objs.forEach { r -> tmdbOfRow(r)?.let { add("tv:$it") } }
                val next = o("next_cursor").str.ifEmpty { o("pagination").obj("next_cursor").str }
                if (next.isEmpty() || next == cursor) return@buildSet
                cursor = next
            }
        }
        "nuvio" -> {
            val h = accounts.nuvio.headers() ?: throw SyncTrouble("Nuvio is not signed in")
            val rows = mutableListOf<JsonObject>()
            var offset = 0
            while (true) {
                val page = parseJson(
                    check(http.post(accounts.nuvio.url + "/rest/v1/rpc/sync_pull_library", body(mapOf("p_profile_id" to accounts.nuvio.profile, "p_limit" to LIBRARY_PAGE, "p_offset" to offset)), h)).body,
                ).objs
                rows += page
                if (page.size < LIBRARY_PAGE || offset > 20 * LIBRARY_PAGE) break
                offset += LIBRARY_PAGE
            }
            rows.mapNotNull { r ->
                val tmdb = r("content_id").str.takeIf { it.startsWith("tt") }?.let(toTmdb) ?: return@mapNotNull null
                (if (r("content_type").str.ifEmpty { "movie" } == "movie") "movie" else "tv") + ":$tmdb"
            }.toSet()
        }
        "stremio" -> stremio.libraryTitles().mapNotNull { (imdb, film) -> toTmdb(imdb)?.let { key(if (film) "movie" else "tv", it) } }.toSet()
        else -> null
    }

    private fun tmdbOfRow(r: JsonObject): Int? = r("ids").obj("tmdb").int ?: r("tmdb_id").int ?: r("tmdb").int

    companion object {
        val WRITERS = setOf("trakt", "simkl", "mdblist", "nuvio", "stremio")
        val WATCHLISTS = setOf("trakt", "simkl", "mdblist", "nuvio", "stremio")
        val RATERS = setOf("trakt", "simkl", "mdblist")
        val READ_ORDER = listOf("trakt", "simkl", "nuvio", "stremio", "mdblist")
        const val LIBRARY_PAGE = 500

        /** The words beside each rating (ratings_mine.WORDS). */
        val WORDS = mapOf(
            10 to "Masterpiece", 9 to "Superb", 8 to "Great", 7 to "Good", 6 to "Fine", 5 to "So-so", 4 to "Poor",
            3 to "Bad", 2 to "Terrible", 1 to "Unwatchable",
        )

        /** The accounts' own names, for what is said after a write. */
        val NAMES = mapOf("trakt" to "Trakt", "simkl" to "Simkl", "mdblist" to "MDBList", "nuvio" to "Nuvio", "stremio" to "Stremio")

        /** "movie:603" / "tv:1399": one title on a watchlist, whichever account it came from. */
        fun key(kind: String, tmdb: Int) = (if (kind == "movie") "movie" else "tv") + ":$tmdb"

        /**
         * `{"movies": [...], "shows": [{ids, seasons: [{number, episodes: [...]}]}]}`: the body Trakt's and Simkl's
         * /sync/history and MDBList's /sync/watched take (each with its own remove path).
         */
        fun historyBody(refs: List<WriteRef>, whenIso: String?): String {
            val movies = refs.filter { it.film }.map { r ->
                buildMap<String, Any?> {
                    put("ids", r.ids)
                    if (whenIso != null) put("watched_at", whenIso)
                }
            }
            val shows = refs.filter { !it.film && it.season != null && it.episode != null }.groupBy { it.tmdb }.map { (_, eps) ->
                mapOf(
                    "ids" to eps.first().ids,
                    "seasons" to eps.groupBy { it.season!! }.toSortedMap().map { (n, list) ->
                        mapOf(
                            "number" to n,
                            "episodes" to list.map { e ->
                                buildMap<String, Any?> {
                                    put("number", e.episode)
                                    if (whenIso != null) put("watched_at", whenIso)
                                }
                            },
                        )
                    },
                )
            }
            return body(buildMap {
                if (movies.isNotEmpty()) put("movies", movies)
                if (shows.isNotEmpty()) put("shows", shows)
            })
        }

        /** `{"movies": [{"ids": {"tmdb": 603}}]}` (or "shows"). */
        fun watchlistBody(ref: WriteRef): String = body(mapOf((if (ref.film) "movies" else "shows") to listOf(mapOf("ids" to mapOf("tmdb" to ref.tmdb)))))

        private fun iso(ms: Long): String = isoOfMs(ms)
    }
}
