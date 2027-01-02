package com.prismtv.core.files

/**
 * A song among the box's own files (Android's list of the music on the box and on USB drives). [uri] plays it and
 * [art] is its album's cover (both the box's own addresses, never sent anywhere); [place] where it is in words
 * ("This box", "USB drive", a drive's own name). Times: [durationMs]; [addedS] when the box first listed it.
 */
data class BoxSong(
    val id: Long,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val number: Int,
    val disc: Int,
    val year: Int,
    val addedS: Long,
    val place: String,
    val uri: String,
    val art: String,
    val mime: String = "",
    val genre: String = "",
) {
    /** The artist an album is filed under: its album artist, else the song's. */
    val filedUnder: String get() = albumArtist.ifBlank { artist }.ifBlank { UNKNOWN_ARTIST }

    companion object {
        const val UNKNOWN_ARTIST = "Unknown Artist"
    }
}

/**
 * A photo among the box's own files: its folder ([folder], its name; [folderId] Android's number for it) becomes an
 * album. [takenMs] when it was taken (0: unknown, then [addedS] counts).
 */
data class BoxPicture(
    val id: Long,
    val name: String,
    val takenMs: Long,
    val addedS: Long,
    val folder: String,
    val folderId: String,
    val place: String,
    val uri: String,
)

/**
 * The music and photos in Android's own list of the box's files and its USB drives (pick E4, 2 Jan 2027; network
 * shares come later): read, never changed. Both lists are empty until Android lets
 * Prism TV read them ([allowed]). Blocking: call off the main thread.
 */
interface BoxFiles {
    /** Android lets Prism TV read the box's music ([music]) or its photos. */
    fun allowed(music: Boolean): Boolean

    /** Every song, in no particular order. */
    fun songs(): List<BoxSong>

    /** Every photo, newest first (at most [MOST_PICTURES]). */
    fun pictures(): List<BoxPicture>

    companion object {
        const val MOST_PICTURES = 20_000
        const val MOST_SONGS = 30_000

        /** What is read is kept this long, so the pages' several asks read the box once. */
        const val KEEP_MS = 60_000L
    }
}

/**
 * [files] read at most once a [BoxFiles.KEEP_MS]: the music hub asks for rows, albums and artists at once, and Android's
 * list is asked once for them. [forget] reads it again next time (a page opened anew, Refresh).
 */
class KeptBoxFiles(private val files: BoxFiles, private val clock: () -> Long = System::currentTimeMillis) : BoxFiles {
    private var songsAt: Long? = null
    private var songs: List<BoxSong> = emptyList()
    private var picturesAt: Long? = null
    private var pictures: List<BoxPicture> = emptyList()

    override fun allowed(music: Boolean) = files.allowed(music)

    @Synchronized
    override fun songs(): List<BoxSong> {
        val now = clock()
        if (songsAt.let { it == null || now - it > BoxFiles.KEEP_MS }) {
            songs = if (files.allowed(true)) runCatching { files.songs() }.getOrDefault(emptyList()) else emptyList()
            songsAt = now
        }
        return songs
    }

    @Synchronized
    override fun pictures(): List<BoxPicture> {
        val now = clock()
        if (picturesAt.let { it == null || now - it > BoxFiles.KEEP_MS }) {
            pictures = if (files.allowed(false)) runCatching { files.pictures() }.getOrDefault(emptyList()) else emptyList()
            picturesAt = now
        }
        return pictures
    }

    @Synchronized
    fun forget() {
        songsAt = null
        picturesAt = null
    }
}
