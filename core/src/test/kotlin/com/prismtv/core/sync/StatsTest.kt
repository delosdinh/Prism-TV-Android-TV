package com.prismtv.core.sync

import com.prismtv.core.browse.Credit
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SeasonInfo
import com.prismtv.core.browse.Title
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class StatsTest {
    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 12, 13, 12, 0, 0, 0, zone)

    private fun show(id: Int, name: String, episodes: Int) = Title(
        kind = Kind.TV, tmdb = id, title = name, year = 2019, genres = listOf("Drama", "Mystery"), runtime = 50,
        studios = listOf("Apple TV+"), cast = listOf(Credit(1, "Ana", "", ""), Credit(2, "Ben", "", "")),
        seasonList = listOf(SeasonInfo(1, "Season 1", episodes, "", "")),
    )

    private fun film(id: Int, name: String, year: Int, minutes: Int) = Title(
        kind = Kind.MOVIE, tmdb = id, title = name, year = year, genres = listOf("Drama"), runtime = minutes, rating = 7.0,
        cast = listOf(Credit(1, "Ana", "", "")), directors = listOf("Cleo"),
    )

    private val catalogue = mapOf(
        "tv:10" to show(10, "Severance", 9), "tv:11" to show(11, "Slow Horses", 6),
        "movie:20" to film(20, "Arrival", 2016, 116), "movie:21" to film(21, "Heat", 1995, 170),
    )

    private suspend fun lookUp(kind: Kind, ids: Map<String, String>): Title? =
        catalogue[(if (kind == Kind.TV) "tv:" else "movie:") + ids["tmdb"]]

    private fun history() = Watched().apply {
        addMovie(mapOf("tmdb" to 20), "2026-12-12T20:30:00.000Z")
        addMovie(mapOf("tmdb" to 21), "2026-09-05T21:10:00Z")
        for (e in 1..9) addEpisode(mapOf("tmdb" to 10), 1, e, "2026-12-%02dT21:00:00Z".format(e))
        for (e in 1..3) addEpisode(mapOf("tmdb" to 11), 1, e, "2026-11-0${e}T08:00:00Z")
    }

    @Test
    fun countsHoursDaysAndTitles() = runBlocking {
        val s = Stats.compute(history(), "Trakt", ::lookUp, now)
        assertEquals(2, s.movies)
        assertEquals(12, s.episodes)
        assertEquals(2, s.shows)
        assertEquals(10, s.byHour[21])
        assertEquals(1, s.byHour[20])
        assertEquals(3, s.byHour[8])
        // 12 episodes x 50 min + 116 + 170 = 886 min = 15 h
        assertEquals(15, s.hours)
        assertEquals(listOf("Severance", "Slow Horses"), s.topShows.map { it.title })
        assertEquals(9, s.topShows[0].count)
        // Severance is finished (9 of 9); Slow Horses 3 of 6
        assertEquals(1, s.finished)
        assertEquals(listOf(50), s.progress.map { it.percent })
        assertEquals(75, s.completion)
        assertEquals("Drama", s.genres[0].label)
        assertEquals("Sep", s.months[8].label)
        assertEquals(1, s.months[8].count)
        assertEquals(10, s.months[11].count)
        assertEquals(9, s.streak)
        assertEquals("12 Dec 2026", s.recentFilms[0].whenText)
        assertEquals(1995 to "Heat", s.oldestFilm)
        assertEquals(170 to "Heat", s.longestFilm)
        assertEquals(143, s.filmRuntime)
        assertEquals("05 Sep 2026", s.first)
        assertTrue("Ana is in every title", s.actors.first().let { it.name == "Ana" && it.count == 4 })
        assertEquals(listOf(StatPerson("Cleo", 2)), s.makers)
        assertEquals(listOf("2010s", "1990s"), s.decades.map { it.label })
    }

    @Test
    fun emptyHistory() = runBlocking {
        val s = Stats.compute(Watched(), "", ::lookUp, now)
        assertTrue(s.empty)
        assertEquals(null, s.busiestDay)
        assertEquals(0, s.hours)
        assertEquals(12, s.months.size)
    }
}
