package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShrinkBlurTest {
    @Test
    fun theStepsSpreadAPixelAsFarAsTheSkinsGaussian() {
        // 1920 px wide: Liquid Glass's 20 px, then the three blur levels (sigma at 480 x 4: 36, 48 and 80 px)
        for (sigma in listOf(20f, BlurLevel.HIGH.sigmaAt480 * 4, BlurLevel.MEDIUM.sigmaAt480 * 4, BlurLevel.LOW.sigmaAt480 * 4)) {
            val steps = ShrinkBlur.stepsFor(sigma, 1920)
            assertTrue("$steps", steps.mix in 0f..1f)
            assertEquals("sigma $sigma", sigma, ShrinkBlur.spread(steps, 1920), sigma * 0.01f)
        }
    }

    @Test
    fun halvingSpreadsAPixelTwiceAsFarEachStep() {
        val one = ShrinkBlur.spread(ShrinkBlur.Steps(4, 1f), 1920)
        val two = ShrinkBlur.spread(ShrinkBlur.Steps(5, 1f), 1920)
        assertEquals(2f, two / one, 0.05f)
    }

    @Test
    fun workingTheStepsOutIsQuickEnoughForTheFirstFrame() {
        val start = System.nanoTime()
        for (sigma in listOf(30f, 54f, 72f, 120f)) ShrinkBlur.stepsFor(sigma, 2880)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 400)
    }

    @Test
    fun theSmallestCopyIsStillAPictureNotAPixel() {
        val low = ShrinkBlur.stepsFor(BlurLevel.LOW.sigmaAt480 * 4, 1920)
        assertTrue(low.size(1080, low.count + 1) >= 4)
    }
}
