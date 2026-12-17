package com.prismtv.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundCheckTest {
    @Test
    fun levelsAreTheAddonsLevels() {
        // "bad guy" (-8.2): even = -18.4 + 8.2 + 4 = -6.2 dB; Match Dolby Atmos = -18.4 + 8.2 - 5 = -15.2 -> -15
        assertEquals(-6.2, SoundCheck.levelDb(-8.2, SoundCheck.EVEN), 1e-9)
        assertEquals(-15.0, SoundCheck.levelDb(-8.2, SoundCheck.ATMOS), 1e-9)
        // a quiet piano piece stays as it is (never louder than the song)
        assertEquals(0.0, SoundCheck.levelDb(-25.0, SoundCheck.EVEN), 1e-9)
        // no value from Deezer: as a typical song (-9.5)
        assertEquals(-4.8, SoundCheck.levelDb(null, SoundCheck.EVEN), 1e-9)
        assertEquals(0.5f, SoundCheck.volume(-6.0206), 0.001f)
        assertEquals(1f, SoundCheck.volume(0.0), 0f)
        assertNull("off", SoundCheck.volumeFor(SoundCheck.OFF, emptyList(), -8.2))
        assertNull("Dolby Atmos untouched", SoundCheck.volumeFor(SoundCheck.EVEN, listOf("Dolby Atmos"), -8.2))
        assertEquals(SoundCheck.volume(-6.2), SoundCheck.volumeFor(SoundCheck.EVEN, listOf("Lossless"), -8.2)!!, 1e-6f)
    }
}
