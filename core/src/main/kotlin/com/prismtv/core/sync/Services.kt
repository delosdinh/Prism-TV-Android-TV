package com.prismtv.core.sync

import com.prismtv.core.accounts.Nuvio
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.StremioAccount
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.accounts.body
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.util.Base64
import java.util.zip.Inflater

/** A service that did not answer: the kept copy stands, and the combined source leaves this one out. */
class SyncTrouble(message: String) : Exception(message)

/**
 * What every watch-tracking service offers Prism TV (the add-on's sync/base.SyncService): saved places, newest first,
 * and the whole watch history. Blocking network calls: call them off the main thread.
 */
interface SyncSource {
    val name: String
    fun ready(): Boolean
    fun playback(): List<Position>
    fun watched(): Watched

    /** MDBList's "anything changed?" marks; null when the service has none (its history is then asked again every half hour). */
    fun lastActivities(): JsonObject? = null
}

/** A web answer's JSON, or [SyncTrouble] when the service refused or could not be reached. */
internal fun Http.json(url: String, headers: Map<String, String> = emptyMap()): JsonElement? {
    val a = get(url, headers)
    if (!a.ok) throw SyncTrouble("answered ${a.status}")
    return parseJson(a.body)
}

/** Trakt, Simkl and MDBList rows: a film, or an episode with its show (sync/trakt._ref_from_row and its kin). */
internal fun refFromRow(row: JsonObject): MediaRef? {
    val movie = row("movie").obj
    val ep = row("episode").obj
    if (row("type").str == "movie" || (movie != null && movie.isNotEmpty() && ep == null)) {
        return movie?.let { MediaRef.movie(it("ids").obj, it("title").str, it("year").int) }
    }
    ep ?: return null
    val show = row("show").obj ?: row("anime").obj ?: ep("show").obj ?: return null
    return MediaRef.ep(show("ids").obj, ep("season").int, ep("number").int ?: ep("episode").int, ids = ep("ids").obj, title = show("title").str, year = show("year").int)
}

private fun positions(rows: List<JsonObject>, source: String): List<Position> = rows.mapNotNull { row ->
    refFromRow(row)?.let { Position(it, row("progress").double ?: 0.0, row("paused_at").str, source) }
}.sortedByDescending { it.pausedAt }

/** Trakt (sync/trakt.py): /sync/playback and /sync/watched. */
class TraktSource(private val http: Http, private val trakt: Trakt) : SyncSource {
    override val name = "trakt"
    override fun ready() = trakt.ready()

    override fun playback(): List<Position> {
        val h = trakt.headers()
        return positions(listOf("movies", "episodes").flatMap { http.json("${Trakt.API}/sync/playback/$it", h).objs }, name)
    }

    override fun watched(): Watched {
        val h = trakt.headers()
        val state = Watched()
        for (row in http.json("${Trakt.API}/sync/watched/movies", h).objs) {
            val m = row("movie").obj
            state.addMovie(m("ids").obj, row("last_watched_at").str, m("title").str, m("year").int)
        }
        for (row in http.json("${Trakt.API}/sync/watched/shows", h).objs) {
            val ids = row("show").obj("ids").obj
            for (season in row("seasons").objs) for (ep in season("episodes").objs) {
                state.addEpisode(ids, season("number").int, ep("number").int, ep("last_watched_at").str)
            }
        }
        return state
    }
}

/** Simkl (sync/simkl.py): /sync/playback and /sync/all-items. */
class SimklSource(private val http: Http, private val simkl: Simkl) : SyncSource {
    override val name = "simkl"
    override fun ready() = simkl.ready()

    private fun url(path: String, extra: Map<String, Any?> = emptyMap()) = withQuery(
        Simkl.API + path, mapOf("client_id" to simkl.clientId, "app-name" to Simkl.APP_NAME, "app-version" to Simkl.APP_VERSION) + extra,
    )

    override fun playback(): List<Position> = positions(http.json(url("/sync/playback"), simkl.headers()).objs, name)

