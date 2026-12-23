package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** YouTube Music's search and Up Next in the shape its web player gets them, and Deezer's search. */
private class TubeWeb(private val deezer: Map<String, String>) : Http {
    val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    val posted: MutableList<String> = Collections.synchronizedList(ArrayList())

    override fun get(url: String, headers: Map<String, String>): HttpAnswer {
        asked += url
        val q = java.net.URLDecoder.decode(url.substringAfter("q=", "").substringBefore('&'), "UTF-8")
        return HttpAnswer(200, deezer[q] ?: """{"data":[]}""")
    }

    override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
        posted += "$url $body"
        return when {
            url.startsWith("${YouTubeUpNext.BASE}/search") -> HttpAnswer(200, SEARCH)
            url.startsWith("${YouTubeUpNext.BASE}/next") -> HttpAnswer(200, NEXT)
            else -> HttpAnswer(404, "")
        }
    }

    companion object {
        private fun col(vararg runs: String) =
            """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs.joinToString(",") { """{"text":"$it"}""" }}]}}}"""

        private fun row(id: String, title: String, vararg second: String) =
            """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[${col(title)},${col(*second)}]}}"""

        val SEARCH = """{"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            {"musicShelfRenderer":{"contents":[
              ${row("cover1", "Bright Lights", "Tribute Band", " • ", "Covers", " • ", "3:58")},
              ${row("orig1", "Bright Lights", "Nova Rae", " & ", "Kit", " • ", "Bright Lights", " • ", "3:41")}
            ]}}]}}}}]}}}"""

        private fun item(id: String, title: String, byline: String, length: String) =
            """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},
               "longBylineText":{"runs":[{"text":"$byline"}]},"lengthText":{"runs":[{"text":"$length"}]}}}"""

        val NEXT = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[
              ${item("orig1", "Bright Lights", "Nova Rae • Bright Lights • 2024", "3:41")},
              {"playlistPanelVideoWrapperRenderer":{"primaryRenderer":${item("v2", "Night Drive (Official Video)", "Sol Avenue • 12M views", "4:02")},
                 "counterpart":[{"counterpartRenderer":${item("v2b", "Night Drive", "Sol Avenue • Night Drive • 2023", "4:00")}}]}},
              ${item("v3", "Paper Boats (Karaoke Version)", "Sing Along • Hits", "3:30")},
              ${item("v4", "Low Tide", "Mara Lux, Teo • Low Tide • 2022", "1:02:03")},
              ${item("v5", "Bright Lights (Acoustic Cover)", "Tribute Band • Covers", "3:50")},
              ${item("v6", "Night Drive", "Sol Avenue • Night Drive • 2023", "4:00")}
            ]}}}}}}]}}}}}"""
    }
}

class YouTubeUpNextTest {
    private fun dz(id: Int, title: String, artist: String) =
        """{"data":[{"id":$id,"title":"$title","title_short":"$title","duration":200,"artist":{"id":${id + 100},"name":"$artist"},"album":{"id":1,"title":"A","cover_xl":"https://c"}}]}"""

    @Test
    fun `the song's video is YouTube Music's own song by the same artist, then its Up Next`() {
        val web = TubeWeb(emptyMap())
        val yt = YouTubeUpNext(web, { "au" }, { 1_765_800_000_000L })
        assertEquals("orig1", yt.songId("Nova Rae", "Bright Lights"))
        val next = yt.upNext("orig1")
        // the song itself left out; the video's own counterpart not read twice
        assertEquals(listOf("v2", "v3", "v4", "v5", "v6").size, next.size)
        assertEquals(Suggested("Sol Avenue", "Night Drive (Official Video)", 242), next[0])
        assertEquals(Suggested("Mara Lux", "Low Tide", 3723), next[2])
        val body = web.posted.first()
        assertTrue(body.contains("\"clientName\":\"WEB_REMIX\"") && body.contains("\"gl\":\"AU\"") && body.contains(YouTubeUpNext.SONGS_ONLY))
        assertTrue(web.posted.last().contains("\"playlistId\":\"RDAMVMorig1\""))
    }

    @Test
    fun `suggestions read as songs - video words out, karaoke never, covers only when wanted`() {
        assertEquals(Suggested("Sol Avenue", "Night Drive", 242), YouTubeUpNext.asSong(Suggested("Sol Avenue", "Night Drive (Official Video)", 242), true))
        assertNull(YouTubeUpNext.asSong(Suggested("Sing Along", "Paper Boats (Karaoke Version)"), true))
        assertNull(YouTubeUpNext.asSong(Suggested("Tribute Band", "Bright Lights (Acoustic Cover)"), false))
        assertEquals("Bright Lights (Acoustic Cover)", YouTubeUpNext.asSong(Suggested("Tribute Band", "Bright Lights (Acoustic Cover)"), true)?.title)
        assertEquals(Suggested("Sol Avenue", "Night Drive"), YouTubeUpNext.asSong(Suggested("Sol Avenue - Topic", "Sol Avenue - Night Drive"), true))
        assertNull(YouTubeUpNext.asSong(Suggested("Fan", "Reacting to Night Drive"), true))
        assertEquals("Mara Lux", YouTubeUpNext.firstArtist("Mara Lux, Teo • Low Tide • 2022"))
        // one text: a name with "&" is more often one band
        assertEquals("The Mamas & The Papas", YouTubeUpNext.firstArtist("The Mamas & The Papas • If You Can Believe • 1966"))
        assertEquals(185, YouTubeUpNext.seconds("3:05"))
        // version notes out, so the catalogue's copy is found by its own title
        assertEquals("Go Your Own Way", YouTubeUpNext.asSong(Suggested("Fleetwood Mac", "Go Your Own Way (2004 Remaster)"), true)?.title)
        assertEquals("Dance Again", YouTubeUpNext.asSong(Suggested("Mara Lux", "Dance Again (Single Version)"), true)?.title)
        assertEquals("Glow", YouTubeUpNext.asSong(Suggested("Mara Lux", "Glow (From \"Night Film\")"), true)?.title)
    }

    @Test
    fun `an artist given as runs of its own is the first artist whole, a band's name kept`() {
        fun cols(vararg runs: String) = """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs.joinToString(",") { """{"text":"$it"}""" }}]}}}"""
        fun row(id: String, vararg second: String) = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[${cols("Song")},${cols(*second)}]}}""",
        )
        val duo = YouTubeUpNext.searchResults(row("a", "Song", " • ", "Daryl Hall", " & ", "John Oates", " • ", "Hits", " • ", "4:01"))
        assertEquals(Suggested("Daryl Hall", "Song", 241), duo.single().second)
        val band = YouTubeUpNext.searchResults(row("b", "The Mamas & The Papas", " • ", "If You Can Believe", " • ", "2:42"))
        assertEquals(Suggested("The Mamas & The Papas", "Song", 162), band.single().second)
        val queue = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"playlistPanelVideoRenderer":{"videoId":"q","title":{"runs":[{"text":"California Dreamin'"}]},
               "longBylineText":{"runs":[{"text":"The Mamas & The Papas"},{"text":" • "},{"text":"If You Can Believe"},{"text":" • "},{"text":"1966"}]},
               "lengthText":{"runs":[{"text":"2:42"}]}}}""",
        )
        assertEquals("The Mamas & The Papas", YouTubeUpNext.queueOf(queue).single().second.artist)
    }

    @Test
    fun `Up Next's autoplay is YouTube's songs found in the catalogue, else Deezer's radio`() {
        val web = TubeWeb(
            mapOf(
                "artist:\"Sol Avenue\" track:\"Night Drive\"" to dz(2, "Night Drive", "Sol Avenue"),
                "artist:\"Mara Lux\" track:\"Low Tide\"" to dz(4, "Low Tide", "Mara Lux"),
                // another artist's song of the name is not the song
                "artist:\"Tribute Band\" track:\"Bright Lights (Acoustic Cover)\"" to dz(5, "Bright Lights", "Somebody Else"),
            ),
        )
        val settings = mutableMapOf("eclipse_links" to "https://e.example/manifest.json", "yt_suggest" to "originals")
        val hub = MusicHub(web, MemoryCache(), { settings[it].orEmpty() }, { null }, MusicLibrary({ "" }, {}))
        val playing = MusicItem("catalog", MusicKind.TRACK, "dz:1", title = "Bright Lights", artist = "Nova Rae, Kit")
        val more = hub.moreLike(playing)
        assertEquals(listOf("dz:2", "dz:4"), more.map { it.id })
        // kept ten minutes: not asked again
        val asked = web.posted.size
        hub.moreLike(playing)
        assertEquals(asked, web.posted.size)

        settings["yt_suggest"] = "off"
        val other = MusicItem("catalog", MusicKind.TRACK, "dz:9", title = "Else", artist = "Nova Rae")
        hub.moreLike(other)
        assertEquals(asked, web.posted.size)
        assertTrue(web.asked.any { "search/artist" in it })
    }
}
