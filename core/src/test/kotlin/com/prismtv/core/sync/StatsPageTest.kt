package com.prismtv.core.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class StatsPageTest {
    @Test
    fun levelsComeInFives() {
        assertEquals(0, StatsPage.level(0, 10))
        assertEquals(0, StatsPage.level(3, 0))
        assertEquals(5, StatsPage.level(1, 1000))
        assertEquals(100, StatsPage.level(7, 7))
        // 100 * 5 / 8 / 5 = 12.5: Python rounds the half to the even 12
        assertEquals(60, StatsPage.level(5, 8))
    }

    @Test
    fun wordsLikeTheAddOn() {
        val l = StatsPage.of(SampleStats.stats())
        assertEquals("From your Trakt history  ·  94 this month  ·  142 in the last 30 days  ·  longest run 23 days in a row", l.source)
        assertEquals("1,342 hrs", l.hours)
        assertEquals("214 movies  ·  1,386 episodes", l.counts)
        assertEquals("You watch most around 9 pm, mostly on Saturdays.", l.peak)
        assertEquals("87%  ·  1,386", l.tv)
        assertEquals("13%  ·  214", l.films)
        assertEquals("Most watched shows", l.mostLabel)
        assertEquals("96 episodes", l.most[0].count)
        assertEquals(100, l.most[0].level)
        assertEquals(listOf("J", "F", "M"), l.months.take(3).map { it.label })
        assertEquals("64%", l.completion)
        assertEquals("seen on average  ·  31 finished", l.completionSub)
        assertEquals("Time watched" to "55.9 days", l.records[0])
        assertEquals("Average movie" to "118 min  ·  rated 7.3", l.records[5])
        assertEquals(8, l.records.size)
        assertEquals(listOf(0, 1, 2), l.pages)
        assertEquals("‹   2 of 3   ›", StatsPage.pageNumber(1, 3))
        assertEquals("1 of 2   ›", StatsPage.pageNumber(0, 2))
        assertEquals("", StatsPage.pageNumber(0, 1))
    }

    @Test
    fun filmsOnlyAndEmptyPages() {
        val s = SampleStats.stats().copy(
            topShows = emptyList(), months = emptyList(), filmGenres = emptyList(), decades = emptyList(), progress = emptyList(),
        )
        val l = StatsPage.of(s)
        assertEquals("Recently watched movies", l.mostLabel)
        assertEquals("12 Dec 2026", l.most[0].sub)
        assertEquals(listOf(0, 2), l.pages)
    }
}