    override fun watched(): Watched {
        val h = simkl.headers()
        val state = Watched()
        for (row in http.json(url("/sync/all-items/movies/completed"), h).obj("movies").objs) {
            val m = row("movie").obj
            state.addMovie(m("ids").obj, row("last_watched_at").str, m("title").str, m("year").int)
        }
        val extra = mapOf("extended" to "full", "episode_watched_at" to "yes", "include_all_episodes" to "original")
        for (kind in listOf("shows", "anime")) {
            for (row in http.json(url("/sync/all-items/$kind", extra), h).obj(kind).objs) {
                val ids = (row("show").obj ?: row("anime").obj)("ids").obj
                for (season in row("seasons").objs) for (ep in season("episodes").objs) {
                    // listed episodes are watched ones; skip any row flagged otherwise
                    if (ep("watched").bool != false) state.addEpisode(ids, season("number").int, ep("number").int, ep("watched_at").str)
                }
            }
        }
        return state
    }
}

/** MDBList (sync/mdblist.py; its API key from the MDBList card): /sync/playback, /sync/watched, /sync/last_activities. */
class MdblistSource(private val http: Http, private val key: () -> String) : SyncSource {
    override val name = "mdblist"
    override fun ready() = key().isNotBlank()

    private fun url(path: String, extra: Map<String, Any?> = emptyMap()) = withQuery(API + path, mapOf("apikey" to key().trim()) + extra)

    override fun playback(): List<Position> = positions(http.json(url("/sync/playback")).objs, name)

    override fun lastActivities(): JsonObject? = http.json(url("/sync/last_activities")).obj ?: JsonObject(emptyMap())

    override fun watched(): Watched {
        val state = Watched()
        var cursor: String? = null
        for (page in 0 until 100) {     // 100 pages × 1000 items is far beyond any real library
            val data = http.json(url("/sync/watched", buildMap { put("limit", 1000); cursor?.let { put("cursor", it) } })).obj
            for (row in data("movies").objs) {
                val m = row("movie").obj ?: row
                state.addMovie(m("ids").obj ?: flatIds(m), row("last_watched_at").str, m("title").str, m("year").int)
            }
            for (row in data("episodes").objs) {
                val ep = row("episode").obj
                if (ep != null) {
                    state.addEpisode(ep("show").obj("ids").obj, ep("season").int, ep("number").int, row("last_watched_at").str)
                } else if (row("show").int != null) {       // the flat "ids_only" form
                    state.addEpisode(mapOf("tmdb" to row("show").int), row("season").int, row("episode").int, row("last_watched_at").str)
                }
            }
            val pages = data("pagination").obj
            val next = if (pages("has_more").bool != false) pages("next_cursor").str else ""
            if (next.isEmpty() || next == cursor) break
            cursor = next
        }
        return state
    }

    private fun flatIds(row: JsonObject): Map<String, Any?> = listOf("imdb", "tmdb", "tvdb", "trakt", "mdblist").filter { it in row }.associateWith { row[it] }

    companion object {
        const val API = "https://api.mdblist.com"
    }
}

/** An ISO time from milliseconds since 1970 (as the services write theirs, so they sort together). */
fun isoOfMs(ms: Long?): String = if (ms == null || ms <= 0) "" else
    Instant.ofEpochMilli(ms).toString().let { if ('.' in it) it.substringBefore('.') + ".000Z" else it.removeSuffix("Z") + ".000Z" }

/**
 * Nuvio's sync (sync/nuvio.py, the calls Nuvio's own apps make): saved places (`sync_pull_watch_progress`) and
 * watched items (`sync_pull_watched_items`, 900 a page) of the account's profile this one syncs with (Nuvio.profile). Titles come as IMDb ids
 * ("tt…") or "tmdb:123"; [toTmdb] adds TMDb's number to an IMDb one.
 */
class NuvioSource(private val http: Http, private val nuvio: Nuvio, private val toTmdb: (String) -> Int?, private val profileOf: () -> Int = { nuvio.profile }) : SyncSource {
    override val name = "nuvio"
    override fun ready() = nuvio.ready()

    private fun rpc(call: String, ask: Map<String, Any?>): List<JsonObject> {
        val h = nuvio.headers() ?: throw SyncTrouble("sign-in refused")
        val a = http.post("${nuvio.url}/rest/v1/rpc/$call", body(ask), h)
        if (!a.ok) throw SyncTrouble("answered ${a.status}")
        return when (val e = parseJson(a.body)) {
            is JsonArray -> e.objs
            is JsonObject -> listOf(e)
            else -> emptyList()
        }
    }

