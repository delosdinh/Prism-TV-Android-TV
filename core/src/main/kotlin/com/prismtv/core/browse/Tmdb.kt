package com.prismtv.core.browse

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.fetch
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * A TMDb key as a person gave it: the long Read Access Token, or the short v3 API key. Each person adds their own
 * (Trung, 9 Dec 2026: never one built into the app), in Settings › Accounts; each profile its own.
 */
data class TmdbKey(val apiKey: String = "", val token: String = "") {
    /** A token pasted into the key's field counts as a token (the add-on does the same). */
    fun normal(): TmdbKey {
        val k = apiKey.trim()
        val t = token.trim()
        return if (t.isEmpty() && k.startsWith("eyJ")) TmdbKey("", k) else TmdbKey(k, t)
    }

    val ready: Boolean get() = apiKey.isNotBlank() || token.isNotBlank()
}

/** What went wrong on the last request, for the screens to say so plainly. */
enum class TmdbTrouble { NO_KEY, KEY_REFUSED, OFFLINE }

const val TMDB_API = "https://api.themoviedb.org/3"
const val TMDB_IMG = "https://image.tmdb.org/t/p/"
private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** The size one up for 4K screens (Settings › Picture quality: High), as the add-on's HIGH. */
private val HIGH = mapOf("w300" to "w500", "w500" to "w780", "w780" to "w1280")

/** TMDb's pictures: a path and a size make a link; SVG logos become PNG (TMDb serves both; SVG would not draw). */
object TmdbImages {
    @Volatile var high = false

    fun url(path: String?, size: String = "w780"): String {
        if (path.isNullOrEmpty()) return ""
        val s = if (high) HIGH[size] ?: size else size
        val link = TMDB_IMG + s + path
        return if (link.lowercase().endsWith(".svg")) link.dropLast(4) + ".png" else link
    }
}

/**
 * The TMDb client: details, lists, discover, search, people, genres and streaming services (the add-on's tmdb.py).
 * Answers are kept for as long as the add-on keeps them. Blocking: call from an IO thread.
 */
