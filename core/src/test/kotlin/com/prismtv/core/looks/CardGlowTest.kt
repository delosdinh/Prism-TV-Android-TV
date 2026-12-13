package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardGlowTest {
    private val wide = CardGlow.LANDSCAPE

    @Test
    fun theMaskLiesUnderTheCard() {
        assertEquals(115, wide.maskW)
        assertEquals(82, wide.maskH)
        // the skin's mask picture (glow_landscape.png) measured: about 0.65 just under the bottom edge, in the middle
        val under = CardGlow.at(wide, 150f, 169f + 4f)
        val above = CardGlow.at(wide, 150f, -6f)
        val beside = CardGlow.at(wide, -40f, 84f)
        assertTrue("under $under", under > 0.5f)
        assertTrue("above $above", above < 0.08f)
        assertTrue("beside $beside", beside < under / 2f)
        // gone at the rim
        assertEquals(0f, CardGlow.at(wide, -79f, 84f), 0.01f)
        assertTrue(CardGlow.peak(wide) in 0.4f..1f)
    }

    @Test
    fun thePictureKeepsItsColoursAndStrengthensThem() {
        // a picture red on the left, blue on the right
        val w = 200
        val h = 100
        val px = IntArray(w * h) { i -> if (i % w < w / 2) 0xFFC04040.toInt() else 0xFF4040C0.toInt() }
        val small = CardGlow.picture(px, w, h, wide)
        assertEquals(64 * 36, small.size)
        val left = small[18 * 64 + 2]
        val right = small[18 * 64 + 61]
        assertTrue("left stays red", ((left shr 16) and 0xFF) > (left and 0xFF))
        assertTrue("right stays blue", (right and 0xFF) > ((right shr 16) and 0xFF))
        // stronger than the picture's own 0xC0 red once saturated, where the blur has not mixed it much
        val flat = CardGlow.picture(IntArray(w * h) { 0xFFC04040.toInt() }, w, h, wide)
        assertTrue(((flat[0] shr 16) and 0xFF) > 0xC0)
        assertTrue(((flat[0] shr 8) and 0xFF) < 0x40)
    }

    @Test
    fun theGlowIsThePictureThroughTheMask() {
        val small = IntArray(64 * 36) { 0xFF20A040.toInt() }
        val glow = CardGlow.glow(small, wide)
        assertEquals(wide.maskW * wide.maskH, glow.size)
        val mid = glow[(wide.maskH * 3 / 4) * wide.maskW + wide.maskW / 2]
        assertEquals(0x20A040, mid and 0xFFFFFF)
        assertTrue((mid ushr 24) > 60)
        assertEquals(0, glow[0] ushr 24)
    }

    @Test
    fun anEmptyPictureGivesTheCardsOwnColour() {
        val small = CardGlow.picture(IntArray(0), 0, 0, CardGlow.POSTER)
        assertEquals(40 * 60, small.size)
        assertEquals(0xFF1A2233.toInt(), small[0])
    }
}
