package com.prismtv.core.browse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartUpTest {
    @Test
    fun liftsWhenWatchNowIsReadyButNotAtOnce() {
        assertFalse(StartUp.done(allFilled = true, firstFilled = true, waitedMs = 500))
        assertTrue(StartUp.done(allFilled = true, firstFilled = true, waitedMs = 3_000))
        assertFalse(StartUp.done(allFilled = false, firstFilled = false, waitedMs = 10_000))
    }

    @Test
    fun theFirstRowsAreEnoughAfterTwelveSecondsAndNothingIsNeededAfterTwentyFive() {
        assertFalse(StartUp.done(allFilled = false, firstFilled = true, waitedMs = 11_900))
        assertTrue(StartUp.done(allFilled = false, firstFilled = true, waitedMs = 12_000))
        assertFalse(StartUp.done(allFilled = false, firstFilled = false, waitedMs = 24_900))
        assertTrue(StartUp.done(allFilled = false, firstFilled = false, waitedMs = 25_000))
    }
}
