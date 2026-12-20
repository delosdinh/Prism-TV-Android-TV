package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpNextTest {
    @Test
    fun theCardComesUpAsTheSettingSays() {
        // credits known: at the credits
        assertTrue(UpNext.due("credits", 2500.0, 2700.0, 2480.0).now)
        assertTrue(UpNext.due("credits", 2500.0, 2700.0, 2480.0).atCredits)
        assertFalse(UpNext.due("credits", 2400.0, 2700.0, 2480.0).now)
        // credits not known: the share watched (99 % unless changed)
        assertFalse(UpNext.due("credits", 2600.0, 2700.0, null).now)
        assertTrue(UpNext.due("credits", 2675.0, 2700.0, null).now)
        assertTrue(UpNext.due("percent", 2430.0, 2700.0, null, percent = 90).now)
        // a set time before the end: the countdown and ten seconds, or 4 % of the episode when longer (108 s here)
        assertFalse(UpNext.due("seconds", 2590.0, 2700.0, null, countdown = 20).now)
        assertTrue(UpNext.due("seconds", 2593.0, 2700.0, null, countdown = 20).now)
        assertFalse(UpNext.due("percent", 0.0, 0.0, null).now)
    }

    @Test
    fun creditsAtTheFilesEndBringTheCardBeforeTheEnd() {
        // (0.99.122) a source cut without its credits: they are said to start at (or past) its end
        assertFalse(UpNext.due("credits", 2600.0, 2640.0, 2700.0).now)
        assertTrue(UpNext.due("credits", 2620.0, 2640.0, 2700.0).now)
        assertFalse(UpNext.due("credits", 2620.0, 2640.0, 2700.0).atCredits)
        // 5 s from the end still counts as the end
        assertTrue(UpNext.due("credits", 2621.0, 2640.0, 2636.0, countdown = 20).now)
        assertFalse(UpNext.due("credits", 2610.0, 2640.0, 2636.0, countdown = 20).now)
        // credits well inside the file: at the credits, as before
        assertTrue(UpNext.due("credits", 2500.0, 2640.0, 2500.0).atCredits)
    }

    @Test
    fun theCountdownNeverRunsPastTheEnd() {
        assertEquals(20, UpNext.seconds(20, 2600.0, 2700.0, atCredits = false))
        assertEquals(12, UpNext.seconds(20, 2688.0, 2700.0, atCredits = false))
        assertEquals(5, UpNext.seconds(20, 2699.0, 2700.0, atCredits = false))
        assertEquals(20, UpNext.seconds(20, 2699.0, 2700.0, atCredits = true))
    }
}
