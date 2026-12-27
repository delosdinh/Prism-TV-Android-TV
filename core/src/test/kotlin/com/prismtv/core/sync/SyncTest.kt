package com.prismtv.core.sync

import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.Nuvio
import com.prismtv.core.accounts.Sync
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.accounts.Web
import com.prismtv.core.browse.Browse
import com.prismtv.core.browse.FakeWeb
import com.prismtv.core.browse.Tmdb
import com.prismtv.core.browse.TmdbKey
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SyncTest {
    private fun pos(ids: Map<String, Any>?, percent: Double, at: String, source: String, show: Map<String, Any>? = null, season: Int? = null, episode: Int? = null) =
        Position((if (show != null) MediaRef.ep(show, season, episode) else MediaRef.movie(ids))!!, percent, at, source)

    // -- the add-on's tests of the combined source (test_v079) ---------------------------------------------------------
    @Test
    fun combinedKeepsEachTitleOnceWithItsLatestPosition() {
        val trakt = listOf(
            pos(mapOf("tmdb" to 603, "imdb" to "tt0133093"), 40.0, "2026-11-10T10:00:00.000Z", "trakt"),
            pos(null, 55.0, "2026-11-12T10:00:00.000Z", "trakt", show = mapOf("tmdb" to 1396, "tvdb" to 81189), season = 2, episode = 3),
        )
        val stremio = listOf(
            pos(mapOf("imdb" to "tt0133093"), 70.0, "2026-11-15T09:00:00.000Z", "stremio"),
            pos(null, 20.0, "2026-11-11T10:00:00.000Z", "stremio", show = mapOf("imdb" to "tt0903747"), season = 2, episode = 3),
            pos(null, 10.0, "2026-11-13T10:00:00.000Z", "stremio", show = mapOf("imdb" to "tt0903747"), season = 2, episode = 4),
        )
        val nuvio = listOf(
            pos(mapOf("tmdb" to 603), 10.0, "2026-11-01T10:00:00.000Z", "nuvio"),
            // knows the show by two numbers: it joins what Trakt (tmdb, tvdb) and Stremio (imdb) hold
            pos(null, 5.0, "2026-11-09T10:00:00.000Z", "nuvio", show = mapOf("tmdb" to 1396, "imdb" to "tt0903747"), season = 2, episode = 3),
        )
        val merged = Merge.playback(listOf(trakt, stremio, nuvio))
        assertEquals(listOf(Triple(true, 70.0, "stremio"), Triple(false, 10.0, "stremio"), Triple(false, 55.0, "trakt")), merged.map { Triple(it.ref.film, it.percent, it.source) })
        assertEquals(mapOf("tmdb" to "603", "imdb" to "tt0133093"), merged[0].ref.ids)
        assertEquals("movie:tmdb:603", merged[0].ref.key())
        assertEquals(setOf("show:tmdb:1396"), merged.filter { !it.ref.film }.map { it.ref.showKey() }.toSet())
        assertEquals(mapOf("tmdb" to "1396", "tvdb" to "81189", "imdb" to "tt0903747"), merged[2].ref.showIds)
        assertEquals(emptyList<Position>(), Merge.playback(listOf(emptyList(), emptyList())))
    }

    @Test
    fun combinedHistoryIsTheUnionWithLatestDatesAndDropsFinishedPositions() {
        val a = Watched()
        val b = Watched()
        a.addMovie(mapOf("tmdb" to 603), "2026-01-01T00:00:00Z")
        b.addMovie(mapOf("imdb" to "tt0133093", "tmdb" to 603), "2026-06-01T00:00:00Z")
        b.addMovie(mapOf("imdb" to "tt0816692"), "2026-02-02T00:00:00Z")
        a.addEpisode(mapOf("tmdb" to 1396), 1, 1, "2026-03-01T00:00:00Z")
        b.addEpisode(mapOf("imdb" to "tt0903747", "tmdb" to 1396), 1, 1, "2026-02-01T00:00:00Z")
        b.addEpisode(mapOf("imdb" to "tt0903747", "tmdb" to 1396), 1, 2, "2026-03-02T00:00:00Z")
        val both = Merge.watched(listOf(a, null, b))
        assertEquals(2, both.movies.size)
        assertEquals("2026-06-01T00:00:00Z", both.movies.getValue("movie:tmdb:603").second)
        assertEquals(listOf("show:tmdb:1396"), both.episodes.keys.toList())
        assertEquals(mapOf((1 to 1) to "2026-03-01T00:00:00Z", (1 to 2) to "2026-03-02T00:00:00Z"), both.episodes.getValue("show:tmdb:1396"))
        val rows = listOf(
            pos(mapOf("imdb" to "tt0133093"), 40.0, "2026-05-01T00:00:00Z", "stremio"),
            pos(mapOf("imdb" to "tt0816692"), 30.0, "2026-09-09T00:00:00Z", "stremio"),
            pos(null, 50.0, "2026-02-15T00:00:00Z", "x", show = mapOf("imdb" to "tt0903747"), season = 1, episode = 1),
            pos(null, 50.0, "2026-04-01T00:00:00Z", "x", show = mapOf("tmdb" to 1396), season = 1, episode = 2),
            pos(null, 50.0, "2026-01-01T00:00:00Z", "x", show = mapOf("tmdb" to 1396), season = 1, episode = 9),
        )
        val kept = Merge.dropFinished(rows, both)
        assertEquals(listOf(true to "2026-09-09T00:00:00Z", false to "2026-04-01T00:00:00Z", false to "2026-01-01T00:00:00Z"), kept.map { it.ref.film to it.pausedAt })
        // and a history survives being kept
        val again = Watched.fromJson(both.toJson())!!
        assertEquals(both.movies.keys, again.movies.keys)
        assertEquals(both.episodes, again.episodes)
    }

    @Test
    fun aKeptHistoryReadsPerShowAsEveryEpisodeAddedOneByOne() {
        val text = """{"movies":[[{"tmdb":603},"2026-01-01"]],
            "episodes":{"show:tmdb:1396":[[1,1,"a"],[1,2,"b"],[null,3,"c"]],"show:imdb:tt1":[[2,5,"d"]],
                        "show:bad":[[1,1,"e"]],"show:empty":[[null,1,"f"]]},
            "show_ids":{"show:tmdb:1396":{"tmdb":1396,"imdb":"tt0903747"},"show:imdb:tt1":{"imdb":"tt1"},
                        "show:bad":{"tmdb":0},"show:empty":{"tvdb":7}}}"""
        val read = Watched.fromJson(text)!!
        val byHand = Watched()
        byHand.addMovie(mapOf("tmdb" to 603), "2026-01-01")
        byHand.addEpisode(mapOf("tmdb" to 1396, "imdb" to "tt0903747"), 1, 1, "a")
        byHand.addEpisode(mapOf("tmdb" to 1396, "imdb" to "tt0903747"), 1, 2, "b")
        byHand.addEpisode(mapOf("tmdb" to 1396, "imdb" to "tt0903747"), null, 3, "c")
        byHand.addEpisode(mapOf("imdb" to "tt1"), 2, 5, "d")
        byHand.addEpisode(mapOf("tmdb" to 0), 1, 1, "e")
        byHand.addEpisode(mapOf("tvdb" to 7), null, 1, "f")
        assertEquals(byHand.toJson(), read.toJson())
        assertEquals(listOf("show:tmdb:1396", "show:imdb:tt1"), read.episodes.keys.toList())
        assertEquals(byHand.showIds, read.showIds)
    }

    // -- Stremio's watched marks: its own examples (the add-on's test_v075) -----------------------------------------
    @Test
    fun watchedFieldReadsStremiosOwnExamples() {
        val videos = (1..9).map { "tt2934286:1:$it" }
        val field = WatchedField.parse("tt2934286:1:5:5:eJyTZwAAAEAAIA==", videos)
        assertTrue(field.has("tt2934286:1:5") && !field.has("tt2934286:1:6"))
        val season3 = listOf(1, 2, 3).flatMap { s -> (1..8).map { "tt7767422:$s:$it" } }
        assertEquals(24, WatchedField.parse("tt7767422:3:8:24:eJz7//8/AAX9Av4=", season3).watchedIds().size)
    }

    @Test
    fun watchedFieldFollowsASeriesThatGainedEpisodesAndSurvivesDamage() {
        // tt1:1:2 and tt1:1:4 watched, anchored on tt1:1:4, 4 episodes in (bits 0b1010)
        val text = "tt1:1:4:4:eJzjAgAACwAL"
        val old = (1..5).map { "tt1:1:$it" }
        assertEquals(listOf("tt1:1:2", "tt1:1:4"), WatchedField.parse(text, old).watchedIds())
        // a special (season 0) is listed before season 1 now: every bit moves one place along
        val now = listOf("tt1:0:1") + old + "tt1:1:6"
        assertEquals(listOf("tt1:1:2", "tt1:1:4"), WatchedField.parse(text, now).watchedIds())
        assertEquals(emptyList<String>(), WatchedField.parse("tt9:1:1:1:eJyTZwAAAEAAIA==", now).watchedIds())
        assertEquals(emptyList<String>(), WatchedField.parse("nonsense", now).watchedIds())
        assertEquals(emptyList<String>(), WatchedField.parse("tt1:1:4:4:not-base64!", now).watchedIds())
        val vids = listOf(
            """{"id":"b","season":1,"episode":2}""", """{"id":"a","season":1,"episode":1}""", """{"id":"s","season":0,"episode":1}""",
            """{"id":"c","season":2,"number":1}""", """{"season":3}""",
        ).map { com.prismtv.core.net.parseJson(it) as kotlinx.serialization.json.JsonObject }
        assertEquals(listOf("s", "a", "b", "c"), WatchedField.orderVideos(vids))
    }

    // -- the services' answers ---------------------------------------------------------------------------------------
    private val kept = mutableMapOf<String, String>()
    private val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })

    @Test
    fun traktPlacesAndHistory() {
        kept[Trakt.CLIENT_ID] = "app"
        kept[Trakt.TOKEN] = """{"access_token":"t","refresh_token":"r","expires_at":9999999999}"""
        val web = Web { _, url, _ ->
            when {
                url.endsWith("/sync/playback/movies") -> HttpAnswer(200, """[{"progress":40.5,"paused_at":"2026-12-01T10:00:00.000Z","type":"movie","movie":{"title":"The Matrix","year":1999,"ids":{"trakt":481,"imdb":"tt0133093","tmdb":603}}}]""")
                url.endsWith("/sync/playback/episodes") -> HttpAnswer(200, """[{"progress":20,"paused_at":"2026-12-02T10:00:00.000Z","type":"episode","episode":{"season":2,"number":3,"ids":{"tmdb":62085}},"show":{"title":"Breaking Bad","ids":{"tmdb":1396,"tvdb":81189}}}]""")
                url.endsWith("/sync/watched/movies") -> HttpAnswer(200, """[{"last_watched_at":"2026-11-01T00:00:00.000Z","movie":{"title":"Inception","ids":{"tmdb":27205}}}]""")
                url.endsWith("/sync/watched/shows") -> HttpAnswer(200, """[{"show":{"ids":{"tmdb":1396}},"seasons":[{"number":1,"episodes":[{"number":1,"last_watched_at":"2026-10-01T00:00:00.000Z"},{"number":2,"last_watched_at":"2026-10-02T00:00:00.000Z"}]}]}]""")
                else -> HttpAnswer(404, "")
            }
        }
        val src = TraktSource(web, Trakt(web, keep))
        val places = src.playback()
        assertEquals(listOf("episode:tmdb:1396:2:3", "movie:tmdb:603"), places.map { it.ref.key() })
        assertEquals(40.5, places[1].percent, 0.001)
        val seen = src.watched()
        assertEquals(setOf("movie:tmdb:27205"), seen.movies.keys)
        assertEquals(setOf(1 to 1, 1 to 2), seen.episodes.getValue("show:tmdb:1396").keys)
    }

    @Test
    fun nuvioPlacesHistoryAndItsWaysOfNamingEpisodes() {
        // a sign-in that does not run out (its access token's "exp" far ahead)
        val claims = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u1","exp":9999999999}""".toByteArray())
        kept[Nuvio.TOKEN] = """{"access_token":"h.$claims.s","refresh_token":"r"}"""
        val web = Web { _, url, body ->
            when {
                url.endsWith("/rpc/sync_pull_watch_progress") -> HttpAnswer(200, """[
                    {"content_id":"tt0133093","content_type":"movie","position":3600000,"duration":8160000,"last_watched":1764583200000},
                    {"content_id":"tmdb:1396","content_type":"series","video_id":"tmdb:1396:2:3","position":600000,"duration":2820000,"last_watched":1764669600000},
                    {"content_id":"tt0903747","content_type":"series","progress_key":"tt0903747_s3e1","position":1,"duration":0}
                ]""")
                url.endsWith("/rpc/sync_pull_watched_items") -> {
                    assertTrue("\"p_page_size\":900" in body)
                    HttpAnswer(200, """[{"content_id":"tt0816692","content_type":"movie","watched_at":1764000000000},{"content_id":"tt0903747","content_type":"series","season":1,"episode":1,"watched_at":1764000000000}]""")
                }
                else -> HttpAnswer(404, "")
            }
        }
        val tmdbOf = mapOf("tt0133093" to 603, "tt0903747" to 1396)
        val src = NuvioSource(web, Nuvio(web, keep, "pk"), { tmdbOf[it] })
        val places = src.playback()
        assertEquals(listOf("episode:tmdb:1396:2:3", "movie:tmdb:603"), places.map { it.ref.key() })
        assertEquals("2025-12-02T10:00:00.000Z", places[0].pausedAt)
        assertEquals(44.1, places[1].percent, 0.1)
        val seen = src.watched()
        assertEquals(setOf("movie:imdb:tt0816692"), seen.movies.keys)
        assertEquals(setOf(1 to 1), seen.episodes.getValue("show:tmdb:1396").keys)
    }

    @Test
    fun aNuvioShowsNumbersAreLookedUpOnceNotOncePerEpisode() {
        val claims = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u1","exp":9999999999}""".toByteArray())
        kept[Nuvio.TOKEN] = """{"access_token":"h.$claims.s","refresh_token":"r"}"""
        val rows = (1..5).flatMap { s -> (1..10).map { e -> """{"content_id":"tt0903747","content_type":"series","season":$s,"episode":$e,"watched_at":1764000000000}""" } } +
            """{"content_id":"tt0816692","content_type":"movie","watched_at":1764000000000}"""
        val web = Web { _, url, _ ->
            if (url.endsWith("/rpc/sync_pull_watched_items")) HttpAnswer(200, rows.joinToString(",", "[", "]")) else HttpAnswer(404, "")
        }
        val asked = HashMap<String, Int>()
        val seen = NuvioSource(web, Nuvio(web, keep, "pk"), { asked.merge(it, 1, Int::plus); if (it == "tt0903747") 1396 else null }).watched()
        assertEquals(50, seen.episodes.getValue("show:tmdb:1396").size)
        assertEquals(setOf("movie:imdb:tt0816692"), seen.movies.keys)
        // warm() asks each title once ahead; building the list asks each once more at most
        assertTrue(asked.toString(), asked.values.all { it <= 2 })
    }

    @Test
    fun theNuvioProfileChosenIsTheOneAskedFor() {
        val claims = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u1","exp":9999999999}""".toByteArray())
        kept[Nuvio.TOKEN] = """{"access_token":"h.$claims.s","refresh_token":"r"}"""
        val web = Web { _, url, _ ->
            when {
                url.endsWith("/rpc/sync_pull_profiles") -> HttpAnswer(200, """[{"profile_index":2,"name":"Kids"},{"profile_index":1,"name":"Trung"}]""")
                url.endsWith("/rpc/sync_pull_watch_progress") -> HttpAnswer(200, "[]")
                else -> HttpAnswer(404, "")
            }
        }
        val nuvio = Nuvio(web, keep, "pk")
        assertEquals(listOf(1 to "Trung", 2 to "Kids"), nuvio.profiles())
        assertEquals(1, nuvio.profile)
        kept[Nuvio.PROFILE] = "2"
        assertEquals(2, nuvio.profile)
        NuvioSource(web, nuvio, { null }).playback()
        assertTrue(web.bodies.last(), "\"p_profile_id\":2" in web.bodies.last())
    }

    // -- the rows ----------------------------------------------------------------------------------------------------
    private class Fake(override val name: String, var places: List<Position>, var history: Watched = Watched()) : SyncSource {
        var asked = 0
        override fun ready() = true
        override fun playback(): List<Position> {
            asked++
            return places
        }
        override fun watched() = history
    }

    private val tmdbWeb = FakeWeb { url ->
        val path = url.substringAfter("/3").substringBefore('?')
        when (path) {
            "/movie/603" -> HttpAnswer(200, """{"id":603,"title":"The Matrix","runtime":136,"backdrop_path":"/m.jpg","poster_path":"/mp.jpg","release_date":"1999-03-31"}""")
            "/tv/1396" -> HttpAnswer(200, """{"id":1396,"name":"Breaking Bad","backdrop_path":"/b.jpg","poster_path":"/bp.jpg","seasons":[{"season_number":1,"episode_count":2},{"season_number":2,"episode_count":2}]}""")
            "/tv/1396/season/1" -> HttpAnswer(200, """{"episodes":[{"season_number":1,"episode_number":1,"name":"Pilot","air_date":"2008-01-20","runtime":58},{"season_number":1,"episode_number":2,"name":"Cat's in the Bag","air_date":"2008-01-27","runtime":48}]}""")
            "/tv/1396/season/2" -> HttpAnswer(200, """{"episodes":[{"season_number":2,"episode_number":1,"name":"Seven Thirty-Seven","air_date":"2009-03-08","runtime":47},{"season_number":2,"episode_number":2,"name":"Grilled","air_date":"2009-03-15","runtime":47}]}""")
            "/tv/1399" -> HttpAnswer(200, """{"id":1399,"name":"Game of Thrones","backdrop_path":"/g.jpg","poster_path":"/gp.jpg","seasons":[{"season_number":1,"episode_count":3}]}""")
            "/tv/1399/season/1" -> HttpAnswer(200, """{"episodes":[{"season_number":1,"episode_number":1,"name":"Winter Is Coming","air_date":"2011-04-17","runtime":62},{"season_number":1,"episode_number":2,"name":"The Kingsroad","air_date":"2011-04-24","runtime":56},{"season_number":1,"episode_number":3,"name":"Lord Snow","air_date":"2027-05-01","runtime":58}]}""")
            else -> HttpAnswer(404, "{}")
        }
    }

    @Test
    fun rowsFollowTheMainSourceAndThisBox() = runBlocking {
        var now = java.time.Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        kept[Sync.MAIN] = "trakt"
        val sync = Sync(keep) { it == "trakt" }
        val history = Watched().apply {
            addEpisode(mapOf("tmdb" to 1396), 1, 1, "2026-11-01T00:00:00Z")
            addEpisode(mapOf("tmdb" to 1396), 1, 2, "2026-11-02T00:00:00Z")
            addEpisode(mapOf("tmdb" to 1399), 1, 1, "2026-11-03T00:00:00Z")
            addMovie(mapOf("tmdb" to 603), "2026-10-01T00:00:00Z")
        }
        val trakt = Fake("trakt", listOf(pos(null, 30.0, "2026-11-05T00:00:00Z", "trakt", show = mapOf("tmdb" to 1399), season = 1, episode = 2)), history)
        var box = listOf(pos(mapOf("tmdb" to 603), 50.0, "2026-11-06T00:00:00Z", "box"))
        val data = WatchData(sync, mapOf("trakt" to trakt), MemoryCache(), local = { box }, clock = { now }, background = { it() })
        val rows = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())), today = { LocalDate.parse("2026-12-09") })

        // this box's film and the account's episode; the episode's show waits in Continue Watching, not in Next
        assertEquals(listOf("The Matrix" to 50), rows.continueMovies().map { it.title to it.progress })
        assertEquals("1h 8m left", rows.continueMovies()[0].subtitle)
        val eps = rows.continueEpisodes()
        assertEquals(listOf("The Kingsroad" to "S1 E2 · 39 min left"), eps.map { it.title to it.subtitle })
        // Breaking Bad goes on with season 2; Game of Thrones is in Continue Watching instead
        assertEquals(listOf("S2 E1 · Seven Thirty-Seven"), rows.nextUp().map { it.subtitle })
        assertEquals(listOf("Game of Thrones", "Breaking Bad"), rows.recentShows().map { it.title })
        assertEquals(listOf("The Matrix"), rows.recentMovies().map { it.title })
        assertEquals(1, trakt.asked)                    // the places were kept, not asked again for each row

        // finished here: out of Continue Watching at once, and Next Episodes moves on (S1 E3 hasn't aired yet)
        data.stopped(MediaRef.ep(mapOf("tmdb" to 1399), 1, 2), 96.0)
        box = emptyList()
        assertEquals(emptyList<String>(), rows.continueEpisodes().map { it.title })
        assertEquals(listOf("S2 E1 · Seven Thirty-Seven"), rows.nextUp().map { it.subtitle })
        // for the notifications, S1 E3 (out in May) stays when it comes within 45 days
        val later = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())), today = { LocalDate.parse("2027-04-28") })
        assertEquals(listOf("S1 E3 · Sat 1 May", "S2 E1 · Seven Thirty-Seven"), later.nextUp(includeUpcoming = true).map { it.subtitle })
        assertEquals(listOf("S2 E1 · Seven Thirty-Seven"), later.nextUp().map { it.subtitle })
        assertEquals(listOf("S2 E1 · Seven Thirty-Seven"), rows.nextUp(includeUpcoming = true).map { it.subtitle })
        // the account is asked again behind the kept copy once it is stale
        now += 200_000
        trakt.places = emptyList()
        val asked = trakt.asked
        rows.continueEpisodes()
        assertEquals(asked + 1, trakt.asked)
    }

    @Test
    fun playTargetsMarksAndHiddenCards() = runBlocking {
        kept[Sync.MAIN] = "trakt"
        val sync = Sync(keep) { it == "trakt" }
        val history = Watched().apply {
            addEpisode(mapOf("tmdb" to 1396), 1, 1, "2026-11-01T00:00:00Z")
            addEpisode(mapOf("tmdb" to 1396), 1, 2, "2026-11-02T00:00:00Z")
        }
        val trakt = Fake(
            "trakt",
            listOf(
                pos(mapOf("tmdb" to 603), 40.0, "2026-11-06T00:00:00Z", "trakt"),
                pos(null, 30.0, "2026-11-05T00:00:00Z", "trakt", show = mapOf("tmdb" to 1399), season = 1, episode = 2),
            ),
            history,
        )
        val data = WatchData(sync, mapOf("trakt" to trakt), MemoryCache(), background = { it() })
        val hidden = HiddenRows(keep)
        val rows = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())), today = { LocalDate.parse("2026-12-09") }, hidden = { hidden.snapshot() })

        // a film stopped at 40 %: Resume; a show stopped part-way: Resume S1 E2; a show watched to S1 E2: Play S2 E1
        assertEquals(40.0, rows.movieTarget(603).percent, 0.1)
        assertEquals(PlayTarget(1, 2, 30.0), rows.showTarget(1399))
        assertEquals(PlayTarget(2, 1), rows.showTarget(1396))
        assertEquals(null, rows.showTarget(1))
        assertEquals(setOf(1 to 1, 1 to 2), rows.episodeMarks(1396).watched)
        assertEquals(mapOf((1 to 2) to 30), rows.episodeMarks(1399).part)

        // Remove from Continue Watching: gone until it is stopped somewhere else
        val film = rows.continueMovies().single()
        hidden.hide(film.hide!!)
        assertEquals(emptyList<String>(), rows.continueMovies().map { it.title })
        // Remove from Next Episodes: Breaking Bad's S2 E1 stays away
        val next = rows.nextUp().single()
        assertEquals("next_up", next.hide?.row)
        hidden.hide(next.hide!!)
        assertEquals(emptyList<String>(), rows.nextUp().map { it.title })

        // marked unwatched: out of the kept history at once
        data.watched()
        data.marked(listOf(MediaRef.ep(mapOf("tmdb" to 1396), 1, 2)!!), false)
        assertEquals(setOf(1 to 1), data.keptWatched().episodes.getValue("show:tmdb:1396").keys)
    }

    @Test
    fun aShowWatchedAgainMovesOnFromTheEpisodeMarked() = runBlocking {
        // (Trung's list of 27 Dec 2026) Breaking Bad watched to the end in November, watched again in December: S1 E1
        // stopped at 40 % sits in Continue Watching though it was finished, and Next Episodes has nothing
        val now = java.time.Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        kept[Sync.MAIN] = "trakt"
        val sync = Sync(keep) { it == "trakt" }
        val history = Watched().apply {
            for ((s, e) in listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2)) addEpisode(mapOf("tmdb" to 1396), s, e, "2026-11-0${s + e}T00:00:00Z")
        }
        val trakt = Fake("trakt", listOf(pos(null, 40.0, "2026-12-08T00:00:00Z", "trakt", show = mapOf("tmdb" to 1396), season = 1, episode = 1)), history)
        val data = WatchData(sync, mapOf("trakt" to trakt), MemoryCache(), clock = { now }, background = { it() })
        val again = Rewatches(keep) { now }
        val rows = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())), today = { LocalDate.parse("2026-12-09") }, rewatches = { again.snapshot() })
        assertEquals(listOf("Pilot"), rows.continueEpisodes().map { it.title })
        assertEquals(emptyList<String>(), rows.nextUp().map { it.subtitle })

        // Mark episode as watched: only S1 E1, at once (its older date no longer hides that it was finished after the
        // stop), and the show moves on to S1 E2 in Next Episodes and on its page
        val ref = MediaRef.ep(mapOf("tmdb" to 1396), 1, 1)!!
        assertTrue(data.keptHas(ref))
        again.begin(ref.showKey()!!)
        data.marked(listOf(ref), true)
        assertEquals(emptyList<String>(), rows.continueEpisodes().map { it.title })
        assertEquals(listOf("S1 E2 · Cat's in the Bag"), rows.nextUp().map { it.subtitle })
        assertEquals(PlayTarget(1, 2), rows.showTarget(1396))
        // without the note, the same history is a finished show, as before
        val plain = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())), today = { LocalDate.parse("2026-12-09") })
        assertEquals(emptyList<String>(), plain.nextUp().map { it.subtitle })
        // a year on, the note is forgotten
        assertEquals(emptyMap<String, String>(), Rewatches(keep) { now + Rewatches.KEEP_MS + 120_000 }.snapshot())
    }

    @Test
    fun theBoxsOwnPlacesCountWithNoAccount() = runBlocking {
        val sync = Sync(keep) { false }
        val data = WatchData(sync, emptyMap(), MemoryCache(), local = { listOf(pos(mapOf("tmdb" to 603), 25.0, "2026-11-06T00:00:00Z", "box")) }, background = { it() })
        val rows = WatchRows(data, Browse(Tmdb(tmdbWeb, { TmdbKey(apiKey = "k") }, MemoryCache())))
        assertEquals(listOf("The Matrix"), rows.continueMovies().map { it.title })
        assertEquals(emptyList<String>(), rows.nextUp().map { it.title })
    }

    @Test
    fun combinedReadsEveryAccountAndSurvivesOneFailing() {
        kept[Sync.MAIN] = Sync.COMBINED
        val sync = Sync(keep) { it in setOf("trakt", "nuvio", "simkl") }
        val ok = Fake("trakt", listOf(pos(mapOf("tmdb" to 603), 40.0, "2026-11-10T00:00:00Z", "trakt")))
        val nuvio = Fake("nuvio", listOf(pos(mapOf("imdb" to "tt0133093", "tmdb" to 603), 60.0, "2026-11-12T00:00:00Z", "nuvio")))
        val broken = object : SyncSource {
            override val name = "simkl"
            override fun ready() = true
            override fun playback(): List<Position> = throw SyncTrouble("down")
            override fun watched(): Watched = throw SyncTrouble("down")
        }
        val data = WatchData(sync, mapOf("trakt" to ok, "nuvio" to nuvio, "simkl" to broken), MemoryCache(), background = { it() })
        assertEquals("combined", data.source)
        assertEquals(listOf(60.0 to "nuvio"), data.playback().map { it.percent to it.source })
    }
}

