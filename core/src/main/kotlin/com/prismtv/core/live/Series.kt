package com.prismtv.core.live

import com.prismtv.core.net.arr
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.stremio.Addon
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A category of the guide's Series page: one series catalogue of an add-on (one per genre when it needs one). */
data class SeriesCategory(
    val label: String,
    /** The add-on's link (it can hold a sign-in: never shown or logged). */
    val addon: String,
    val addonName: String,
    val type: String,
    val cat: String,
    val genre: String = "",
)

/** A series in a category, as its add-on describes it. */
data class SeriesShow(
    val id: String,
    val name: String,
    val poster: String = "",
    val art: String = "",
    val logo: String = "",
    val description: String = "",
    val year: String = "",
    val genres: List<String> = emptyList(),
    val type: String = "series",
    val addon: String = "",
) {
    /** "2021  ·  Drama, Romance", or "". */
    val line: String get() = listOf(year, genres.joinToString(", ")).filter { it.isNotEmpty() }.joinToString("  ·  ")

    /** An IMDb or TMDb id: TMDb knows it, and its own title page can open. */
    val standard: Boolean get() = id.startsWith("tt") || id.startsWith("tmdb:")
}

/** An episode of an add-on's series. */
data class SeriesEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val thumb: String = "",
    val plot: String = "",
    val released: String = "",
) {
    /** "S1 E2", or "Episode 2" for a series with no seasons. */
    val code: String get() = if (season > 0) "S$season E$episode" else "Episode $episode"
}

/** A series' episodes in order, with what its full description adds. */
data class SeriesEpisodes(val episodes: List<SeriesEpisode>, val description: String = "", val art: String = "")

/**
 * The guide's Series page (the add-on's iptv.series_categories, series_items, series_episodes): the series catalogues
 * of the add-ons that give live channels, and of add-ons with their own ids (drama add-ons and the like).
 */
object Series {
    const val TTL_MS = 3 * 3_600_000L
    private val STANDARD = listOf("tt", "tmdb:", "tvdb:", "kitsu:", "mal:", "anilist:")
    private const val MAX_GENRES = 30

    /** An add-on's link as the settings hold it. */
    fun linkOf(a: Addon): String = a.base + if (a.query.isNotEmpty()) "?${a.query}" else ""

    /** True when an add-on uses its own ids (an IPTV or drama add-on), not IMDb / TMDb ones. */
    fun ownIds(manifest: JsonObject): Boolean {
        val prefixes = manifest("idPrefixes").arr.map { it.str }.toMutableList()
        for (entry in manifest("resources").objs) prefixes += entry("idPrefixes").arr.map { it.str }
        return prefixes.isNotEmpty() && prefixes.none { p -> STANDARD.any { p.startsWith(it) } }
    }

    /** The series catalogues of [addons] that belong on the page. */
    fun categories(addons: List<Addon>): List<SeriesCategory> {
        val out = ArrayList<SeriesCategory>()
        for (a in addons) {
            val cats = a.catalogs()
            if (cats.none { Channels.isLiveType(it.type) } && !ownIds(a.manifest)) continue
            for (c in cats) {
                if (!c.type.equals("series", ignoreCase = true) || c.id.isEmpty()) continue
                if (c.required.isNotEmpty() && c.required != listOf("genre")) continue
                val genres: List<String?> = if (c.required.isNotEmpty()) c.options["genre"].orEmpty().take(MAX_GENRES) else listOf(null)
                for (g in genres) {
                    out += SeriesCategory(if (g == null) c.name else "${c.name} · $g", linkOf(a), a.name, c.type, c.id, g.orEmpty())
                }
            }
        }
        return out
    }

