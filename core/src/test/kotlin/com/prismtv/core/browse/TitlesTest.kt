package com.prismtv.core.browse

import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The add-on's tests of items.py (test_features, test_v028, test_v073, test_v099), ported. */
class TitlesTest {
    private fun j(text: String): JsonObject = parseJson(text.replace('\'', '"')).obj!!

    @Test
    fun aFilmFromItsDetails() {
        val data = j("""{'id': 27205, 'title': 'Inception', 'release_date': '2010-07-15', 'runtime': 148, 'vote_average': 8.37,
            'genres': [{'id': 28, 'name': 'Action'}, {'id': 878, 'name': 'Science Fiction'}],
            'backdrop_path': '/b.jpg', 'poster_path': '/p.jpg', 'external_ids': {'imdb_id': 'tt1375666'},
            'images': {'logos': [{'iso_639_1': 'fr', 'file_path': '/fr.png', 'vote_average': 9},
                                 {'iso_639_1': 'en', 'file_path': '/en.png', 'vote_average': 5}]},
            'release_dates': {'results': [{'iso_3166_1': 'AU', 'release_dates': [{'certification': 'M'}]}]},
            'credits': {'cast': [{'id': 1, 'name': 'Leo', 'character': 'Cobb'}], 'crew': [{'id': 2, 'name': 'Chris', 'job': 'Director'}]}}""")
        val t = Titles.movie(data)
        assertTrue(t.logo.endsWith("/en.png"))
        assertEquals("tt1375666", t.imdb)
        assertEquals("M", t.cert)
        assertEquals("2010 · Action / Science Fiction · 2h 28m · M · ★ 8.4", t.meta)
        assertEquals(listOf("Chris"), t.directors)
        assertEquals("Cobb", t.cast[0].role)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", t.poster)
    }

    @Test
    fun aFilmIsDirectedByAndAShowIsCreatedBy() {
        val film = Title(kind = Kind.MOVIE, tmdb = 1, title = "Troy", directors = listOf("Wolfgang Petersen"))
        assertEquals("Directed by Wolfgang Petersen", Titles.crewLine(film))
        // a show's directors are its creators (TMDb's created_by), as the Kodi add-on's line says
        val show = Title(kind = Kind.TV, tmdb = 2, title = "House of the Dragon", directors = listOf("George R. R. Martin", "Ryan J. Condal"))
        assertEquals("Created by George R. R. Martin, Ryan J. Condal", Titles.crewLine(show))
        val noneListed = Title(kind = Kind.TV, tmdb = 3, title = "Show", crew = listOf(Credit(1, "Vince Gilligan", "Creator", "")))
        assertEquals("Created by Vince Gilligan", Titles.crewLine(noneListed))
    }

    @Test
    fun theDirectorOrShowrunnerLeadsTheCastAndCrewRow() {
        val film = Titles.movie(j("""{'id': 1, 'title': 'F', 'credits': {'cast': [{'id': 1, 'name': 'Leo', 'character': 'Cobb'},
            {'id': 3, 'name': 'Ellen', 'character': 'Ariadne'}], 'crew': [{'id': 4, 'name': 'Hans', 'job': 'Original Music Composer'},
            {'id': 2, 'name': 'Chris', 'job': 'Director'}]}}"""))
        assertEquals(listOf("Chris", "Leo", "Ellen", "Hans"), film.castAndCrew.map { it.name })
        val show = Titles.show(j("""{'id': 2, 'name': 'S', 'created_by': [{'id': 9, 'name': 'Vince'}],
            'aggregate_credits': {'cast': [{'id': 5, 'name': 'Bryan', 'roles': [{'character': 'Walter'}]}],
            'crew': [{'id': 6, 'name': 'Michelle', 'jobs': [{'job': 'Director'}]}, {'id': 7, 'name': 'Peter', 'jobs': [{'job': 'Showrunner'}]}]}}"""))
        assertEquals(listOf("Vince", "Peter", "Bryan", "Michelle"), show.castAndCrew.map { it.name })
    }

    @Test
    fun smallHelpers() {
        assertEquals("Season 1: Murder House", Titles.seasonTitle(1, "Murder House"))
        assertEquals("Season 2", Titles.seasonTitle(2, "Season 2"))
        assertEquals("1h 0m left", Titles.remainingText(120, 50))
        assertEquals("4 min left", Titles.remainingText(40, 90))
        assertEquals("30 Sep 1984", Titles.shortDate("1984-09-30"))
        assertEquals("", Titles.shortDate(""))
        val ep = Title(kind = Kind.EPISODE, title = "x", runtime = 42, airDate = "1984-09-30", cert = "M")
        assertEquals("42 min · 30 Sep 1984 · M", Titles.episodeLine(ep))
        assertEquals("", Titles.episodeLine(Title(kind = Kind.EPISODE, title = "x")))
    }

