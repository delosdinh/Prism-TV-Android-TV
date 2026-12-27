package com.prismtv.core.sync

import com.prismtv.core.accounts.body
import com.prismtv.core.net.arr
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** A title's numbers at the services (the add-on's media.clean_ids): known kinds with usable values only. */
object Ids {
    val KEYS = listOf("imdb", "tmdb", "tvdb", "trakt", "simkl", "mdblist")

    /** Numbers as plain whole numbers ("603"), IMDb's as "tt…"; anything else is left out. */
    fun clean(ids: Map<String, Any?>?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, raw) in ids.orEmpty()) {
            if (k !in KEYS || raw == null) continue
            val text = (if (raw is JsonElement) raw.str else raw.toString()).trim()
            if (text.isEmpty() || text == "0") continue
            when (k) {
                "imdb" -> if (text.startsWith("tt")) out[k] = text
                "mdblist" -> out[k] = text
                else -> (text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong())?.takeIf { it != 0L }?.let { out[k] = it.toString() }
            }
        }
        return out
    }

    fun of(o: JsonElement?): Map<String, String> = clean(o.obj)
}

/** A film, or one episode of a show: the add-on's MediaRef. Made through [movie] and [ep], which refuse a bad one. */
class MediaRef private constructor(
    val film: Boolean,
    val ids: Map<String, String>,
    val showIds: Map<String, String>,
    val season: Int?,
    val episode: Int?,
    val title: String,
    val year: Int?,
) {
    /** The same title at every service: its first known number, by TMDb, IMDb, TVDB, Trakt, Simkl. */
    fun key(): String {
        val of = if (film) ids else showIds
        val name = KEY_ORDER.firstOrNull { it in of }
        val base = if (name != null) "$name:${of[name]}" else "unknown"
        return if (film) "movie:$base" else "episode:$base:$season:$episode"
    }

    fun showKey(): String? = if (film) null else key().substringBeforeLast(':').substringBeforeLast(':').replaceFirst("episode:", "show:")

    override fun equals(other: Any?): Boolean = other is MediaRef && other.key() == key()
    override fun hashCode(): Int = key().hashCode()
    override fun toString(): String = "MediaRef(${key()})"

    companion object {
        val KEY_ORDER = listOf("tmdb", "imdb", "tvdb", "trakt", "simkl")

        fun movie(ids: Map<String, Any?>?, title: String = "", year: Int? = null): MediaRef? =
            Ids.clean(ids).takeIf { it.isNotEmpty() }?.let { MediaRef(true, it, emptyMap(), null, null, title, year) }

        fun ep(showIds: Map<String, Any?>?, season: Int?, episode: Int?, ids: Map<String, Any?>? = null, title: String = "", year: Int? = null): MediaRef? {
            val show = Ids.clean(showIds)
            if (show.isEmpty() || season == null || episode == null) return null
            return MediaRef(false, Ids.clean(ids), show, season, episode, title, year)
        }
    }
}

/** A saved place: [percent] 0–100 of [ref], paused at [pausedAt] (an ISO time, which sorts by time). */
class Position(val ref: MediaRef, percent: Double, val pausedAt: String = "", val source: String = "") {
    val percent: Double = percent.coerceIn(0.0, 100.0)

    fun toJson(): Map<String, Any?> = mapOf(
        "kind" to if (ref.film) "movie" else "episode", "ids" to ref.ids, "show_ids" to ref.showIds,
        "season" to ref.season, "episode" to ref.episode, "percent" to percent, "paused_at" to pausedAt, "source" to source,
    )

    override fun toString(): String = "Position($ref, ${"%.1f".format(percent)}%, $source)"

    companion object {
        fun fromJson(o: JsonObject?): Position? {
            o ?: return null
            val ref = if (o("kind").str == "movie") MediaRef.movie(o("ids").obj)
            else MediaRef.ep(o("show_ids").obj, o("season").int, o("episode").int, ids = o("ids").obj)
            return ref?.let { Position(it, o("percent").double ?: 0.0, o("paused_at").str, o("source").str) }
        }

        fun listToJson(rows: List<Position>): String = body(mapOf("rows" to rows.map { it.toJson() }))

        fun listFromJson(text: String?): List<Position>? =
            (parseJson(text) as? JsonObject)?.let { o -> o("rows").arr.mapNotNull { fromJson(it as? JsonObject) } }
    }
}

