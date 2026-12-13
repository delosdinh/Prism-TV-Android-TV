package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.parseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/** Rows the person makes (the add-on's custom_rows): the same keys, names and TMDb words as the add-on's. */
class CustomRowsTest {
    private val day = LocalDate.of(2026, 12, 13)
    private val korean = RowQuery("filters", media = "tv", genre = 18, genreName = "Drama", lang = "ko", sort = "top", provider = 8, providerName = "Netflix")

    @Test
    fun keysNamesAndDiscoverWordsAreTheAddOns() {
        // worked out with the add-on's own custom_rows.py
        assertEquals("cb81f4b31b", CustomRows.keyOf(korean))
        assertEquals("Top Rated Korean Drama Shows on Netflix", CustomRows.describe(korean))
        assertEquals(
            mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to 30, "watch_region" to "AU", "with_genres" to "18",
                "with_original_language" to "ko", "with_watch_monetization_types" to "flatrate", "with_watch_providers" to "8"),
            CustomRows.discoverParams(korean, "AU", day),
        )
        val nineties = RowQuery("filters", media = "movie", decade = 1990, rating = 7, sort = "new")
        assertEquals("c0380b8d7f", CustomRows.keyOf(nineties))
        assertEquals("Newest Movies from the 1990s, 7+", CustomRows.describe(nineties))
        assertEquals(
            mapOf("primary_release_date.gte" to "1990-01-01", "primary_release_date.lte" to "1999-12-31", "sort_by" to "primary_release_date.desc",
                "vote_average.gte" to 7, "vote_count.gte" to 150),
            CustomRows.discoverParams(nineties, "AU", day),
        )
        val pitt = RowQuery("person", id = 287, name = "Brad Pitt", media = "movie")
        assertEquals("ce3b81f30b", CustomRows.keyOf(pitt))
        assertEquals("Brad Pitt · Movies", CustomRows.describe(pitt))
        val a24 = RowQuery("studio", id = 41077, name = "A24", media = "movie")
        assertEquals("c24a1d48a6", CustomRows.keyOf(a24))
        assertEquals(mapOf("with_companies" to "41077", "sort_by" to "popularity.desc"), CustomRows.discoverParams(a24, "AU", day))
        // a name beyond ASCII is keyed as Python writes it (\\u escapes)
        assertEquals("c4845bdfc7", CustomRows.keyOf(RowQuery("list", url = "https://mdblist.com/lists/someone/best-of", name = "Café Picks")))
    }

    @Test
    fun listLinksAreReadAsTheAddOnReadsThem() {
        assertEquals(listOf("mdblist", "someone/best-of"), CustomRows.parseListUrl("https://mdblist.com/lists/someone/best-of"))
        assertEquals(listOf("mdblist_external", "123"), CustomRows.parseListUrl("mdblist.com/lists/u/external/123"))
        assertEquals(listOf("trakt", "a", "b"), CustomRows.parseListUrl("https://trakt.tv/users/a/lists/b?x"))
        assertEquals(listOf("tmdb", "77"), CustomRows.parseListUrl("themoviedb.org/list/77"))
        assertNull(CustomRows.parseListUrl("example.com"))
        assertNull(CustomRows.clean(RowQuery("list", url = "example.com")))
        assertNull(CustomRows.clean(RowQuery("person")))
        assertEquals("Your Trakt list", CustomRows.sourceLabel(RowQuery("list", url = "https://trakt.tv/users/a/lists/b")))
    }

    @Test
    fun aMadeRowIsKeptInTheLayoutAsTheAddOnKeepsIt() {
        val row = RowSpec.custom(korean, shape = Shape.LANDSCAPE)!!
        var l = HomeLayout.addRow(HomeLayout.read(""), "tv", row)
        l = HomeLayout.addRow(l, "tv", RowSpec.custom(korean)!!)
        val n = l.getValue("tv").size
        l = HomeLayout.rename(l, "tv", n - 1, "K-drama")
        val back = HomeLayout.read(HomeLayout.write(l)).getValue("tv").last()
        assertEquals(row.uid, back.uid)
        assertEquals("K-drama", back.title)
        assertEquals(Shape.LANDSCAPE, back.shape)
        assertEquals(korean, back.q)
        assertTrue(HomeLayout.canTop10(back))
        assertEquals(n, HomeLayout.read(HomeLayout.write(l)).getValue("tv").size)
        // a Kodi backup's made row comes across, its key and name made when missing
        val kodi = HomeLayout.read("""{"movies": [{"id": "custom", "shape": "poster", "q": {"type": "person", "id": "287", "name": "Brad Pitt", "media": "movie"}}]}""")
        val made = kodi.getValue("movies").single()
        assertEquals("custom:ce3b81f30b", made.uid)
        assertEquals("Brad Pitt · Movies", made.title)
        // and one that can't make a row is left out
        assertTrue(HomeLayout.read("""{"movies": [{"id": "custom", "q": {"type": "list", "url": "nowhere"}}]}""").getValue("movies").isEmpty())
        // the query goes back in the add-on's shape
        assertEquals(parseJson("""{"type":"filters","media":"tv","genre":18,"provider":8,"lang":"ko","sort":"top","genre_name":"Drama","provider_name":"Netflix"}"""), CustomRows.toJson(korean))
    }

    @Test
    fun aListRowNeedsItsKeyAndATraktListReadsItsTitles() = runBlocking {
        val web = FakeWeb { url ->
            when {
                url.startsWith("https://api.trakt.tv/users/a/lists/b/items") ->
                    HttpAnswer(200, """[{"type": "movie", "movie": {"ids": {"tmdb": 11}}}, {"type": "show", "show": {"ids": {"tmdb": 22}}}, {"type": "person", "person": {}}]""")
                url.contains("/movie/11") -> HttpAnswer(200, """{"id": 11, "title": "A", "poster_path": "/a.jpg"}""")
                url.contains("/tv/22") -> HttpAnswer(200, """{"id": 22, "name": "B", "poster_path": "/b.jpg"}""")
                else -> HttpAnswer(404, "")
            }
        }
        var trakt = ""
        val rows = SourceRows(web, MemoryCache(), Browse(Tmdb(web, { TmdbKey(apiKey = "k") }, MemoryCache())), links = { emptyList() }, traktId = { trakt })
        try {
            rows.custom(RowQuery("list", url = "https://mdblist.com/lists/u/l"))
            fail("an MDBList list without the key")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.startsWith("MDBList lists need your MDBList API key"))
        }
        try {
            rows.custom(RowQuery("list", url = "https://trakt.tv/users/a/lists/b"))
            fail("a Trakt list without an app id")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.startsWith("Trakt lists need your Trakt app ID"))
        }
        trakt = "id"
        val got = rows.custom(RowQuery("list", url = "https://trakt.tv/users/a/lists/b"))
        assertEquals(listOf(11, 22), got.map { it.tmdb })
        assertEquals(listOf(Kind.MOVIE, Kind.TV), got.map { it.kind })
        assertTrue(web.asked.first { it.first.contains("trakt") }.second["trakt-api-key"] == "id")
    }
}