    /** Our numbers for a Nuvio content id. */
    fun idsOf(contentId: String): Map<String, Any?> = when {
        contentId.startsWith("tmdb:") -> contentId.split(':').getOrNull(1)?.toIntOrNull()?.let { mapOf("tmdb" to it) } ?: emptyMap()
        contentId.startsWith("tt") -> buildMap { put("imdb", contentId); toTmdb(contentId)?.let { put("tmdb", it) } }
        else -> emptyMap()
    }

    override fun playback(): List<Position> {
        val rows = rpc("sync_pull_watch_progress", mapOf("p_profile_id" to profileOf()))
        warm(rows.map { it("content_id").str }, toTmdb)
        val idsFor = HashMap<String, Map<String, Any?>>()
        return rows.mapNotNull { row ->
            val duration = row("duration").double ?: 0.0
            if (duration <= 0) return@mapNotNull null
            val cid = row("content_id").str
            val ids = idsFor.getOrPut(cid) { idsOf(cid) }.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val percent = 100.0 * (row("position").double ?: 0.0) / duration
            val se = seasonEpisode(row)
            val ref = when {
                se != null -> MediaRef.ep(ids, se.first, se.second)
                row("content_type").str.ifEmpty { "movie" } == "movie" -> MediaRef.movie(ids)
                else -> null
            } ?: return@mapNotNull null
            Position(ref, percent, isoOfMs(row("last_watched").long), name)
        }.sortedByDescending { it.pausedAt }
    }

    override fun watched(): Watched {
        val all = ArrayList<JsonObject>()
        var page = 1
        while (page < 200) {
            val rows = rpc("sync_pull_watched_items", mapOf("p_profile_id" to profileOf(), "p_page" to page, "p_page_size" to PAGE))
            all += rows
            if (rows.size < PAGE) break
            page++
        }
        warm(all.map { it("content_id").str }, toTmdb)
        val state = Watched()
        // A show's episodes are rows of their own (21,000 on his account): its numbers are looked up, and its key
        // made, once per show, not once per episode (each lookup reads and parses a kept TMDb answer).
        val idsFor = HashMap<String, Map<String, Any?>>()
        val showFor = HashMap<String, Watched.Show?>()
        for (row in all) {
            val cid = row("content_id").str
            val whenText = isoOfMs(row("watched_at").long)
            val se = seasonEpisode(row)
            if (se != null) showFor.getOrPut(cid) { state.show(idsFor.getOrPut(cid) { idsOf(cid) }) }?.add(se.first, se.second, whenText)
            else if (row("content_type").str.ifEmpty { "movie" } == "movie") state.addMovie(idsFor.getOrPut(cid) { idsOf(cid) }, whenText, row("title").str)
        }
        return state
    }

    companion object {
        const val PAGE = 900
        private val VIDEO = Regex("^(?:tt\\d+|tmdb:\\d+):(\\d+):(\\d+)$")
        private val KEY = Regex("_s(\\d+)e(\\d+)$")

        /** (season, episode) of a Nuvio row: its own fields, else the video id or the progress key (nuvio._season_episode). */
        fun seasonEpisode(row: JsonObject): Pair<Int, Int>? {
            val s = row("season").int
            val e = row("episode").int
            if (s != null && e != null) return s to e
            VIDEO.find(row("video_id").str)?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
            KEY.find(row("progress_key").str.ifEmpty { row("key").str })?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
            return null
        }
    }
}

/** IMDb ids looked up at TMDb eight at a time first, so building the lists only reads kept answers. */
internal fun warm(contentIds: List<String>, toTmdb: (String) -> Int?) {
    val wanted = contentIds.filter { it.startsWith("tt") }.distinct()
    if (wanted.size < 2) return
    val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
    try {
        wanted.map { id -> pool.submit { runCatching { toTmdb(id) } } }.forEach { runCatching { it.get() } }
    } finally {
        pool.shutdown()
    }
}

