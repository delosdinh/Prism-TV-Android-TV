package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.parseJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home rows from add-ons and collections (the add-on's addon_rows.py and kaptain.py), over made-up answers. */
class SourceRowsTest {
    private val manifest = """{"id": "one", "name": "Add-on One", "catalogs": [
        {"type": "movie", "id": "trend", "name": "Trending"},
        {"type": "series", "id": "trend", "name": "Trending"},
        {"type": "all", "id": "mix", "name": "Mixed"},
        {"type": "movie", "id": "byw1", "name": "Because you watched Alpha"},
        {"type": "movie", "id": "find", "name": "Search", "extra": [{"name": "search", "isRequired": true}]},
        {"type": "tv", "id": "ch", "name": "Channels"}
    ]}"""

    private val collections = """{"collections": [{"id": "c1", "title": "Mega", "folders": [{"id": "f1", "title": "NBC",
        "coverImageUrl": "https://image.tmdb.org/t/p/w300/x.jpg", "tileShape": "POSTER", "sources": [
            {"provider": "tmdb", "tmdbSourceType": "NETWORK", "tmdbId": "6", "mediaType": "TV", "title": "Shows"},
            {"provider": "tmdb", "tmdbSourceType": "DISCOVER", "mediaType": "MOVIE", "title": "Films",
             "sortBy": "vote_average.desc", "filters": {"withGenres": [28], "voteCountGte": 200}},
            {"provider": "trakt", "traktListId": "123", "title": "A Trakt list"}
        ]}]}, {"id": "empty", "title": "No folders", "folders": []}]}"""

    private fun web() = FakeWeb { url ->
        when {
            url == "https://one.example/manifest.json" -> HttpAnswer(200, manifest)
            url == "https://one.example/catalog/movie/trend.json" ->
                HttpAnswer(200, """{"metas": [{"id": "tmdb:11", "type": "movie", "name": "A"}, {"id": "tmdb:12", "type": "movie", "name": "B"}]}""")
            url == "https://one.example/catalog/series/trend.json" ->
                HttpAnswer(200, """{"metas": [{"id": "tmdb:tv:22", "type": "series", "name": "C"}, {"id": "tmdb:11", "type": "movie", "name": "A again"}]}""")
            url == "https://col.example/c.json" -> HttpAnswer(200, collections)
            else -> HttpAnswer(404, "")
        }
    }

    private fun rows(web: FakeWeb, settings: Map<String, String> = emptyMap()) = SourceRows(
        web, MemoryCache(), Browse(Tmdb(web, { TmdbKey(apiKey = "k") }, MemoryCache())),
        links = { listOf("https://one.example/manifest.json") },
        sourceOf = { "Nuvio" },
        setting = { settings[it].orEmpty() },
    )

    @Test
    fun anAddonsCataloguesAreOfferedAsTheAddOnOffersThem() {
        val choices = rows(web()).catalogChoices()
        assertEquals(
            listOf("Because You Watched (Movies)", "Trending (Movies & Shows)", "Trending (Movies)", "Trending (Shows)",
                "Mixed (Movies & Shows)", "Mixed (Movies only)", "Mixed (Shows only)"),
            choices.map { it.title },
        )
        assertTrue(choices.all { it.addon == "Add-on One" && it.source == "Nuvio" })
        assertEquals("true", choices[0].row.live)
        assertEquals(listOf(listOf("movie", "trend"), listOf("series", "trend")), choices[1].row.cats)
        assertEquals(listOf(listOf("all>movie", "mix")), choices[5].row.cats)
        // each row its own key; add-on rows can be a Top 10
        assertEquals(choices.size, choices.map { it.row.uid }.distinct().size)
        assertTrue(HomeLayout.canTop10(choices[1].row))
    }

    @Test
    fun becauseYouWatchedAndRandomListsAreOfferedForFilmsAndShowsAndEachApart() = runBlocking {
        // the Kodi add-on's 0.99.126 (Trung: "add separate rows of each for film and tv"): three rows each
        val manifest = """{"id": "bc", "name": "Lists Maker", "catalogs": [
            {"type": "movie", "id": "byw-m", "name": "Because you watched Alpha"},
            {"type": "series", "id": "byw-s", "name": "Because you watched Beta"},
            {"type": "movie", "id": "random-m", "name": "Random list for you"},
            {"type": "series", "id": "random-s", "name": "Random list for you"}]}"""
        val web = FakeWeb { url ->
            when {
                url == "https://bc.example/manifest.json" -> HttpAnswer(200, manifest)
                url == "https://bc.example/catalog/movie/byw-m.json" -> HttpAnswer(200, """{"metas": [{"id": "tmdb:11", "type": "movie", "name": "A"}]}""")
                url == "https://bc.example/catalog/series/byw-s.json" -> HttpAnswer(200, """{"metas": [{"id": "tmdb:tv:22", "type": "series", "name": "C"}]}""")
                else -> HttpAnswer(404, "")
            }
        }
        val cache = MemoryCache()
        val r = SourceRows(web, cache, Browse(Tmdb(web, { TmdbKey(apiKey = "k") }, cache)), links = { listOf("https://bc.example/manifest.json") }, sourceOf = { "Nuvio" }, setting = { "" })
        val choices = r.catalogChoices()
        assertEquals(
            listOf("Because You Watched (Movies & Shows)", "Because You Watched (Movies)", "Because You Watched (Shows)",
                "Random Lists for You (Movies & Shows)", "Random Lists for You (Movies)", "Random Lists for You (Shows)"),
            choices.map { it.title },
        )
        assertEquals(listOf("true", "true:movie", "true:series", "random", "random:movie", "random:series"), choices.map { it.row.live })
        assertEquals(listOf(listOf("series", "byw-s")), choices[2].row.cats)
        assertEquals(choices.size, choices.map { it.row.uid }.distinct().size)
        // the shows' row follows the shows' lists alone, and is kept as Kodi keeps it ("live" and "live_type")
        assertEquals(listOf(22), r.row(choices[2].row).map { it.tmdb })
        assertEquals(listOf(11, 22), r.row(choices[0].row).map { it.tmdb }.sorted())
        val text = HomeLayout.write(mapOf("tv" to listOf(choices[2].row, choices[4].row)))
        assertTrue(text.contains("\"live_type\":\"series\""))
        assertEquals(listOf(choices[2].row, choices[4].row), HomeLayout.read(text)["tv"])
    }

    @Test
    fun anAddOnRowMergesItsCataloguesAndShowsEachTitleOnce() = runBlocking {
        val r = rows(web())
        val both = r.catalogChoices().first { it.title == "Trending (Movies & Shows)" }.row
        val titles = r.row(both)
        assertEquals(listOf(11, 22, 12), titles.map { it.tmdb })
        assertEquals(listOf(Kind.MOVIE, Kind.TV, Kind.MOVIE), titles.map { it.kind })
    }

    @Test
    fun anAddOnOfManyListsIsAlsoOfferedAsOneRowOfThemAllInThreeKinds() = runBlocking {
        // his friend's Bingecat, 23 Dec 2026: a list for each theme it picks, each offered three ways
        var themes = listOf("Mystery Thrillers", "Remarkable Lives", "Romantic Comedies", "Science Fiction")
        fun manifest() = """{"id": "bc", "name": "Lists Maker - someone", "catalogs": [""" + themes.mapIndexed { i, t ->
            """{"type": "movie", "id": "m$i", "name": "$t"}, {"type": "series", "id": "s$i", "name": "$t"}"""
        }.joinToString(",") + """, {"type": "movie", "id": "byw", "name": "Because you watched Alpha"}]}"""
        val web = FakeWeb { url ->
            when {
                url == "https://bc.example/manifest.json" -> HttpAnswer(200, manifest())
                url.startsWith("https://bc.example/catalog/movie/") -> {
                    val n = url.substringAfterLast("/m").substringBefore(".json").toInt()
                    HttpAnswer(200, """{"metas": [{"id": "tmdb:${100 + n}", "type": "movie", "name": "F$n"}]}""")
                }
                url.startsWith("https://bc.example/catalog/series/") -> {
                    val n = url.substringAfterLast("/s").substringBefore(".json").toInt()
                    HttpAnswer(200, """{"metas": [{"id": "tmdb:tv:${200 + n}", "type": "series", "name": "S$n"}]}""")
                }
                else -> HttpAnswer(404, "")
            }
        }
        val cache = MemoryCache()
        val r = SourceRows(web, cache, Browse(Tmdb(web, { TmdbKey(apiKey = "k") }, cache)), links = { listOf("https://bc.example/manifest.json") }, sourceOf = { "Nuvio" }, setting = { "" })
        val choices = r.catalogChoices()
        assertEquals(listOf("Because You Watched (Movies)", "All Its Lists (Movies & Shows)", "All Its Lists (Movies)", "All Its Lists (Shows)"), choices.take(4).map { it.title })
        val all = choices[1].row
        assertEquals("Lists Maker (Movies & Shows)", all.name)
        assertEquals(8, all.cats.size)
        assertEquals(List(4) { listOf("movie", "m$it") }, choices[2].row.cats)
        assertEquals("all:series", choices[3].row.live)
        // each its own steady key, and it is saved and read back as it was
        assertEquals(choices.size, choices.map { it.row.uid }.distinct().size)
        val back = HomeLayout.read(HomeLayout.write(mapOf("movies" to listOf(choices[2].row))))["movies"]!!.single()
        assertEquals(choices[2].row, back)
        // the row follows the add-on's lists as they change (a new theme comes in)
        assertEquals(setOf(100, 101, 102, 103), r.row(choices[2].row).map { it.tmdb }.toSet())
        themes = themes + "Space Westerns"
        cache.clear()
        assertEquals(setOf(100, 101, 102, 103, 104), r.row(choices[2].row).map { it.tmdb }.toSet())
    }

    @Test
    fun aCollectionIsARowOfItsFoldersAndAFolderHasATabPerSource() = runBlocking {
        val web = web()
        val r = rows(web, mapOf("collections_url" to "https://col.example/c.json", "collections_nuvio" to "false"))
        val choices = r.collectionChoices()
        assertEquals(listOf("Mega"), choices.map { it.title })
        val row = choices[0].row
        assertTrue(row.collection)
        assertEquals(Shape.POSTER, row.shape)
        assertFalse(HomeLayout.canTop10(row))
        val tiles = r.folderTiles("c1")
        assertEquals(1, tiles.size)
        assertEquals(Kind.FOLDER, tiles[0].kind)
        assertEquals("https://image.tmdb.org/t/p/w1280/x.jpg", tiles[0].poster)
        val ref = tiles[0].folder!!.id
        assertEquals(SourceRows.FOLDER, tiles[0].folder!!.target)
        // a Trakt list needs a Trakt app's id: without one it is left out
        assertEquals(listOf("Shows", "Films") to "Mega", r.folderTabs(ref))
        assertNull(r.folderTabs("c1" + SourceRows.SEP + "gone"))
        // the collection file is asked once (kept a day)
        r.collectionChoices()
        assertEquals(1, web.asked.count { it.first == "https://col.example/c.json" })
    }

    @Test
    fun aFoldersFiltersBecomeTmdbsDiscoverWords() {
        val r = rows(web())
        val films = parseJson("""{"sortBy": "vote_average.desc", "filters": {"withGenres": [28], "voteCountGte": 200, "year": 1999}}""") as JsonObject
        assertEquals(
            mapOf("sort_by" to "vote_average.desc", "with_genres" to "28", "vote_count.gte" to "200", "primary_release_year" to "1999"),
            r.discoverParams(films, "movie"),
        )
        // Action is Action & Adventure for shows; an odd sort is TMDb's popular
        val shows = parseJson("""{"sortBy": "drop table", "filters": {"withGenres": "28|18"}}""") as JsonObject
        assertEquals(mapOf("sort_by" to "popularity.desc", "with_genres" to "10759,18"), r.discoverParams(shows, "tv"))
    }

    @Test
    fun addOnAndCollectionRowsAreKeptInTheLayout() {
        val one = RowSpec.addon("https://one.example/manifest.json", listOf(listOf("movie", "trend"), listOf("series", "trend")), "Trending", live = "", srcName = "Add-on One")
        val col = RowSpec.addon(RowSpec.KAPTAIN, listOf(listOf("c1", "")), "Mega", shape = Shape.POSTER, srcName = "Collections")
        var l = HomeLayout.read("")
        l = HomeLayout.addRow(l, "movies", one)
        l = HomeLayout.addRow(l, "movies", one)
        l = HomeLayout.addRow(l, "movies", col)
        val n = l.getValue("movies").size
        l = HomeLayout.setTop10(l, "movies", n - 2, true)
        l = HomeLayout.setTop10(l, "movies", n - 1, true)
        val back = HomeLayout.read(HomeLayout.write(l)).getValue("movies")
        assertEquals(l.getValue("movies").size, back.size)
        val a = back[back.size - 2]
        val c = back.last()
        assertEquals(one.uid, a.uid)
        assertEquals(one.src, a.src)
        assertEquals(one.cats, a.cats)
        assertEquals("Trending", a.title)
        assertEquals("Add-on One", a.srcName)
        assertTrue(a.top10)
        assertTrue(c.collection)
        assertFalse(c.top10)
        assertEquals(Shape.POSTER, c.shape)
    }

    @Test
    fun catalogueTitlesTakeTurns() {
        val a = listOf("a1", "a2", "a3").map { Title(kind = Kind.MOVIE, title = it) }
        val b = listOf("b1").map { Title(kind = Kind.MOVIE, title = it) }
        assertEquals(listOf("a1", "b1", "a2", "a3"), SourceRows.interleave(listOf(a, b)).map { it.title })
    }

    @Test
    fun deadPictureLinksOfAnAddOnAreDroppedForTmdbsAndKeptAsDeadForHalfAnHour() = runBlocking {
        val asked: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
        val web = FakeWeb { url ->
            when {
                url == "https://one.example/manifest.json" -> HttpAnswer(200, manifest)
                url == "https://one.example/catalog/movie/trend.json" -> HttpAnswer(200, """{"metas": [
                    {"id": "tmdb:11", "type": "movie", "name": "A", "poster": "https://rated.example/p/11.jpg", "background": "https://art.example/b/11.jpg"},
                    {"id": "tmdb:12", "type": "movie", "name": "B", "poster": "https://rated.example/p/12.jpg", "logo": "https://down.example/l/12.png"}]}""")
                url == "https://one.example/catalog/series/trend.json" -> HttpAnswer(200, """{"metas": []}""")
                url.startsWith("https://rated.example/") -> { asked += url; HttpAnswer(403, "") }
                url.startsWith("https://art.example/") -> { asked += url; HttpAnswer(206, "x") }
                url.startsWith("https://down.example/") -> { asked += url; HttpAnswer(0, "") }
                url.contains("/movie/11") -> HttpAnswer(200, """{"id": 11, "title": "A", "poster_path": "/a.jpg"}""")
                url.contains("/movie/12") -> HttpAnswer(200, """{"id": 12, "title": "B", "poster_path": "/b.jpg", "backdrop_path": "/bb.jpg"}""")
                else -> HttpAnswer(404, "")
            }
        }
        val r = rows(web)
        val both = r.catalogChoices().first { it.title == "Trending (Movies & Shows)" }.row
        val titles = r.row(both)
        val a = titles.first { it.tmdb == 11 }
        val b = titles.first { it.tmdb == 12 }
        // the rating service's posters all answered "not there": TMDb's instead; the live backdrop stays
        assertTrue(a.poster, a.poster.startsWith("https://image.tmdb.org/") && a.poster.endsWith("/a.jpg"))
        assertEquals("https://art.example/b/11.jpg", a.fanart)
        assertEquals("https://art.example/b/11.jpg", a.landscape)
        assertTrue(b.poster.endsWith("/b.jpg") && b.fanart.endsWith("/bb.jpg"))
        assertTrue(b.landscape.isNotEmpty() && !b.landscape.startsWith("https://rated.example/"))
        // a server that can't be reached proves nothing: its logo is kept
        assertEquals("https://down.example/l/12.png", b.logo)
        // each server's links tried once (three at most), then remembered
        assertEquals(4, asked.size)
        assertTrue(web.asked.toList().filter { it.first.startsWith("https://rated.example/") }.all { it.second["Range"] == "bytes=0-1023" })
        r.row(both)
        assertEquals(4, asked.size)
    }
}
