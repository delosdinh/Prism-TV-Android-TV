package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bringing a playlist in: links of Spotify, YouTube and Deezer, M3U and CSV files, the songs found in the catalogue. */
class PlaylistImportTest {
    @Test
    fun linksSayWhichPlaylistTheyAre() {
        assertEquals("deezer" to "1313621735", PlaylistImport.linkOf("https://www.deezer.com/en/playlist/1313621735"))
        assertEquals("deezer" to "908622995", PlaylistImport.linkOf("Listen: https://deezer.com/playlist/908622995?utm=x"))
        assertEquals("spotify" to "37i9dQZF1DXcBWIGoYBM5M", PlaylistImport.linkOf("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"))
        assertEquals("spotify" to "37i9dQZF1DXcBWIGoYBM5M", PlaylistImport.linkOf("https://open.spotify.com/intl-fr/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("youtube" to "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i", PlaylistImport.linkOf("https://music.youtube.com/playlist?list=PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i&si=1"))
        assertEquals("youtube" to "PLxyz1234567", PlaylistImport.linkOf("https://www.youtube.com/watch?v=abc&list=PLxyz1234567"))
        assertNull(PlaylistImport.linkOf("https://www.deezer.com/en/album/12345"))
        assertTrue(PlaylistImport.isShort("https://deezer.page.link/AbCdEf"))
        assertTrue(PlaylistImport.isShort("look https://spotify.link/xyz"))
        assertTrue(!PlaylistImport.isShort("https://example.com/playlist"))
    }

    @Test
    fun spotifysEmbedPageGivesTheNameAndSongs() {
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
            "name":"Road Trip","trackList":[
            {"title":"Hungry Like the Wolf - 2009 Remaster","subtitle":"Duran Duran","duration":220626,"entityType":"track"},
            {"title":"Levitating","subtitle":"Dua Lipa,${'\u00a0'}DaBaby","duration":203064,"entityType":"track"},
            {"title":"An episode","subtitle":"A show","duration":1000,"entityType":"episode"}]}}}}}}</script></html>"""
        val l = PlaylistImport.spotifyEmbed(html)
        assertEquals("Road Trip", l.name)
        assertEquals(listOf(Wanted("Duran Duran", "Hungry Like the Wolf - 2009 Remaster", 220), Wanted("Dua Lipa, DaBaby", "Levitating", 203)), l.songs)
        assertTrue(PlaylistImport.spotifyEmbed("<html>nothing</html>").why.isNotEmpty())
    }

    @Test
    fun m3uFilesNameTheirSongs() {
        val l = PlaylistImport.file(
            "#EXTM3U\n#PLAYLIST:Kitchen\n#EXTINF:215,Nova - Glass\nhttp://host/1.mp3\n#EXTINF:-1,no artist here\nx.mp3\n" +
                "C:\\Music\\03 - Pike - Run.flac\n", "list.m3u8",
        )
        assertEquals("Kitchen", l.name)
        assertEquals(listOf(Wanted("Nova", "Glass", 215), Wanted("Pike", "Run")), l.songs)
    }

    @Test
    fun csvFilesAreReadByTheirHeadings() {
        val exportify = "\uFEFF\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Album Name\",\"Duration (ms)\",\"ISRC\"\n" +
            "\"spotify:track:1\",\"Glass, Part 2\",\"Nova,Guest\",\"G\",\"215000\",\"USAB12345678\"\n" +
            "\"spotify:track:2\",\"Say \"\"Hi\"\"\",\"Pike\",\"R\",\"180000\",\"\"\n"
        val a = PlaylistImport.file(exportify, "Kitchen_Mix.csv")
        assertEquals("Kitchen Mix", a.name)
        assertEquals(listOf(Wanted("Nova,Guest", "Glass, Part 2", 215, "USAB12345678"), Wanted("Pike", "Say \"Hi\"", 180)), a.songs)
        val tune = "Track name;Artist name;Album;Playlist name;Type;ISRC\nRun;Pike;R;Sunday;Playlist;\n"
        val b = PlaylistImport.file(tune, "export.csv")
        assertEquals("Sunday", b.name)
        assertEquals(listOf(Wanted("Pike", "Run")), b.songs)
        // plain lines of "Artist - Title", track numbers taken off
        val c = PlaylistImport.file("1. Nova - Glass\nPike – Run\nnot a song\n", "mine.txt")
        assertEquals(listOf(Wanted("Nova", "Glass"), Wanted("Pike", "Run")), c.songs)
        assertTrue(PlaylistImport.file("", "x.txt").why.isNotEmpty())
    }

    @Test
    fun aYouTubePlaylistIsReadPageByPage() {
        fun item(id: String, title: String, artist: String, time: String) = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},
            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$artist"}]}}}],
            "fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$time"}]}}}]}}"""
        val asked = ArrayList<String>()
        val web = object : Http {
            override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")
            override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
                asked += body
                return if ("\"continuation\"" in body) HttpAnswer(200, """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${item("v3", "Sun (Official Video)", "MossVEVO", "4:01")}]}}]}""")
                else HttpAnswer(200, """{"header":{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Drive"}]}}},
                    "contents":[${item("v1", "Glass", "Nova", "3:35")},${item("v2", "Run (Karaoke)", "Pike", "3:00")},
                    {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"T1"}}}}]}""")
            }
        }
        val (name, songs) = YouTubeUpNext(web).playlist("PLabc1234567")!!
        assertEquals("Drive", name)
        assertEquals(listOf("Glass", "Run (Karaoke)", "Sun (Official Video)"), songs.map { it.title })
        assertEquals(215, songs[0].seconds)
        assertTrue("\"VLPLabc1234567\"" in asked[0] && "\"T1\"" in asked[1])
        // as songs to look for: video words out, karaoke left out, VEVO off the artist
        assertEquals(listOf(Wanted("Nova", "Glass", 215), Wanted("Moss", "Sun", 241)), PlaylistImport.fromYouTube(name, songs).songs)
    }

    @Test
    fun theSongsFoundBecomeAPlaylistOfYourOwn() {
        val web = object : Http {
            val answers = mapOf(
                "https://api.deezer.com/playlist/55/tracks" to """{"data":[{"id":3,"title":"Sun","artist":{"id":82,"name":"Moss"},"album":{"id":9,"title":"S"}}]}""",
                "https://api.deezer.com/playlist/55" to """{"id":55,"title":"Deezer Mix","nb_tracks":2,"tracks":{"data":[{"id":1,"title":"Glass","artist":{"id":70,"name":"Nova"},"album":{"id":5,"title":"G"}}]}}""",
                "https://api.deezer.com/track/isrc:USAB12345678" to """{"id":1,"title":"Glass","isrc":"USAB12345678","artist":{"id":70,"name":"Nova"},"album":{"id":5,"title":"G"}}""",
                "https://api.deezer.com/search?q=artist%3A%22Pike%22" to """{"data":[{"id":2,"title":"Run","artist":{"id":71,"name":"Pike"},"album":{"id":7,"title":"R"}}]}""",
                "https://api.deezer.com/search" to """{"data":[]}""",
            )
            override fun get(url: String, headers: Map<String, String>): HttpAnswer {
                val hit = answers.entries.filter { url.startsWith(it.key) }.maxByOrNull { it.key.length } ?: return HttpAnswer(404, "")
                return HttpAnswer(200, hit.value)
            }
        }
        var lib = ""
        val library = MusicLibrary({ lib }, { lib = it }, { 7L })
        val hub = MusicHub(web, MemoryCache(), { "" }, { null }, library, { 7L }, { })
        // a Deezer link: its songs are the catalogue's already, the second page asked for the rest
        val dz = hub.readLink("https://www.deezer.com/en/playlist/55")
        assertEquals("Deezer Mix", dz.name)
        assertEquals(listOf("Glass", "Sun"), dz.found.map { it.title })
        assertTrue(hub.readLink("https://example.com/nothing").why.isNotEmpty())
        // a file's songs: by ISRC, by artist and title (the first artist of two), and one nobody has
        val list = ReadList("Mine", listOf(Wanted("Nova", "x", isrc = "USAB12345678"), Wanted("Pike, Guest", "Run - 2009 Remaster"), Wanted("Nobody", "Nothing")))
        val seen = ArrayList<Pair<Int, Int>>()
        val got = hub.importList(list) { done, all -> seen += done to all }
        assertEquals(3, got.total)
        assertEquals(2, got.found)
        assertEquals(listOf(Wanted("Nobody", "Nothing")), got.missed)
        assertEquals(listOf(0 to 3, 3 to 3), seen)
        val made = library.load().playlists.single { it.id == got.playlistId }
        assertEquals("Mine", made.title)
        assertEquals(listOf("Glass", "Run"), made.tracks.map { it.title })
        // nothing found: no playlist made
        val none = hub.importList(ReadList("Empty", listOf(Wanted("Nobody", "Nothing"))))
        assertEquals("", none.playlistId)
        assertTrue(none.why.isNotEmpty())
    }
}
