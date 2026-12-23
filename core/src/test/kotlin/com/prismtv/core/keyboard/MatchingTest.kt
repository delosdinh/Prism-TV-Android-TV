package com.prismtv.core.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {
    @Test
    fun wordsInAnyOrderTheLastHalfTypedAccentsAndCaseIgnored() {
        assertTrue(Matching.matches("bbc on", "BBC One HD"))
        assertTrue(Matching.matches("one bbc", "BBC One HD"))
        assertTrue(Matching.matches("beyonce", "Beyoncé"))
        assertTrue(Matching.matches("sky sports f1", "Sky Sports F1 UHD"))
        assertFalse(Matching.matches("bbc two", "BBC One HD"))
        assertFalse(Matching.matches("ne", "BBC One HD"))          // inside a word: not a match
        assertFalse(Matching.matches("  ", "BBC One"))
    }

    @Test
    fun theBestMatchesComeFirst() {
        val names = listOf("Sky News Arabia", "BBC News", "News", "CNN International News")
        assertEquals(listOf("News", "Sky News Arabia", "BBC News", "CNN International News").take(1), Matching.best("news", names) { it }.take(1))
        assertEquals(listOf("BBC News"), Matching.best("bbc news", names) { it })
        assertEquals("Sky News Arabia", Matching.best("news a", names) { it }.first())
    }

    @Test
    fun aNameCompletesWhatIsTyped() {
        assertTrue(Matching.completes("birds of a fea", "BIRDS OF A FEATHER"))
        assertTrue(Matching.completes("dark kn", "The Dark Knight"))
        assertFalse(Matching.completes("birds of a feather ", "Birds of a Feather"))
        assertFalse(Matching.completes("ark", "The Dark Knight"))
    }
}
