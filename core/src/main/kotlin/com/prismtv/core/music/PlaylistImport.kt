package com.prismtv.core.music

import com.prismtv.core.net.arr
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject

/** A song a playlist names: its artist (or artists), its title, its length in seconds (0: not said), its ISRC if given. */
data class Wanted(val artist: String, val title: String, val seconds: Int = 0, val isrc: String = "")

/**
 * A playlist read from a link or a file, before its songs are looked for: its name, the songs it names, or songs
 * already found (a Deezer playlist's are the catalogue's own). [why] says why nothing was read.
 */
data class ReadList(
    val name: String = "",
    val songs: List<Wanted> = emptyList(),
    val found: List<MusicItem> = emptyList(),
    val why: String = "",
    /** The list had more songs than were read ([PlaylistImport.MAX], or Spotify's first 100). */
    val cut: Boolean = false,
) {
    val total: Int get() = songs.size + found.size
}

/** What an import did: the playlist made ("" when none), how many songs it named and how many were found. */
data class Imported(val name: String, val playlistId: String, val total: Int, val found: Int, val missed: List<Wanted> = emptyList(), val why: String = "", val cut: Boolean = false)

/**
 * Bringing a playlist in from elsewhere (Trung, 21 Dec 2026: "1-4", the third: playlist import, files and YouTube /
 * Deezer links first, Spotify the hardest). A link of a Spotify, YouTube (or YouTube Music) or Deezer playlist, or a
 * file: M3U / M3U8, a CSV such as Exportify's or TuneMyMusic's, or plain lines of "Artist - Title". Each song is then
 * looked for in the catalogue (by its ISRC when the list has one, else its artist and title), so it plays from the
 * Eclipse add-ons like any other; the songs found become a playlist of the person's own ([MusicLibrary]).
 *
 * No key and no sign-in: a Deezer playlist from Deezer's public API, a YouTube one as YouTube Music's web player reads
 * it ([YouTubeUpNext.playlist]), a Spotify one from Spotify's own embed page (which shows a playlist's first 100 songs:
 * for a longer one, a CSV export brings them all). Only public playlists can be read this way.
 */
object PlaylistImport {
    /** The most songs read from one list (a bigger one is cut, and the person told). */
    const val MAX = 1000

    /** Spotify's embed page shows this many songs at most. */
    const val SPOTIFY_MAX = 100

    private val DEEZER = Regex("deezer\\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?playlist/(\\d+)", RegexOption.IGNORE_CASE)
    private val SPOTIFY = Regex("open\\.spotify\\.com/(?:intl-[a-z-]+/)?(?:embed/)?playlist/([A-Za-z0-9]{10,40})", RegexOption.IGNORE_CASE)
    private val SPOTIFY_URI = Regex("spotify:playlist:([A-Za-z0-9]{10,40})")
    private val YOUTUBE = Regex("(?:youtube\\.com|youtu\\.be)/\\S*[?&]list=([A-Za-z0-9_-]{10,64})", RegexOption.IGNORE_CASE)

    /** Short links that only lead to a playlist (opened to find the playlist they lead to). */
    private val SHORT_HOSTS = setOf("deezer.page.link", "link.deezer.com", "dzr.page.link", "spotify.link", "spoti.fi")

    /** What a link is: ("deezer" | "spotify" | "youtube", the playlist's id), or null when it is none of them. */
    fun linkOf(text: String): Pair<String, String>? {
        DEEZER.find(text)?.let { return "deezer" to it.groupValues[1] }
        SPOTIFY.find(text)?.let { return "spotify" to it.groupValues[1] }
        SPOTIFY_URI.find(text)?.let { return "spotify" to it.groupValues[1] }
        YOUTUBE.find(text)?.let { return "youtube" to it.groupValues[1] }
        return null
    }

    /** A short link (deezer.page.link, spotify.link) to open first: its host is one of [SHORT_HOSTS]. */
    fun isShort(text: String): Boolean {
        val link = text.trim().split(Regex("\\s+")).firstOrNull { it.startsWith("http") } ?: return false
        val host = runCatching { java.net.URI(link).host.orEmpty().lowercase() }.getOrDefault("")
        return host in SHORT_HOSTS
    }

    /** The first link in what was typed or pasted ("Listen to this on Spotify: https://…"). */
    fun firstLink(text: String): String = text.trim().split(Regex("\\s+")).firstOrNull { it.startsWith("http") }.orEmpty()

