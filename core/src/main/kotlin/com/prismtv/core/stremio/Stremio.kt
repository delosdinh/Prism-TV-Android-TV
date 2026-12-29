package com.prismtv.core.stremio

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Tmdb
import com.prismtv.core.net.Http
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** A catalogue an add-on offers: its type and id, name, and what extra it takes (genre, search, skip). */
data class CatalogInfo(
    val type: String,
    val id: String,
    val name: String,
    val required: List<String>,
    val extra: List<String>,
    val options: Map<String, List<String>>,
    val showInHome: Boolean = true,
)

/** A playable stream, as the add-on's normalise_stream makes it. Its link can hold a key: never logged. */
data class Stream(
    val url: String,
    val headers: Map<String, String>,
    val name: String,
    val description: String,
    val bingeGroup: String,
    val filename: String,
    val size: Long,
    val addon: String,
    /** The torrent the link's file comes from, when the add-on names it beside the link; "" when not. */
    val infoHash: String = "",
)

/**
 * A Stremio-protocol add-on (AIOStreams and others; the add-on's stremio.py).
 * Protocol: {base}/manifest.json, {base}/{resource}/{type}/{id}.json, {base}/{resource}/{type}/{id}/{extra}.json.
 * An install link may carry the user's settings after a "?": every address keeps it at its end, as Stremio does.
 */
class Addon(link: String, val manifest: JsonObject) {
    val base: String
    val query: String

    init {
        val (b, q) = split(link)
        base = b
        query = q
    }

    val id: String get() = manifest["id"].str
    val name: String get() = manifest["name"].str.ifEmpty { id }

    private fun resources(): List<JsonObject> = manifest["resources"].arr.mapNotNull { e ->
        when {
            e is JsonPrimitive -> JsonObject(mapOf("name" to e))
            e is JsonObject && e["name"].str.isNotEmpty() -> e
            else -> null
        }
    }

    fun supports(resource: String, type: String, itemId: String = ""): Boolean {
        val entry = resources().firstOrNull { it["name"].str == resource } ?: return false
        val types = (entry["types"] ?: manifest["types"]).arr.map { it.str }
        if (type !in types) return false
        val prefixes = (entry["idPrefixes"] ?: manifest["idPrefixes"])?.arr?.map { it.str }.orEmpty()
        return prefixes.isEmpty() || itemId.isEmpty() || prefixes.any { itemId.startsWith(it) }
    }

    fun catalogs(type: String? = null): List<CatalogInfo> = manifest["catalogs"].objs
        .filter { type == null || it["type"].str == type }
        .map { cat ->
            val extras = cat["extra"].objs
            val options = extras.filter { it["name"].str.isNotEmpty() }
                .associate { e -> e["name"].str to e["options"].arr.filter { it is JsonPrimitive && it.isString }.map { it.str } }
                .toMutableMap()
            if ("genre" !in options && cat["genres"] != null) options["genre"] = cat["genres"].arr.map { it.str }
            CatalogInfo(
                type = cat["type"].str, id = cat["id"].str, name = cat["name"].str.ifEmpty { cat["id"].str },
                required = extras.filter { it["isRequired"].bool == true }.map { it["name"].str },
                extra = extras.map { it["name"].str }, options = options,
                showInHome = cat["showInHome"].bool != false,
            )
        }

    fun url(resource: String, type: String, itemId: String, extra: Map<String, Any?> = emptyMap()): String {
        var path = "$base/$resource/${enc(type)}/${enc(itemId)}"
        val parts = extra.filter { it.value != null && it.value.toString().isNotEmpty() }
            .map { (k, v) -> "${enc(k)}=${enc(v.toString())}" }
        if (parts.isNotEmpty()) path += "/" + parts.joinToString("&")
        return "$path.json" + if (query.isNotEmpty()) "?$query" else ""
    }

    fun catalog(http: Http, type: String, catalogId: String, skip: Int = 0, genre: String? = null, search: String? = null): List<JsonObject> {
        val extra = linkedMapOf<String, Any?>()
        if (!search.isNullOrEmpty()) extra["search"] = search
        if (!genre.isNullOrEmpty()) extra["genre"] = genre
        if (skip > 0) extra["skip"] = skip
        return parseJson(http.get(url("catalog", type, catalogId, extra)).takeIf { it.ok }?.body).obj?.get("metas").objs
    }

    fun meta(http: Http, type: String, itemId: String): JsonObject? =
        parseJson(http.get(url("meta", type, itemId)).takeIf { it.ok }?.body).obj?.get("meta").obj

    /** The add-on's own stream entries, as it answered (kept to say what the first was when none can play). */
    var lastRaw: List<JsonElement> = emptyList()
        private set

