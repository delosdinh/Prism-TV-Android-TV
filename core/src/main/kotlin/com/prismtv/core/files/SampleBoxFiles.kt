package com.prismtv.core.files

/**
 * Made-up files for the debug build's pictures and the tests: albums, folders and names invented here, covers and
 * photos drawn by the app ("sample:" pictures), no file of anyone's.
 */
object SampleBoxFiles : BoxFiles {
    private val ALBUMS = listOf(
        Triple("Harbour Songs", "The Lanterns", "This box"), Triple("Quiet Rooms", "Ada Moss", "USB drive"),
        Triple("Live at the Pier", "The Lanterns", "USB drive"), Triple("Northern Roads", "Kit Arden", "This box"),
        Triple("Paper Moons", "Ada Moss", "USB drive"), Triple("Tides", "Sea Glass", "USB drive"),
    )
    private val SONGS = listOf("Opening", "Lamplight", "Slow Water", "The Long Way", "Window Seat", "Home Again", "Evening", "Last Light")
    private val FOLDERS = listOf("DCIM" to "USB drive", "Holidays 2026" to "USB drive", "Family" to "This box")

    /** 1 Dec 2026, when the made-up files were "added". */
    private const val ADDED_S = 1_796_083_200L

    override fun allowed(music: Boolean) = true

    override fun songs(): List<BoxSong> = ALBUMS.flatMapIndexed { a, (album, artist, place) ->
        SONGS.take(5 + a % 3).mapIndexed { n, title ->
            BoxSong(
                id = (a * 100 + n).toLong(), title = title, artist = artist, albumArtist = artist, album = album, albumId = a + 1L,
                durationMs = (180 + (a * 7 + n * 11) % 90) * 1000L, number = n + 1, disc = 1, year = 2019 + a, addedS = ADDED_S + a * 86_400L,
                place = place, uri = "content://sample/audio/${a * 100 + n}", art = "sample:square/${(a + 4) % 12}",
                mime = if (a % 2 == 0) "audio/flac" else "audio/mpeg",
            )
        }
    }

    override fun pictures(): List<BoxPicture> = (0 until 30).map { i ->
        val (folder, place) = FOLDERS[i % FOLDERS.size]
        BoxPicture(
            id = i.toLong(), name = "IMG_${2000 + i}.jpg", takenMs = (ADDED_S - i * 3 * 86_400L) * 1000, addedS = ADDED_S,
            folder = folder, folderId = "f${i % FOLDERS.size}", place = place, uri = "sample:${(i * 53 + 200) % 360}",
        )
    }
}
