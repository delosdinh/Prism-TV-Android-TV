package com.prismtv.core.servers

import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.accounts.Web
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Rows
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServersTest {
    private val kept = mutableMapOf<String, String>()
    private val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })

    private val plexServers = """[{"provides":"server","owned":true,"accessToken":"srvtok",
        "connections":[{"uri":"http://10.0.0.5:32400","local":true,"relay":false}]}]"""

    private val onDeck = """{"MediaContainer":{"Metadata":[
        {"type":"episode","ratingKey":"77","title":"The Pilot","grandparentTitle":"A Show","parentIndex":1,"index":2,
         "duration":3000000,"viewOffset":1500000,"grandparentThumb":"/t/show","grandparentArt":"/a/show","thumb":"/t/ep","summary":"S"},
        {"type":"movie","ratingKey":"88","title":"A Film","year":2021,"duration":6000000,"thumb":"/t/f","art":"/a/f"},
        {"type":"season","ratingKey":"99","title":"Season 3"}]}}"""

    private fun servers(web: Web, now: () -> Long = { 1_000L }): MediaServers =
        MediaServers(web, Plex(web, keep), MediaServer(MediaServer.JELLYFIN, web, keep), MediaServer(MediaServer.EMBY, web, keep), clock = now)

    @Test
    fun theServersHubHasItsElevenRowsInTheAddOnsOrder() {
        val ids = Rows.DEFAULTS.getValue("servers").map { it.id }
        assertEquals(11, ids.size)
        assertEquals("plex_ondeck", ids.first())
        assertEquals("emby_episodes", ids.last())
        assertEquals("Jellyfin · Next Up", Rows.title("jellyfin_nextup"))
    }

    @Test
    fun noServerSignedInGivesEmptyRowsAndNothingIsAsked() {
        val web = Web { _, _, _ -> HttpAnswer(200, "{}") }
        val s = servers(web)
        assertFalse(s.signedIn())
        assertEquals(emptyList<Any>(), s.row("plex_ondeck"))
        assertEquals(emptyList<Any>(), s.row("jellyfin_resume"))
        assertNull(s.row("trending_movies"))
        assertTrue(web.asked.isEmpty())
    }

    @Test
    fun plexRowsAreFilmsAndEpisodesWithTheShowsPicturesAndThePlaceKept() {
        kept[Plex.TOKEN] = """{"token":"tok"}"""
        val web = Web { _, url, _ ->
            when {
                url.contains("/resources") -> HttpAnswer(200, plexServers)
                url.endsWith("/identity") -> HttpAnswer(200, "{}")
                url.endsWith("/library/onDeck") -> HttpAnswer(200, onDeck)
                else -> HttpAnswer(404, "")
            }
        }
        val s = servers(web)
        val row = s.row("plex_ondeck")!!
        assertEquals(2, row.size)
        val ep = row[0]
        assertEquals(Kind.EPISODE, ep.kind)
        assertEquals("A Show", ep.title)
        assertEquals("S1 E2 · The Pilot", ep.subtitle)
        assertEquals(50, ep.progress)
        assertEquals("The Pilot", ep.server!!.episodeName)
        assertEquals("http://10.0.0.5:32400/t/show?X-Plex-Token=srvtok", ep.poster)
        assertEquals("http://10.0.0.5:32400/t/ep?X-Plex-Token=srvtok", ep.landscape)
        assertEquals("server:plex:88", row[1].key)
        assertEquals(Kind.MOVIE, row[1].kind)
        // kept a while: asked once
        val asked = web.asked.size
        s.row("plex_ondeck")
        assertEquals(asked, web.asked.size)
        s.forget()
        s.row("plex_ondeck")
        assertTrue(web.asked.size > asked)
    }

    @Test
    fun aPlexFilePlaysWithTheTokenInAHeaderAndItsTimelineGoesBack() {
        kept[Plex.TOKEN] = """{"token":"tok"}"""
        val web = Web { _, url, _ ->
            when {
                url.contains("/resources") -> HttpAnswer(200, plexServers)
                url.endsWith("/identity") -> HttpAnswer(200, "{}")
                url.endsWith("/library/metadata/88") -> HttpAnswer(200, """{"MediaContainer":{"Metadata":[{"type":"movie","ratingKey":"88",
                    "viewOffset":61000,"duration":6000000,"Media":[{"Part":[{"key":"/library/parts/5/file.mkv"}]}]}]}}""")
                url.contains("/:/timeline") -> HttpAnswer(200, "")
                else -> HttpAnswer(404, "")
            }
        }
        val s = servers(web)
        val got = s.stream(com.prismtv.core.browse.ServerRef("plex", "88"))!!
        assertEquals("http://10.0.0.5:32400/library/parts/5/file.mkv", got.url)
        assertEquals("srvtok", got.headers["X-Plex-Token"])
        assertFalse("Accept" in got.headers)
        assertEquals(61_000L, got.resumeMs)
        assertTrue(s.report(com.prismtv.core.browse.ServerRef("plex", "88"), "pause", 62_000, 6_000_000, paused = true))
        val (method, link, headers) = web.asked.last()
        assertEquals("POST", method)
        assertTrue(link, link.startsWith("http://10.0.0.5:32400/:/timeline?ratingKey=88&key=%2Flibrary%2Fmetadata%2F88&state=paused&time=62000&duration=6000000"))
        assertTrue(headers.containsKey("X-Plex-Client-Identifier"))
    }

    @Test
    fun jellyfinRowsTakeBothShapesOfAnswerAndPlayTheFileAsItIs() {
        kept["jellyfin_login"] = """{"url":"http://srv:8096","token":"jt","user_id":"u1","user":"me"}"""
        val web = Web { _, url, _ ->
            when {
                url.startsWith("http://srv:8096/Users/u1/Items/Resume") -> HttpAnswer(200, """{"Items":[{"Type":"Movie","Id":"m1","Name":"Film",
                    "ProductionYear":2020,"RunTimeTicks":60000000000,"UserData":{"PlaybackPositionTicks":15000000000},"ImageTags":{"Thumb":"x"},
                    "BackdropImageTags":["b"]}]}""")
                url.startsWith("http://srv:8096/Users/u1/Items/Latest") -> HttpAnswer(200, """[{"Type":"Episode","Id":"e1","Name":"Ep",
                    "SeriesName":"Show","SeriesId":"s1","ParentIndexNumber":2,"IndexNumber":3,"ImageTags":{}},{"Type":"Series","Id":"x"}]""")
                url.startsWith("http://srv:8096/Users/u1/Items/m1") -> HttpAnswer(200, """{"Id":"m1","UserData":{"PlaybackPositionTicks":15000000000},
                    "RunTimeTicks":60000000000,"MediaSources":[{"Id":"src9","Container":"mkv,webm"}]}""")
                url.startsWith("http://srv:8096/Sessions/Playing") -> HttpAnswer(204, "")
                else -> HttpAnswer(404, "")
            }
        }
        val s = servers(web)
        assertTrue(s.signedIn())
        val film = s.row("jellyfin_resume")!!.single()
        assertEquals("Film", film.title)
        assertEquals(25, film.progress)
        assertEquals("http://srv:8096/Items/m1/Images/Thumb?maxWidth=800&quality=90", film.landscape)
        assertEquals("http://srv:8096/Items/m1/Images/Backdrop/0?maxWidth=1920&quality=90", film.fanart)
        val ep = s.row("jellyfin_episodes")!!.single()
        assertEquals("Show", ep.title)
        assertEquals("S2 E3 · Ep", ep.subtitle)
        // no picture of its own: the show's backdrop on the wide card
        assertEquals("http://srv:8096/Items/s1/Images/Backdrop/0?maxWidth=1920&quality=90", ep.landscape)

        val got = s.stream(film.server!!)!!
        assertEquals("http://srv:8096/Videos/m1/stream.mkv?static=true&MediaSourceId=src9", got.url)
        assertTrue(got.headers.getValue("Authorization").contains("Token=\"jt\""))
        assertEquals(1_500_000L, got.resumeMs)

        assertTrue(s.report(film.server!!, "stop", 90_000, 6_000_000, paused = false))
        assertEquals("http://srv:8096/Sessions/Playing/Stopped", web.asked.last().second)
        val sent = parseJson(web.bodies.last()) as JsonObject
        assertEquals("m1", sent("ItemId").str)
        assertEquals(900_000_000L, sent("PositionTicks").long)
        s.report(film.server!!, "start", 0, 6_000_000, paused = false)
        assertEquals("http://srv:8096/Sessions/Playing", web.asked.last().second)
        s.report(film.server!!, "progress", 10_000, 6_000_000, paused = false)
        assertEquals("http://srv:8096/Sessions/Playing/Progress", web.asked.last().second)
    }
}
