package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** YouTube Music's video search and its radio of a video, in the shape its web player gets them (ytmusicapi's parsers read the same). */
private class VideoWeb : Http {
    val posted: MutableList<String> = Collections.synchronizedList(ArrayList())

    override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")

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

        private fun config(type: String) =
            """{"watchEndpoint":{"videoId":"x","watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"$type"}}}}"""

        private fun row(id: String, type: String, title: String, vararg second: String) =
            """{"musicResponsiveListItemRenderer":{"overlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{"playNavigationEndpoint":${config(type)}}}}},
               "playlistItemData":{"videoId":"$id"},"flexColumns":[${col(title)},${col(*second)}]}}"""

        val SEARCH = """{"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            {"musicShelfRenderer":{"contents":[
              ${row("lyr", "MUSIC_VIDEO_TYPE_UGC", "Bright Lights (Lyrics)", "Lyric Hub", " • ", "2M views", " • ", "3:41")},
              ${row("live", "MUSIC_VIDEO_TYPE_OMV", "Bright Lights (Live at Wembley)", "Nova Rae", " • ", "5M views", " • ", "4:20")},
              ${row("omv1", "MUSIC_VIDEO_TYPE_OMV", "Bright Lights (Official Video)", "Nova Rae", " • ", "80M views", " • ", "3:45")},
              ${row("omv2", "MUSIC_VIDEO_TYPE_OMV", "Paper Boats", "Nova Rae", " • ", "20M views", " • ", "3:12")},
              ${row("fan", "MUSIC_VIDEO_TYPE_UGC", "Nova Rae - Bright Lights (fan made video)", "Fan Club", " • ", "9K views", " • ", "3:40")}
            ]}}]}}}}]}}}"""

        private fun item(id: String, type: String, title: String, byline: String, length: String) =
            """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},
               "longBylineText":{"runs":[{"text":"$byline"}]},"lengthText":{"runs":[{"text":"$length"}]},
               "navigationEndpoint":${config(type)}}}"""

