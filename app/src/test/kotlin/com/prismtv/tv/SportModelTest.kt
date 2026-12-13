package com.prismtv.tv

import com.prismtv.core.live.Channel
import com.prismtv.core.live.Game
import com.prismtv.core.live.GuideRow
import com.prismtv.core.live.Programme
import com.prismtv.core.live.SampleSport
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.live.SportModel
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SportModelTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val zone = ZoneId.of("UTC")
    private var clock = today.atTime(20, 0).atZone(zone).toEpochSecond() * 1000
    private val asked = ArrayList<LocalDate>()
    private val played = ArrayList<Pair<String, String>>()
    private var menu: List<PopRow> = emptyList()
    private var heading = ""
    private var said = ""
    private var closed = 0
    private var rows = listOf(
        GuideRow(Channel("1", "Sports One", group = "Sport"), Programme(0, 1, "Coastal League: Harbour City v Northvale"), null),
        GuideRow(Channel("2", "Harbour News", group = "News"), Programme(0, 1, "Morning Brief"), null),
        GuideRow(Channel("3", "Sports Extra", group = "Sport"), null, Programme(1, 2, "Fight Night")),
    )

    private fun model(games: (LocalDate) -> List<Game> = { SampleSport.games(it, zone, today) }) = SportModel(
        FocusMotion(),
        loadGames = { d -> asked += d; games(d) },
        guideRows = { rows },
        play = { ch, on -> played += ch.name to on },
        menu = { r, h -> menu = r; heading = h },
        say = { said = it },
        close = { closed++ },
        background = { f -> runBlocking { f() } },
        today = { today },
        clock = { clock },
    ).also { it.open() }

    @Test
    fun opensOnTodaysGamesWithTheFirstInFocus() {
        val m = model()
        assertEquals(9, m.days.size)
        assertEquals(today, m.day)
        assertEquals("Today 13", m.dayLabel(m.days[m.dayAt]))
        assertEquals("Fri 11", m.dayLabel(m.days[0]))
        assertEquals(SportModel.Area.GAMES, m.area)
        assertEquals(7, m.shown.size)
        assertTrue(m.shown[0].live)
        assertEquals("", m.message)
        assertEquals(listOf("", "Coastal League", "Pro Basketball", "City Cup"), m.leagues)
        assertEquals("All  7", m.leagueLabel(""))
        assertEquals("Coastal League  3", m.leagueLabel("Coastal League"))
        // two to a row, round at the row's ends
        m.onKey(Nav.RIGHT)
        assertEquals(1, m.gameAt)
        m.onKey(Nav.RIGHT)
        assertEquals(0, m.gameAt)
        repeat(3) { m.onKey(Nav.DOWN) }
        assertEquals(6, m.gameAt)
        assertEquals(1, m.gameRow)                                  // three rows in view
        m.onKey(Nav.DOWN)
        assertEquals(6, m.gameAt)
    }

    @Test
    fun aGameListsTheChannelsThatNameItsTeamsAndPlaysOne() {
        val m = model()
        m.onKey(Nav.OK)
        // the first game is Harbour City v Northvale: both named by Sports One's programme, one by Harbour News's name
        assertEquals("Harbour City v Northvale", heading)
        assertEquals(listOf("Sports One  ·  Coastal League: Harbour City v Northvale", "Harbour News  ·  Morning Brief"), menu.map { it.words })
        menu[0].run()
        assertEquals(listOf("Sports One" to "Coastal League: Harbour City v Northvale"), played)
        assertFalse(m.isOpen)
        // a game no programme names: the guide's sport channels to pick from
        val n = model()
        n.onKey(Nav.RIGHT)
        n.onKey(Nav.OK)
        assertTrue(heading.endsWith(": not named in your guide. Pick a channel"))
        assertEquals(listOf("Sports One  ·  Coastal League: Harbour City v Northvale", "Sports Extra"), menu.map { it.words })
        // no sport channels at all
        rows = rows.filter { it.channel.group == "News" }
        n.onKey(Nav.OK)
        assertTrue(said.endsWith("no sport channels in your IPTV guide yet"))
    }

    @Test
    fun aLeagueAndADayAreChosenWithOk() {
        val m = model()
        m.onKey(Nav.UP)
        assertEquals(SportModel.Area.LEAGUES, m.area)
        m.onKey(Nav.LEFT)                                           // round to the last league
        assertEquals("City Cup", m.leagues[m.leagueAt])
        m.onKey(Nav.OK)
        assertEquals("City Cup", m.league)
        assertEquals(SportModel.Area.GAMES, m.area)
        assertTrue(m.shown.all { it.league == "City Cup" } && m.shown.size == 2)
        // yesterday: only played games; the league chosen is kept while the day has it
        m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertEquals(SportModel.Area.DATES, m.area)
        m.onKey(Nav.LEFT)
        m.onKey(Nav.OK)
        assertEquals(today.minusDays(1), m.day)
        assertEquals(SportModel.Area.DATES, m.area)                  // the focus stays on the days
        assertTrue(m.shown.all { it.state == "post" && it.league == "City Cup" })
        // a day with no games says so
        val empty = model { emptyList() }
        assertEquals("No games on today.", empty.message)
        assertEquals(SportModel.Area.DATES, empty.area)
        empty.onKey(Nav.RIGHT)
        empty.onKey(Nav.OK)
        assertEquals("No games on Monday 14 December.", empty.message)
    }

    @Test
    fun liveChannelsTabGuideTabAndTheMinuteRefresh() {
        val m = model()
        repeat(3) { m.onKey(Nav.UP) }
        assertEquals(SportModel.Area.TABS, m.area)
        m.onKey(Nav.RIGHT)
        m.onKey(Nav.OK)
        assertEquals(SportModel.Tab.CHANNELS, m.tab)
        assertEquals(SportModel.Area.CHANNELS, m.area)
        assertEquals(listOf("Sports One", "Sports Extra"), m.channels.map { it.channel.name })
        assertEquals("2 sport channels from your guide", m.channelsInfo)
        assertEquals("Now: Coastal League: Harbour City v Northvale", m.channelLine(m.channels[0]))
        assertEquals("Sport", m.channelLine(m.channels[1]))
        m.onKey(Nav.RIGHT)
        m.onKey(Nav.OK)
        assertEquals("Sports Extra" to "", played.single())
        // today's games are asked again after a minute; another day's are not
        val n = model()
        val before = asked.size
        clock += 30_000
        n.tick()
        assertEquals(before, asked.size)
        clock += 31_000
        n.tick()
        assertEquals(before + 1, asked.size)
        // Guide closes the page; so does Back
        repeat(3) { n.onKey(Nav.UP) }
        n.onKey(Nav.LEFT)
        n.onKey(Nav.OK)
        assertEquals(1, closed)
        model().onKey(Nav.BACK)
        assertEquals(2, closed)
    }
}
