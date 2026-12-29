package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the credits start when TheIntroDB has no time (the Kodi add-on's 0.99.143; WandaVision 1x03 and 1x09). */
class CreditsGuessTest {
    @Test
    fun aChapterNamedForTheCreditsInTheSecondHalf() {
        for (n in listOf("Credits", "End Credits", "Closing credits", "Générique", "Generique de fin", "Abspann", "エンディング", "Ending", "ED", "Créditos", "Titoli di coda")) {
            assertTrue(n, CreditsGuess.creditsName(n))
        }
        for (n in listOf("", "Chapter 12", "Opening Credits", "Intro", "Générique de début", "Vorspann", "The Ending of the Story", "Part B")) {
            assertFalse(n, CreditsGuess.creditsName(n))
        }
        val starts = listOf(0L, 300_000L, 1_500_000L, 2_580_000L)
        assertEquals(2580.0, CreditsGuess.fromChapters(starts, listOf("Credits", "Act 1", "Act 2", "End Credits"), 2700.0))
        // the first half's (a cold open's credits) is no end; none named: nothing
        assertNull(CreditsGuess.fromChapters(starts, listOf("Credits", "Act 1", "Act 2", "Act 3"), 2700.0))
        // named for them but at the very end (a source cut short): left to the end of the file
        assertNull(CreditsGuess.fromChapters(listOf(0L, 2_698_000L), listOf("", "Credits"), 2700.0))
    }

    @Test
    fun theShowsOwnLengthIsTheMedianOfItsLastSix() {
        var line: String? = null
        for ((ep, at) in listOf(1 to 2600.0, 2 to 2590.0, 3 to 2610.0)) {
            line = CreditsGuess.learn(line, CreditsGuess.episodeKey(1, ep), at, 2700.0) ?: line
        }
        assertEquals("1x1=100,1x2=110,1x3=90", line)
        assertEquals(100.0, CreditsGuess.learnt(line))
        // too short (a caption card), more than a quarter, or at the very end: not learnt
        assertNull(CreditsGuess.learn(line, "1x4", 2690.0, 2700.0))
        assertNull(CreditsGuess.learn(line, "1x4", 1900.0, 2700.0))
        assertNull(CreditsGuess.learn(line, "1x4", 2697.0, 2700.0))
        // the same episode again: its length once, as the newest
        assertEquals("1x2=110,1x3=90,1x1=95", CreditsGuess.learn(line, "1x1", 2605.0, 2700.0))
        // the last six only; an even count's median is the middle two's mean
        var many: String? = null
        for (ep in 1..8) many = CreditsGuess.learn(many, "1x$ep", 2700.0 - (60 + ep * 10), 2700.0)
        assertEquals(6, CreditsGuess.lengths(many).size)
        assertEquals("1x3", CreditsGuess.lengths(many).first().first)
        assertEquals(115.0, CreditsGuess.learnt(many))
    }

    @Test
    fun aChapterFirstThenTheLearntLengthThenNothing() {
        val line = "1x1=100,1x2=100"
        assertEquals(2550.0, CreditsGuess.guess(listOf(0L, 2_550_000L), listOf("", "Credits"), 2700.0, line))
        assertEquals(2600.0, CreditsGuess.guess(emptyList(), emptyList(), 2700.0, line))
        assertNull(CreditsGuess.guess(emptyList(), emptyList(), 2700.0, ""))
        // a learnt length longer than half this file: no guess
        assertNull(CreditsGuess.guess(emptyList(), emptyList(), 150.0, line))
    }
}
