package com.prismtv.core.play

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentsTest {
    @Test
    fun theQueryNamesTheTitleAndTheEpisode() {
        assertEquals(listOf("tmdb_id" to "1396", "season" to "2", "episode" to "3", "duration_ms" to "2820000"),
            Segments.params(1396, "", 2, 3, film = false, durationS = 2820.0))
        assertEquals(listOf("imdb_id" to "tt0133093"), Segments.params(0, "tt0133093", null, null, film = true))
        assertNull(Segments.params(1396, "", null, null, film = false))
        assertNull(Segments.params(0, "", null, null, film = true))
    }

    @Test
    fun overlappingSubmissionsBecomeOneStretch() {
        val body = """{"intro":[{"start_ms":60000,"end_ms":90000},{"start_ms":89500,"end_ms":95000},{"start_ms":100,"end_ms":1000}],
            "credits":[{"start_ms":2600000}],"recap":[]}"""
        val s = Segments.parse(body, durationS = 2700.0)
        // the 0.9 s one is too short; the two others overlap
        assertEquals(listOf(Segments.Span(60.0, 95.0)), s["intro"])
        assertEquals(listOf(Segments.Span(2600.0, 2700.0)), s["credits"])
        assertEquals(2600.0, Segments.creditsStart(s)!!, 0.0)
        assertEquals("intro" to 95.0, Segments.active(s, 70.0, 2700.0))
        assertNull(Segments.active(s, 94.5, 2700.0))
        assertNull(Segments.active(s, 2650.0, 2700.0, kinds = listOf("intro", "recap")))
    }

    @Test
    fun answersAreKeptAndALengthThatDoesNotMatchIsAskedAgainWithout() {
        val asked = mutableListOf<String>()
        val http = object : Http {
            override fun get(url: String, headers: Map<String, String>): HttpAnswer {
                asked += url
                return if ("duration_ms" in url) HttpAnswer(200, "{}") else HttpAnswer(200, """{"intro":[{"start_ms":5000,"end_ms":65000}]}""")
            }
        }
        val cache = MemoryCache()
        val q = Segments.params(1396, "", 1, 1, film = false, durationS = 2800.0)!!
        val s = Segments.fetch(http, cache, q, 2800.0, now = 0)
        assertEquals(listOf(Segments.Span(5.0, 65.0)), s["intro"])
        assertEquals(2, asked.size)
        assertTrue(asked.all { it.startsWith(Segments.API + "?tmdb_id=1396&season=1&episode=1") })
        // kept: not asked again
        Segments.fetch(http, cache, q, 2800.0, now = 1000)
        assertEquals(2, asked.size)
    }
}