    /** A catalogue's metas as series. */
    fun shows(metas: List<JsonObject>, cat: SeriesCategory): List<SeriesShow> = metas.mapNotNull { m ->
        val id = m("id").str.ifEmpty { return@mapNotNull null }
        SeriesShow(
            id = id, name = m("name").str, poster = m("poster").str, art = m("background").str.ifEmpty { m("poster").str },
            logo = m("logo").str, description = m("description").str.take(600),
            year = m("releaseInfo").str.ifEmpty { m("year").str }.take(9),
            genres = m("genres").arr.filterIsInstance<JsonPrimitive>().filter { it.isString }.map { it.content }.take(3),
            type = m("type").str.ifEmpty { cat.type }, addon = cat.addon,
        )
    }

    /** A series' meta as its episodes in order (no season last). */
    fun episodes(meta: JsonObject?): SeriesEpisodes {
        val out = meta("videos").objs.withIndex().mapNotNull { (n, v) ->
            val id = v("id").str.ifEmpty { return@mapNotNull null }
            val season = v("season").str
            val episode = v("episode").str.ifEmpty { v("number").str }
            SeriesEpisode(
                id = id, title = v("title").str.ifEmpty { v("name").str }.ifEmpty { "Episode ${n + 1}" },
                season = if (season.all { it.isDigit() } && season.isNotEmpty()) season.toInt() else 0,
                episode = if (episode.all { it.isDigit() } && episode.isNotEmpty()) episode.toInt() else n + 1,
                thumb = v("thumbnail").str, plot = v("overview").str.ifEmpty { v("description").str }.take(400),
                released = v("released").str.take(10),
            )
        }.sortedWith(compareBy({ if (it.season == 0) 9999 else it.season }, { it.episode }))
        return SeriesEpisodes(out, meta("description").str, meta("background").str)
    }

    // ---- kept copies ---------------------------------------------------------------------------------------------

    fun writeCategories(list: List<SeriesCategory>): String = buildJsonArray {
        for (c in list) add(buildJsonObject {
            put("label", c.label); put("addon", c.addon); put("addon_name", c.addonName); put("type", c.type); put("cat", c.cat); put("genre", c.genre)
        })
    }.toString()

    fun readCategories(text: String?): List<SeriesCategory> = (parseJson(text) as? JsonArray).objs.map {
        SeriesCategory(it("label").str, it("addon").str, it("addon_name").str, it("type").str, it("cat").str, it("genre").str)
    }

    fun writeShows(list: List<SeriesShow>): String = buildJsonArray {
        for (s in list) add(buildJsonObject {
            put("id", s.id); put("name", s.name); put("poster", s.poster); put("art", s.art); put("logo", s.logo)
            put("description", s.description); put("year", s.year); put("type", s.type); put("addon", s.addon)
            put("genres", buildJsonArray { s.genres.forEach { add(JsonPrimitive(it)) } })
        })
    }.toString()

    fun readShows(text: String?): List<SeriesShow> = (parseJson(text) as? JsonArray).objs.map {
        SeriesShow(
            it("id").str, it("name").str, it("poster").str, it("art").str, it("logo").str, it("description").str, it("year").str,
            it("genres").arr.map { g -> g.str }, it("type").str.ifEmpty { "series" }, it("addon").str,
        )
    }

    fun writeEpisodes(e: SeriesEpisodes): String = buildJsonObject {
        put("description", e.description)
        put("art", e.art)
        put("episodes", buildJsonArray {
            for (v in e.episodes) add(buildJsonObject {
                put("id", v.id); put("title", v.title); put("season", v.season); put("episode", v.episode)
                put("thumb", v.thumb); put("plot", v.plot); put("released", v.released)
            })
        })
    }.toString()

    fun readEpisodes(text: String?): SeriesEpisodes {
        val o = parseJson(text).obj ?: return SeriesEpisodes(emptyList())
        return SeriesEpisodes(
            o("episodes").objs.map {
                SeriesEpisode(it("id").str, it("title").str, it("season").int ?: 0, it("episode").int ?: 0, it("thumb").str, it("plot").str, it("released").str)
            },
            o("description").str, o("art").str,
        )
    }
}
