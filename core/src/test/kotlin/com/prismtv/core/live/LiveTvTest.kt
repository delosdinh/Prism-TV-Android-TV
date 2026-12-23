package com.prismtv.core.live

import com.prismtv.core.accounts.Web
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class LiveTvTest {
    private val playlist = """#EXTM3U url-tvg="http://guide.example/epg.xml.gz, http://guide2.example/e.xml"
#EXTINF:-1 tvg-id="BBCOne.uk@SD" tvg-logo="http://logo/1.png" group-title="UK" user-agent="Mozilla/5.0 (KHTML, like Gecko) Chrome/81",BBC One (1080p)
#EXTVLCOPT:http-user-agent=SomeAgent
#EXTVLCOPT:http-referrer=http://ref.example/
http://stream.example/1.m3u8
#EXTINF:-1 tvg-chno="7",Seven
#EXTGRP:Australia
http://stream.example/7.ts
"""

    // two hours at a fixed moment: 2026-11-04 19:00 +10:00 is 09:00 UTC
    private val guideXml = """<?xml version="1.0" encoding="UTF-8"?>
<tv>
 <channel id="BBC.One.HD.uk"><display-name>BBC One</display-name></channel>
 <programme start="20261104190000 +1000" stop="20261104193000 +1000" channel="BBC.One.HD.uk">
  <title lang="en">News &amp; Weather</title>
 </programme>
 <programme start="20261104193000 +1000" stop="20261104203000 +1000" channel="BBC.One.HD.uk">
  <title>Quiz Night</title><sub-title>The Final</sub-title>
  <episode-num system="xmltv_ns">1.4.0/1</episode-num>
 </programme>
 <programme start="20261104193500 +1000" stop="20261104200000 +1000" channel="BBC.One.HD.uk"><title>Twice</title></programme>
 <programme start="20261105190000 +1000" stop="20261105193000 +1000" channel="BBC.One.HD.uk"><title>Tomorrow</title></programme>
 <programme start="20261104190000" stop="20261104200000" channel="seven"><title><![CDATA[Seven <News>]]></title>
  <episode-num system="onscreen">S03E07</episode-num></programme>
</tv>"""

    private val at = Xmltv.parseTime("20261104190000 +1000")!!

    @Test
    fun aPlaylistGivesNamesGroupsHeadersAndTheGuidesItNames() {
        val chans = M3u.parse(playlist)
        assertEquals(2, chans.size)
        val bbc = chans[0]
        assertEquals("BBC One (1080p)", bbc.name)
        assertEquals("UK", bbc.group)
        assertEquals("BBCOne.uk@SD", bbc.tvgId)
        assertEquals(mapOf("User-Agent" to "SomeAgent", "Referer" to "http://ref.example/"), bbc.headers)
        assertEquals(Channels.idOf("http://stream.example/1.m3u8"), bbc.id)
        assertEquals("Australia", chans[1].group)
        assertEquals("7", chans[1].number)
        assertEquals(emptyMap<String, String>(), chans[1].headers)
        assertEquals(listOf("http://guide.example/epg.xml.gz", "http://guide2.example/e.xml"), M3u.guideLinks(playlist))
    }

    @Test
    fun aGuideIsReadAsItComesPlainOrGzippedInItsWindow() {
        for (bytes in listOf(guideXml.toByteArray(), gzip(guideXml.toByteArray()))) {
            val found = Xmltv.read(bytes.inputStream(), at - 3600, at + 12 * 3600)
            val bbc = found.getValue("BBC.One.HD.uk")
            // tomorrow's is outside the window
            assertEquals(listOf("News & Weather", "Quiz Night", "Twice"), bbc.map { it.title })
            assertEquals("S2 E5 · The Final", bbc[1].line)
            assertEquals(at, bbc[0].start)
            assertEquals(at + 1800, bbc[0].stop)
            val seven = found.getValue("seven").single()
            assertEquals("Seven <News>", seven.title)
            assertEquals("S3 E7", seven.line)
            // no offset: UTC
            assertEquals(at + 10 * 3600, seven.start)
        }
    }

    @Test
    fun theGuideMatchesLooselyAndKeepsOneLane() {
        val found = Xmltv.read(guideXml.byteInputStream(), at - 3600, at + 8 * 3600)
        val guide = Guide(found)
        // the playlist says "BBCOne.uk@SD", the guide "BBC.One.HD.uk"
        val progs = guide.of("BBCOne.uk@SD")
        assertEquals(listOf("News & Weather", "Quiz Night"), progs.map { it.title })
        val (now, next) = guide.nowNext("BBCOne.uk@SD", at + 600)
        assertEquals("News & Weather", now!!.title)
        assertEquals("Quiz Night", next!!.title)
        assertEquals(emptyList<Programme>(), guide.of(""))
        assertEquals("bbconeuk", Channels.looseId("BBC.One.HD.uk"))
    }

    @Test
    fun channelsComeFromEveryLinkAndTheXtreamLoginAndAreKept() {
        val settings = mapOf(
            LiveTv.LIVE_ADDONS to "false", LiveTv.M3U_LINKS to "http://lists.example/a.m3u  http://lists.example/a.m3u",
            LiveTv.XTREAM_SERVER to "xt.example:8080", LiveTv.XTREAM_USER to "me", LiveTv.XTREAM_PASS to "p w",
        )
        val web = Web { _, url, _ ->
            when {
                url == "http://lists.example/a.m3u" -> HttpAnswer(200, playlist)
                url.contains("action=get_live_categories") -> HttpAnswer(200, """[{"category_id":"3","category_name":"Sport"}]""")
                url.contains("action=get_live_streams") -> HttpAnswer(200, """[{"name":"Sport One","stream_id":42,"category_id":"3","epg_channel_id":"sport1","stream_icon":"http://i/s.png","num":5}]""")
                url.startsWith("http://guide.example/") -> HttpAnswer(200, guideXml)
                url.startsWith("http://guide2.example/") -> HttpAnswer(404, "")
                url.startsWith("http://xt.example:8080/xmltv.php") -> HttpAnswer(200, "<tv></tv>")
                else -> HttpAnswer(404, "")
            }
        }
        var now = 1_000_000L
        val live = LiveTv(web, MemoryCache(), { settings[it].orEmpty() }, clock = { now })
        assertEquals(listOf(LiveTv.M3U, LiveTv.XTREAM), live.sources())
        val chans = live.channels()
        assertEquals(listOf("BBC One (1080p)", "Seven", "Sport One"), chans.map { it.name })
        val sport = chans[2]
        assertEquals("Sport", sport.group)
        assertEquals("http://xt.example:8080/live/me/p%20w/42.ts", sport.url)
        assertEquals("5", sport.number)
        // kept: nothing asked again
        val asked = web.asked.size
        live.channels()
        assertEquals(asked, web.asked.size)
        // the guides: typed none, the playlist names two, the Xtream server has its own
        assertEquals(listOf("http://guide.example/epg.xml.gz", "http://guide2.example/e.xml", "http://xt.example:8080/xmltv.php?username=me&password=p%20w"), live.guideLinks())
        live.guide()
        assertEquals("Could not be read", live.guideState("http://guide2.example/e.xml"))
        assertEquals("No programmes in it", live.guideState("http://xt.example:8080/xmltv.php?username=me&password=p%20w"))
        // after a refresh the sources are read again
        now += 1000
        live.forget()
        live.channels()
        assertTrue(web.asked.size > asked)
    }

    @Test
    fun keptCopiesRoundTrip() {
        val chans = M3u.parse(playlist)
        assertEquals(chans, LiveTv.readChannels(LiveTv.writeChannels(chans)))
        val found = mapOf("x" to listOf(Programme(1, 2, "A", "S1 E1"), Programme(2, 3, "B")))
        assertEquals(found, LiveTv.readGuideText(LiveTv.writeGuide(found)))
        assertNull(Xmltv.parseTime("2026"))
        assertEquals("xt.example", Channels.hostOf("http://me:pw@xt.example/live"))
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
}
