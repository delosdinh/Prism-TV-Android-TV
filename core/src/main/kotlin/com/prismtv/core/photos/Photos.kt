package com.prismtv.core.photos

import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.net.Http
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.query
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * A photo or an album of the Photos page: where it comes from ("plex", "jellyfin", "emby", "files"), its id there, a
 * small picture, the whole picture, its date ("2026-11-22", "" when unknown) and its name. A Plex picture's link
 * carries the token, as the add-on's do (pictures are fetched, never logged). [place]: where a folder of the box's
 * own files is ("USB drive"), shown under its name.
 */
data class Photo(
    val src: String,
    val album: Boolean,
    val id: String,
    val thumb: String,
    val full: String,
    val date: String,
    val title: String,
    val place: String = "",
) {
    /** A folder of the box's own files (the Albums tab marks it with a folder sign). */
    val folder: Boolean get() = album && src == Photos.FILES
}

/**
 * The Photos page's pictures (the add-on's photos.py, "similar to the photo app on iOS"): every photo of the photo
 * sources ticked in Settings › Media › Photo sources, newest first, and their albums. The box's own files and its USB
 * drives ([files]: each folder an album, after the servers' albums; the add-on has Kodi's picture folders), Plex photo libraries, Jellyfin
 * and Emby photos. What a server gave is kept half an hour (nothing found: two minutes); the box's own files are read
 * afresh (Android keeps their list). Every call blocks.
 */
