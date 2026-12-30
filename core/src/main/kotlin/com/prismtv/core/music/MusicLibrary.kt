package com.prismtv.core.music

import com.prismtv.core.net.arr
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The person's own music library, kept in Prism TV (music_library.py, Trung: "Yes build the library"): songs they
 * like, albums and artists they add, playlists they make, and what they played last. One JSON setting per profile
 * ([ID]). A song keeps its source and id, so it plays the way it was found. Their Eclipse library itself cannot be
 * read (Eclipse documents no interface for it): this is Prism TV's own.
 */
class MusicLibrary(private val read: () -> String, private val write: (String) -> Unit, private val clock: () -> Long = System::currentTimeMillis) {
    data class Playlist(val id: String, val title: String, val tracks: List<MusicItem>, val art: String) {
        val item: MusicItem get() = MusicItem("library", MusicKind.PLAYLIST, id, title = title, art = art, creator = "You")
    }

    data class Data(
        val songs: List<MusicItem> = emptyList(),
        val albums: List<MusicItem> = emptyList(),
        val artists: List<MusicItem> = emptyList(),
        val playlists: List<Playlist> = emptyList(),
        /** Recently Played, newest first, with when (ms). */
        val recent: List<Pair<MusicItem, Long>> = emptyList(),
        /** (Kodi 0.99.144) the music videos played, newest first, with when (ms): the Music Videos tab's Recently Watched. */
        val videos: List<Pair<MusicItem, Long>> = emptyList(),
    )

    private val lock = Any()

    fun load(): Data {
        val o = parseJson(read()) as? JsonObject ?: return Data()
        fun items(k: String) = o(k).arr.mapNotNull { MusicItem.of(it) }
        return Data(
            items("songs"), items("albums"), items("artists"),
            o("playlists").objs.map { p ->
                Playlist(p("id").str, p("title").str, p("tracks").arr.mapNotNull { MusicItem.of(it) }, p("art").str)
            },
            o("recent").objs.mapNotNull { r -> MusicItem.of(r)?.let { it to (r("at").long ?: 0L) } },
            o("videos").objs.mapNotNull { r -> MusicItem.of(r)?.let { it to (r("at").long ?: 0L) } },
        )
    }

    private fun save(d: Data) {
        val o = JsonObject(
            mapOf(
                "songs" to JsonArray(d.songs.map { it.toJson() }),
                "albums" to JsonArray(d.albums.map { it.toJson() }),
                "artists" to JsonArray(d.artists.map { it.toJson() }),
                "playlists" to JsonArray(d.playlists.map { p ->
                    JsonObject(mapOf("id" to JsonPrimitive(p.id), "title" to JsonPrimitive(p.title), "art" to JsonPrimitive(p.art),
                        "tracks" to JsonArray(p.tracks.map { it.toJson() })))
                }),
                "recent" to JsonArray(d.recent.map { (m, at) -> JsonObject(m.toJson() + ("at" to JsonPrimitive(at))) }),
                "videos" to JsonArray(d.videos.map { (m, at) -> JsonObject(m.toJson() + ("at" to JsonPrimitive(at))) }),
            ),
        )
        write(o.toString())
    }

    private fun <T> change(f: (Data) -> Pair<Data, T>): T = synchronized(lock) {
        val (d, r) = f(load())
        save(d)
        r
    }

    private fun shelf(d: Data, kind: MusicKind) = when (kind) {
        MusicKind.TRACK -> d.songs
        MusicKind.ALBUM -> d.albums
        MusicKind.ARTIST -> d.artists
        else -> null
    }

    private fun with(d: Data, kind: MusicKind, list: List<MusicItem>) = when (kind) {
        MusicKind.TRACK -> d.copy(songs = list)
        MusicKind.ALBUM -> d.copy(albums = list)
        else -> d.copy(artists = list)
    }

    /** A song, an album or an artist in the library? */
    fun has(m: MusicItem): Boolean = shelf(load(), m.kind)?.any { it.key == m.key } == true

    /** Adds it when it is not there, takes it out when it is. True when it is in the library afterwards. */
    fun toggle(m: MusicItem): Boolean = change { d ->
        val list = shelf(d, m.kind) ?: return@change d to false
        if (list.any { it.key == m.key }) with(d, m.kind, list.filter { it.key != m.key }) to false
        else with(d, m.kind, listOf(slim(m)) + list) to true
    }

    /** A song that started playing goes to the top of Recently Played (once). */
    fun played(t: MusicItem) {
        if (!t.isTrack) return
        change { d -> d.copy(recent = (listOf(slim(t) to clock()) + d.recent.filter { it.first.key != t.key }).take(RECENT)) to Unit }
    }

    fun forget(t: MusicItem): Boolean = change { d ->
        val left = d.recent.filter { it.first.key != t.key }
        d.copy(recent = left) to (left.size != d.recent.size)
    }

    /** Recently Played emptied (the library and playlists stay); how many songs it held. */
    fun clearHistory(): Int = change { d -> d.copy(recent = emptyList()) to d.recent.size }

