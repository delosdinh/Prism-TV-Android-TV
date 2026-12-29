package com.prismtv.core.play

import com.prismtv.core.accounts.body
import com.prismtv.core.net.Http
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject

/**
 * Trailers, as the add-on's trailers.py finds them. From IMDb (the default): IMDb lists each title's trailers with
 * direct MP4 or HLS links that the player opens itself. This is IMDb's GraphQL endpoint, the one imdb.com calls; not
 * an official public API, so it may change, and everything that leans on it is here. Or from YouTube: TMDb names a
 * title's trailers there, and the box's YouTube app plays them.
 */
object Trailers {
    val ENDPOINTS = listOf("https://api.graphql.imdb.com/", "https://graphql.imdb.com/", "https://caching.graphql.imdb.com/")

    /** IMDb's edge refuses a request that does not name the client as its own pages do (the add-on, 0.89.0). */
    val HEADERS = mapOf(
        "Origin" to "https://www.imdb.com",
        "Referer" to "https://www.imdb.com/",
        "Accept" to "application/json",
        "Content-Type" to "application/json",
        "x-imdb-client-name" to "imdb-web-next",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36",
    )

    const val LATEST = "query PrismTVTrailer(\$id: ID!) { title(id: \$id) { latestTrailer { id playbackURLs { videoDefinition videoMimeType url } } } }"
    const val STRIP = "query PrismTVTrailers(\$id: ID!) { title(id: \$id) { videoStrip(first: 10, filter: {types: [TRAILER]}) { edges { node { id } } } } }"
    const val VIDEO = "query PrismTVVideo(\$id: ID!) { video(id: \$id) { id playbackURLs { videoDefinition videoMimeType url } } }"

    private val IMDB_ID = Regex("^tt\\d{5,10}$")
    private val HEIGHT = Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE)
    private val YOUTUBE_KEY = Regex("^[A-Za-z0-9_-]{6,20}$")
    private val KINDS = listOf("Trailer", "Teaser")

    /** Signed links run out: one is kept a quarter of an hour; a title with none is asked again tomorrow. */
    const val URL_TTL_MS = 15 * 60_000L
    const val MISS_TTL_MS = 24 * 3_600_000L

    fun heightOf(definition: String?): Int {
        HEIGHT.find(definition.orEmpty())?.let { return it.groupValues[1].toInt() }
        return if ("SD" in definition.orEmpty().uppercase()) 360 else 0
    }

    /** The best MP4 at or under [maxHeight]; else the smallest MP4; else HLS (pick_stream). */
    fun pickStream(urls: List<JsonObject>, maxHeight: Int = 1080): String? {
        val mp4 = ArrayList<Pair<Int, String>>()
        val hls = ArrayList<String>()
        for (item in urls) {
            val url = item("url").str
            if (!url.startsWith("https://")) continue
            val mime = item("videoMimeType").str.lowercase()
            when {
                mime == "mp4" || mime == "video/mp4" -> mp4 += heightOf(item("videoDefinition").str) to url
                "mpegurl" in mime || mime == "m3u8" || mime == "hls" -> hls += url
            }
        }
        mp4.filter { it.first in 1..maxHeight }.maxByOrNull { it.first }?.let { return it.second }
        mp4.minByOrNull { it.first }?.let { return it.second }
        return hls.firstOrNull()
    }

    /**
     * The YouTube id of a title's trailer from TMDb's list of its videos ("" when none): a trailer before a teaser, an
     * official one first, then the sharpest, then the newest (youtube_key).
     */
    fun youtubeKey(videos: JsonObject?): String {
        var best: Triple<List<Int>, String, String>? = null
        for (row in videos("results").objs) {
            val key = row("key").str
            val type = row("type").str
            if (row("site").str.lowercase() != "youtube" || type !in KINDS || !YOUTUBE_KEY.matches(key)) continue
            val rank = listOf(KINDS.indexOf(type), if (row("official").str == "true") 0 else 1, -(row("size").str.toIntOrNull() ?: 0))
            val whenText = row("published_at").str
            val b = best
            val better = b == null || compareRanks(rank, b.first) < 0 || (compareRanks(rank, b.first) == 0 && whenText > b.second)
            if (better) best = Triple(rank, whenText, key)
        }
        return best?.third.orEmpty()
    }

    private fun compareRanks(a: List<Int>, b: List<Int>): Int {
        for (i in a.indices) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return 0
    }

    /**
     * Settings › Playback › Trailers from: IMDb up to the height it names (imdb1080, imdb720, imdb480), or YouTube:
     * "youtube" plays in YouTube's own player inside Prism TV ([YoutubeEmbed]), "youtube_app" in the box's YouTube app.
     */
    fun fromYoutube(setting: String): Boolean = setting == YOUTUBE_HERE || setting == YOUTUBE_APP

    const val YOUTUBE_HERE = "youtube"
    const val YOUTUBE_APP = "youtube_app"

    fun isYoutubeKey(key: String): Boolean = YOUTUBE_KEY.matches(key)

    fun maxHeight(setting: String): Int = setting.removePrefix("imdb").toIntOrNull() ?: 1080

    fun isImdbId(id: String): Boolean = IMDB_ID.matches(id)
}

