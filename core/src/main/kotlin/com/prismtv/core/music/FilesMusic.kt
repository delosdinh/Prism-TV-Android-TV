package com.prismtv.core.music

import com.prismtv.core.files.BoxFiles
import com.prismtv.core.files.BoxSong

/**
 * Music from the box's own files and its USB drives (pick E4; Kodi's own music library is the add-on's
 * counterpart, music.py's KodiMusic): one more source beside Plex, Jellyfin, Emby and the Eclipse add-ons. Albums and
 * artists come from the files' own tags as Android read them; a song plays from the box itself. Listen Now gets
 * Recently Added (albums, newest first, as Kodi's library row); what was played is in Recently Played already, with
 * the other sources' songs. Nothing here uses the network.
 */
class FilesMusic(private val files: BoxFiles) : MusicSource {
    override val kind = KIND

    override fun ready(): Boolean = files.songs().isNotEmpty()

    private fun songs(): List<BoxSong> = files.songs()

    private fun codec(mime: String): String = when (mime.lowercase().substringAfter('/')) {
        "flac", "x-flac" -> "flac"
        "alac", "x-alac" -> "alac"
        "wav", "x-wav", "vnd.wave", "l16", "l24" -> "pcm"
        "mpeg", "mp3" -> "mp3"
        "mp4", "aac", "x-m4a", "m4a", "mp4a-latm" -> "aac"
        "ogg", "vorbis" -> "vorbis"
        "opus" -> "opus"
        else -> ""
    }

    private fun track(s: BoxSong) = MusicItem(
        kind, MusicKind.TRACK, s.id.toString(), title = s.title, artist = s.artist.ifBlank { BoxSong.UNKNOWN_ARTIST },
        artistId = artistId(s.filedUnder), album = s.album, albumId = albumId(s.albumId), art = s.art,
        year = s.year.takeIf { it > 0 }?.toString().orEmpty(), genre = s.genre, duration = ((s.durationMs + 500) / 1000).toInt(),
        number = s.number, disc = s.disc, part = s.uri, quality = MusicWords.qualityOf(codec(s.mime)), via = s.place,
    )

    /** The albums, each from its songs: its name, its artist, its year, a cover, and when its newest song came. */
    private class Album(val id: Long, val songs: List<BoxSong>) {
        val first = songs.first()
        val addedS = songs.maxOf { it.addedS }
    }

    private fun albumsNow(): List<Album> = songs().groupBy { it.albumId }.map { (id, s) -> Album(id, s) }

    private fun album(a: Album) = MusicItem(
        kind, MusicKind.ALBUM, albumId(a.id), title = a.first.album.ifBlank { UNKNOWN_ALBUM }, artist = a.first.filedUnder,
        artistId = artistId(a.first.filedUnder), art = a.songs.firstNotNullOfOrNull { it.art.ifEmpty { null } }.orEmpty(),
        year = a.songs.maxOf { it.year }.takeIf { it > 0 }?.toString().orEmpty(), genre = a.first.genre,
    )

    private fun artist(name: String, art: String) = MusicItem(kind, MusicKind.ARTIST, artistId(name), title = name, art = art)

    override fun rows(): List<MusicRow> {
        val added = albumsNow().sortedByDescending { it.addedS }.take(ROW).map(::album)
        return listOf(MusicRow(RECENTLY_ADDED, added)).filter { it.items.isNotEmpty() }
    }

    override fun albums(limit: Int): List<MusicItem> = albumsNow().map(::album).sortedBy(MusicWords::sortName).take(limit)

    override fun artists(limit: Int): List<MusicItem> =
        albumsNow().groupBy { it.first.filedUnder }.map { (name, albums) -> artist(name, albums.firstNotNullOfOrNull { a -> a.songs.firstNotNullOfOrNull { it.art.ifEmpty { null } } }.orEmpty()) }
            .sortedBy(MusicWords::sortName).take(limit)

    override fun tracksOf(item: MusicItem): List<MusicItem> = when (item.kind) {
        MusicKind.ALBUM -> songs().filter { albumId(it.albumId) == item.id }.sortedWith(compareBy({ it.disc }, { it.number }, { it.title.lowercase() })).map(::track)
        else -> emptyList()
    }

    override fun artistPage(item: MusicItem): ArtistPage {
        val theirs = songs().filter { artistId(it.filedUnder) == item.id || artistId(it.artist) == item.id }
        val albums = theirs.groupBy { it.albumId }.map { (id, s) -> Album(id, s) }.sortedByDescending { a -> a.songs.maxOf { it.year } }.map(::album)
        return ArtistPage(top = theirs.sortedByDescending { it.addedS }.take(TOP).map(::track), albums = albums)
    }

    override fun search(q: String): Found {
        val w = MusicWords.plain(q)
        if (w.isEmpty()) return Found()
        fun has(s: String) = w in MusicWords.plain(s)
        val all = albumsNow()
        val albums = all.filter { has(it.first.album) }.take(FOUND).map(::album)
        val artists = all.groupBy { it.first.filedUnder }.filterKeys(::has).entries.take(FOUND)
            .map { (name, a) -> artist(name, a.firstNotNullOfOrNull { al -> al.first.art.ifEmpty { null } }.orEmpty()) }
        val tracks = songs().filter { has(it.title) || has(it.artist) }.take(FOUND).map(::track)
        return Found(albums, artists, emptyList(), tracks)
    }

    override fun stream(track: MusicItem): MusicStream =
        if (track.part.isEmpty()) MusicStream.NONE else MusicStream(track.part, quality = track.quality, via = track.via)

    companion object {
        const val KIND = "files"
        const val RECENTLY_ADDED = "Recently Added"
        const val UNKNOWN_ALBUM = "Unknown Album"
        private const val TOP = 10
        private const val FOUND = 20

        fun albumId(id: Long) = "a$id"

        fun artistId(name: String) = "r:" + MusicWords.plain(name)
    }
}
