package com.prismtv.core.live

import com.prismtv.core.accounts.Web
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.parseJson
import com.prismtv.core.stremio.Addon
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    private fun addon(link: String, manifest: String) = Addon(link, parseJson(manifest) as JsonObject)

    // a drama add-on with its own ids: a series catalogue that needs a genre, one that doesn't, and a film catalogue
    private val drama = addon(
        "https://drama.example/abc/manifest.json",
        """{"id": "drama", "name": "Drama Box", "types": ["series"], "idPrefixes": ["dr:"],
            "resources": ["catalog", "meta", {"name": "stream", "types": ["series"], "idPrefixes": ["dr:"]}],
            "catalogs": [
              {"type": "series", "id": "kdrama", "name": "Korean", "extra": [{"name": "genre", "isRequired": true, "options": ["Romance", "Thriller"]}]},
              {"type": "series", "id": "new", "name": "New"},
              {"type": "movie", "id": "films", "name": "Films"}]}""",
    )

    // an add-on with IMDb ids and no live TV: none of its catalogues
    private val films = addon(
        "https://films.example/manifest.json",
        """{"id": "films", "name": "Films", "idPrefixes": ["tt"], "resources": ["catalog"],
            "catalogs": [{"type": "series", "id": "top", "name": "Top series"}]}""",
    )

    private val web = Web { _, url, _ ->
        when {
            url.startsWith("https://drama.example/abc/catalog/series/new.json") -> HttpAnswer(200, """{"metas": [
                {"id": "dr:1", "name": "Moon River", "poster": "p.jpg", "releaseInfo": "2024", "genres": ["Romance", 3, "Comedy"]},
                {"name": "No id"},
                {"id": "tt123", "name": "Known Show", "background": "b.jpg"}]}""")
            url.startsWith("https://drama.example/abc/meta/series/dr%3A1.json") -> HttpAnswer(200, """{"meta": {"description": "Long story", "videos": [
                {"id": "dr:1:2:1", "title": "Second season", "season": 2, "episode": 1},
                {"id": "dr:1:0:9", "name": "Special"},
                {"id": "dr:1:1:2", "season": "1", "number": 2, "thumbnail": "t2.jpg", "released": "2024-03-02T00:00:00Z"},
                {"id": "dr:1:1:1", "title": "Pilot", "season": 1, "episode": 1, "overview": "It starts"}]}}""")
            url.startsWith("https://drama.example/abc/stream/series/dr%3A1%3A1%3A1.json") -> HttpAnswer(200, """{"streams": [{"url": "https://cdn.example/e1.m3u8", "name": "HD"}]}""")
            else -> HttpAnswer(404, "")
        }
    }

    @Test
    fun theSeriesCataloguesOfAddonsWithTheirOwnIds() {
        val cats = Series.categories(listOf(drama, films))
        assertEquals(listOf("Korean · Romance", "Korean · Thriller", "New"), cats.map { it.label })
        assertEquals("Drama Box", cats[0].addonName)
        assertEquals("Romance", cats[0].genre)
        assertEquals("https://drama.example/abc", cats[2].addon)
        assertTrue(Series.ownIds(drama.manifest))
        assertFalse(Series.ownIds(films.manifest))
    }

    @Test
    fun showsAndEpisodesAreReadAndKept() {
        val tv = LiveTv(web, MemoryCache(), { "" }, addons = { listOf(drama, films) })
        val cats = tv.seriesCategories()
        val shows = tv.seriesShows(cats.single { it.cat == "new" })
        assertEquals(listOf("Moon River", "Known Show"), shows.map { it.name })
        assertEquals("2024  ·  Romance, Comedy", shows[0].line)
        assertEquals("b.jpg", shows[1].art)
        assertTrue(shows[1].standard)
        assertFalse(shows[0].standard)
        val eps = tv.seriesEpisodes(shows[0])
        assertEquals(listOf("S1 E1", "S1 E2", "S2 E1", "Episode 2"), eps.episodes.map { it.code })
        assertEquals("Episode 3", eps.episodes[1].title)
        assertEquals("2024-03-02", eps.episodes[1].released)
        assertEquals("Long story", eps.description)
        val asked = web.asked.size
        tv.seriesShows(cats.single { it.cat == "new" })
        tv.seriesEpisodes(shows[0])
        assertEquals(asked, web.asked.size)                         // kept
        assertEquals(listOf("https://cdn.example/e1.m3u8"), tv.episodeStreams(shows[0], eps.episodes[0]).map { it.url })
        // a catalogue that answers nothing isn't kept
        assertEquals(emptyList<SeriesShow>(), tv.seriesShows(cats[0]))
    }
}