/** Finds a title's trailer at IMDb, remembering what it found (TrailerFinder). Blocking: call from an IO thread. */
class TrailerFinder(private val http: Http, private val clock: () -> Long = System::currentTimeMillis) {
    private val kept = HashMap<String, Pair<Long, String?>>()

    /** The host that answered last is asked first (one that refuses with 403 is passed over for the next). */
    @Volatile private var good = Trailers.ENDPOINTS.first()

    private fun ask(query: String, id: String): JsonObject? {
        val hosts = listOf(good) + Trailers.ENDPOINTS.filter { it != good }
        for (host in hosts) {
            val a = http.post(host, body(mapOf("query" to query, "variables" to mapOf("id" to id))), Trailers.HEADERS)
            if (a.status == 403) continue
            if (!a.ok) return null
            good = host
            return (parseJson(a.body) as? JsonObject)?.get("data") as? JsonObject
        }
        return null
    }

    /** A direct link to the trailer of the title with IMDb id [imdb], or null. */
    fun find(imdb: String, maxHeight: Int = 1080): String? {
        if (!Trailers.isImdbId(imdb)) return null
        val now = clock()
        val key = "$imdb@$maxHeight"
        synchronized(kept) { kept[key]?.let { (until, url) -> if (until > now) return url } }
        val url = lookup(imdb, maxHeight)
        synchronized(kept) { kept[key] = (now + if (url != null) Trailers.URL_TTL_MS else Trailers.MISS_TTL_MS) to url }
        return url
    }

    private val strips = HashMap<String, Pair<Long, List<JsonObject>>>()

    /** The videos IMDb lists for the title with id [imdb], as the Trailers & Extras row shows them (asked once a day). */
    fun extras(imdb: String, title: String): List<Extra> {
        if (!Trailers.isImdbId(imdb)) return emptyList()
        val now = clock()
        synchronized(strips) { strips[imdb]?.takeIf { it.first > now }?.let { return Extras.fromImdb(it.second, title) } }
        val data = ask(Extras.STRIP_ALL, imdb) ?: return emptyList()
        val edges = data("title").obj("videoStrip").obj("edges").objs
        synchronized(strips) { strips[imdb] = (now + Trailers.MISS_TTL_MS) to edges }
        return Extras.fromImdb(edges, title)
    }

    /** A direct link to one of IMDb's videos, or null (signed and short-lived: asked for as it is played). */
    fun link(video: String, maxHeight: Int = 1080): String? =
        if (!Extras.isImdbVideo(video)) null else Trailers.pickStream(ask(Trailers.VIDEO, video)("video").obj("playbackURLs").objs, maxHeight)

    private fun lookup(imdb: String, maxHeight: Int): String? {
        val latest = ask(Trailers.LATEST, imdb)("title").obj("latestTrailer").obj
        Trailers.pickStream(latest("playbackURLs").objs, maxHeight)?.let { return it }
        // no playable latest trailer: the title's other trailers
        val tried = hashSetOf(latest("id").str)
        val edges = ask(Trailers.STRIP, imdb)("title").obj("videoStrip").obj("edges").objs
        for (edge in edges.take(3)) {
            val vid = edge("node").obj("id").str
            if (vid.isEmpty() || !tried.add(vid)) continue
            Trailers.pickStream(ask(Trailers.VIDEO, vid)("video").obj("playbackURLs").objs, maxHeight)?.let { return it }
        }
        return null
    }
}
