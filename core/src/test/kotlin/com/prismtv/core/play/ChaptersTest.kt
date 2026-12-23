package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChaptersTest {
    private val starts = listOf(0L, 300_000L, 900_000L, 1_500_000L)

    @Test
    fun `the chapter playing is counted from one, as Kodi's`() {
        assertEquals(1, Chapters.current(starts, 0))
        assertEquals(2, Chapters.current(starts, 300_000))
        assertEquals(4, Chapters.current(starts, 2_000_000))
        assertEquals(0, Chapters.current(listOf(60_000L, 120_000L), 10_000))
    }

    @Test
    fun `Previous starts the chapter again, or goes to the one before within five seconds of its start`() {
        assertEquals(300_000L, Chapters.previous(starts, 400_000))
        assertEquals(0L, Chapters.previous(starts, 304_999))
        assertEquals(300_000L, Chapters.previous(starts, 305_000))
        // the first chapter: its own start either way
        assertEquals(0L, Chapters.previous(starts, 2_000))
        assertEquals(0L, Chapters.previous(listOf(60_000L), 10_000))
    }

    @Test
    fun `Next goes to the next chapter, and does nothing in the last`() {
        assertEquals(300_000L, Chapters.next(starts, 0))
        assertEquals(1_500_000L, Chapters.next(starts, 1_000_000))
        assertNull(Chapters.next(starts, 1_600_000))
        assertEquals(60_000L, Chapters.next(listOf(60_000L), 10_000))
    }

    @Test
    fun `the bar is marked at each chapter's start but the first`() {
        assertEquals(listOf(0.25f, 0.75f), Chapters.marks(listOf(0L, 500L, 1_500L, 2_000L), 2_000))
        assertEquals(emptyList<Float>(), Chapters.marks(starts, 0))
    }

    @Test
    fun `the side bar's rows say each chapter's name, start and length, and how far the one that plays has got`() {
        // as prismtv/chapters.py rows: 0, 5:00, 25:00 of a 30-minute video, 7:30 in
        val rows = Chapters.rows(listOf(0L, 300_000L, 1_500_000L), listOf("Chapter 01", "The Heist", ""), 1_800_000, 450_000)
        assertEquals(listOf("Chapter 1", "The Heist", "Chapter 3"), rows.map { it.label })
        assertEquals(listOf("0:00", "Chapter 2  ·  5:00", "25:00"), rows.map { it.label2 })
        assertEquals(listOf("5 min", "Playing now  ·  18 min left", "5 min"), rows.map { it.info })
        assertEquals(listOf(false, true, false), rows.map { it.playing })
        assertEquals(12, rows[1].progress)          // 2:30 of 20:00
        assertNull(rows[0].progress)
        // the last half minute of a chapter: Playing now alone
        assertEquals("Playing now", Chapters.rows(listOf(0L, 60_000L), emptyList(), 120_000, 100_000)[1].info)
        // one chapter alone counts as none
        assertEquals(emptyList<ChapterRow>(), Chapters.rows(listOf(0L), listOf("Intro"), 60_000, 0))
    }

    @Test
    fun `a chapter's name that is only its number or its time is no name`() {
        assertEquals("", Chapters.plainName("Chapter 03", 0))
        assertEquals("", Chapters.plainName("Kapitel 3", 0))
        assertEquals("", Chapters.plainName("7", 0))
        assertEquals("", Chapters.plainName("00:24:10.000", 1_450_000))
        assertEquals("", Chapters.plainName("24:10 opening", 1_450_000))
        assertEquals("Opening credits", Chapters.plainName(" Opening credits ", 0))
        assertEquals("1:02:03", Chapters.clock(3_723_000))
        assertEquals("4:05", Chapters.clock(245_000))
    }
}
