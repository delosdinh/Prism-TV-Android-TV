package com.prismtv.core.live

import com.prismtv.core.accounts.Web
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

class SportTest {
    // the add-on's test scoreboard: a played game (no seconds in its time) and one on now (its time only on the event)
    private val board = """{"events": [
      {"id": "1", "date": "2026-11-05T20:00Z", "competitions": [{"date": "2026-11-05T20:00Z", "competitors": [
        {"homeAway": "away", "score": "2", "team": {"displayName": "AEK Athens", "shortDisplayName": "AEK", "logo": "a.png"}},
        {"homeAway": "home", "score": "3", "team": {"displayName": "Real Madrid", "shortDisplayName": "Real Madrid", "logo": "r.png"}}],
        "status": {"displayClock": "90'+4'", "type": {"state": "post", "completed": true, "shortDetail": "FT", "description": "Full Time"}}}]},
      {"id": "2", "date": "2026-11-05T21:00Z", "competitions": [{"competitors": [
        {"homeAway": "home", "score": "1", "team": {"displayName": "Fenerbahce", "logo": "f.png"}},
        {"homeAway": "away", "score": "0", "team": {"displayName": "Liverpool", "logo": "l.png"}}],
        "status": {"displayClock": "63'", "type": {"state": "in", "shortDetail": "63'"}}}]}]}"""

    @Test
    fun readsTheScoreboardAndWritesTheState() {
        val found = Sport.parse(board, "Champions League")
        assertEquals(listOf("Real Madrid", "Fenerbahce"), found.map { it.home.name })
        assertEquals("2", found[0].away.score)
        assertEquals("post", found[0].state)
        assertTrue(found[0].completed)
        assertEquals("AEK", found[0].away.short)
        assertEquals(1_793_908_800L, found[0].start)           // 2026-11-05 20:00 UTC
        assertEquals("Full time", Sport.statusText(found[0]) { "" })
        assertEquals("LIVE  63'", Sport.statusText(found[1]) { "" })
        assertEquals("Final", Sport.statusText(found[0].copy(league = "NBA")) { "" })
        assertEquals("7:45 pm", Sport.statusText(found[1].copy(state = "pre")) { "7:45 pm" })
        assertTrue(found[1].live && found[1].scored)
        assertFalse(found[1].copy(state = "pre").scored)
        assertEquals(emptyList<Game>(), Sport.parse("not json", "x"))
    }

    @Test
    fun aLocalDayCoversTheUsEasternDaysItSpans() {
        // Brisbane (UTC+10): a local day spans two US Eastern days
        assertEquals(listOf("2026-11-05", "2026-11-06"), Sport.espnDates(LocalDate.of(2026, 11, 6), 10.0).map { it.toString() })
        assertEquals(listOf("2026-11-05", "2026-11-06"), Sport.espnDates(LocalDate.of(2026, 11, 6), 0.0).map { it.toString() })
    }

    @Test
    fun gamesOfTheLocalDayAreAskedOnceAndKept() {
        val asked = AtomicInteger()
        val web = Web { _, url, _ ->
            asked.incrementAndGet()
            if (url.contains("/soccer/uefa.champions/") && url.endsWith("dates=20261105")) HttpAnswer(200, board) else HttpAnswer(200, """{"events": []}""")
        }
        val cache = MemoryCache()
        val zone = ZoneId.of("Australia/Brisbane")
        val now = 1_793_908_800_000L
        // 06:00 and 07:00 on 6 November in Brisbane
        val games = Sport.games(web, cache, LocalDate.of(2026, 11, 6), zone, now)
        assertEquals(listOf("2", "1"), games.map { it.id })          // live first
        assertEquals(Sport.LEAGUES.size * 2, asked.get())
        Sport.games(web, cache, LocalDate.of(2026, 11, 6), zone, now + 60_000)
        assertEquals(Sport.LEAGUES.size * 2, asked.get())            // kept two minutes
        // the next day has none of them
        assertEquals(emptyList<Game>(), Sport.games(web, cache, LocalDate.of(2026, 11, 7), zone, now))
    }

    @Test
    fun aGameFindsTheChannelsThatNameItsTeams() {
        val game = Sport.parse(board, "Champions League")[1]
        val rows = listOf(
            GuideRow(Channel("1", "beIN 1"), Programme(0, 1, "UEFA Champions League: Fenerbahce v Liverpool"), null),
            GuideRow(Channel("2", "Sky News"), Programme(0, 1, "News at Ten"), null),
            GuideRow(Channel("3", "Stan Sport 2"), null, Programme(1, 2, "Liverpool highlights")),
        )
        assertEquals(listOf("beIN 1", "Stan Sport 2"), Sport.matchChannels(game, rows).map { it.name })
        assertTrue(Sport.isSport("UK | Sports"))
        assertTrue(Sport.isSport("NRL Live"))
        assertFalse(Sport.isSport("News"))
    }

    @Test
    fun theMadeUpGamesHaveEveryState() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 13)
        val games = SampleSport.games(today, zone, today)
        assertEquals(listOf("in", "in", "pre", "pre", "pre", "post", "post"), games.map { it.state })
        assertTrue(SampleSport.games(today.minusDays(1), zone, today).all { it.state == "post" })
    }
}
