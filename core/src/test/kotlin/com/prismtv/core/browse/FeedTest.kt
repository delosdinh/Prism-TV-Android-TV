package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedTest {
    private fun page(kind: String, n: Int, fanart: Boolean = true) = """{"results": [${(1..n).joinToString(",") {
        """{"id": $it, "media_type": "$kind", "title": "T$it", "name": "T$it", "poster_path": "/p$it.jpg"${if (fanart && it % 4 != 0) """, "backdrop_path": "/b$it.jpg"""" else ""}}"""
    }}]}"""

    private fun feed(settings: Map<String, String> = emptyMap()): Pair<TmdbFeed, FakeWeb> {
        val web = FakeWeb { url ->
            when {
                "/trending/" in url -> HttpAnswer(200, page(if ("/tv/" in url) "tv" else "movie", 11))
                "/genre/" in url -> HttpAnswer(200, """{"genres": []}""")
                else -> HttpAnswer(200, """{"results": []}""")
            }
        }
        val browse = Browse(Tmdb(web, { TmdbKey(apiKey = "k") }))
        return TmdbFeed(browse) { settings[it].orEmpty() } to web
    }

    @Test
    fun theSpotlightFollowsEachHubsSettingAndKeepsAnEvenNumberWithPictures() {
        val (f, _) = feed(mapOf("spotlight_row" to "trending_all", "spotlight_movies" to "main", "spotlight_tv" to "trending_tv", "spotlight_count" to "10"))
        assertEquals("trending_all", f.spotlightSource("watch"))
        assertEquals("trending_all", f.spotlightSource("movies"))
        assertEquals("trending_tv", f.spotlightSource("tv"))
        assertEquals("trending_all", f.spotlightSource("discover"))
        val spot = runBlocking { f.spotlight("tv") }
        // 11 titles, 8 with a backdrop (every 4th has none), all kept as 8 is even and under 10
        assertEquals(8, spot.size)
        assertTrue(spot.all { it.fanart.isNotEmpty() })
        val (off, web) = feed(mapOf("spotlight_row" to "off"))
        assertTrue(runBlocking { off.spotlight("watch") }.isEmpty())
        assertTrue(web.asked.isEmpty())
    }

    @Test
    fun emptyRowsAreLeftOutAndTheRestKeepTheirOrder() {
        val (f, _) = feed()
        val hub = runBlocking { f.hub("discover") }
        // only the trending rows answer: films and shows, in that order (normal rows since 27 Dec 2026)
        assertEquals(listOf("trending_movies", "trending_tv"), hub.rows.map { it.spec.id })
        // then "View All" (actions.view_all)
        assertTrue(hub.rows.all { !it.spec.top10 && Rows.isViewAll(it.titles.last()) })
        // a Top 10 has more pages too: ten, then View All
        val (_, web) = feed()
        val top = runBlocking { Rows.load(Browse(Tmdb(web, { TmdbKey(apiKey = "k") })), hub.rows.first().spec.copy(top10 = true, shape = Shape.POSTER)) }
        assertTrue(top.size == 11 && Rows.isViewAll(top.last()))
    }

    @Test
    fun viewAllEndsTheRowsWithMorePagesAndOpensTheWholeListPageByPage() = runBlocking {
        val (f, web) = feed()
        val hub = f.hub("discover")
        val more = hub.rows.first().titles.last()
        assertEquals("View All", more.title)
        assertEquals(Folder(Rows.ROW, null, "trending_movies"), more.folder)
        assertEquals("Trending Movies", Rows.pageName(more))
        web.asked.clear()
        val second = f.folder(more.folder!!, 2, null)
        assertEquals(11, second.size)
        assertTrue(web.asked.single().first.let { "/trending/movie/" in it && "page=2" in it })
        // rows with one list only (genres, Continue Watching...) have none
        assertTrue(Rows.load(Browse(Tmdb(web, { TmdbKey(apiKey = "k") })), RowSpec("genres_movie", Shape.LANDSCAPE)).none { Rows.isViewAll(it) })
    }

    @Test
    fun aMadeRowOfFiltersEndsInViewAllButAPersonsRowDoesNot() = runBlocking {
        val web = FakeWeb { url ->
            when {
                "/discover/" in url -> HttpAnswer(200, page("movie", 4))
                "/person/" in url -> HttpAnswer(200, """{"id": 5, "name": "P", "combined_credits": {"cast": [{"id": 1, "media_type": "movie", "title": "A", "poster_path": "/a.jpg", "backdrop_path": "/b.jpg"}]}}""")
                else -> HttpAnswer(200, """{"results": [], "genres": []}""")
            }
        }
        val browse = Browse(Tmdb(web, { TmdbKey(apiKey = "k") }))
        val sources = SourceRows(web, com.prismtv.core.net.MemoryCache(), browse, links = { emptyList() }, traktId = { "" })
        val korean = RowSpec.custom(RowQuery("filters", media = "movie", lang = "ko"), title = "Korean films")!!
        val row = Rows.load(browse, korean, sources = sources)
        val more = row.last()
        assertTrue(Rows.isViewAll(more))
        assertEquals("Korean films", Rows.pageName(more))
        assertEquals("ko", Rows.madeQuery(more.folder!!)?.lang)
        val feed = TmdbFeed(browse) { "" }.also { it.sources = sources }
        web.asked.clear()
        assertEquals(4, feed.folder(more.folder!!, 3, null).size)
        assertTrue(web.asked.single().first.let { "/discover/movie" in it && "page=3" in it && "with_original_language=ko" in it })
        val person = RowSpec.custom(RowQuery("person", media = "all", id = 5, name = "P"))!!
        val persons = Rows.load(browse, person, sources = sources)
        assertEquals(listOf(1), persons.map { it.tmdb })
    }

    @Test
    fun theSampleFeedFillsEveryRowWithItsOwnPictures() {
        val hub = runBlocking { SampleFeed.hub("movies") }
        assertEquals(Rows.DEFAULTS.getValue("movies").size, hub.rows.size)
        val pictures = hub.rows.flatMap { r -> r.titles.flatMap { listOf(it.poster, it.fanart, it.landscape) } } + hub.spotlight.map { it.fanart }
        assertTrue(pictures.filter { it.isNotEmpty() }.all { it.startsWith("sample:") || it.startsWith("local:") })
        // the genres row is folder tiles, each opening its genre
        val genres = hub.rows.first { it.spec.id == "genres_movie" }.titles
        assertTrue(genres.all { it.kind == Kind.FOLDER && it.folder?.target == "genre" && it.landscape.isNotEmpty() })
    }

    @Test
    fun aPersonsPageIsTheirWorkMostPopularFirstWithoutTalkShows() {
        val credits = """{"id": 7, "name": "Ada North", "known_for_department": "Acting", "birthday": "1984-05-02",
            "combined_credits": {"cast": [
              {"id": 1, "media_type": "movie", "title": "Small", "popularity": 3, "poster_path": "/a.jpg", "backdrop_path": "/a.jpg"},
              {"id": 2, "media_type": "movie", "title": "Big", "popularity": 90, "poster_path": "/b.jpg", "backdrop_path": "/b.jpg"},
              {"id": 3, "media_type": "tv", "name": "Talk Tonight", "popularity": 99, "genre_ids": [10767], "poster_path": "/c.jpg", "backdrop_path": "/c.jpg"},
              {"id": 4, "media_type": "tv", "name": "The Show", "popularity": 50, "poster_path": "/d.jpg", "backdrop_path": "/d.jpg"},
              {"id": 5, "media_type": "movie", "title": "No Picture", "popularity": 80, "poster_path": "/e.jpg"}
            ], "crew": [
              {"id": 2, "media_type": "movie", "title": "Big", "popularity": 90, "poster_path": "/b.jpg", "backdrop_path": "/b.jpg"}
            ]}}"""
        val web = FakeWeb { url -> if ("/person/7" in url) HttpAnswer(200, credits) else HttpAnswer(200, """{"results": []}""") }
        val f = TmdbFeed(Browse(Tmdb(web, { TmdbKey(apiKey = "k") }))) { "" }
        val page = runBlocking { f.person(Title(kind = Kind.PERSON, tmdb = 7, title = "Ada North")) }!!
        assertEquals("Ada North", page.name)
        assertEquals("Acting  ·  Born 1984", page.line)
        assertEquals(listOf("Big", "Small"), page.movies.map { it.title })
        assertEquals(listOf("The Show"), page.shows.map { it.title })
    }

    @Test
    fun myCollectionsIsLeftOutWhenNothingCanBeFetched() {
        val web = FakeWeb { HttpAnswer(401, """{"status_code": 7}""") }
        val f = TmdbFeed(Browse(Tmdb(web, { TmdbKey() }))) { "" }
        val hub = runBlocking { f.hub("watch") }
        assertTrue(hub.rows.isEmpty())
    }

    @Test
    fun anEpisodesCastIsTheSeasonsThenItsOwnGuests() {
        fun people(part: String, vararg ids: Int) = ids.joinToString(",", "\"$part\": [", "]") { """{"id": $it, "name": "P$it", "character": "R$it", "profile_path": "/f$it.jpg"}""" }
        val web = FakeWeb { url ->
            when {
                "/season/2/episode/3/credits" in url -> HttpAnswer(200, "{${people("cast", 1, 2)}, ${people("guest_stars", 2, 7, 8, 7)}, \"crew\": [{\"id\": 30, \"name\": \"D\", \"job\": \"Director\"}, {\"id\": 31, \"name\": \"C\", \"job\": \"Director of Photography\"}]}")
                "/episode/" in url -> HttpAnswer(404, "{}")
                "/tv/50" in url -> HttpAnswer(200, """{"id": 50, "name": "Show", "aggregate_credits": {"cast": [{"id": 9, "name": "P9", "roles": [{"character": "R9"}]}]}}""")
                "/movie/60" in url -> HttpAnswer(200, """{"id": 60, "title": "Film", "credits": {${people("cast", *(1..45).toList().toIntArray())}, "crew": [{"id": 90, "name": "D", "job": "Director"}, {"id": 91, "name": "W", "job": "Writer"}]}}""")
                else -> HttpAnswer(200, """{"results": []}""")
            }
        }
        val f = TmdbFeed(Browse(Tmdb(web, { TmdbKey(apiKey = "k") }))) { "" }
        val show = Title(kind = Kind.TV, tmdb = 50, title = "Show")
        val here = runBlocking { f.cast(show, 2, 3) }
        // someone in both lists is one of the season's own; a guest named twice is there once
        assertEquals(listOf(1, 2, 7, 8, 30), here.people.map { it.id })
        assertEquals(setOf(7, 8), here.guests)
        assertEquals("R7", here.people[2].role)
        // no list for this episode: the show's cast
        assertEquals(Cast(listOf(Credit(9, "P9", "R9", ""))), runBlocking { f.cast(show, 2, 4) })
        // a film: who directed it, the cast, who wrote it
        assertEquals(listOf(90) + (1..Browse.CAST_MOST) + 91, runBlocking { f.cast(Title(kind = Kind.MOVIE, tmdb = 60, title = "Film")) }.people.map { it.id })
    }
}