    fun streams(http: Http, type: String, itemId: String): List<Stream> {
        lastRaw = parseJson(http.get(url("stream", type, itemId)).takeIf { it.ok }?.body).obj?.get("streams").arr
        return lastRaw.mapNotNull { normalise(it, name) }
    }

    fun subtitles(http: Http, type: String, itemId: String): List<JsonObject> =
        parseJson(http.get(url("subtitles", type, itemId)).takeIf { it.ok }?.body).obj?.get("subtitles").objs

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** (base, query) of an install link: stremio:// is https://, and "/manifest.json" goes. */
        fun split(link: String): Pair<String, String> {
            var l = link.trim()
            if (l.startsWith("stremio://")) l = "https://" + l.removePrefix("stremio://")
            val cut = l.indexOf('?')
            var head = if (cut >= 0) l.substring(0, cut) else l
            val q = if (cut >= 0) l.substring(cut + 1) else ""
            head = head.removeSuffix("/manifest.json")
            return head.trimEnd('/') to q
        }

        fun manifestUrl(link: String): String {
            val (b, q) = split(link)
            return "$b/manifest.json" + if (q.isNotEmpty()) "?$q" else ""
        }

        /** The add-on behind [link], or null when its manifest cannot be read. */
        fun load(http: Http, link: String): Addon? =
            parseJson(http.get(manifestUrl(link)).takeIf { it.ok }?.body).obj?.let { Addon(link, it) }

        /** Stremio ids: "tt123" for films, "tt123:1:2" for episodes. */
        fun streamId(type: String, imdb: String, season: Int? = null, episode: Int? = null): String =
            if (type == "series" && season != null && episode != null) "$imdb:$season:$episode" else imdb

        /** A playable stream, or null when it is not a direct link (torrents, YouTube ids, external pages). */
        fun normalise(raw: JsonElement, addonName: String = ""): Stream? {
            val o = raw as? JsonObject ?: return null
            var url = o["url"].str.trim()
            if (url.startsWith("//")) url = "https:$url"
            if (url.isEmpty() || listOf("http://", "https://", "rtmp://", "rtmps://", "rtsp://").none { url.startsWith(it) }) return null
            val hints = o["behaviorHints"].obj
            val headers = hints?.get("proxyHeaders").obj?.get("request").obj?.mapValues { it.value.str }.orEmpty()
            return Stream(
                url = url, headers = headers, name = o["name"].str.ifEmpty { addonName }.trim(),
                description = o["description"].str.ifEmpty { o["title"].str }.trim(),
                bingeGroup = hints?.get("bingeGroup").str, filename = hints?.get("filename").str,
                size = hints?.get("videoSize").long ?: 0, addon = addonName, infoHash = o["infoHash"].str.trim(),
            )
        }

        /**
         * A card from a Stremio meta (IMDb or TMDb ids). In a mixed catalogue each meta's own type says whether it
         * is a film or a show. Needs a TMDb id (asked of TMDb for an IMDb id): the title page is TMDb's.
         */
        fun title(meta: JsonObject, type: String, tmdb: Tmdb?): Title? {
            val mid = meta["id"].str
            val imdb = if (mid.startsWith("tt")) mid else meta["imdb_id"].str
            var kind: String? = type.takeIf { it == "movie" || it == "series" } ?: meta["type"].str.takeIf { it == "movie" || it == "series" }
            var id: String? = null
            if (mid.startsWith("tmdb:")) {
                var rest = mid.removePrefix("tmdb:")
                if (':' in rest) {
                    val hint = rest.substringBefore(':')
                    rest = rest.substringAfter(':')
                    kind = kind ?: if (hint == "tv" || hint == "series") "series" else "movie"
                }
                id = rest
            } else if (imdb.isNotEmpty() && tmdb != null) {
                tmdb.findImdb(imdb)?.let { (k, n) ->
                    id = n.toString()
                    kind = kind ?: if (k == Kind.TV) "series" else "movie"
                }
            }
            val n = id?.toIntOrNull() ?: return null
            val year = (meta["releaseInfo"].str.ifEmpty { meta["year"].str }).take(4).toIntOrNull()
            return Title(
                kind = if ((kind ?: "movie") == "movie") Kind.MOVIE else Kind.TV, tmdb = n, imdb = imdb,
                title = meta["name"].str, plot = meta["description"].str, poster = meta["poster"].str,
                fanart = meta["background"].str, landscape = meta["background"].str.ifEmpty { meta["poster"].str },
                logo = meta["logo"].str, year = year,
                genres = meta["genres"].arr.filter { it is JsonPrimitive && it.isString }.map { it.str }.take(2),
                rating = Math.round((meta["imdbRating"].double ?: 0.0) * 10) / 10.0,
            )
        }
    }
}
