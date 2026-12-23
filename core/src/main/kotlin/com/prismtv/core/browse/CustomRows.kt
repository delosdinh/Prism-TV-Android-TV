package com.prismtv.core.browse

import com.prismtv.core.net.int
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/**
 * What a row the person makes shows (the add-on's custom_rows q): TMDb's discover with filters, a person's films and
 * shows, a studio's, or an MDBList, Trakt or TMDb list. Kept in the layout in the add-on's shape, so a Kodi backup's
 * rows come across.
 */
data class RowQuery(
    /** filters, person, studio or list. */
    val type: String,
    /** movie or tv; a person's: all, movie or tv. */
    val media: String = "movie",
    val genre: Int = 0,
    val genreName: String = "",
    val provider: Int = 0,
    val providerName: String = "",
    /** An original language (TMDb's two letters). */
    val lang: String = "",
    val decade: Int = 0,
    val rating: Int = 0,
    /** popular, top or new. */
    val sort: String = "popular",
    /** A person's or a studio's TMDb id. */
    val id: Int = 0,
    /** The person's, the studio's or the list's name. */
    val name: String = "",
    /** A list's link. */
    val url: String = "",
)

/** The add-on's custom_rows helpers: tidy a query, name it, key it, turn it into TMDb's discover words. */
object CustomRows {
    const val ID = "custom"
    val TYPES = listOf("filters", "person", "studio", "list")
    val KINDS = listOf("filters" to "Filters", "person" to "A person", "studio" to "A studio", "list" to "A list link")
    private val MEDIA = listOf("movie", "tv")
    val SORTS = listOf("popular" to "Popular", "top" to "Top Rated", "new" to "Newest")

    /** Original languages offered (Chinese covers Mandarin "zh" and Cantonese "cn"). */
    val LANGUAGES = listOf(
        "en" to "English", "ko" to "Korean", "zh" to "Chinese", "ja" to "Japanese", "vi" to "Vietnamese", "th" to "Thai",
        "hi" to "Hindi", "es" to "Spanish", "fr" to "French", "it" to "Italian", "de" to "German", "tr" to "Turkish",
        "da" to "Danish", "sv" to "Swedish", "no" to "Norwegian", "pt" to "Portuguese", "tl" to "Filipino", "id" to "Indonesian",
    )
    val LANG_NAMES = LANGUAGES.toMap()
    val DECADES = listOf(2020, 2010, 2000, 1990, 1980, 1970, 1960)
    val RATINGS = listOf(6, 7, 8)
    const val PER_ROW = 40

    /** A tidy copy of [q], or null when it can't make a row (custom_rows.clean). */
    fun clean(q: RowQuery?): RowQuery? {
        if (q == null || q.type !in TYPES) return null
        return when (q.type) {
            "filters" -> {
                val genre = q.genre.coerceAtLeast(0)
                val provider = q.provider.coerceAtLeast(0)
                RowQuery(
                    "filters", media = if (q.media in MEDIA) q.media else "movie",
                    genre = genre, genreName = if (genre > 0) q.genreName.take(60) else "",
                    provider = provider, providerName = if (provider > 0) q.providerName.take(60) else "",
                    lang = if (q.lang in LANG_NAMES) q.lang else "",
                    decade = if (q.decade in DECADES) q.decade else 0,
                    rating = q.rating.coerceAtLeast(0),
                    sort = if (SORTS.any { it.first == q.sort }) q.sort else "popular",
                )
            }
            "person", "studio" -> {
                if (q.id <= 0) return null
                val allowed = if (q.type == "person") listOf("all") + MEDIA else MEDIA
                RowQuery(
                    q.type, media = if (q.media in allowed) q.media else allowed[0], id = q.id, name = q.name.take(60),
                    sort = if (q.type == "studio" && SORTS.any { it.first == q.sort }) q.sort else "popular",
                )
            }
            else -> {
                val url = q.url.trim()
                if (parseListUrl(url) == null) return null
                RowQuery("list", media = "", sort = "", url = url.take(300), name = q.name.take(80))
            }
        }
    }