    /**
     * A Spotify playlist from its embed page (open.spotify.com/embed/playlist/…): the page carries the playlist as
     * JSON (its name and first 100 songs, each with its title, artists and length).
     */
    fun spotifyEmbed(html: String): ReadList {
        val start = html.indexOf("<script id=\"__NEXT_DATA__\"")
        if (start < 0) return ReadList(why = "Spotify did not show this playlist (is it public?).")
        val open = html.indexOf('>', start) + 1
        val close = html.indexOf("</script>", open)
        if (open <= 0 || close < 0) return ReadList(why = "Spotify did not show this playlist (is it public?).")
        val entity = (((parseJson(html.substring(open, close)) as? JsonObject)("props") as? JsonObject)("pageProps") as? JsonObject)
            .let { (it("state") as? JsonObject) }.let { (it("data") as? JsonObject) }.let { it("entity") as? JsonObject }
            ?: return ReadList(why = "Spotify did not show this playlist (is it public?).")
        val songs = entity("trackList").arr.mapNotNull { t ->
            val o = t as? JsonObject ?: return@mapNotNull null
            if (o("entityType").str.let { it.isNotEmpty() && it != "track" }) return@mapNotNull null
            val title = o("title").str.trim()
            val artist = o("subtitle").str.replace('\u00a0', ' ').trim()
            if (title.isEmpty() || artist.isEmpty()) null else Wanted(artist, title, ((o("duration").long ?: 0L) / 1000L).toInt())
        }
        val name = entity("name").str.ifEmpty { entity("title").str }.trim().ifEmpty { "Spotify playlist" }
        return if (songs.isEmpty()) ReadList(name, why = "Spotify showed no songs in this playlist.")
        else ReadList(name, songs, cut = songs.size >= SPOTIFY_MAX)
    }

    /** A YouTube playlist's songs as songs to look for: video words taken out, what is not a song left out. */
    fun fromYouTube(name: String, songs: List<Suggested>): ReadList {
        val wanted = songs.mapNotNull { YouTubeUpNext.asSong(it, covers = true) }.map { Wanted(it.artist, it.title, it.seconds) }
        return if (wanted.isEmpty()) ReadList(name, why = "YouTube showed no songs in this playlist.") else ReadList(name, wanted)
    }

    // -- files ----------------------------------------------------------------------------------------------------

    /** A playlist file, by its name's ending and what it holds: M3U, CSV, or lines of "Artist - Title". */
    fun file(text: String, fileName: String = ""): ReadList {
        val body = text.removePrefix("\uFEFF")
        val name = baseName(fileName)
        val low = fileName.lowercase()
        val list = when {
            low.endsWith(".m3u") || low.endsWith(".m3u8") || body.trimStart().startsWith("#EXTM3U") -> m3u(body, name)
            low.endsWith(".csv") || low.endsWith(".tsv") || looksLikeCsv(body) -> csv(body, name)
            else -> lines(body, name)
        }
        if (list.songs.isEmpty() && list.why.isEmpty()) return list.copy(why = "No songs could be read from this file.")
        return if (list.songs.size > MAX) list.copy(songs = list.songs.take(MAX), cut = true) else list
    }

    private fun baseName(fileName: String): String =
        fileName.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').replace('_', ' ').trim()

    private val EXTINF = Regex("^#EXTINF:\\s*(-?\\d+)[^,]*,(.*)$", RegexOption.IGNORE_CASE)
    private val TRACK_NUMBER = Regex("^\\s*(?:\\d{1,3}(?:-\\d{1,3})?)\\s*[-._)]+\\s*")

