package com.prismtv.core.play

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundDecodingTest {
    @Test
    fun theFormatsBoxesLackGoToFfmpegsDecodersAndTheRestStayWithTheBox() {
        assertEquals("truehd", SoundDecoding.codecOf("audio/true-hd"))
        assertEquals("dca", SoundDecoding.codecOf("audio/vnd.dts"))
        assertEquals("dca", SoundDecoding.codecOf("audio/vnd.dts.hd"))
        assertEquals("dca", SoundDecoding.codecOf("audio/vnd.dts.hd;profile=lbr"))
        assertEquals("eac3", SoundDecoding.codecOf("audio/eac3-joc"))
        assertEquals("ac3", SoundDecoding.codecOf("audio/ac3"))
        // DTS:X's own stream FFmpeg can't read; AAC and MP3 every box decodes
        assertNull(SoundDecoding.codecOf("audio/vnd.dts.uhd;profile=p2"))
        assertNull(SoundDecoding.codecOf("audio/mp4a-latm"))
        assertNull(SoundDecoding.codecOf(null))
    }

    @Test
    fun alacsCookieIsWrappedInItsAtomAndItsRateReadBack() {
        // a 24-byte cookie ending in 48000 Hz
        val cookie = ByteArray(24).also { it[20] = 0; it[21] = 0; it[22] = 0xBB.toByte(); it[23] = 0x80.toByte() }
        val atom = SoundDecoding.extraData("audio/alac", listOf(cookie))!!
        assertEquals(36, atom.size)
        assertArrayEquals(byteArrayOf(0, 0, 0, 36, 'a'.code.toByte(), 'l'.code.toByte(), 'a'.code.toByte(), 'c'.code.toByte(), 0, 0, 0, 0), atom.copyOf(12))
        assertEquals(48_000, SoundDecoding.alacRate(atom))
    }

    @Test
    fun vorbisHeadersGoInWithTheirLengths() {
        val a = ByteArray(300) { 1 }
        val b = ByteArray(5) { 2 }
        val x = SoundDecoding.extraData("audio/vorbis", listOf(a, b))!!
        assertEquals(311, x.size)
        assertEquals(1, x[0].toInt())
        assertEquals(44, x[1].toInt())
        assertEquals(0, x[302].toInt())
        assertEquals(5, x[305].toInt())
        assertEquals(2, x[306].toInt())
        assertNull(SoundDecoding.extraData("audio/vnd.dts", listOf(a)))
        assertArrayEquals(b, SoundDecoding.extraData("audio/opus", listOf(b, a)))
    }
}
