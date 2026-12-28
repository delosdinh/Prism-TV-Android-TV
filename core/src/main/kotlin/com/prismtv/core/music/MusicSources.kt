package com.prismtv.core.music

import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.music.MusicWords.clean
import com.prismtv.core.music.MusicWords.plainTitle
import com.prismtv.core.music.MusicWords.qualityOf
import com.prismtv.core.net.Http
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.security.MessageDigest

/** One source of the Music page (music.py's sources, one interface). Every call blocks: call off the main thread. */
interface MusicSource {
    val kind: String
    fun ready(): Boolean
    fun rows(): List<MusicRow> = emptyList()
    fun albums(limit: Int = 500): List<MusicItem> = emptyList()
    fun artists(limit: Int = 500): List<MusicItem> = emptyList()
    fun playlists(): List<MusicItem> = emptyList()
    fun search(q: String): Found = Found()
    fun tracksOf(item: MusicItem): List<MusicItem> = emptyList()
    fun artistPage(item: MusicItem): ArtistPage = ArtistPage()
    fun stream(track: MusicItem): MusicStream = MusicStream.NONE

    /** The source's own music videos, newest first (the Music Videos tab). */
    fun videos(limit: Int = ROW): List<MusicItem> = emptyList()

    /** The song's own music video at this source, or null (music.own_video). */
    fun videoOf(track: MusicItem): MusicItem? = null

    /** A music video of this source's to play ([MusicStream.NONE] when there is none). */
    fun videoStream(video: MusicItem): MusicStream = MusicStream.NONE
}

/** A source's refusal by its HTTP status (0: no answer). */
class MusicTrouble(val status: Int) : Exception("HTTP $status")