/** Stremio's `state.watched`: which episodes of a series are watched, one bit each (stremio_account.WatchedField). */
class WatchedField(val videoIds: List<String>, bits: ByteArray? = null) {
    private val bits: ByteArray = ByteArray(maxOf((videoIds.size + 7) / 8, bits?.size ?: 0)).also { b -> bits?.copyInto(b) }

    operator fun get(i: Int): Boolean = i / 8 < bits.size && (bits[i / 8].toInt() shr (i % 8)) and 1 == 1

    fun set(i: Int, on: Boolean) {
        val v = bits[i / 8].toInt()
        bits[i / 8] = (if (on) v or (1 shl (i % 8)) else v and (1 shl (i % 8)).inv() and 0xFF).toByte()
    }

    fun has(videoId: String): Boolean = videoIds.indexOf(videoId).let { it >= 0 && get(it) }

    fun watchedIds(): List<String> = videoIds.filterIndexed { i, _ -> get(i) }

    /** Marks one episode watched or not; false when the series has no such episode (nothing changes then). */
    fun mark(videoId: String, on: Boolean): Boolean {
        val i = videoIds.indexOf(videoId)
        if (i < 0) return false
        set(i, on)
        return true
    }

    /** The field as Stremio keeps it: `{last watched episode}:{its place counted from 1}:{base64 of zlib'd bits}`. */
    override fun toString(): String {
        val last = videoIds.indices.lastOrNull { get(it) } ?: 0
        val anchor = videoIds.getOrNull(last) ?: "undefined"
        val deflater = java.util.zip.Deflater(6)
        deflater.setInput(bits)
        deflater.finish()
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return "$anchor:${last + 1}:" + Base64.getEncoder().encodeToString(out.toByteArray())
    }

    companion object {
        /** The field lined up with [videoIds]; all unwatched when it is empty, damaged, or its anchor is not among them. */
        fun parse(text: String, videoIds: List<String>): WatchedField {
            val blank = WatchedField(videoIds)
            val parts = text.split(':')
            if (parts.size < 3) return blank
            val old = try {
                unpack(parts.last())
            } catch (e: Exception) {
                return blank
            }
            val anchorLength = parts[parts.size - 2].toIntOrNull() ?: return blank
            val anchor = parts.dropLast(2).joinToString(":")
            val at = videoIds.indexOf(anchor)
            if (at < 0) return blank
            val offset = anchorLength - at - 1
            if (offset == 0) return WatchedField(videoIds, old)
            for (i in videoIds.indices) {
                val was = i + offset
                if (was >= 0 && was < old.size * 8 && (old[was / 8].toInt() shr (was % 8)) and 1 == 1) blank.set(i, true)
            }
            return blank
        }

        private fun unpack(text: String): ByteArray {
            val packed = Base64.getDecoder().decode(text)
            val inflater = Inflater()
            inflater.setInput(packed)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buf, 0, n)
            }
            inflater.end()
            return out.toByteArray()
        }

        /** A series' episodes in Stremio's order for the watched field: season, episode, release date. */
        fun orderVideos(videos: List<JsonObject>): List<String> = videos.filter { it("id").str.isNotEmpty() }.sortedWith(
            compareBy<JsonObject>({ it("season").int ?: -1 }, { (it("episode") ?: it("number")).int ?: -1 }, { it("released").str }),
        ).map { it("id").str }

        /** ("tt123", 1, 5) for "tt123:1:5"; null for anything else. */
        fun episodeOf(videoId: String?): Triple<String, Int, Int>? {
            val p = videoId.orEmpty().split(':')
            if (p.size != 3 || !p[0].startsWith("tt")) return null
            val s = p[1].toIntOrNull() ?: return null
            val e = p[2].toIntOrNull() ?: return null
            return Triple(p[0], s, e)
        }
    }
}

/**
 * A Stremio account's library (sync/stremio_account.py): where each film or episode was stopped, and which are
 * watched. A series' watched episodes need its list of episodes, from Cinemeta (kept three days).
 */
