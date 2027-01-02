package com.prismtv.core.files

import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.music.FilesMusic
import com.prismtv.core.music.MusicHub
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicLibrary
import com.prismtv.core.music.MusicWords
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.Http
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.photos.Photos
import com.prismtv.core.settings.AndroidCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxFilesTest {
    private object NoWeb : Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }

    /** What Android's list holds; [allowed] as Android answers. */
    private class Box(var songs: List<BoxSong> = emptyList(), var pictures: List<BoxPicture> = emptyList(), var allowed: Boolean = true) : BoxFiles {
        var reads = 0
        override fun allowed(music: Boolean) = allowed
        override fun songs(): List<BoxSong> = songs.also { reads++ }
        override fun pictures(): List<BoxPicture> = pictures.also { reads++ }
    }

    private fun song(id: Long, title: String, album: String, albumId: Long, artist: String, n: Int, added: Long, albumArtist: String = "") =
        BoxSong(id, title, artist, albumArtist, album, albumId, 200_000, n, 1, 2024, added, "USB drive", "content://media/external/audio/media/$id", "content://media/external/audio/albums/$albumId", "audio/flac")

    private val songs = listOf(
        song(1, "Two", "Harbour Songs", 10, "The Lanterns", 2, 100),
        song(2, "One", "Harbour Songs", 10, "The Lanterns", 1, 100),
        song(3, "Alone", "Quiet Rooms", 20, "Ada Moss feat. Kit", 1, 300, albumArtist = "Ada Moss"),
    )

    @Test
    fun theBoxsSongsAreASourceWithAlbumsArtistsAndRecentlyAdded() {
        val music = FilesMusic(Box(songs))
        assertTrue(music.ready())
        val rows = music.rows()
        assertEquals(listOf(FilesMusic.RECENTLY_ADDED), rows.map { it.title })
        assertEquals("the newest album first", listOf("Quiet Rooms", "Harbour Songs"), rows[0].items.map { it.title })
        assertEquals(listOf("Ada Moss", "The Lanterns"), music.artists().map { it.title })
        val album = music.albums().first { it.title == "Harbour Songs" }
        assertEquals(MusicKind.ALBUM, album.kind)
        assertEquals("in the album's order", listOf("One", "Two"), music.tracksOf(album).map { it.title })
        val track = music.tracksOf(album).first()
        assertEquals("content://media/external/audio/media/2", music.stream(track).url)
        assertEquals(listOf(MusicWords.LOSSLESS_WORD), track.quality)
        assertEquals("USB drive", track.via)
        // an album is filed under its album artist, a featured singer's song too
        val ada = music.artists().first { it.title == "Ada Moss" }
        assertEquals(listOf("Quiet Rooms"), music.artistPage(ada).albums.map { it.title })
        assertEquals(listOf("Alone"), music.search("alone").tracks.map { it.title })
        assertEquals(listOf("Harbour Songs"), music.search("harbour").albums.map { it.title })
        assertFalse(FilesMusic(Box(emptyList())).ready())
    }

    @Test
    fun theHubAsksTheBoxsFilesAfterTheCatalogueAndKeepsNothingOfThem() {
        val box = Box(songs)
        val settings = mutableMapOf("music_catalog" to "false")
        val hub = MusicHub(NoWeb, MemoryCache(), { settings[it].orEmpty() }, { null }, MusicLibrary({ "" }, {}), files = KeptBoxFiles(box))
        assertEquals(listOf(FilesMusic.KIND), hub.sources().map { it.kind })
        assertEquals("Your Files", MusicHub.NAMES[FilesMusic.KIND])
        assertTrue(hub.homeRows().any { it.title == FilesMusic.RECENTLY_ADDED })
        // a song put on the drive shows at the next look once the box's list is read again
        box.songs = songs + song(4, "New", "Fresh", 30, "Kit Arden", 1, 900)
        hub.forget()
        assertEquals("Fresh", hub.homeRows().first { it.title == FilesMusic.RECENTLY_ADDED }.items.first().title)
        settings[AndroidCatalogue.FILES_MUSIC] = "false"
        assertTrue(hub.sources().isEmpty())
    }

    @Test
    fun androidsListIsReadOnceAMinuteAndNotAtAllWithoutLeave() {
        var now = 0L
        val box = Box(songs)
        val kept = KeptBoxFiles(box) { now }
        kept.songs()
        kept.songs()
        assertEquals(1, box.reads)
        now += BoxFiles.KEEP_MS + 1
        kept.songs()
        assertEquals(2, box.reads)
        val refused = KeptBoxFiles(Box(songs, allowed = false)) { now }
        assertTrue(refused.songs().isEmpty())
    }

    @Test
    fun eachFolderIsAnAlbumAndEveryPhotoIsInTheLibrary() {
        val day = 86_400_000L
        val pictures = listOf(
            BoxPicture(1, "a.jpg", 20 * day, 0, "DCIM", "f1", "USB drive", "content://media/external/images/media/1"),
            BoxPicture(2, "b.jpg", 30 * day, 0, "Holidays 2026", "f2", "This box", "content://media/external/images/media/2"),
            BoxPicture(3, "c.jpg", 10 * day, 0, "DCIM", "f1", "USB drive", "content://media/external/images/media/3"),
        )
        val settings = mutableMapOf<String, String>()
        val keep = Keep({ "" }, { _, _ -> })
        val photos = Photos(
            NoWeb, Plex(NoWeb, keep), MediaServer(MediaServer.JELLYFIN, NoWeb, keep), MediaServer(MediaServer.EMBY, NoWeb, keep),
            { settings[it].orEmpty() }, files = Box(pictures = pictures),
        )
        assertEquals(listOf("2", "1", "3"), photos.library().map { it.id })
        val albums = photos.albums()
        assertEquals("the newest folder first", listOf("Holidays 2026", "DCIM"), albums.map { it.title })
        assertTrue(albums.all { it.folder })
        assertEquals("USB drive", albums[1].place)
        assertEquals("content://media/external/images/media/1", albums[1].thumb)
        assertEquals(listOf("1", "3"), photos.album(albums[1]).map { it.id })
        settings[AndroidCatalogue.FILES_PHOTOS] = "false"
        assertTrue(photos.library().isEmpty())
    }

    @Test
    fun settingsHaveASwitchForTheBoxsFilesWhereKodisLibraryIs() {
        val music = AndroidCatalogue.switchMenus.getValue("music_sources").switches.map { it.id }
        assertEquals(listOf("music_catalog", AndroidCatalogue.FILES_MUSIC), music.take(2))
        assertFalse("music_kodi" in music)
        assertEquals(AndroidCatalogue.FILES_PHOTOS, AndroidCatalogue.switchMenus.getValue("photo_sources").switches.first().id)
        assertEquals("true", AndroidCatalogue.defaults[AndroidCatalogue.FILES_MUSIC])
        assertEquals("true", AndroidCatalogue.defaults[AndroidCatalogue.FILES_PHOTOS])
    }
}