internal fun Http.json(url: String, headers: Map<String, String> = emptyMap()): JsonElement? {
    val a = get(url, headers)
    if (!a.ok) throw MusicTrouble(a.status)
    return parseJson(a.body)
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

private fun seconds(v: JsonElement?, ms: Boolean = false): Int {
    val d = (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return 0
    return Math.round(if (ms) d / 1000.0 else d).toInt()
}

const val ROW = 40

// -- Plex ------------------------------------------------------------------------------------------------------------

/** Plex's music sections (type 9 albums, 8 artists, 10 tracks; /playlists), on the server plex.server finds. */
class PlexMusic(private val http: Http, private val plex: Plex) : MusicSource {
    override val kind = "plex"

    override fun ready() = plex.ready()

    private fun get(path: String, params: Map<String, Any?> = emptyMap(), key: String = "Metadata"): List<JsonObject> {
        val (base, tok) = plex.server() ?: return emptyList()
        val j = http.json(withQuery(base + path, params), plex.headers(tok)) as? JsonObject
        return (j("MediaContainer") as? JsonObject)(key).objs
    }

    private fun art(path: String): String {
        val (base, tok) = plex.server() ?: return ""
        if (path.isEmpty()) return ""
        return "$base/photo/:/transcode?width=500&height=500&minSize=1&url=${enc(path)}&X-Plex-Token=$tok"
    }

    private fun sections() = get("/library/sections", key = "Directory").filter { it("type").str == "artist" }

    private fun album(m: JsonObject) = MusicItem(
        kind, MusicKind.ALBUM, m("ratingKey").str, title = m("title").str, artist = m("parentTitle").str,
        year = m("year").str, genre = m("Genre").objs.joinToString(", ") { it("tag").str }, art = art(m("thumb").str),
    )

    private fun artist(m: JsonObject) = MusicItem(kind, MusicKind.ARTIST, m("ratingKey").str, title = m("title").str, art = art(m("thumb").str))

    private fun track(m: JsonObject): MusicItem {
        val media = m("Media").objs.firstOrNull()
        return MusicItem(
            kind, MusicKind.TRACK, m("ratingKey").str, title = m("title").str,
            artist = m("originalTitle").str.ifEmpty { m("grandparentTitle").str }, album = m("parentTitle").str,
            albumId = m("parentRatingKey").str, duration = seconds(m("duration"), ms = true), number = m("index").int ?: 0,
            disc = m("parentIndex").int ?: 0, part = media("Part").objs.firstOrNull()("key").str,
            art = art(m("parentThumb").str.ifEmpty { m("thumb").str }), quality = qualityOf(media("audioCodec").str),
        )
    }

    private fun all(type: Int, sort: String, limit: Int) = sections().flatMap {
        get("/library/sections/${it("key").str}/all", mapOf("type" to type, "sort" to sort, "X-Plex-Container-Start" to 0, "X-Plex-Container-Size" to limit))
    }

    override fun rows(): List<MusicRow> {
        val added = all(9, "addedAt:desc", ROW).map(::album)
        val played = all(9, "lastViewedAt:desc", ROW).filter { it("lastViewedAt").str.isNotEmpty() }.map(::album)
        return listOf(MusicRow("Recently Added on Plex", added), MusicRow("Recently Played on Plex", played)).filter { it.items.isNotEmpty() }
    }

    override fun albums(limit: Int) = all(9, "titleSort", limit).map(::album)

    override fun artists(limit: Int) = all(8, "titleSort", limit).map(::artist)

    override fun playlists() = get("/playlists", mapOf("playlistType" to "audio")).map {
        MusicItem(kind, MusicKind.PLAYLIST, it("ratingKey").str, title = it("title").str, art = art(it("composite").str.ifEmpty { it("thumb").str }))
    }

    override fun tracksOf(item: MusicItem) = when (item.kind) {
        MusicKind.ALBUM -> get("/library/metadata/${item.id}/children").map(::track)
        MusicKind.PLAYLIST -> get("/playlists/${item.id}/items").map(::track)
        else -> emptyList()
    }

    override fun artistPage(item: MusicItem) = ArtistPage(albums = get("/library/metadata/${item.id}/children").map(::album))

    override fun search(q: String): Found {
        var albums = emptyList<MusicItem>()
        var artists = emptyList<MusicItem>()
        var tracks = emptyList<MusicItem>()
        for (hub in get("/hubs/search", mapOf("query" to q, "limit" to 20), key = "Hub")) {
            val found = hub("Metadata").objs
            when (hub("type").str) {
                "album" -> albums = albums + found.map(::album)
                "artist" -> artists = artists + found.map(::artist)
                "track" -> tracks = tracks + found.map(::track)
            }
        }
        return Found(albums, artists, emptyList(), tracks)
    }

    override fun stream(track: MusicItem): MusicStream {
        val (base, tok) = plex.server() ?: return MusicStream.NONE
        if (track.part.isEmpty()) return MusicStream.NONE
        return MusicStream("$base${track.part}?X-Plex-Token=$tok", quality = track.quality)
    }
}

// -- Jellyfin and Emby -----------------------------------------------------------------------------------------------

/** MusicAlbum / MusicArtist / Audio items of a Jellyfin or Emby server; songs from /Audio/{id}/stream. */
class ServerMusic(private val srv: MediaServer) : MusicSource {
    override val kind = srv.kind
    private val name = srv.name

    override fun ready() = srv.ready()

    private fun items(params: Map<String, Any?>): List<JsonObject> =
        srv.getJson("/Users/${srv.userId}/Items", mapOf("Recursive" to "true", "Fields" to FIELDS) + params)("Items").objs

    private fun img(id: String) = if (id.isEmpty()) "" else "${srv.url}/Items/$id/Images/Primary?maxWidth=500&quality=90"

    private fun album(m: JsonObject) = MusicItem(
        kind, MusicKind.ALBUM, m("Id").str, title = m("Name").str,
        artist = m("AlbumArtist").str.ifEmpty { m("Artists").arr.joinToString(", ") { it.str } }, year = m("ProductionYear").str,
        genre = m("Genres").arr.joinToString(", ") { it.str }, art = img(m("Id").str),
    )

    private fun artist(m: JsonObject) = MusicItem(kind, MusicKind.ARTIST, m("Id").str, title = m("Name").str, art = img(m("Id").str))

    private fun track(m: JsonObject): MusicItem {
        val audio = m("MediaStreams").objs.firstOrNull { it("Type").str == "Audio" }
        val words = listOf("Profile", "DisplayTitle", "Title").joinToString(" ") { audio(it).str }
        return MusicItem(
            kind, MusicKind.TRACK, m("Id").str, title = m("Name").str,
            artist = m("Artists").arr.joinToString(", ") { it.str }.ifEmpty { m("AlbumArtist").str }, album = m("Album").str,
            albumId = m("AlbumId").str, duration = ((m("RunTimeTicks").long ?: 0L) / 10_000_000L).toInt(),
            number = m("IndexNumber").int ?: 0, disc = m("ParentIndexNumber").int ?: 0,
            art = img(m("AlbumId").str.ifEmpty { m("Id").str }),
            quality = qualityOf(audio("Codec").str, audio("BitDepth").int ?: 0, audio("SampleRate").int ?: 0, "atmos" in words.lowercase()),
        )
    }

    override fun rows(): List<MusicRow> {
        val added = items(mapOf("IncludeItemTypes" to "MusicAlbum", "SortBy" to "DateCreated", "SortOrder" to "Descending", "Limit" to ROW))
        val played = items(mapOf("IncludeItemTypes" to "Audio", "SortBy" to "DatePlayed", "SortOrder" to "Descending", "Filters" to "IsPlayed", "Limit" to ROW))
        val seen = HashSet<String>()
        val albums = played.mapNotNull { m ->
            val id = m("AlbumId").str
            if (id.isEmpty() || !seen.add(id)) null
            else MusicItem(kind, MusicKind.ALBUM, id, title = m("Album").str, artist = m("AlbumArtist").str, art = img(id))
        }
        return listOf(MusicRow("Recently Added on $name", added.map(::album)), MusicRow("Recently Played on $name", albums)).filter { it.items.isNotEmpty() }
    }

    override fun albums(limit: Int) = items(mapOf("IncludeItemTypes" to "MusicAlbum", "SortBy" to "SortName", "Limit" to limit)).map(::album)

    override fun artists(limit: Int) =
        srv.getJson("/Artists/AlbumArtists", mapOf("UserId" to srv.userId, "Limit" to limit, "SortBy" to "SortName"))("Items").objs.map(::artist)

    override fun playlists() = items(mapOf("IncludeItemTypes" to "Playlist", "MediaTypes" to "Audio")).map {
        MusicItem(kind, MusicKind.PLAYLIST, it("Id").str, title = it("Name").str, art = img(it("Id").str))
    }

    override fun tracksOf(item: MusicItem): List<MusicItem> {
        val found = when (item.kind) {
            MusicKind.ALBUM -> items(mapOf("ParentId" to item.id, "IncludeItemTypes" to "Audio", "SortBy" to "ParentIndexNumber,IndexNumber"))
            MusicKind.PLAYLIST -> srv.getJson("/Playlists/${item.id}/Items", mapOf("UserId" to srv.userId, "Fields" to FIELDS))("Items").objs
            else -> emptyList()
        }
        return found.filter { it("Id").str.isNotEmpty() }.map(::track)
    }

    override fun artistPage(item: MusicItem) = ArtistPage(
        albums = items(mapOf("ArtistIds" to item.id, "IncludeItemTypes" to "MusicAlbum", "SortBy" to "ProductionYear", "SortOrder" to "Descending")).map(::album),
    )

    override fun search(q: String): Found {
        val found = items(mapOf("SearchTerm" to q, "IncludeItemTypes" to "MusicAlbum,MusicArtist,Audio,MusicVideo", "Limit" to 60))
        return Found(
            found.filter { it("Type").str == "MusicAlbum" }.map(::album),
            found.filter { it("Type").str == "MusicArtist" }.map(::artist),
            emptyList(),
            found.filter { it("Type").str == "Audio" }.map(::track),
            found.filter { it("Type").str == "MusicVideo" }.map(::video),
        )
    }

    override fun stream(track: MusicItem) =
        MusicStream("${srv.url}/Audio/${track.id}/stream?static=true", srv.headers(), track.quality)

    // -- music videos (music.video_rows and own_video: the server's MusicVideo items) --------------------------------

    private fun video(m: JsonObject) = MusicItem(
        kind, MusicKind.VIDEO, m("Id").str, title = m("Name").str, artist = m("Artists").arr.joinToString(", ") { it.str },
        art = "${srv.url}/Items/${m("Id").str}/Images/Primary?maxWidth=640&quality=90",
        duration = ((m("RunTimeTicks").long ?: 0L) / 10_000_000L).toInt(),
    )

    override fun videos(limit: Int) =
        items(mapOf("IncludeItemTypes" to "MusicVideo", "SortBy" to "DateCreated", "SortOrder" to "Descending", "Limit" to limit)).map(::video)

    override fun videoOf(track: MusicItem): MusicItem? {
        if (track.title.isEmpty()) return null
        val artist = MusicWords.plain(track.artist.split(',')[0])
        return items(mapOf("SearchTerm" to track.title, "IncludeItemTypes" to "MusicVideo", "Limit" to 10)).map(::video)
            .firstOrNull { v -> MusicWords.plain(v.artist).let { a -> artist.isNotEmpty() && a.isNotEmpty() && (a == artist || artist in a || a in artist) } }
    }

    override fun videoStream(video: MusicItem) = MusicStream("${srv.url}/Videos/${video.id}/stream?static=true", srv.headers())

    companion object {
        const val FIELDS = "Genres,ProductionYear,AlbumArtist,Artists,ParentIndexNumber,IndexNumber,RunTimeTicks,MediaStreams"
    }
}

// -- Eclipse Music add-ons -------------------------------------------------------------------------------------------

/**
 * One Eclipse Music add-on by its link (eclipsemusic.app/docs): the manifest link minus /manifest.json is the base;
 * /search?q=, /album/{id}, /artist/{id}, /playlist/{id}, /catalog/{id}?skip=, /stream/{id} -> {"url": ...}. Settings
 * after a "?" in the link go with every request. Not possible: the person's Eclipse library and playlists (no
 * documented interface), and add-ons set to "Eclipse-only" (they ask for a signature only the Eclipse app makes).
 */
class EclipseAddon(link: String, private val http: Http, private val pause: (Long) -> Unit = { Thread.sleep(it) }) {
    val base: String
    private val query: String

    init {
        val path = link.trim().substringBefore('?')
        query = link.trim().substringAfter('?', "")
        base = path.removeSuffix("/manifest.json").trimEnd('/')
    }

    /** The same key in every run (a song in the queue names its add-on by it). */
    val key: String = MessageDigest.getInstance("SHA-1").digest(base.toByteArray()).joinToString("") { "%02x".format(it) }.take(10)

    @Volatile private var kept: JsonObject? = null

    fun get(path: String, params: Map<String, Any?> = emptyMap()): JsonObject? = http.json(link(path, params)) as? JsonObject

    private fun link(path: String, params: Map<String, Any?> = emptyMap()): String {
        var url = withQuery(base + path, params)
        if (query.isNotEmpty()) url += (if ('?' in url) "&" else "?") + query
        return url
    }

    fun manifest(): JsonObject = kept ?: (runCatching { get("/manifest.json") }.getOrNull() ?: JsonObject(emptyMap())).also {
        if (it.isNotEmpty()) kept = it
    }

    fun resources(): Set<String> = manifest()("resources").arr.mapNotNull {
        ((it as? JsonObject)?.get("name") ?: it).str.ifEmpty { null }
    }.toSet()

    val name: String get() = manifest()("name").str.ifEmpty { "Eclipse add-on" }

    private fun id(v: String) = "$key|$v"

    fun album(m: JsonObject): MusicItem {
        val (title, explicit) = clean(m("title").str)
        return MusicItem("eclipse", MusicKind.ALBUM, id(m("id").str), title = title, explicit = explicit,
            artist = plainTitle(m("artist").str), year = m("year").str, art = m("artworkURL").str)
    }

    fun artist(m: JsonObject) = MusicItem("eclipse", MusicKind.ARTIST, id(m("id").str),
        title = plainTitle(m("name").str.ifEmpty { m("title").str }), art = m("artworkURL").str)

    fun playlist(m: JsonObject) = MusicItem("eclipse", MusicKind.PLAYLIST, id(m("id").str), title = plainTitle(m("title").str),
        art = m("artworkURL").str, creator = m("creator").str)

    fun track(m: JsonObject, album: MusicItem? = null): MusicItem {
        val dur = if (m("durationMs").str.isNotEmpty()) seconds(m("durationMs"), ms = true) else seconds(m("duration"))
        val (title, explicit) = clean(m("title").str)
        return MusicItem(
            "eclipse", MusicKind.TRACK, id(m("id").str), title = title, explicit = explicit, artist = plainTitle(m("artist").str),
            album = plainTitle(m("album").str.ifEmpty { album?.title.orEmpty() }), duration = dur, streamUrl = m("streamURL").str,
            art = m("artworkURL").str.ifEmpty { album?.art.orEmpty() }, isrc = m("isrc").str,
            quality = if (m("hiRes").bool == true) listOf(MusicWords.HI_RES) else qualityOf(m("format").str),
        )
    }

    fun item(m: JsonObject) = when (m("type").str) {
        "album" -> album(m)
        "artist" -> artist(m)
        "playlist" -> playlist(m)
        else -> track(m)
    }

    fun rows(): List<MusicRow> = manifest()("catalogs").objs.take(8).filter { it("id").str.isNotEmpty() }.mapNotNull { cat ->
        val items = runCatching { get("/catalog/${cat("id").str}", mapOf("skip" to 0))("items").objs }.getOrDefault(emptyList())
        if (items.isEmpty()) null else MusicRow(cat("name").str.ifEmpty { name }, items.take(60).map(::item))
    }

    fun search(q: String): Found {
        val d = get("/search", mapOf("q" to q))
        return Found(d("albums").objs.map(::album), d("artists").objs.map(::artist), d("playlists").objs.map(::playlist), d("tracks").objs.map { track(it) })
    }

    fun tracksOf(item: MusicItem): List<MusicItem> {
        val own = item.id.substringAfter('|')
        return when (item.kind) {
            MusicKind.ALBUM -> {
                val d = get("/album/$own")
                val album = if (d("id").str.isNotEmpty()) album(d!!) else item
                d("tracks").objs.map { track(it, album) }
            }
            MusicKind.PLAYLIST -> get("/playlist/$own")("tracks").objs.map { track(it) }
            else -> emptyList()
        }
    }

    fun artistPage(item: MusicItem): ArtistPage {
        val d = get("/artist/${item.id.substringAfter('|')}")
        return ArtistPage(d("topTracks").objs.map { track(it) }, d("albums").objs.map(::album))
    }

    fun stream(track: MusicItem, quick: Boolean = false): MusicStream =
        if (track.streamUrl.isNotEmpty()) MusicStream(track.streamUrl, quality = track.quality, via = name, kind = MusicStream.kindOf(track.streamUrl))
        else streamId(track.id.substringAfter('|'), quick)

    /**
     * /stream/{id}, as the add-on's stream_id asks: an add-on that fetches the song into a debrid account first
     * (TorBox) can take half a minute, so it is waited for that long; no answer, or a busy one (429, 5xx), is asked
     * again twice, 1.5 s and 3 s later, unless [quick] (another add-on is being asked at the same time).
     */
    fun streamId(own: String, quick: Boolean = false): MusicStream {
        val url = link("/stream/$own")
        var tries = 0
        var a = http.get(url, emptyMap(), STREAM_READ_MS)
        while (!a.ok && (a.status == 0 || a.status in RETRY_STATUS) && tries < (if (quick) 0 else RETRIES)) {
            tries++
            pause(1_500L * tries)
            a = http.get(url, emptyMap(), STREAM_READ_MS)
        }
        if (!a.ok) throw MusicTrouble(a.status)
        val d = parseJson(a.body) as? JsonObject ?: return MusicStream.NONE
        val link = d("url").str.ifEmpty { d("streamUrl").str }
        return if (link.isEmpty()) MusicStream.NONE
        else MusicStream(link, quality = MusicWords.streamQuality(d), via = name, kind = MusicStream.kindOf(link, d), detail = MusicWords.codecWords(d))
    }

    /**
     * This add-on's own id for a song another source found ("" when it does not have it), the way Eclipse asks
     * (/resolve with the ISRC, title, artist and length, else /resolve-isrc).
     */
    fun resolve(track: MusicItem): String {
        val res = resources()
        if ("resolve" in res) {
            val params = mutableMapOf<String, Any?>("title" to track.title, "artist" to track.artist)
            if (track.isrc.isNotEmpty()) params["isrc"] = track.isrc
            if (track.duration > 0) params["durationMs"] = track.duration * 1000L
            val item = try { get("/resolve", params)("item") as? JsonObject } catch (e: MusicTrouble) { if (e.status != 404) throw e else null }
            item("id").str.takeIf { it.isNotEmpty() }?.let { return it }
        }
        if ("isrc" in res && track.isrc.isNotEmpty()) {
            val d = try { get("/resolve-isrc", mapOf("isrc" to track.isrc)) } catch (e: MusicTrouble) { if (e.status != 404) throw e else null }
            d("trackId").str.ifEmpty { d("id").str }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return ""
    }

    /** This add-on's own id for a song by a search of its own (artist and title), when /resolve said nothing. */
    fun find(track: MusicItem): String {
        val artist = plainTitle(track.artist.split(',')[0])
        val title = plainTitle(track.title)
        if (artist.isEmpty() || title.isEmpty() || "search" !in resources()) return ""
        return search("$artist $title").tracks.firstOrNull { MusicWords.match(track, it) }?.id?.substringAfter('|').orEmpty()
    }

    companion object {
        /** How long /stream is waited for (the add-on's stream_id: 30 s). */
        const val STREAM_READ_MS = 30_000

        /** Asked again this many times when /stream gave no answer or a busy one (the add-on's http.py). */
        const val RETRIES = 2
        val RETRY_STATUS = setOf(429, 500, 502, 503, 504)
    }
}

/**
 * The Eclipse add-ons together (music.EclipseSource): search asks them all and shows what two have once; a song
 * plays from the add-on it came from, else from the next ones (by the id they gave in a search, else by asking
 * them), every one asked at once and the best answer taken as soon as it is there.
 */
class EclipseMusic(private val addons: List<EclipseAddon>, private val clock: () -> Long = System::currentTimeMillis) : MusicSource {
    override val kind = "eclipse"

    override fun ready() = addons.isNotEmpty()

    fun addon(itemId: String) = addons.firstOrNull { it.key == itemId.substringBefore('|') }

    /** Add-ons that answered 401 / 403 (set to Eclipse-only, most likely): said once each. */
    val locked = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    private val down = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val own = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    private fun <T> one(a: EclipseAddon, empty: T, call: () -> T): T = try {
        call().also { down.remove(a.key) }
    } catch (e: Exception) {
        val status = (e as? MusicTrouble)?.status
        if (status == 401 || status == 403) locked += a.name
        if (status == null || status == 0 || status >= 500) down[a.key] = clock() + DOWN_MS
        empty
    }

    override fun rows() = addons.flatMap { a -> one(a, emptyList()) { a.rows() } }

    override fun search(q: String) = MusicWords.mergeFound(parallel(addons.map { a -> { one(a, Found()) { a.search(q) } } }).map { it ?: Found() })

    override fun tracksOf(item: MusicItem) = addon(item.id)?.let { a -> one(a, emptyList()) { a.tracksOf(item) } }.orEmpty()

    override fun artistPage(item: MusicItem) = addon(item.id)?.let { a -> one(a, ArtistPage()) { a.artistPage(item) } } ?: ArtistPage()

    /** The add-ons to ask for a song, best first: [prefer], the one it came from, the list; one that failed lately last. */
    fun order(track: MusicItem, prefer: String? = null): List<EclipseAddon> {
        val first = if (track.src == "eclipse") addon(track.id) else null
        var list = listOfNotNull(first) + addons.filter { it !== first }
        if (prefer != null) list = list.sortedBy { it.key != prefer }
        val now = clock()
        return list.filter { (down[it.key] ?: 0) <= now } + list.filter { (down[it.key] ?: 0) > now }
    }

    private fun ownId(a: EclipseAddon, track: MusicItem): String {
        val k = a.key + ":" + track.isrc.ifEmpty { MusicWords.plain(track.artist.split(',')[0] + " " + track.title) }
        own[k]?.let { (v, until) -> if (until > clock()) return v }
        val found = parallel(listOf({ one(a, "") { a.resolve(track) } }, { one(a, "") { a.find(track) } }))
        val v = found[0].orEmpty().ifEmpty { found[1].orEmpty() }
        own[k] = v to clock() + if (v.isNotEmpty()) 7 * DAY_MS else 6 * HOUR_MS
        return v
    }

    private fun ask(a: EclipseAddon, track: MusicItem, first: EclipseAddon?, quick: Boolean = false): MusicStream {
        if (a === first) return one(a, MusicStream.NONE) { a.stream(track, quick) }
        val alts = track.alts.filter { '|' in it }.associate { it.substringBefore('|') to it.substringAfter('|') }
        val id = alts[a.key] ?: ownId(a, track)
        if (id.isEmpty()) return MusicStream.NONE
        return one(a, MusicStream.NONE) { a.streamId(id, quick) }
    }

    override fun stream(track: MusicItem): MusicStream = stream(track, null)

    /**
     * Every add-on asked at once; the best one's answer taken as soon as it is there, a lesser one's when the better
     * ones have failed, or [GRACE_MS] after it came while a better one still has not answered.
     */
    fun stream(track: MusicItem, prefer: String?): MusicStream {
        val order = order(track, prefer)
        if (order.isEmpty()) return MusicStream.NONE
        val first = if (track.src == "eclipse") addon(track.id) else null
        if (order.size == 1) return ask(order[0], track, first)
        val results = arrayOfNulls<MusicStream>(order.size)
        val came = LongArray(order.size)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(order.size)
        try {
            order.forEachIndexed { i, a -> pool.execute { val r = ask(a, track, first, quick = true); came[i] = clock(); results[i] = r } }
            val end = clock() + 40_000
            while (clock() < end) {
                var waiting = false
                for (r in results) {
                    if (r == null) { waiting = true; break }
                    if (r.ok) return r
                }
                if (!waiting) return MusicStream.NONE
                val ready = results.indices.firstOrNull { results[it]?.ok == true }
                if (ready != null && clock() - came[ready] > GRACE_MS) return results[ready]!!
                Thread.sleep(50)
            }
            return results.firstOrNull { it?.ok == true } ?: MusicStream.NONE
        } finally {
            pool.shutdownNow()
        }
    }

    /** "Play from…": each add-on's stream for the song, asked at once, those with none left out. */
    fun options(track: MusicItem): List<MusicStream> {
        val first = if (track.src == "eclipse") addon(track.id) else null
        return parallel(addons.map { a -> { ask(a, track, first) } }, waitS = 40).filterNotNull().filter { it.ok }
    }

    companion object {
        const val DOWN_MS = 180_000L
        const val GRACE_MS = 3_000L
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 24 * HOUR_MS
    }
}

/**
 * Runs each call on its own thread; the results in the order given (null where one failed or was late). All at once:
 * [waitS] seconds for all of them together. [atOnce] at a time: each call may wait [waitS] after the one before
 * (later calls only start as earlier ones end).
 */
fun <T> parallel(calls: List<() -> T>, atOnce: Int = 0, waitS: Long = 25): List<T?> {
    if (calls.isEmpty()) return emptyList()
    if (calls.size == 1) return listOf(runCatching { calls[0]() }.getOrNull())
    val together = atOnce <= 0 || atOnce >= calls.size
    val pool = java.util.concurrent.Executors.newFixedThreadPool(if (together) calls.size else atOnce)
    return try {
        val futures = calls.map { c -> pool.submit<T> { c() } }
        if (together) com.prismtv.core.net.answersWithin(futures, waitS * 1000)
        else futures.map { f -> runCatching { f.get(waitS, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() }
    } finally {
        pool.shutdownNow()
    }
}