    @Test
    fun theTitlePagesFacts() {
        val movie = Titles.facts(j("""{'release_date': '2024-03-01', 'runtime': 166, 'budget': 190000000, 'revenue': 714444358,
            'status': 'Released', 'production_companies': [{'name': 'Legendary'}], 'original_language': 'en',
            'production_countries': [{'name': 'United States of America'}]}"""), Kind.MOVIE).toMap()
        assertTrue(movie.getValue("Budget").startsWith("$190"))
        assertTrue(movie.getValue("Box Office").startsWith("$714"))
        assertEquals("Legendary", movie["Studio"])
        assertEquals("1 March 2024", movie["Released"])
        val show = Titles.facts(j("{'number_of_seasons': 1, 'number_of_episodes': 8, 'status': 'Ended'}"), Kind.TV).toMap()
        assertEquals("1 season · 8 episodes", show["Seasons"])
        assertTrue("Budget" !in show && show.values.all { it.isNotEmpty() })
    }

    @Test
    fun aShowsStateAndLine() {
        val today = LocalDate.of(2026, 11, 5)
        assertEquals(ShowState.AIRING, Titles.showState(j("{'status': 'Returning Series', 'next_episode_to_air': {'air_date': '2026-11-07'}}"), today))
        assertEquals(ShowState.RETURNING, Titles.showState(j("{'status': 'Returning Series', 'next_episode_to_air': {'air_date': '2027-02-01'}}"), today))
        assertEquals(ShowState.CANCELLED, Titles.showState(j("{'status': 'Canceled'}"), today))
        val t = Title(kind = Kind.TV, title = "x", year = 2026, genres = listOf("Drama"), rating = 8.6, state = ShowState.ENDED, seasons = 1)
        // the state is a pill of its own on Android, not part of the line
        assertEquals("2026 · Drama · ★ 8.6 · 1 Season", t.meta)
    }

    @Test
    fun aTitleSaysWhatIsHappeningWithIt() {
        val today = LocalDate.of(2026, 11, 23)
        fun film(d: String) = Titles.eventTag(Title(kind = Kind.MOVIE, title = "x", premiered = d), today = today)
        assertEquals(listOf("Coming Soon", "New Release", "", ""), listOf(film("2026-12-25"), film("2026-11-01"), film("2025-01-01"), film("")))
        fun tv(extra: String) = Titles.eventTag(Title(kind = Kind.TV, title = "x"), j("{'status': 'Returning Series'$extra}"), today)
        assertEquals("Coming Soon", tv(", 'first_air_date': '2027-02-01'"))
        assertEquals("Series Finale", Titles.eventTag(Title(kind = Kind.TV, title = "x"),
            j("{'status': 'Ended', 'last_episode_to_air': {'air_date': '2026-11-15', 'season_number': 4}}"), today))
        assertEquals("Season Finale", tv(", 'last_episode_to_air': {'air_date': '2026-11-20', 'episode_type': 'finale', 'season_number': 2}"))
        assertEquals("New Season", tv(", 'last_episode_to_air': {'air_date': '2026-11-20', 'season_number': 3}, 'seasons': [{'season_number': 3, 'air_date': '2026-11-13'}]"))
        assertEquals("New Episode", tv(", 'last_episode_to_air': {'air_date': '2026-11-20', 'season_number': 3}, 'seasons': [{'season_number': 3, 'air_date': '2026-09-01'}]"))
        assertEquals("Apple TV+ Original", tv(", 'last_episode_to_air': {'air_date': '2026-06-01'}, 'networks': [{'id': 2552}]"))
        assertEquals("", tv(", 'last_episode_to_air': {'air_date': '2026-06-01'}, 'networks': [{'id': 16}]"))
        assertEquals(0xFF0091FF, Titles.tagPill("New Season").first)          // Apple's current blue
        assertEquals(0xFF48484A, Titles.tagPill("Netflix Original").first)
    }

    @Test
    fun topTenTakesThePosterWithoutLetteringAndLogosArePng() {
        val images = j("""{'posters': [{'file_path': '/en.jpg', 'iso_639_1': 'en', 'vote_average': 9},
            {'file_path': '/clean1.jpg', 'iso_639_1': null, 'vote_average': 5.1},
            {'file_path': '/clean2.jpg', 'iso_639_1': null, 'vote_average': 5.6}]}""")
        assertTrue(Titles.cleanPoster(images).endsWith("/clean2.jpg"))
        assertEquals("", Titles.cleanPoster(j("{'posters': [{'file_path': '/en.jpg', 'iso_639_1': 'en'}]}")))
        assertTrue(Titles.logo(j("{'logos': [{'file_path': '/abc.svg', 'iso_639_1': 'en'}]}")).endsWith("/abc.png"))
    }

    @Test
    fun aShowFromAListResultUsesTheGenreMap() {
        val t = Titles.show(j("{'id': 5, 'name': 'Severance', 'first_air_date': '2022-02-18', 'genre_ids': [18, 9648], 'backdrop_path': '/s.jpg'}"),
            mapOf(18 to "Drama", 9648 to "Mystery"))
        assertEquals(listOf("Drama", "Mystery"), t.genres)
        assertEquals(2022, t.year)
        assertEquals("tv:5", t.key)
        assertTrue(Titles.pictured(t))
    }

    @Test
    fun onlyAJobIsWordedNeverAPartSomeonePlays() {
        // the Kodi add-on's said_role (0.99.162): a part called Light or Music stays as it is
        assertTrue(Titles.isJob("Director") && Titles.isJob("Executive Producer") && Titles.isJob("Acting"))
        assertFalse(Titles.isJob("Light") || Titles.isJob("Music") || Titles.isJob("Cobb") || Titles.isJob(""))
    }
}
