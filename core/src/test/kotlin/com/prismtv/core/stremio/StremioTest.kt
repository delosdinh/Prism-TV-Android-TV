package com.prismtv.core.stremio

import com.prismtv.core.browse.FakeWeb
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Tmdb
import com.prismtv.core.browse.TmdbKey
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add-on's tests of stremio.py, ported. */
class StremioTest {
    private val manifest = parseJson("""{"id": "org.x", "name": "X", "types": ["movie", "series"], "idPrefixes": ["tt"],
        "resources": ["catalog", {"name": "stream", "types": ["movie", "series"], "idPrefixes": ["tt"]}],
        "catalogs": [{"type": "movie", "id": "top", "name": "Top", "extra": [{"name": "skip"}, {"name": "genre", "options": ["Action", 3]}]},
                     {"type": "series", "id": "req", "name": "Needs search", "extra": [{"name": "search", "isRequired": true}]},
                     {"type": "movie", "id": "old", "genres": ["Drama"], "showInHome": false}]}""").obj!!

    @Test
    fun linksKeepTheirSettingsAtTheEnd() {
        assertEquals("https://a.b/c" to "x=1", Addon.split("stremio://a.b/c/manifest.json?x=1"))
        assertEquals("https://a.b/c/manifest.json?x=1", Addon.manifestUrl("https://a.b/c/?x=1"))
        val addon = Addon("https://a.b/c/manifest.json?cfg=2", manifest)
        assertEquals("https://a.b/c/catalog/movie/top/genre=Sci%20Fi&skip=100.json?cfg=2",
            addon.url("catalog", "movie", "top", linkedMapOf("genre" to "Sci Fi", "skip" to 100, "search" to "")))
        assertEquals("https://a.b/c/stream/series/tt1%3A1%3A2.json?cfg=2", addon.url("stream", "series", Addon.streamId("series", "tt1", 1, 2)))
    }

    @Test
    fun whatAnAddonOffers() {
        val addon = Addon("https://a.b", manifest)
        assertTrue(addon.supports("stream", "movie", "tt123"))
        assertFalse(addon.supports("stream", "movie", "kitsu:1"))
        assertFalse(addon.supports("meta", "movie"))
        val cats = addon.catalogs()
        assertEquals(listOf("top", "req", "old"), cats.map { it.id })
        assertEquals(listOf("Action"), cats[0].options["genre"])
        assertEquals(listOf("search"), cats[1].required)
        assertEquals(listOf("Drama"), cats[2].options["genre"])
        assertFalse(cats[2].showInHome)
        assertEquals("old", cats[2].name)
    }

    @Test
    fun onlyDirectLinksPlayAndTheirHeadersComeAlong() {
        val raw = parseJson("""[{"url": "//cdn.x/a.mkv", "name": "AIO 4K", "description": "Film.2160p",
            "behaviorHints": {"bingeGroup": "g1", "filename": "a.mkv", "videoSize": 123, "proxyHeaders": {"request": {"Referer": "r"}}}},
            {"infoHash": "abc"}, {"url": "magnet:?xt"}, {"ytId": "q"}]""") as kotlinx.serialization.json.JsonArray
        val streams = raw.mapNotNull { Addon.normalise(it, "AIO") }
        assertEquals(1, streams.size)
        with(streams[0]) {
            assertEquals("https://cdn.x/a.mkv", url)
            assertEquals(mapOf("Referer" to "r"), headers)
            assertEquals("g1", bingeGroup)
            assertEquals(123L, size)
            assertEquals("Film.2160p", description)
        }
    }

    @Test
    fun aMetaBecomesACardWithATmdbId() {
        val web = FakeWeb { url ->
            if ("/find/tt9" in url) HttpAnswer(200, """{"tv_results": [{"id": 77}]}""") else HttpAnswer(404, "")
        }
        val tmdb = Tmdb(web, { TmdbKey(apiKey = "k") })
        val byTmdb = Addon.title(parseJson("""{"id": "tmdb:tv:55", "name": "S", "releaseInfo": "2021-", "imdbRating": "8.26", "genres": ["Drama", 4, "Crime", "War"]}""").obj!!, "all", tmdb)!!
        assertEquals(Kind.TV, byTmdb.kind)
        assertEquals(55, byTmdb.tmdb)
        assertEquals(2021, byTmdb.year)
        assertEquals(8.3, byTmdb.rating, 0.001)
        assertEquals(listOf("Drama", "Crime"), byTmdb.genres)
        val byImdb = Addon.title(parseJson("""{"id": "tt9", "name": "Q"}""").obj!!, "all", tmdb)!!
        assertEquals(Kind.TV to 77, byImdb.kind to byImdb.tmdb)
        assertNull(Addon.title(parseJson("""{"id": "kitsu:3"}""").obj!!, "anime", tmdb))
    }
}
