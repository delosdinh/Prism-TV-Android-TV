package com.prismtv.core.photos

import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.accounts.Web
import com.prismtv.core.net.HttpAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotosTest {
    private val kept = mutableMapOf<String, String>()
    private val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })
    private val settings = mutableMapOf<String, String>()

    private fun photos(web: Web) =
        Photos(web, Plex(web, keep), MediaServer(MediaServer.JELLYFIN, web, keep), MediaServer(MediaServer.EMBY, web, keep), { settings[it].orEmpty() }, clock = { 1_000L })

    @Test
    fun monthsAndNothingSignedIn() {
        assertEquals("November 2026", Photos.monthOf("2026-11-22T10:00:00Z"))
        assertEquals("", Photos.monthOf(""))
        assertEquals("", Photos.monthOf("2026-13-01"))
        val web = Web { _, _, _ -> HttpAnswer(200, "{}") }
        assertEquals(emptyList<Photo>(), photos(web).library())
        assertTrue(web.asked.isEmpty())
    }

    @Test
    fun jellyfinPhotosNewestFirstAndItsAlbums() {
        kept["jellyfin_login"] = """{"url":"http://jf.local:8096","token":"t","user_id":"u1"}"""
        val web = Web { _, url, _ ->
            when {
                "IncludeItemTypes=Photo&" in url || url.endsWith("IncludeItemTypes=Photo") || ("IncludeItemTypes=Photo" in url && "Album" !in url) ->
                    HttpAnswer(200, """{"Items":[{"Id":"a","Name":"Old","DateCreated":"2025-01-02T00:00:00Z"},{"Id":"b","Name":"New","DateCreated":"2026-11-22T00:00:00Z"}]}""")
                "PhotoAlbum" in url -> HttpAnswer(200, """{"Items":[{"Id":"al","Name":"Holiday"}]}""")
                else -> HttpAnswer(404, "")
            }
        }
        val p = photos(web)
        val lib = p.library()
        assertEquals(listOf("New", "Old"), lib.map { it.title })
        assertEquals("http://jf.local:8096/Items/b/Images/Primary?maxWidth=400&quality=85", lib[0].thumb)
        assertEquals("2026-11-22", lib[0].date)
        val albums = p.albums()
        assertEquals("Holiday", albums.single().title)
        assertTrue(albums.single().album)
        // switched off in Photo sources: nothing from it
        settings["photos_jellyfin"] = "false"
        p.forget()
        assertEquals(emptyList<Photo>(), p.library())
    }

    @Test
    fun plexPhotosCarryTheTokenInTheirPictures() {
        kept[Plex.TOKEN] = """{"token":"tok"}"""
        val servers = """[{"provides":"server","owned":true,"accessToken":"srvtok","connections":[{"uri":"http://10.0.0.5:32400","local":true,"relay":false}]}]"""
        val web = Web { _, url, _ ->
            when {
                url.contains("/resources") -> HttpAnswer(200, servers)
                url.endsWith("/identity") -> HttpAnswer(200, "{}")
                url.endsWith("/library/sections") -> HttpAnswer(200, """{"MediaContainer":{"Directory":[{"key":"3","type":"photo"},{"key":"1","type":"movie"}]}}""")
                url.contains("/library/sections/3/all") -> HttpAnswer(
                    200,
                    """{"MediaContainer":{"Metadata":[{"ratingKey":"9","title":"Beach","type":"photo","originallyAvailableAt":"2026-07-01",
                    "thumb":"/library/metadata/9/thumb/1","Media":[{"Part":[{"key":"/library/parts/9/file.jpg"}]}]}]}}""",
                )
                else -> HttpAnswer(404, "")
            }
        }
        val photo = photos(web).library().single()
        assertEquals("Beach", photo.title)
        assertEquals("http://10.0.0.5:32400/library/parts/9/file.jpg?X-Plex-Token=srvtok", photo.full)
        assertTrue(photo.thumb.startsWith("http://10.0.0.5:32400/photo/:/transcode?width=400&height=400&minSize=1&url=%2Flibrary%2Fmetadata%2F9%2Fthumb%2F1"))
    }

    @Test
    fun madeUpPhotos() {
        val lib = SamplePhotos.library()
        assertEquals(44, lib.size)
        assertEquals(lib.sortedByDescending { it.date }, lib)
        // six albums, then the box's three made-up folders
        assertEquals(9, SamplePhotos.albums().size)
        assertTrue(SamplePhotos.album(SamplePhotos.albums()[0]).isNotEmpty())
        val folder = SamplePhotos.albums().last()
        assertTrue(folder.folder)
        assertTrue(SamplePhotos.album(folder).all { it.src == Photos.FILES })
    }
}