class StremioSource(
    private val http: Http,
    private val stremio: StremioAccount,
    private val toTmdb: (String) -> Int?,
    private val cache: Cache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : SyncSource {
    override val name = "stremio"
    override fun ready() = stremio.ready()

    /** The last library read, and when: places and history read back to back share one fetch of the whole library. */
    @Volatile private var lastItems: Pair<Long, List<JsonObject>>? = null

    private fun items(): List<JsonObject> {
        lastItems?.let { (at, items) -> if (clock() - at in 0 until SHARE_MS) return items }
        val items = stremio.library() ?: throw SyncTrouble("Stremio did not answer")
        lastItems = clock() to items
        return items
    }

    private fun idsOf(imdb: String): Map<String, Any?> = buildMap { put("imdb", imdb); toTmdb(imdb)?.let { put("tmdb", it) } }

    override fun playback(): List<Position> {
        val rows = items().filter { r ->
            val st = r("state").obj
            r("_id").str.startsWith("tt") && r("type").str in setOf("movie", "series") &&
                (r("removed").bool != true || r("temp").bool == true) &&
                (st("timeOffset").double ?: 0.0) > 0 && (st("duration").double ?: 0.0) > 0
        }
        warm(rows.map { it("_id").str }, toTmdb)
        return rows.mapNotNull { row ->
            val st = row("state").obj
            val percent = 100.0 * (st("timeOffset").double ?: 0.0) / (st("duration").double ?: 1.0)
            if (percent < 1.0) return@mapNotNull null      // the next episode, queued by Stremio with a 1 ms place
            val ids = idsOf(row("_id").str)
            val ref = if (row("type").str == "movie") MediaRef.movie(ids, row("name").str)
            else WatchedField.episodeOf(st("video_id").str)?.let { MediaRef.ep(ids, it.second, it.third) }
            ref?.let { Position(it, percent, st("lastWatched").str.ifEmpty { row("_mtime").str }, name) }
        }.sortedByDescending { it.pausedAt }
    }

    override fun watched(): Watched {
        val state = Watched()
        val rows = items().filter { it("_id").str.startsWith("tt") }
        val movies = rows.filter { r -> r("type").str == "movie" && r("state").obj.let { (it("timesWatched").int ?: 0) > 0 || flagged(it) } }
        val series = rows.filter { r -> r("type").str == "series" && r("state").obj("watched").str.isNotEmpty() }
        warm((movies + series).map { it("_id").str }, toTmdb)
        for (row in movies) state.addMovie(idsOf(row("_id").str), row("state").obj("lastWatched").str, row("name").str)
        for (row in series) {
            val ids = videos(row("_id").str)?.let(WatchedField::orderVideos)?.takeIf { it.isNotEmpty() } ?: continue
            val field = WatchedField.parse(row("state").obj("watched").str, ids)
            val show = idsOf(row("_id").str)
            val whenText = row("state").obj("lastWatched").str
            for (vid in field.watchedIds()) WatchedField.episodeOf(vid)?.let { state.addEpisode(show, it.second, it.third, whenText) }
        }
        return state
    }

    private fun flagged(st: JsonObject?): Boolean = st("flaggedWatched").let { it.bool == true || (it.int ?: 0) > 0 }

    private val videos = CinemetaVideos(http, cache, clock)

    companion object {
        const val CINEMETA = "https://v3-cinemeta.strem.io"

        /** How long one read of the library serves both the places and the history. */
        const val SHARE_MS = 60_000L
    }
}

/** A series' episodes from Cinemeta, Stremio's own catalogue (kept three days): null when they cannot be read. */
class CinemetaVideos(private val http: Http, private val cache: Cache? = null, private val clock: () -> Long = System::currentTimeMillis) {
    operator fun invoke(imdb: String): List<JsonObject>? {
        val key = "cinemeta:videos:$imdb"
        cache?.read(key)?.takeIf { it.until > clock() }?.let { return parseJson(it.body).objs }
        val a = http.get("${StremioSource.CINEMETA}/meta/series/$imdb.json")
        if (!a.ok) return cache?.read(key)?.let { parseJson(it.body).objs }
        val list = parseJson(a.body).obj("meta").obj("videos")
        cache?.write(key, Kept(list?.toString() ?: "[]", clock() + 3 * 24 * 3_600_000L))
        return list.objs
    }
}
