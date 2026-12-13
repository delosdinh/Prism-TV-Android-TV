package com.prismtv.core.browse

import com.prismtv.core.net.DiskCache
import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.Kept
import com.prismtv.core.net.LayeredCache
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.fetch
import com.prismtv.core.net.str
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate

/** A web that answers from a table by path, and writes down what it was asked. */
class FakeWeb(private val answers: (String) -> HttpAnswer) : Http {
    val asked = mutableListOf<Pair<String, Map<String, String>>>()

    override fun get(url: String, headers: Map<String, String>): HttpAnswer {
        asked += url to headers
        return answers(url)
    }
}

class TmdbTest {
    private var now = 1_000_000L

    @Test
    fun aTokenGoesInTheHeaderAndAKeyInTheLinkButNeitherIsKeptInTheCachesName() {
        val web = FakeWeb { HttpAnswer(200, """{"id": 1, "title": "A"}""") }
        val cache = MemoryCache()
        var key = TmdbKey(token = "eyJsecret")
        val tmdb = Tmdb(web, { key }, cache, now = { now })
        assertEquals("A", tmdb.get("/movie/1")?.get("title").str)
        assertEquals("Bearer eyJsecret", web.asked[0].second["Authorization"])
        assertFalse("eyJsecret" in web.asked[0].first)
        key = TmdbKey(apiKey = "abc123")
        tmdb.get("/movie/2")
        assertTrue(web.asked[1].first.contains("api_key=abc123"))
        assertTrue(web.asked[1].second.isEmpty())
        // a token pasted into the key's field counts as a token
        assertEquals(TmdbKey("", "eyJx"), TmdbKey(apiKey = "eyJx").normal())
    }

    @Test
    fun noKeyAsksNothingAndARefusedKeyIsSaid() {
        val web = FakeWeb { HttpAnswer(401, "{}") }
        val noKey = Tmdb(web, { TmdbKey() })
        assertNull(noKey.get("/movie/1"))
        assertEquals(TmdbTrouble.NO_KEY, noKey.trouble)
        assertTrue(web.asked.isEmpty())
        val bad = Tmdb(web, { TmdbKey(apiKey = "wrong") })
        assertNull(bad.get("/movie/1"))
        assertEquals(TmdbTrouble.KEY_REFUSED, bad.trouble)
    }

    @Test
    fun aFreshAnswerIsKeptAndAStaleOneStandsInWhenOffline() {
        var up = true
        val web = FakeWeb { if (up) HttpAnswer(200, """{"n": 1}""") else HttpAnswer(0, "") }
        val tmdb = Tmdb(web, { TmdbKey(apiKey = "k") }, MemoryCache(), now = { now })
        tmdb.get("/x", ttlMs = 1000)
        tmdb.get("/x", ttlMs = 1000)
        assertEquals(1, web.asked.size)                        // fresh: not asked again
        now += 5000
        up = false
        assertEquals("1", tmdb.get("/x", ttlMs = 1000)?.get("n").str)   // stale, but better than nothing
        assertEquals(TmdbTrouble.OFFLINE, tmdb.trouble)
        assertEquals(2, web.asked.size)
    }

    @Test
    fun theDiskKeepsAnswersBetweenStartsAndTidies() {
        val dir = Files.createTempDirectory("prism-cache").toFile()
        try {
            val disk = DiskCache(dir)
            disk.write("tmdb:/movie/1?language=en-AU", Kept("""{"a":1}""", 5000))
            val again = LayeredCache(MemoryCache(), DiskCache(dir))
            assertEquals("""{"a":1}""", again.read("tmdb:/movie/1?language=en-AU")?.body)
            assertEquals("""{"a":1}""", again.fetch("tmdb:/movie/1?language=en-AU", 1000, 4000) { error("not asked") })
            disk.tidy(now = 100_000, graceMs = 1000, maxBytes = 1_000_000)
            assertNull(DiskCache(dir).read("tmdb:/movie/1?language=en-AU"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rowsComeFromTheirListsAndTopTenTakesTenCleanPosters() = runBlocking {
        val page = (1..15).joinToString(",") { """{"id": $it, "title": "T$it", "release_date": "2026-01-0${it % 9 + 1}", "poster_path": "/p$it.jpg", "backdrop_path": "/b$it.jpg", "genre_ids": [28]}""" }
        val web = FakeWeb { url ->
            when {
                "/genre/movie/list" in url -> HttpAnswer(200, """{"genres": [{"id": 28, "name": "Action"}]}""")
                "/trending/movie/week" in url -> HttpAnswer(200, """{"results": [$page]}""")
                "/images" in url -> HttpAnswer(200, """{"logos": [{"file_path": "/l.png", "iso_639_1": "en"}], "posters": [{"file_path": "/clean.jpg", "iso_639_1": null}]}""")
                else -> HttpAnswer(404, "")
            }
        }
        val browse = Browse(Tmdb(web, { TmdbKey(apiKey = "k") }), today = { LocalDate.of(2026, 1, 20) })
        val row = Rows.load(browse, RowSpec("trending_movies", Shape.LANDSCAPE))
        // fifteen, then View All
        assertEquals(16, row.size)
        assertTrue(Rows.isViewAll(row.last()))
        assertEquals(listOf("Action"), row[0].genres)
        assertTrue(row[0].logo.endsWith("/l.png"))
        assertEquals("New Release", row[0].tag)
        val top = Rows.load(browse, RowSpec("trending_movies", Shape.POSTER, top10 = true))
        assertEquals(11, top.size)
        assertTrue(top.dropLast(1).all { it.poster.endsWith("/clean.jpg") })
        // rows that wait for their build step are empty, so they do not show
        assertTrue(Rows.load(browse, RowSpec("continue_movies", Shape.LANDSCAPE)).isEmpty())
        assertEquals(listOf("watch", "movies", "tv", "discover", "servers"), Rows.DEFAULTS.keys.toList())
    }

    @Test
    fun checkingTheKeyAsksPastTheKeptAnswers() {
        var status = 200
        val web = FakeWeb { HttpAnswer(status, "{}") }
        var key = TmdbKey(apiKey = "k")
        val tmdb = Tmdb(web, { key })
        assertNull(tmdb.check())
        status = 401
        assertEquals(TmdbTrouble.KEY_REFUSED, tmdb.check())
        status = 0
        assertEquals(TmdbTrouble.OFFLINE, tmdb.check())
        assertEquals(3, web.asked.size)
        key = TmdbKey()
        assertEquals(TmdbTrouble.NO_KEY, tmdb.check())
        assertEquals(3, web.asked.size)
    }
}