class Photos(
    private val http: Http,
    private val plex: Plex,
    private val jellyfin: MediaServer,
    private val emby: MediaServer,
    private val setting: (String) -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val files: com.prismtv.core.files.BoxFiles? = null,
) {
    private val kept = ConcurrentHashMap<String, Pair<Long, List<Photo>>>()

    private fun enabled(kind: String) = setting("photos_$kind") != "false"

    private fun ready(kind: String) = when (kind) {
        FILES -> files?.allowed(false) == true
        PLEX -> plex.ready()
        MediaServer.EMBY -> emby.ready()
        else -> jellyfin.ready()
    }

    /** The sources ticked that are signed in (no network). */
    fun sources(): List<String> = KINDS.filter { enabled(it) && ready(it) }

    private fun keep(key: String, make: () -> List<Photo>): List<Photo> {
        val now = clock()
        kept[key]?.let { (until, found) -> if (until > now) return found }
        val found = make()
        kept[key] = (now + if (found.isEmpty()) EMPTY_KEEP_MS else KEEP_MS) to found
        return found
    }

    /** Read every source afresh next time. */
    fun forget() {
        kept.clear()
        (files as? com.prismtv.core.files.KeptBoxFiles)?.forget()
    }

    /** Every photo, newest first. */
    fun library(): List<Photo> = sources().flatMap { kind ->
        runCatching { if (kind == FILES) filesLibrary() else keep("library:$kind") { if (kind == PLEX) plexLibrary() else serverLibrary(server(kind)) } }.getOrDefault(emptyList())
    }.sortedByDescending { it.date }

    /** Every album of every source: the box's folders last. */
    fun albums(): List<Photo> = sources().flatMap { kind ->
        runCatching { if (kind == FILES) filesAlbums() else keep("albums:$kind") { if (kind == PLEX) plexAlbums() else serverAlbums(server(kind)) } }.getOrDefault(emptyList())
    }

    /** An album's photos. */
    fun album(a: Photo): List<Photo> = runCatching {
        if (a.src == FILES) filesAlbum(a) else keep("album:${a.src}:${a.id}") { if (a.src == PLEX) plexAlbum(a) else serverAlbum(server(a.src), a) }
    }.getOrDefault(emptyList())

    // -- the box's own files -----------------------------------------------------------------------------------------

    private fun filesLibrary(): List<Photo> = files?.pictures().orEmpty().map(::filePhoto)

    private fun filesAlbums(): List<Photo> = folders(files?.pictures().orEmpty())

    private fun filesAlbum(a: Photo): List<Photo> = inFolder(files?.pictures().orEmpty(), a)

    private fun server(kind: String) = if (kind == MediaServer.EMBY) emby else jellyfin

    // -- Plex ------------------------------------------------------------------------------------------------------

    private fun plexGet(base: String, token: String, path: String, params: Map<String, Any?> = emptyMap()): List<JsonObject> {
        val link = base + path + if (params.isEmpty()) "" else "?" + query(params)
        val a = http.get(link, plex.headers(token))
        if (!a.ok) return emptyList()
        val box = (parseJson(a.body) as? JsonObject)("MediaContainer") as? JsonObject
        return box.obj("Metadata").objs.ifEmpty { box.obj("Directory").objs }
    }

    private fun plexPhoto(m: JsonObject, base: String, token: String, album: Boolean = false): Photo {
        val part = ((m("Media") as? JsonArray)?.firstOrNull() as? JsonObject)?.let { media ->
            ((media("Part") as? JsonArray)?.firstOrNull() as? JsonObject)("key").str
        }.orEmpty()
        val tok = enc(token)
        val thumb = "$base/photo/:/transcode?width=400&height=400&minSize=1&url=${enc(m("thumb").str.ifEmpty { part })}&X-Plex-Token=$tok"
        return Photo(
            PLEX, album, m("ratingKey").str, thumb,
            full = if (part.isNotEmpty()) "$base$part?X-Plex-Token=$tok" else thumb,
            date = m("originallyAvailableAt").str.take(10), title = m("title").str,
        )
    }

    private fun plexSections(base: String, token: String) = plexGet(base, token, "/library/sections").filter { it("type").str == "photo" }

    private fun plexLibrary(): List<Photo> {
        val (base, token) = plex.server() ?: return emptyList()
        return plexSections(base, token).flatMap { s ->
            plexGet(
                base, token, "/library/sections/${s("key").str}/all",
                mapOf("type" to 13, "sort" to "originallyAvailableAt:desc", "X-Plex-Container-Start" to 0, "X-Plex-Container-Size" to MOST),
            ).map { plexPhoto(it, base, token) }
        }
    }

    private fun plexAlbums(): List<Photo> {
        val (base, token) = plex.server() ?: return emptyList()
        return plexSections(base, token).flatMap { s ->
            // an album is a "photo" with no file of its own
            plexGet(base, token, "/library/sections/${s("key").str}/all")
                .filter { it("type").str == "photo" && it("Media") == null }
                .map { plexPhoto(it, base, token, album = true) }
        }
    }

    private fun plexAlbum(a: Photo): List<Photo> {
        val (base, token) = plex.server() ?: return emptyList()
        return plexGet(base, token, "/library/metadata/${a.id}/children").filter { it("Media") != null }.map { plexPhoto(it, base, token) }
    }

    // -- Jellyfin and Emby -----------------------------------------------------------------------------------------

    private fun items(s: MediaServer, params: Map<String, Any?>): List<JsonObject> {
        val a = s.getAny("/Users/${s.userId}/Items", mapOf("Recursive" to "true") + params)
        return (a as? JsonObject)("Items").objs
    }

    private fun picture(s: MediaServer, id: String, width: Int, quality: Int) = "${s.url}/Items/$id/Images/Primary?maxWidth=$width&quality=$quality"

    private fun serverPhoto(s: MediaServer, m: JsonObject): Photo {
        val id = m("Id").str
        return Photo(
            s.kind, false, id, picture(s, id, 400, 85), picture(s, id, 3840, 92),
            date = m("DateCreated").str.ifEmpty { m("PremiereDate").str }.take(10), title = m("Name").str,
        )
    }

    private fun serverLibrary(s: MediaServer): List<Photo> =
        items(s, mapOf("IncludeItemTypes" to "Photo", "SortBy" to "DateCreated", "SortOrder" to "Descending", "Limit" to MOST))
            .map { serverPhoto(s, it) }

    private fun serverAlbums(s: MediaServer): List<Photo> =
        items(s, mapOf("IncludeItemTypes" to "PhotoAlbum", "SortBy" to "SortName")).map { m ->
            val id = m("Id").str
            Photo(s.kind, true, id, picture(s, id, 400, 85), "", "", m("Name").str)
        }

    private fun serverAlbum(s: MediaServer, a: Photo): List<Photo> =
        items(s, mapOf("ParentId" to a.id, "IncludeItemTypes" to "Photo", "SortBy" to "DateCreated", "SortOrder" to "Descending"))
            .map { serverPhoto(s, it) }

    companion object {
        const val PLEX = "plex"
        const val FILES = "files"

        /** The servers' albums first, then the box's folders (as in the E4 proposal's sample, 1 Jan 2027). */
        val KINDS = listOf(PLEX, MediaServer.JELLYFIN, MediaServer.EMBY, FILES)

        /** One of the box's photos. */
        fun filePhoto(p: com.prismtv.core.files.BoxPicture) = Photo(FILES, false, p.id.toString(), p.uri, p.uri, dateOf(p), p.name, p.place)

        private fun whenOf(p: com.prismtv.core.files.BoxPicture) = p.takenMs.takeIf { it > 0 } ?: (p.addedS * 1000)

        /** Each folder with photos is an album, newest first: its newest photo its picture, where it is under its name. */
        fun folders(pictures: List<com.prismtv.core.files.BoxPicture>): List<Photo> = pictures.groupBy { it.folderId }.values
            .map { ps -> ps.maxBy(::whenOf) }
            .sortedByDescending(::whenOf)
            .map { p -> Photo(FILES, true, p.folderId, p.uri, "", dateOf(p), p.folder.ifBlank { "Photos" }, p.place) }

        /** The photos of folder [a], newest first. */
        fun inFolder(pictures: List<com.prismtv.core.files.BoxPicture>, a: Photo): List<Photo> =
            pictures.filter { it.folderId == a.id }.sortedByDescending(::whenOf).map(::filePhoto)

        /** A photo's day ("2026-11-22"): when it was taken, else when the box first listed it. */
        fun dateOf(p: com.prismtv.core.files.BoxPicture): String {
            val ms = p.takenMs.takeIf { it > 0 } ?: (p.addedS * 1000)
            if (ms <= 0) return ""
            return java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        }

        /** Photos from one source at most. */
        const val MOST = 3000
        const val KEEP_MS = 30 * 60_000L
        const val EMPTY_KEEP_MS = 2 * 60_000L

        /** A photo's place in the slideshow (seconds). */
        const val SLIDE_MS = 5_000L

        private val MONTHS = listOf(
            "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
        )

        /** "2026-11-22" as "November 2026"; "" when it isn't a date. */
        fun monthOf(date: String): String {
            val year = date.take(4).toIntOrNull() ?: return ""
            val month = date.drop(5).take(2).toIntOrNull() ?: return ""
            return if (month in 1..12) "${MONTHS[month - 1]} $year" else ""
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}