class Tmdb(
    private val http: Http,
    private val key: () -> TmdbKey,
    private val cache: Cache = MemoryCache(),
    var language: String = "en-AU",
    var region: String = "AU",
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Volatile var trouble: TmdbTrouble? = null
        private set

    /** Backdrops at full size on 4K screens (Settings: High). */
    var bigImages = false
    val backdropSize: String get() = if (bigImages) "original" else "w1280"

    val ready: Boolean get() = key().normal().ready

    /**
     * TMDb's code for the language its wording is laid over the English answers in ([TmdbWording]; the menus'
     * language, Trung's pick D2); "" for English: one request, as before.
     */
    @Volatile var show: String = ""
        set(value) {
            field = if (value == language) "" else value
        }

    /**
     * TMDb's answer to [path], asked in English; with [words] and a [show] language, with that language's wording laid
     * over it where the answer holds wording. When the second request fails the English answer stands.
     */
    fun get(path: String, params: Map<String, Any?> = emptyMap(), ttlMs: Long = DAY, words: Boolean = true): JsonObject? {
        val k = key().normal()
        if (!k.ready) {
            trouble = TmdbTrouble.NO_KEY
            return null
        }
        val data = fetch(k, path, params, ttlMs, language, true) ?: return null
        val lang = show
        if (!words || lang.isEmpty() || !TmdbWording.worded(path)) return data
        // the English answer is an answer; the words come the next time
        val local = runCatching { fetch(k, path, TmdbWording.light(params), ttlMs, lang, false) }.getOrNull() ?: return data
        return if (path.startsWith("/search/")) TmdbWording.found(data, local, lang) else TmdbWording.overlay(data, local, lang)
    }

    /** One answer in [lang], kept under a name that holds the language (so each language has its own copies). */
    private fun fetch(k: TmdbKey, path: String, params: Map<String, Any?>, ttlMs: Long, lang: String, first: Boolean): JsonObject? {
        val q = linkedMapOf<String, Any?>("language" to lang)
        q.putAll(params)
        // the key is never part of what is kept, nor of its name
        val name = "tmdb:$path?" + q.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }
        val body = cache.fetch(name, ttlMs, now()) {
            val answer = ask(k, path, q)
            // only the English request says whether TMDb can be reached (the second one's failure changes nothing)
            if (first) trouble = troubleOf(answer.status)
            if (answer.ok) answer.body else null
        }
        return parseJson(body).obj
    }

    /** One request with the key: a token in the header, else the short key in the link. */
    private fun ask(k: TmdbKey, path: String, q: Map<String, Any?>) = http.get(
        withQuery(TMDB_API + path, if (k.token.isEmpty()) q + ("api_key" to k.apiKey) else q),
        if (k.token.isNotEmpty()) mapOf("Authorization" to "Bearer ${k.token}") else emptyMap(),
    )

    private fun troubleOf(status: Int): TmdbTrouble? = when (status) {
        401 -> TmdbTrouble.KEY_REFUSED
        0 -> TmdbTrouble.OFFLINE
        else -> null
    }

    /** Asks TMDb once, past the kept answers, whether the key works: null when it does. */
    fun check(): TmdbTrouble? {
        val k = key().normal()
        if (!k.ready) return TmdbTrouble.NO_KEY
        val answer = ask(k, "/configuration", emptyMap())
        return (if (answer.ok) null else troubleOf(answer.status) ?: TmdbTrouble.OFFLINE).also { trouble = it }
    }

    // ------------------------------------------------------------------------------------------- details

    /** A film's details; [words] false: in English whatever the menus' language (what is written where others read it). */
    fun movie(id: Int, words: Boolean = true): JsonObject? =
        get("/movie/$id", mapOf("append_to_response" to MOVIE_APPEND, "include_image_language" to "en,null"), 3 * DAY, words)

    fun tv(id: Int, words: Boolean = true): JsonObject? =
        get("/tv/$id", mapOf("append_to_response" to TV_APPEND, "include_image_language" to "en,null"), DAY, words)

    fun collection(id: Int): JsonObject? = get("/collection/$id", ttlMs = 7 * DAY)

    fun season(id: Int, number: Int): JsonObject? = get("/tv/$id/season/$number", ttlMs = DAY)

    /** Who is in one episode: the season's main cast ("cast") and that episode's guests ("guest_stars"). */
    fun episodeCredits(id: Int, season: Int, episode: Int): JsonObject? =
        get("/tv/$id/season/$season/episode/$episode/credits", ttlMs = 3 * DAY)

    fun videos(kind: Kind, id: Int): JsonObject? = get("/${kind.path}/$id/videos", ttlMs = 3 * DAY)

    fun images(kind: Kind, id: Int): JsonObject? = get("/${kind.path}/$id/images", mapOf("include_image_language" to "en,null"), 30 * DAY)

    fun person(id: Int): JsonObject? = get("/person/$id", mapOf("append_to_response" to "combined_credits"), 7 * DAY)

    /** (kind, TMDb id) for an IMDb id, or null. */
    fun findImdb(imdb: String): Pair<Kind, Int>? {
        val data = get("/find/$imdb", mapOf("external_source" to "imdb_id"), 30 * DAY) ?: return null
        for ((kind, field) in listOf(Kind.MOVIE to "movie_results", Kind.TV to "tv_results")) {
            val first = data[field].objs.firstOrNull() ?: continue
            first["id"].str.toIntOrNull()?.let { return kind to it }
        }
        return null
    }

    // ---------------------------------------------------------------------------------------------- lists

    fun items(path: String, params: Map<String, Any?> = emptyMap(), page: Int = 1, ttlMs: Long = 6 * HOUR): List<JsonObject> =
        get(path, params + ("page" to page), ttlMs)?.get("results").objs

    fun trending(media: String = "all", window: String = "week", page: Int = 1) = items("/trending/$media/$window", page = page)

    fun discover(kind: Kind, params: Map<String, Any?>, page: Int = 1): List<JsonObject> {
        val q = linkedMapOf<String, Any?>("sort_by" to "popularity.desc", "include_adult" to "false")
        if (kind == Kind.MOVIE) q["region"] = region
        q.putAll(params)
        return items("/discover/${kind.path}", q, page)
    }

    fun searchMulti(text: String, page: Int = 1) =
        items("/search/multi", mapOf("query" to text, "include_adult" to "false"), page, HOUR)
            .filter { it["media_type"].str == "movie" || it["media_type"].str == "tv" }

    fun searchKind(kind: Kind, text: String, page: Int = 1) =
        items("/search/${kind.path}", mapOf("query" to text, "include_adult" to "false"), page, HOUR)

    fun searchPeople(text: String) = items("/search/person", mapOf("query" to text, "include_adult" to "false"), ttlMs = HOUR)

    fun genres(kind: Kind): List<JsonObject> = get("/genre/${kind.path}/list", ttlMs = 30 * DAY)?.get("genres").objs

    /** The streaming services in the region, in TMDb's order for it. */
    fun providers(kind: Kind): List<JsonObject> {
        val rows = get("/watch/providers/${kind.path}", mapOf("watch_region" to region), 7 * DAY)?.get("results").objs
        return rows.sortedBy { p ->
            p["display_priorities"].obj?.get(region)?.str?.toIntOrNull() ?: p["display_priority"].str.toIntOrNull() ?: 999
        }
    }

    companion object {
        const val MOVIE_APPEND = "credits,external_ids,videos,release_dates,images,recommendations"
        const val TV_APPEND = "aggregate_credits,external_ids,content_ratings,images,recommendations"
    }
}
