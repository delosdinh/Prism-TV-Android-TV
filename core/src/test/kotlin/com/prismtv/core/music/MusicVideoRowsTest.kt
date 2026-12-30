package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * YouTube Music as its web player gets it (ytmusicapi reads the same shapes): a search of videos in pages (the first
 * page's shelf, then "continuationContents" asked with ctoken), the New releases page and the Charts page with their
 * video shelves, and a chart's playlist.
 */
private class VideoPagesWeb : Http {
    val posted: MutableList<String> = Collections.synchronizedList(ArrayList())

    override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")

    override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
        posted += "$url $body"
        val page = Regex("ctoken=P(\\d)").find(url)?.groupValues?.get(1)?.toInt()
        return when {
            url.startsWith("${YouTubeUpNext.BASE}/search") -> HttpAnswer(200, search(body, page ?: 1))
            url.startsWith("${YouTubeUpNext.BASE}/browse") && "FEmusic_new_releases" in body -> HttpAnswer(200, NEW)
            url.startsWith("${YouTubeUpNext.BASE}/browse") && "FEmusic_charts" in body -> HttpAnswer(200, CHARTS)
            url.startsWith("${YouTubeUpNext.BASE}/browse") && "VLPLchart" in body -> HttpAnswer(200, CHART_LIST)
            else -> HttpAnswer(404, "")
        }
    }

    companion object {
        private fun col(vararg runs: String) =
            """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs.joinToString(",") { """{"text":"$it"}""" }}]}}}"""

        private fun config(type: String) =
            """{"watchEndpoint":{"videoId":"x","watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"$type"}}}}"""

        fun row(id: String, title: String, channel: String, type: String = "MUSIC_VIDEO_TYPE_OMV") =
            """{"musicResponsiveListItemRenderer":{"overlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{"playNavigationEndpoint":${config(type)}}}}},
               "playlistItemData":{"videoId":"$id"},"flexColumns":[${col(title)},${col(channel, " • ", "1M views", " • ", "3:30")}]}}"""

        /** Page [n] of a search for an artist: four of their own official videos, one lyric video, then page n+1 (up to 5). */
        fun search(body: String, n: Int): String {
            val who = Regex("\"query\":\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: "Nobody"
            val tag = who.lowercase().replace(" ", "")
            val rows = (1..4).map { row("$tag-$n-$it", "Song $n.$it (Official Video)", who) } + row("$tag-$n-lyr", "Song $n (Lyrics)", "Lyric Hub", "MUSIC_VIDEO_TYPE_UGC")
            val next = if (n < 5) ""","continuations":[{"nextContinuationData":{"continuation":"P${n + 1}"}}]""" else ""
            return if (n == 1) {
                """{"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
                   {"musicShelfRenderer":{"contents":[${rows.joinToString(",")}]$next}}]}}}}]}}}"""
            } else {
                """{"continuationContents":{"musicShelfContinuation":{"contents":[${rows.joinToString(",")}]$next}}}"""
            }
        }

        private fun card(id: String, title: String, vararg sub: String) =
            """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[${sub.joinToString(",") { """{"text":"$it"}""" }}]},
               "navigationEndpoint":{"watchEndpoint":{"videoId":"$id"}}}}"""

        private fun shelf(title: String, cards: List<String>) =
            """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}}},
               "contents":[${cards.joinToString(",")}]}}"""

        val NEW = """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            ${shelf("New albums & singles", listOf(card("alb", "An Album", "Album", " • ", "Someone")))},
            ${shelf("New music videos", listOf(card("n1", "First Light", "Nova Rae"), card("n2", "Tide", "Video", " • ", "Sol Avenue"), card("top1", "Halo", "Juno")))}
            ]}}}}]}}}"""

        /** The charts with their video chart as a playlist to open. */
        val CHARTS = """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            ${shelf("Top songs", listOf(card("s1", "A Song", "Someone")))},
            {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Video charts"}]}}},
              "contents":[{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Top 100 Music Videos Australia"}]},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLchart"}}}}]}}
            ]}}}}]}}}"""

        val CHART_LIST = """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            {"musicPlaylistShelfRenderer":{"contents":[${row("top1", "Halo", "Juno")},${row("top2", "Glass", "Mira Vale")},${row("top3", "Rain", "Coastal")}]}}
            ]}}}}]}}}"""
    }
}

class MusicVideoRowsTest {
    private val now = 1_765_800_000_000L

    private fun library(): MusicLibrary {
        var text = ""
        return MusicLibrary({ text }, { text = it }, { now })
    }

    private fun song(artist: String, n: Int) = MusicItem("catalog", MusicKind.TRACK, "$artist$n", title = "Song $n", artist = artist)

    @Test
    fun `a music video that starts goes to the top of Recently Watched, once`() {
        val lib = library()
        val a = MusicVideos.youtube("a", "First (Official Video)", "Nova Rae")
        val b = MusicVideos.youtube("b", "Second (Official Video)", "Sol Avenue")
        lib.videoWatched(a)
        lib.videoWatched(b)
        lib.videoWatched(a)
        assertEquals(listOf("a", "b"), lib.watchedVideos().map { it.id })
        // a song is not a video
        lib.videoWatched(song("Juno", 1))
        assertEquals(2, lib.watchedVideos().size)
        repeat(50) { lib.videoWatched(MusicVideos.youtube("v$it", "V $it", "X")) }
        assertEquals(MusicLibrary.VIDEOS_SHOWN, lib.watchedVideos().size)
        assertEquals("v49", lib.watchedVideos().first().id)
    }

    @Test
    fun `the artists listened to most count plays once, liked songs twice and library artists three times`() {
        val lib = library()
        repeat(4) { lib.played(song("Sol Avenue", it)) }
        lib.played(song("Nova Rae, Kit", 9))
        lib.toggle(song("Nova Rae feat. Juno", 1))
        lib.toggle(song("Mira Vale", 1))
        lib.toggle(MusicItem("catalog", MusicKind.ARTIST, "juno", title = "Juno"))
        // Sol Avenue 4, Nova Rae 1 + 2, Juno 3, Mira Vale 2
        assertEquals(listOf("Sol Avenue", "Nova Rae", "Juno"), lib.topArtists(3))
        assertEquals(listOf("Sol Avenue", "Nova Rae", "Juno", "Mira Vale"), lib.topArtists(4))
    }

    @Test
    fun `a page of YouTube's videos gives its next page, asked as its web player asks it`() {
        val web = VideoPagesWeb()
        val yt = YouTubeUpNext(web, { "au" }, { now })
        val (first, token) = yt.videoPage("Nova Rae")!!
        assertEquals(5, first.size)
        assertEquals("P2", token)
        val (second, after) = yt.videoPage("Nova Rae", token)!!
        assertEquals("novarae-2-1", second.first().first.id)
        assertEquals("P3", after)
        assertTrue(web.posted.last().contains("ctoken=P2&continuation=P2"))
        // the same search (its words and its videos filter) in the body
        assertTrue(web.posted.last().contains("\"query\":\"Nova Rae\""))
        assertEquals("", yt.videoPage("Nova Rae", "P5")!!.second)
    }

    @Test
    fun `new music videos come from the New releases shelf, top ones from the video chart`() {
        val yt = YouTubeUpNext(VideoPagesWeb(), { "au" }, { now })
        val new = yt.newVideos()
        assertEquals(listOf("n1", "n2", "top1"), new.map { it.id })
        assertEquals("Sol Avenue", new[1].artist)
        assertEquals(listOf("top1", "top2", "top3"), yt.topVideos().map { it.id })
    }

    @Test
    fun `the Music Videos tab has the playing artist, Recently Watched, the artists played most, new and top videos`() {
        val web = VideoPagesWeb()
        val lib = library()
        repeat(4) { lib.played(song("Sol Avenue", it)) }
        lib.played(song("Nova Rae", 1))
        lib.toggle(MusicItem("catalog", MusicKind.ARTIST, "mira", title = "Mira Vale"))
        lib.videoWatched(MusicVideos.youtube("w1", "Watched (Official Video)", "Juno"))
        val hub = MusicHub(web, MemoryCache(), { "" }, { null }, lib, { now }, { })
        val rows = hub.videoRows("Nova Rae")
        assertEquals(
            listOf("Nova Rae on YouTube", "Recently Watched", "Sol Avenue on YouTube", "Mira Vale on YouTube", "New Music Videos", "Top Music Videos"),
            rows.map { it.title },
        )
        // (Kodi 0.99.145) the playing artist's: the first page only, their own (four), no lyric videos
        val playing = rows[0].items
        assertEquals(listOf("novarae-1-1", "novarae-1-2", "novarae-1-3", "novarae-1-4"), playing.map { it.id })
        assertTrue(playing.none { "lyr" in it.id })
        assertEquals(4, rows[2].items.size)
        // one search a row as the tab opens
        assertEquals(3, web.posted.count { "/search" in it })
        // Top leaves out what New has
        assertEquals(listOf("top2", "top3"), rows[5].items.map { it.id })
        // YouTube's rows of an artist load more; New, Top and Recently Watched do not
        assertTrue(hub.rowHasMore("Nova Rae on YouTube"))
        assertFalse(hub.rowHasMore("Recently Watched"))
        assertFalse(hub.rowHasMore("New Music Videos"))
        // more: pages until twelve new ones (three pages at most)
        val more = hub.rowMore("Nova Rae on YouTube", playing)
        assertEquals(12, more.size)
        assertEquals("novarae-2-1", more.first().id)
        assertEquals("novarae-4-4", more.last().id)
        assertTrue(hub.rowHasMore("Nova Rae on YouTube"))
        val last = hub.rowMore("Nova Rae on YouTube", playing + more)
        assertEquals(listOf("novarae-5-1", "novarae-5-2", "novarae-5-3", "novarae-5-4"), last.map { it.id })
        // page five was the last
        assertFalse(hub.rowHasMore("Nova Rae on YouTube"))
        assertTrue(hub.rowMore("Nova Rae on YouTube", playing + more + last).isEmpty())
    }

    @Test
    fun `YouTube's pages are kept six hours, Recently Watched never`() {
        var t = now
        val web = VideoPagesWeb()
        val lib = library()
        val hub = MusicHub(web, MemoryCache(), { "" }, { null }, lib, { t }, { })
        hub.videoRows("Nova Rae")
        val asked = web.posted.size
        lib.videoWatched(MusicVideos.youtube("w2", "Later (Official Video)", "Juno"))
        t += 5 * 3_600_000L
        val again = hub.videoRows("Nova Rae")
        assertEquals(asked, web.posted.size)
        assertEquals(listOf("w2"), again.first { it.title == "Recently Watched" }.items.map { it.id })
        t += 2 * 3_600_000L
        hub.videoRows("Nova Rae")
        assertTrue(web.posted.size > asked)
    }

    @Test
    fun `with nothing playing and nothing played the tab still has new and top videos`() {
        val hub = MusicHub(VideoPagesWeb(), MemoryCache(), { "" }, { null }, library(), { now }, { })
        assertEquals(listOf("New Music Videos", "Top Music Videos"), hub.videoRows("").map { it.title })
    }

    @Test
    fun `the made-up music's tab loads more of its first row, then stops`() {
        val hub = MusicHub(VideoPagesWeb(), MemoryCache(), { "" }, { null }, library(), { now }, { }, mapOf("plex" to SampleMusic))
        val rows = hub.videoRows("")
        val first = rows[0]
        assertTrue(first.title.endsWith(" on YouTube"))
        assertEquals(24, first.items.size)
        var have = first.items
        while (hub.rowHasMore(first.title)) have = have + hub.rowMore(first.title, have)
        assertEquals(MusicHub.SAMPLE_VIDEOS_MAX, have.size)
    }
}
