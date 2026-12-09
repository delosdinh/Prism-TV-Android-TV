package com.prismtv.core.sync

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The add-on's upcoming.py rules: stretches, days, the focus inside a day, the cards. */
class UpcomingTest {
    private val today = LocalDate.parse("2026-12-09")       // a Wednesday

    private fun card(name: String, day: String, airs: String = "Film") = UpcomingCard(Title(Kind.MOVIE, 1, name), day, airs)

    @Test
    fun stretchesAndDates() {
        assertEquals("Today", UpcomingCalendar.stretch(today, today))
        assertEquals("Tomorrow", UpcomingCalendar.stretch(today.plusDays(1), today))
        assertEquals("This Week", UpcomingCalendar.stretch(LocalDate.parse("2026-12-13"), today))     // Sunday
        assertEquals("Next Week", UpcomingCalendar.stretch(LocalDate.parse("2026-12-14"), today))     // Monday
        assertEquals("December", UpcomingCalendar.stretch(LocalDate.parse("2026-12-28"), today))
        assertEquals("January 2027", UpcomingCalendar.stretch(LocalDate.parse("2027-01-05"), today))
        assertEquals("Wed 9 Dec", UpcomingCalendar.niceDate("2026-12-09"))
    }

    @Test
    fun daysNameEachStretchOnceAndKeepTheFocusInside() {
        val days = UpcomingCalendar.days(
            listOf(card("B", "2026-12-10"), card("A", "2026-12-10"), card("C", "2026-12-11"), card("D", "2026-12-12"),
                card("E", "2026-12-12"), card("F", "2026-12-12"), card("G", "2026-12-12")),
            today,
        )
        assertEquals(listOf("Tomorrow", "This Week", ""), days.map { it.stretch })
        assertEquals(listOf("A", "B"), days[0].cards.map { it.title.title })
        assertEquals("Thu 10 Dec", days[0].label)
        assertEquals(2, UpcomingCalendar.stops(days[0]))
        assertEquals(4, UpcomingCalendar.stops(days[2]))          // three titles and "+1 more"
        assertEquals(2, UpcomingCalendar.moved(3, 0, days[0]))
        assertEquals(4, UpcomingCalendar.moved(3, 1, days[2]))
        assertEquals(1, UpcomingCalendar.moved(1, -1, days[1]))
    }

    @Test
    fun episodeCardsTagNewSeasonsAndKeepToTheWindow() {
        val show = Json.parseToJsonElement(
            """{"id":5,"name":"Show","next_episode_to_air":{"air_date":"2026-12-20","season_number":3,"episode_number":1,"name":"Episode 1"}}""",
        ).jsonObject
        val c = UpcomingCalendar.episodeCard(show, today, today.plusDays(120))!!
        assertEquals("2026-12-20", c.day)
        assertEquals("S3 E1 · New Season", c.airs)
        assertEquals("New Season", c.title.tag)
        assertNull(UpcomingCalendar.episodeCard(show, today, today.plusDays(5)))
        assertNull(UpcomingCalendar.filmCard(Title(Kind.MOVIE, 2, "Out", premiered = "2026-12-01"), today))
        assertEquals("Film", UpcomingCalendar.filmCard(Title(Kind.MOVIE, 2, "Soon", premiered = "2027-02-01"), today)!!.airs)
    }
}
