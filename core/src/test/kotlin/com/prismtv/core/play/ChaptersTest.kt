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
}