        // each pick as YouTube Music gives it: the song (its audio) with its video as a counterpart, or the video itself
        val NEXT = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[
              ${item("omv1", "MUSIC_VIDEO_TYPE_OMV", "Bright Lights (Official Video)", "Nova Rae • 80M views", "3:45")},
              {"playlistPanelVideoWrapperRenderer":{"primaryRenderer":${item("a2", "MUSIC_VIDEO_TYPE_ATV", "Night Drive", "Sol Avenue • Night Drive • 2023", "4:00")},
                 "counterpart":[{"counterpartRenderer":${item("v2", "MUSIC_VIDEO_TYPE_OMV", "Night Drive (Official Video)", "Sol Avenue • 12M views", "4:02")}}]}},
              ${item("a3", "MUSIC_VIDEO_TYPE_ATV", "Low Tide", "Mara Lux • Low Tide • 2022", "3:30")},
              ${item("v4", "MUSIC_VIDEO_TYPE_OMV", "Halo", "Juno • 3M views", "3:10")},
              {"playlistPanelVideoWrapperRenderer":{"primaryRenderer":${item("v4", "MUSIC_VIDEO_TYPE_OMV", "Halo", "Juno • 3M views", "3:10")},
                 "counterpart":[{"counterpartRenderer":${item("a4", "MUSIC_VIDEO_TYPE_ATV", "Halo", "Juno • Halo • 2021", "3:08")}}]}}
            ]}}}}}}]}}}}}"""
    }
}

class MusicVideosTest {
    private val song = MusicItem("catalog", MusicKind.TRACK, "s1", title = "Bright Lights", artist = "Nova Rae, Kit")

    @Test
    fun `a song's own music video is the official one that names it, not a live, lyric or fan's video`() {
        val web = VideoWeb()
        val yt = YouTubeUpNext(web, { "au" }, { 1_765_800_000_000L })
        val v = yt.videoOf(song)!!
        assertEquals("omv1", v.id)
        assertEquals(MusicKind.VIDEO, v.kind)
        assertEquals(MusicVideos.YOUTUBE, v.src)
        assertEquals("Nova Rae", v.artist)
        assertEquals(225, v.duration)
        assertEquals("https://i.ytimg.com/vi/omv1/mqdefault.jpg", v.art)
        // asked as YouTube Music's video search, of the first artist and the title
        val body = web.posted.first()
        assertTrue(body.contains(YouTubeUpNext.VIDEOS_ONLY) && body.contains("\"query\":\"Nova Rae Bright Lights\""))
        // a song whose name says live keeps its live video
        val live = MusicItem("catalog", MusicKind.TRACK, "s2", title = "Bright Lights (Live at Wembley)", artist = "Nova Rae")
        assertTrue(MusicVideos.legit(MusicVideos.youtube("live", "Bright Lights (Live at Wembley)", "Nova Rae"), true, live))
        // YouTube's "Artist - Topic" channels hold the audio only
        assertFalse(MusicVideos.legit(MusicVideos.youtube("t", "Bright Lights", "Nova Rae - Topic"), false, song))
        // not official, but on the artist's VEVO with the song's name
        assertTrue(MusicVideos.legit(MusicVideos.youtube("vevo", "Bright Lights", "NovaRaeVEVO"), false, song))
    }

    @Test
    fun `no music video when YouTube has none that is the song's`() {
        val yt = YouTubeUpNext(VideoWeb(), { "au" }, { 1_765_800_000_000L })
        assertNull(yt.videoOf(MusicItem("catalog", MusicKind.TRACK, "s3", title = "Undertow", artist = "Nova Rae")))
    }

    @Test
    fun `a search finds official music videos by the artist or the song, live ones only when asked for`() {
        val yt = YouTubeUpNext(VideoWeb(), { "au" }, { 1_765_800_000_000L })
        assertEquals(listOf("omv1", "omv2"), yt.searchVideos("nova rae").map { it.id })
        assertEquals(listOf("live", "omv1", "omv2"), yt.searchVideos("bright lights live").map { it.id })
        // the artist's own videos (the Music Videos tab's "… on YouTube" row)
        assertEquals(listOf("omv1", "omv2"), yt.artistVideos("Nova Rae").map { it.id })
    }

    @Test
    fun `YouTube's picks after a video are each pick's official video, in order, none twice`() {
        val web = VideoWeb()
        val yt = YouTubeUpNext(web, { "au" }, { 1_765_800_000_000L })
        val next = yt.videosAfter("omv1")
        // the video itself out; Night Drive's video from its counterpart; Low Tide has none; Halo once
        assertEquals(listOf("v2", "v4"), next.map { it.id })
        assertEquals("Night Drive (Official Video)", next[0].title)
        assertEquals("Sol Avenue", next[0].artist)
        assertTrue(web.posted.last().contains("\"playlistId\":\"RDAMVMomv1\""))
        assertFalse(web.posted.last().contains("isAudioOnly"))
    }

    @Test
    fun `Up Next leaves out what played, what is queued and the same song's other videos`() {
        val played = listOf(MusicVideos.youtube("omv1", "Bright Lights (Official Video)", "Nova Rae"))
        val picks = listOf(
            MusicVideos.youtube("omv1", "Bright Lights (Official Video)", "Nova Rae"),
            MusicVideos.youtube("other", "Bright Lights (Official Music Video)", "Nova Rae"),
            MusicVideos.youtube("v2", "Night Drive (Official Video)", "Sol Avenue"),
            MusicVideos.youtube("v2", "Night Drive (Official Video)", "Sol Avenue"),
            MusicVideos.youtube("v4", "Halo", "Juno"),
        )
        assertEquals(listOf("v2", "v4"), MusicVideos.upNext(picks, played).map { it.id })
        assertEquals(listOf("v2"), MusicVideos.upNext(picks, played, queued = listOf(MusicVideos.youtube("h", "Halo", "Juno"))).map { it.id })
    }

    @Test
    fun `Up Next takes only official videos of a song, ten at a time`() {
        val picks = listOf(
            MusicVideos.youtube("a", "Alive (Official Video)", "Sol Avenue", 230),
            MusicVideos.youtube("b", "Night Drive (Live at Wembley)", "Sol Avenue", 300),
            MusicVideos.youtube("c", "Halo", "Juno - Topic", 200),
            MusicVideos.youtube("d", "Teaser", "Juno", 30),
            MusicVideos.youtube("e", "Ten Year Mix", "Juno", 3600),
            MusicVideos.youtube("f", "Glow", "Mira", 0),
        )
        // "live" as a word, not in "Alive"; a Topic channel's audio, a Short or a mix are left out; no length: kept
        assertEquals(listOf("a", "f"), MusicVideos.upNext(picks, emptyList()).map { it.id })
        val many = (1..15).map { MusicVideos.youtube("m$it", "Song $it", "Artist $it", 200) }
        assertEquals(MusicVideos.MORE, MusicVideos.upNext(many, emptyList()).size)
    }

    @Test
    fun `a video kept and read back stays a video`() {
        val v = MusicVideos.youtube("omv1", "Bright Lights", "Nova Rae", 225)
        assertEquals(v, MusicItem.of(v.toJson()))
    }
}