/** Watched films and episodes, with when each was last watched (the add-on's sync/base.Watched). */
class Watched {
    /** film key → (the film, when) */
    val movies = LinkedHashMap<String, Pair<MediaRef, String>>()

    /** show key → {(season, episode) → when} */
    val episodes = LinkedHashMap<String, MutableMap<Pair<Int, Int>, String>>()

    /** show key → the show's numbers */
    val showIds = LinkedHashMap<String, Map<String, String>>()

    fun addMovie(ids: Map<String, Any?>?, whenText: String? = "", title: String = "", year: Int? = null) {
        val ref = MediaRef.movie(ids, title, year) ?: return
        movies[ref.key()] = ref to whenText.orEmpty()
    }

    fun addEpisode(show: Map<String, Any?>?, season: Int?, number: Int?, whenText: String? = "") {
        val ref = MediaRef.ep(show, season, number) ?: return
        val key = ref.showKey() ?: return
        showIds.getOrPut(key) { ref.showIds }
        episodes.getOrPut(key) { LinkedHashMap() }[season!! to number!!] = whenText.orEmpty()
    }

    /**
     * Many episodes of one show: its numbers cleaned and its key made once. Building every episode's own reference
     * made reading a kept history of ~20,000 episodes allocate ~43 MB (AM9 Pro start-up, 23 Dec 2026: the Java heap
     * still jumped from 95 to 371 MB while the history was read).
     */
    inner class Show internal constructor(private val key: String, private val ids: Map<String, String>) {
        fun add(season: Int?, number: Int?, whenText: String? = "") {
            if (season == null || number == null) return
            showIds.getOrPut(key) { ids }
            episodes.getOrPut(key) { LinkedHashMap() }[season to number] = whenText.orEmpty()
        }
    }

    /** One show's episodes to add, as [addEpisode] would; null when its numbers are no use. */
    fun show(ids: Map<String, Any?>?): Show? {
        val ref = MediaRef.ep(ids, 0, 0) ?: return null
        return Show(ref.showKey() ?: return null, ref.showIds)
    }

    /** Takes a film or an episode out (Mark as unwatched, before the account says so). */
    fun remove(ref: MediaRef) {
        if (ref.film) {
            movies.remove(ref.key())
            return
        }
        val key = ref.showKey() ?: return
        episodes[key]?.remove(ref.season!! to ref.episode!!)
    }

    /** When a film or an episode was last watched; null when it was not. */
    fun whenOf(ref: MediaRef): String? =
        if (ref.film) movies[ref.key()]?.second else episodes[ref.showKey()]?.get(ref.season!! to ref.episode!!)

    fun has(ref: MediaRef): Boolean =
        if (ref.film) ref.key() in movies else episodes[ref.showKey()]?.containsKey(ref.season!! to ref.episode!!) == true

    val isEmpty: Boolean get() = movies.isEmpty() && episodes.isEmpty()

    fun toJson(): String = body(
        mapOf(
            "movies" to movies.values.map { (ref, w) -> listOf(ref.ids, w) },
            "episodes" to episodes.mapValues { (_, eps) -> eps.map { (se, w) -> listOf(se.first, se.second, w) } },
            "show_ids" to showIds,
        ),
    )

    /** Films newest first. */
    fun recentMovies(limit: Int = 20): List<MediaRef> = movies.values.sortedByDescending { it.second }.take(limit).map { it.first }

    /** Shows by their newest watched episode, newest first: their numbers. */
    fun recentShows(limit: Int = 20): List<Map<String, String>> = episodes.entries.filter { it.value.isNotEmpty() }
        .sortedWith(compareByDescending<Map.Entry<String, MutableMap<Pair<Int, Int>, String>>> { it.value.values.max() }.thenByDescending { it.key })
        .take(limit).mapNotNull { showIds[it.key] }

    companion object {
        fun fromJson(text: String?): Watched? {
            val o = parseJson(text) as? JsonObject ?: return null
            val state = Watched()
            for (row in o("movies").arr) {
                val parts = row.arr
                state.addMovie(parts.getOrNull(0).obj, parts.getOrNull(1).str)
            }
            val shows = o("show_ids").obj
            for ((key, rows) in o("episodes").obj.orEmpty()) {
                val show = state.show(shows(key).obj) ?: continue
                for (row in rows.arr) {
                    val p = row.arr
                    show.add(p.getOrNull(0).int, p.getOrNull(1).int, p.getOrNull(2).str)
                }
            }
            return state
        }
    }
}