    /** The query as the add-on keeps it (only the keys its clean() gives), for the layout and the phone. */
    fun toMap(q: RowQuery): Map<String, Any> {
        val c = clean(q) ?: return emptyMap()
        val out = linkedMapOf<String, Any>("type" to c.type)
        when (c.type) {
            "filters" -> {
                out["media"] = c.media
                if (c.genre > 0) out["genre"] = c.genre
                if (c.provider > 0) out["provider"] = c.provider
                if (c.decade > 0) out["decade"] = c.decade
                if (c.rating > 0) out["rating"] = c.rating
                if (c.lang.isNotEmpty()) out["lang"] = c.lang
                out["sort"] = c.sort
                if (c.genre > 0 && c.genreName.isNotEmpty()) out["genre_name"] = c.genreName
                if (c.provider > 0 && c.providerName.isNotEmpty()) out["provider_name"] = c.providerName
            }
            "person", "studio" -> {
                out["id"] = c.id
                out["name"] = c.name
                out["media"] = c.media
                if (c.type == "studio") out["sort"] = c.sort
            }
            else -> {
                out["url"] = c.url
                out["name"] = c.name
            }
        }
        return out
    }

    fun toJson(q: RowQuery): JsonObject = JsonObject(toMap(q).mapValues { (_, v) -> if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString()) })

    /** A query from the layout or the phone (the add-on's dict), tidied; null when it can't make a row. */
    fun fromJson(e: JsonElement?): RowQuery? {
        val o = e as? JsonObject ?: return null
        fun num(k: String) = o[k].int ?: o[k].str.toIntOrNull() ?: 0
        return clean(
            RowQuery(
                type = o["type"].str, media = o["media"].str, genre = num("genre"), genreName = o["genre_name"].str,
                provider = num("provider"), providerName = o["provider_name"].str, lang = o["lang"].str, decade = num("decade"),
                rating = num("rating"), sort = o["sort"].str, id = num("id"), name = o["name"].str, url = o["url"].str,
            ),
        )
    }

    /** A short id that stays the same for the same query (custom_rows.key_of: Python's sorted json.dumps, SHA-1). */
    fun keyOf(q: RowQuery): String {
        val text = pyJson(toMap(q))
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        return "c" + d.joinToString("") { "%02x".format(it) }.take(9)
    }

    /** Python's json.dumps(sort_keys=True) of a flat map: ", " and ": ", non-ASCII as \u escapes. */
    internal fun pyJson(m: Map<String, Any>): String = m.toSortedMap().entries.joinToString(", ", "{", "}") { (k, v) ->
        pyString(k) + ": " + if (v is Int) v.toString() else pyString(v.toString())
    }

    private fun pyString(s: String): String {
        val b = StringBuilder("\"")
        for (ch in s) {
            when {
                ch == '"' -> b.append("\\\"")
                ch == '\\' -> b.append("\\\\")
                ch == '\n' -> b.append("\\n")
                ch == '\r' -> b.append("\\r")
                ch == '\t' -> b.append("\\t")
                ch == '\b' -> b.append("\\b")
                ch == '\u000C' -> b.append("\\f")
                ch.code < 0x20 || ch.code > 0x7E -> b.append("\\u").append("%04x".format(ch.code))
                else -> b.append(ch)
            }
        }
        return b.append('"').toString()
    }

    /** A name from what the row shows ("Top Rated Korean Drama Shows on Netflix"). */
    fun describe(q: RowQuery?): String {
        val c = clean(q) ?: return "My Row"
        return when (c.type) {
            "filters" -> {
                val words = ArrayList<String>()
                if (c.sort != "popular") words += SORTS.first { it.first == c.sort }.second
                if (c.lang.isNotEmpty()) words += LANG_NAMES.getValue(c.lang)
                if (c.genreName.isNotEmpty()) words += c.genreName.replace(" & ", " and ")
                words += if (c.media == "movie") "Movies" else "Shows"
                var title = words.joinToString(" ")
                if (c.providerName.isNotEmpty()) title += " on " + c.providerName
                if (c.decade > 0) title += " from the ${c.decade}s"
                if (c.rating > 0) title += ", ${c.rating}+"
                title
            }
            "person" -> c.name.ifEmpty { "Person" } + when (c.media) {
                "movie" -> " · Movies"
                "tv" -> " · Shows"
                else -> ""
            }
            "studio" -> c.name.ifEmpty { "Studio" } + if (c.media == "movie") " Movies" else " Shows"
            else -> c.name.ifEmpty { "My List" }
        }
    }

    /** TMDb's discover words for a filters or studio row (custom_rows.discover_params). */
    fun discoverParams(q: RowQuery, region: String = "AU", today: LocalDate = LocalDate.now()): Map<String, Any?> {
        val c = clean(q) ?: return emptyMap()
        val media = c.media
        val field = if (media == "movie") "primary_release_date" else "first_air_date"
        val p = linkedMapOf<String, Any?>()
        if (c.type == "studio") p["with_companies"] = c.id.toString()
        if (c.genre > 0) p["with_genres"] = c.genre.toString()
        if (c.provider > 0) {
            p["with_watch_providers"] = c.provider.toString()
            p["watch_region"] = region
            p["with_watch_monetization_types"] = "flatrate"
        }
        if (c.lang.isNotEmpty()) p["with_original_language"] = if (c.lang == "zh") "zh|cn" else c.lang
        if (c.decade > 0) {
            p["$field.gte"] = "${c.decade}-01-01"
            p["$field.lte"] = "${c.decade + 9}-12-31"
        }
        val narrow = c.lang.isNotEmpty() || c.provider > 0 || c.genre > 0 || c.type == "studio"
        if (c.rating > 0) {
            p["vote_average.gte"] = c.rating
            p["vote_count.gte"] = if (narrow) 50 else 150
        }
        when (c.sort) {
            "top" -> {
                p["sort_by"] = "vote_average.desc"
                val least = if (media == "movie") (if (narrow) 60 else 300) else (if (narrow) 30 else 150)
                p["vote_count.gte"] = maxOf((p["vote_count.gte"] as? Int) ?: 0, least)
            }
            "new" -> {
                p["sort_by"] = "$field.desc"
                val upTo = (p["$field.lte"] as? String) ?: "9999"
                p["$field.lte"] = minOf(upTo, today.toString())
                p.putIfAbsent("vote_count.gte", 5)
            }
            else -> p["sort_by"] = "popularity.desc"
        }
        return p
    }

    private val MDB = Regex("mdblist\\.com/lists/([^/?#\\s]+)/([^/?#\\s]+)(?:/([^/?#\\s]+))?", RegexOption.IGNORE_CASE)
    private val TRAKT = Regex("trakt\\.tv/users/([^/?#\\s]+)/lists/([^/?#\\s]+)", RegexOption.IGNORE_CASE)
    private val TMDB = Regex("themoviedb\\.org/list/(\\d+)", RegexOption.IGNORE_CASE)

    /** [mdblist, user/list] | [mdblist_external, id] | [trakt, user, list] | [tmdb, id], or null. */
    fun parseListUrl(url: String): List<String>? {
        val u = url.trim()
        MDB.find(u)?.let { m ->
            val (user, second) = m.destructured
            val third = m.groupValues[3]
            return if (second.equals("external", true) && third.isNotEmpty() && third.all { it.isDigit() }) listOf("mdblist_external", third)
            else listOf("mdblist", "$user/$second")
        }
        TRAKT.find(u)?.let { return listOf("trakt", it.groupValues[1], it.groupValues[2]) }
        TMDB.find(u)?.let { return listOf("tmdb", it.groupValues[1]) }
        return null
    }

    fun listSource(url: String): String = when (parseListUrl(url)?.first()) {
        "mdblist", "mdblist_external" -> "MDBList"
        "trakt" -> "Trakt"
        "tmdb" -> "TMDb"
        else -> ""
    }

    /** Where a made row comes from, under its name on the phone's Rows tab. */
    fun sourceLabel(q: RowQuery?): String {
        val c = clean(q) ?: return "Made by you"
        return when (c.type) {
            "list" -> "Your ${listSource(c.url)} list"
            "filters" -> "Your filters"
            "person" -> "A person"
            else -> "A studio"
        }
    }
}