    /**
     * An M3U playlist: "#PLAYLIST:" names it; each "#EXTINF:seconds,Artist - Title" names a song; a path or link with
     * no #EXTINF before it is read by its file name ("03 - Artist - Title.flac").
     */
    fun m3u(text: String, name: String = ""): ReadList {
        var title = name
        val songs = ArrayList<Wanted>()
        var pending: Wanted? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> title = line.substringAfter(':').trim().ifEmpty { title }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val m = EXTINF.find(line)
                    pending = m?.let { artistTitle(it.groupValues[2], it.groupValues[1].toIntOrNull()?.coerceAtLeast(0) ?: 0) }
                }
                line.startsWith("#") -> {}
                else -> {
                    songs += pending ?: artistTitle(TRACK_NUMBER.replace(baseName(line.substringBefore('?')), ""), 0) ?: continue
                    pending = null
                }
            }
        }
        pending?.let { songs += it }
        return ReadList(title.ifEmpty { "Imported playlist" }, songs)
    }

    /** "Artist - Title" (or "Artist – Title"); null when there is no artist in it. */
    fun artistTitle(text: String, seconds: Int = 0): Wanted? {
        val t = text.trim()
        val dash = Regex("\\s+[-–—]\\s+").find(t) ?: return null
        val artist = t.substring(0, dash.range.first).trim()
        val title = t.substring(dash.range.last + 1).trim()
        return if (artist.isEmpty() || title.isEmpty()) null else Wanted(artist, title, seconds)
    }

    /** Plain lines of "Artist - Title" (a list typed or copied from anywhere). */
    fun lines(text: String, name: String = ""): ReadList =
        ReadList(name.ifEmpty { "Imported playlist" }, text.lineSequence().mapNotNull { artistTitle(TRACK_NUMBER.replace(it, "")) }.toList())

    private fun looksLikeCsv(text: String): Boolean {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().lowercase()
        return (',' in first || ';' in first || '\t' in first) && (TITLE_HEADS + ARTIST_HEADS).any { it in first }
    }

    private val TITLE_HEADS = listOf("track name", "song name", "track title", "song title", "title", "track", "song", "name")
    private val ARTIST_HEADS = listOf("artist name(s)", "artist names", "artist name", "artist(s)", "artists", "artist", "performer", "creator")
    private val LENGTH_HEADS = listOf("duration (ms)", "track duration (ms)", "duration_ms", "duration", "length", "time")
    private val PLAYLIST_HEADS = listOf("playlist name", "playlist")

    /**
     * A CSV (or TSV) playlist with a header line, such as Exportify's ("Track Name", "Artist Name(s)", "Duration (ms)",
     * "ISRC") or TuneMyMusic's ("Track name", "Artist name", "Playlist name", "ISRC"). Columns are found by their
     * headings; the playlist's name from a "Playlist name" column, else the file's.
     */
    fun csv(text: String, name: String = ""): ReadList {
        val rows = csvRows(text)
        if (rows.isEmpty()) return ReadList(name, why = "The file is empty.")
        val head = rows[0].map { it.trim().lowercase() }
        fun col(names: List<String>): Int = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } } ?: -1
        val title = col(TITLE_HEADS)
        val artist = col(ARTIST_HEADS)
        if (title < 0 || artist < 0) {
            // no headings: two columns read as artist, title
            val songs = rows.mapNotNull { r -> if (r.size >= 2 && r[0].isNotBlank() && r[1].isNotBlank()) Wanted(r[0].trim(), r[1].trim()) else null }
            return ReadList(name.ifEmpty { "Imported playlist" }, songs, why = if (songs.isEmpty()) "The file has no Title and Artist columns." else "")
        }
        val length = col(LENGTH_HEADS)
        val isrc = head.indexOf("isrc")
        val list = col(PLAYLIST_HEADS)
        val songs = rows.drop(1).mapNotNull { r ->
            val t = r.getOrNull(title)?.trim().orEmpty()
            // Exportify writes several artists with commas, some exports with semicolons
            val a = r.getOrNull(artist)?.trim().orEmpty().replace(Regex("\\s*;\\s*"), ", ")
            if (t.isEmpty() || a.isEmpty()) return@mapNotNull null
            val len = r.getOrNull(length)?.trim().orEmpty()
            val secs = len.toLongOrNull()?.let { if (head[length].contains("ms") || it > 10_000) (it / 1000).toInt() else it.toInt() }
                ?: YouTubeUpNext.seconds(len)
            Wanted(a, t, secs, r.getOrNull(isrc)?.trim().orEmpty())
        }
        val listName = if (list >= 0) rows.drop(1).firstNotNullOfOrNull { it.getOrNull(list)?.trim()?.ifEmpty { null } } else null
        return ReadList(listName ?: name.ifEmpty { "Imported playlist" }, songs)
    }

    /** A CSV's rows: commas, semicolons or tabs (whichever the first line uses most), quotes and "" inside them kept. */
    fun csvRows(text: String): List<List<String>> {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val sep = listOf(',', ';', '\t').maxBy { c -> first.count { it == c } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row += cell.toString(); cell.setLength(0) }
        fun endRow() {
            endCell()
            if (row.any { it.isNotBlank() }) rows += row
            row = ArrayList()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                !quoted && c == sep -> endCell()
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    endRow()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    // -- finding the songs ----------------------------------------------------------------------------------------

    /** The artists to try a song under: all of them as written, then the first alone ("A, B" or "A feat. B"). */
    fun artistsToTry(artist: String): List<String> {
        val whole = artist.replace('\u00a0', ' ').trim()
        val first = YouTubeUpNext.firstArtist(whole)
        return listOf(first, whole).filter { it.isNotEmpty() }.distinct()
    }

    private val LAST_BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]\\s*$")

    /**
     * Titles to try: as written, then without version notes ("- 2009 Remaster", "(feat. …)"), last without any words
     * in brackets at its end ("(Make My Wish Come True Edition)").
     */
    fun titlesToTry(title: String): List<String> {
        val bare = MusicWords.bareTitle(title)
        return listOf(title.trim(), bare, LAST_BRACKETS.replace(bare, "")).filter { it.isNotEmpty() }.distinct()
    }
}