class LinkTest {
    @Test
    fun linksForTheLaunchersCardsGoThereAndBack() {
        val film = com.prismtv.core.browse.Title(com.prismtv.core.browse.Kind.MOVIE, 603, "The Matrix", progress = 40)
        val ep = com.prismtv.core.browse.Title(com.prismtv.core.browse.Kind.EPISODE, 1396, "Grilled", season = 2, episode = 2, progress = 12)
        assertEquals("prismtv://play/movie/603?pct=40.0", com.prismtv.core.browse.Link.play(film)!!.text)
        assertEquals("prismtv://play/episode/1396/2/2?pct=12.0", com.prismtv.core.browse.Link.play(ep)!!.text)
        assertEquals("prismtv://title/tv/1396", com.prismtv.core.browse.Link.page(ep)!!.text)
        val back = com.prismtv.core.browse.Link.parse("prismtv://play/episode/1396/2/2?pct=12.0")!!
        assertEquals(listOf<Any?>(true, com.prismtv.core.browse.Kind.EPISODE, 1396, 2, 2, 12.0), listOf(back.play, back.kind, back.tmdb, back.season, back.episode, back.percent))
        assertEquals(com.prismtv.core.browse.Link(false, com.prismtv.core.browse.Kind.MOVIE, 603), com.prismtv.core.browse.Link.parse("prismtv://title/movie/603"))
        assertEquals(null, com.prismtv.core.browse.Link.parse("https://example.com/play/movie/603"))
        assertEquals(null, com.prismtv.core.browse.Link.parse("prismtv://play/tv/1396"))
        assertEquals(null, com.prismtv.core.browse.Link.parse("prismtv://play/movie/abc"))
    }
}