    // -- (Kodi 0.99.144) the Music Videos tab: what was watched, the artists played most -------------------------------

    /** A music video that started goes to the top of Recently Watched (once; [VIDEOS_KEPT] kept). */
    fun videoWatched(v: MusicItem) {
        if (v.kind != MusicKind.VIDEO || v.id.isEmpty()) return
        change { d -> d.copy(videos = (listOf(slim(v) to clock()) + d.videos.filter { it.first.key != v.key }).take(VIDEOS_KEPT)) to Unit }
    }

    /** The Music Videos tab's Recently Watched, newest first. */
    fun watchedVideos(): List<MusicItem> = load().videos.take(VIDEOS_SHOWN).map { it.first }

    /**
     * The artists listened to most (music_library.top_artists): a song of theirs played lately counts once, a liked one
     * twice, the artist in the library three times; the first artist of a song's credit. Most first, at most [most].
     */
    fun topArtists(most: Int = 3): List<String> {
        val d = load()
        val count = LinkedHashMap<String, Int>()
        val names = HashMap<String, String>()
        fun add(name: String, n: Int) {
            val first = name.split(',')[0].split(" feat")[0].trim()
            if (first.isEmpty()) return
            val key = first.lowercase()
            names.putIfAbsent(key, first)
            count[key] = (count[key] ?: 0) + n
        }
        d.recent.forEach { add(it.first.artist, 1) }
        d.songs.forEach { add(it.artist, 2) }
        d.artists.forEach { add(it.title, 3) }
        return count.entries.sortedByDescending { it.value }.take(most).map { names.getValue(it.key) }
    }

    fun newPlaylist(name: String): String? {
        val title = name.trim()
        if (title.isEmpty()) return null
        val id = "pl${clock()}"
        return change { d -> d.copy(playlists = listOf(Playlist(id, title, emptyList(), "")) + d.playlists) to id }
    }

    /** Adds songs to a playlist of the person's (once each); how many it holds now. */
    fun addToPlaylist(id: String, tracks: List<MusicItem>): Int = change { d ->
        var count = 0
        val lists = d.playlists.map { p ->
            if (p.id != id) p else {
                val known = p.tracks.map { it.key }.toMutableSet()
                val all = p.tracks + tracks.filter { known.add(it.key) }.map(::slim)
                count = all.size
                p.copy(tracks = all, art = p.art.ifEmpty { all.firstOrNull { it.art.isNotEmpty() }?.art.orEmpty() })
            }
        }
        d.copy(playlists = lists) to count
    }

    fun removePlaylist(id: String) = change { d -> d.copy(playlists = d.playlists.filter { it.id != id }) to Unit }

    /** Recently Played on Listen Now: the songs, newest first. */
    fun recentRow(): List<MusicItem> = load().recent.take(30).map { it.first }

    /** The Recently Played tab: a row a stretch of time (Today, Yesterday, This Week, Last Week, Earlier). */
    fun historyRows(zone: ZoneId = ZoneId.systemDefault()): List<MusicRow> {
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(clock()), zone)
        val rows = LinkedHashMap<String, MutableList<MusicItem>>()
        HISTORY.forEach { rows[it] = ArrayList() }
        for ((song, at) in load().recent) {
            val day = LocalDate.ofInstant(Instant.ofEpochMilli(at), zone)
            val days = java.time.temporal.ChronoUnit.DAYS.between(day, today)
            val name = HISTORY[when { days <= 0 -> 0; days <= 1 -> 1; days <= 6 -> 2; days <= 13 -> 3; else -> 4 }]
            rows.getValue(name) += song
        }
        return rows.filter { it.value.isNotEmpty() }.map { MusicRow(it.key, it.value) }
    }

    /** The library's albums / artists / playlists for the Music page's tabs (Liked Songs first among playlists). */
    fun shelf(what: String): List<MusicItem> {
        val d = load()
        return when (what) {
            "albums" -> d.albums
            "artists" -> d.artists
            "playlists" -> (if (d.songs.isNotEmpty()) listOf(LIKED.copy(art = d.songs.first().art)) else emptyList()) + d.playlists.map { it.item }
            else -> emptyList()
        }
    }

    /** A playlist of the person's own, or Liked Songs. */
    fun tracksOf(item: MusicItem): List<MusicItem> {
        val d = load()
        return if (item.id == LIKED.id) d.songs else d.playlists.firstOrNull { it.id == item.id }?.tracks.orEmpty()
    }

    private fun slim(m: MusicItem) = m.copy(streamUrl = "", via = "")

    companion object {
        const val ID = "music_library"
        const val RECENT = 50
        const val VIDEOS_KEPT = 40
        const val VIDEOS_SHOWN = 30
        val HISTORY = listOf("Today", "Yesterday", "This Week", "Last Week", "Earlier")
        val LIKED = MusicItem("library", MusicKind.PLAYLIST, "liked", title = "Liked Songs", creator = "You")
    }
}
