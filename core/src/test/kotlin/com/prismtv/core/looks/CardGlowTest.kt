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

    @Test
    fun anotherCardsGlowIsMadeAtABaseSizeInItsShape() {
        // a music row's square card (270 px): made with its shorter side 168 px, drawn scaled to the card
        val square = CardGlow.kind(270, 270, 12.15f, 1.12f)
        assertEquals(168, square.w)
        assertEquals(168, square.h)
        assertEquals(64, square.smallW)
        assertEquals(64, square.smallH)
        // the same card at the grid's size (240 px) shares the glow: one mask, one cache key
        assertEquals(square.name, CardGlow.kind(240, 240, 10.8f, 1.12f).name)
        // round (an artist, a face): the skin's person glow, 180 px across, a circle
        val face = CardGlow.kind(132, 132, 66f, 1.10f)
        assertEquals(180, face.w)
        assertEquals(90, face.radius)
        // a circle's glow is nearly nothing beside its middle, a square's is not (the corners)
        val roundCorner = CardGlow.at(face, 4f, 176f)
        val squareCorner = CardGlow.at(CardGlow.kind(132, 132, 6f, 1.10f), 4f, 166f)
        assertTrue("round $roundCorner < square $squareCorner", roundCorner < squareCorner)
        // a wide episode still (420 x 236): 64 across, its shape kept
        val still = CardGlow.kind(420, 236, 20f, 1.10f)
        assertEquals(168, still.h)
        assertEquals(64, still.smallW)
        assertEquals(36, still.smallH)
        // under the card, as Home's
        assertTrue(CardGlow.at(square, 84f, 172f) > 0.5f)
        assertTrue(CardGlow.at(square, 84f, -6f) < 0.08f)
    }
}
