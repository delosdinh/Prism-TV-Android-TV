package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/** A Matroska film's frame rate from its header (the video track's DefaultDuration). */
class MatroskaRateTest {
    private fun id(v: Long): ByteArray {
        val n = when {
            v > 0xFFFFFF -> 4
            v > 0xFFFF -> 3
            v > 0xFF -> 2
            else -> 1
        }
        return ByteArray(n) { i -> (v shr (8 * (n - 1 - i))).toByte() }
    }

    /** A size as an 8-byte number (as many muxers write it), or unknown. */
    private fun size(n: Long?): ByteArray =
        if (n == null) byteArrayOf(0x01, -1, -1, -1, -1, -1, -1, -1)
        else ByteArray(8) { i -> if (i == 0) 0x01 else (n shr (8 * (7 - i))).toByte() }

    private fun el(idv: Long, body: ByteArray, unknown: Boolean = false): ByteArray =
        id(idv) + size(if (unknown) null else body.size.toLong()) + body

    private fun uint(idv: Long, v: Long): ByteArray {
        val bytes = ByteArray(4) { i -> (v shr (8 * (3 - i))).toByte() }
        return id(idv) + byteArrayOf(0x84.toByte()) + bytes
    }

    private fun film(duration: Long?, clusterFirst: Boolean = false): ByteArray {
        val audio = el(0xAE, uint(0xD7, 2) + uint(0x83, 2) + uint(0x23E383, 32_000_000))
        val video = el(0xAE, uint(0xD7, 1) + uint(0x83, 1) + (duration?.let { uint(0x23E383, it) } ?: ByteArray(0)) + el(0xE0, uint(0xB0, 3840) + uint(0xBA, 2160)))
        val tracks = el(0x1654AE6B, audio + video)
        val seekHead = el(0x114D9B74, ByteArray(60))
        val info = el(0x1549A966, uint(0x2AD7B1, 1_000_000))
        val cluster = el(0x1F43B675, ByteArray(100))
        val body = seekHead + info + (if (clusterFirst) cluster + tracks else tracks + cluster)
        val out = ByteArrayOutputStream()
        out.write(el(0x1A45DFA3, uint(0x4286, 1) + el(0x4282, "matroska".toByteArray())))
        out.write(el(0x18538067, body, unknown = true))
        return out.toByteArray()
    }

    @Test
    fun theVideoTracksFrameLengthGivesItsRate() {
        assertEquals(MatroskaRate.Read.Rate(23.976f, 3840, 2160), MatroskaRate.read(film(41_708_333)))
        assertEquals(MatroskaRate.Read.Rate(24f, 3840, 2160), MatroskaRate.read(film(41_666_667)))
        assertEquals(MatroskaRate.Read.Rate(25f, 3840, 2160), MatroskaRate.read(film(40_000_000)))
        assertEquals(MatroskaRate.Read.Rate(59.94f, 3840, 2160), MatroskaRate.read(film(16_683_333)))
        // rounded to the microsecond by some muxers
        assertEquals(MatroskaRate.Read.Rate(23.976f, 3840, 2160), MatroskaRate.read(film(41_708_000)))
    }

    @Test
    fun theHeaderCutShortAsksForMore() {
        val f = film(41_708_333)
        assertEquals(MatroskaRate.Read.More, MatroskaRate.read(f, 30))
        assertEquals(MatroskaRate.Read.More, MatroskaRate.read(f, f.size - 150))
        assertEquals(MatroskaRate.Read.Rate(23.976f, 3840, 2160), MatroskaRate.read(f, f.size - 100))
    }

    @Test
    fun noFrameLengthOrNotMatroskaSaysNothing() {
        assertEquals(MatroskaRate.Read.None, MatroskaRate.read(film(null)))
        assertEquals(MatroskaRate.Read.None, MatroskaRate.read(film(41_708_333, clusterFirst = true)))
        assertEquals(MatroskaRate.Read.None, MatroskaRate.read(film(33_000_000)))
        assertEquals(MatroskaRate.Read.None, MatroskaRate.read("ftypisom and more".toByteArray()))
    }
}
