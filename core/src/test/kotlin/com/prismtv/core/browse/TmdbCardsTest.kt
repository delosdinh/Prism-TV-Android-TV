package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.Kept
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The box test of preview 509 (2 Jan 2027): hubs made 650 to 750 MB reading shows' full answers for their logos. */
class TmdbCardsTest {
    private var now = 1_000_000L

    private val show = """{"id": 7, "name": "Harbour", "status": "Returning Series", "number_of_seasons": 2,
        "external_ids": {"imdb_id": "tt7"}, "seasons": [{"season_number": 1, "air_date": "2024-01-01"}],
        "networks": [{"id": 213, "name": "Netflix"}], "next_episode_to_air": {"air_date": "2027-01-09"},
        "aggregate_credits": {"cast": [{"name": "Someone"}]}, "recommendations": {"results": [{"id": 8}]},
        "content_ratings": {"results": [{"iso_3166_1": "AU", "rating": "M"}, {"iso_3166_1": "DE", "rating": "12"}]},
        "images": {"logos": [{"iso_639_1": "en", "file_path": "/en.png"}, {"iso_639_1": "fr", "file_path": "/fr.png"}],
          "posters": [{"iso_639_1": null, "file_path": "/clean.jpg"}, {"iso_639_1": "en", "file_path": "/words.jpg"}],
          "backdrops": [{"iso_639_1": null, "file_path": "/b.jpg"}]}}"""

    private val season = """{"season_number": 1, "episodes": [{"episode_number": 1, "name": "One", "air_date": "2024-01-01",
        "crew": [{"name": "A"}], "guest_stars": [{"name": "B"}]}]}"""

    private fun tmdb(web: FakeWeb, cache: MemoryCache = MemoryCache()) = Tmdb(web, { TmdbKey(apiKey = "k") }, cache, now = { now })

    @Test
    fun aShowsCardLeavesOutCastRecommendationsAndOtherLanguagesPictures() {
        val web = FakeWeb { url -> HttpAnswer(200, if ("/season/" in url) season else show) }
        val t = tmdb(web)
        val card = t.tvCard(7)!!
        assertNull(card["aggregate_credits"])
        assertNull(card["recommendations"])
        assertEquals(listOf("/en.png"), card["images"].obj?.get("logos").objs.map { it["file_path"].str })
        assertEquals(listOf("/clean.jpg"), card["images"].obj?.get("posters").objs.map { it["file_path"].str })
        assertNull(card["images"].obj?.get("backdrops"))
        assertEquals(listOf("AU"), card["content_ratings"].obj?.get("results").objs.map { it["iso_3166_1"].str })
        // what a card shows is the same from the card copy as from the full answer
        val full = Titles.show(t.tv(7)!!)
        val carded = Titles.show(card)
        assertEquals(full.logo, carded.logo)
        assertEquals(full.cert, carded.cert)
        assertEquals(full.imdb, carded.imdb)
        assertEquals(full.state, carded.state)
        assertEquals(full.nextAir, carded.nextAir)
        assertEquals(Titles.cleanPoster(t.tv(7)!!["images"].obj), Titles.cleanPoster(card["images"].obj))
        assertTrue(carded.cast.isEmpty())
        val ep = t.seasonCard(7, 1)!!["episodes"].objs.single()
        assertEquals("One", ep["name"].str)
        assertFalse("crew" in ep || "guest_stars" in ep)
    }

    @Test
    fun aCardIsKeptSmallOnDiskAndInMemorySoTheFullAnswerIsReadOnce() {
        val web = FakeWeb { HttpAnswer(200, show) }
        val cache = MemoryCache()
        val t = tmdb(web, cache)
        t.tvCard(7)
        t.tvCard(7)
        assertEquals(1, web.asked.size)
        val written = (cache.size())
        assertTrue(written > 0)
        // a fresh start (another client over the same kept answers) reads the card copy, not the full answer
        val fullName = "tmdb:/tv/7?append_to_response=${Tmdb.TV_APPEND}&include_image_language=en,null&language=en-AU"
        cache.write(fullName, Kept("{}", now + 86_400_000L))
        val again = tmdb(web, cache).tvCard(7)
        assertEquals("Harbour", again?.get("name").str)
        assertEquals(1, web.asked.size)
    }

    @Test
    fun theMemoryCacheCountsLettersAndLeavesLongAnswersToTheDisk() {
        val c = MemoryCache(limit = 10, maxChars = 10, maxBody = 6)
        c.write("a", Kept("12345", 1))
        c.write("b", Kept("1234", 1))
        assertEquals(9L, c.size())
        // the least recently used goes to make room
        c.write("c", Kept("123", 1))
        assertNull(c.read("a"))
        assertEquals(7L, c.size())
        // too long to keep in memory at all, and an older copy under its name goes
        c.write("b", Kept("1234567", 1))
        assertNull(c.read("b"))
        assertEquals(3L, c.size())
        c.clear()
        assertEquals(0L, c.size())
    }
}
