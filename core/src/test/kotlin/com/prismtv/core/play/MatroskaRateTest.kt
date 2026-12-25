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

    private fun float8(idv: Long, v: Double): ByteArray {
        val bits = java.lang.Double.doubleToLongBits(v)
        return id(idv) + byteArrayOf(0x88.toByte()) + ByteArray(8) { i -> (bits shr (8 * (7 - i))).toByte() }
    }

    private fun film(duration: Long?, clusterFirst: Boolean = false, info: ByteArray? = null): ByteArray {
        val audio = el(0xAE, uint(0xD7, 2) + uint(0x83, 2) + uint(0x23E383, 32_000_000))
        val video = el(0xAE, uint(0xD7, 1) + uint(0x83, 1) + (duration?.let { uint(0x23E383, it) } ?: ByteArray(0)) + el(0xE0, uint(0xB0, 3840) + uint(0xBA, 2160)))
        val tracks = el(0x1654AE6B, audio + video)
        val seekHead = el(0x114D9B74, ByteArray(60))
        val info = info ?: el(0x1549A966, uint(0x2AD7B1, 1_000_000))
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
    fun theFilmsLengthComesFromItsInfo() {
        // 2 h 7 min in milliseconds (TimecodeScale 1 ms), and the same in another scale (10 µs units)
        val ms = el(0x1549A966, uint(0x2AD7B1, 1_000_000) + float8(0x4489, 7_620_000.0))
        assertEquals(MatroskaRate.Read.Rate(23.976f, 3840, 2160, 7_620_000), MatroskaRate.read(film(41_708_333, info = ms)))
        val fine = el(0x1549A966, uint(0x2AD7B1, 10_000) + float8(0x4489, 762_000_000.0))
        assertEquals(7_620_000L, (MatroskaRate.read(film(41_708_333, info = fine)) as MatroskaRate.Read.Rate).durationMs)
        // no Duration: length unknown
        assertEquals(0L, (MatroskaRate.read(film(41_708_333)) as MatroskaRate.Read.Rate).durationMs)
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

    /** A film whose seek head says where its info and its index (Cues) lie, [cues] counted from the segment's body. */
    private fun seekingFilm(cues: Long?): Pair<ByteArray, Int> {
        val info = el(0x4DBB, el(0x53AB, id(0x1549A966)) + uint(0x53AC, 300))
        val index = cues?.let { el(0x4DBB, el(0x53AB, id(0x1C53BB6B)) + uint(0x53AC, it)) } ?: ByteArray(0)
        val seekHead = el(0x114D9B74, info + index)
        val tracks = el(0x1654AE6B, el(0xAE, uint(0xD7, 1) + uint(0x83, 1) + uint(0x23E383, 41_708_333)))
        val ebml = el(0x1A45DFA3, uint(0x4286, 1) + el(0x4282, "matroska".toByteArray()))
        val segmentBody = ebml.size + 4 + 8
        val out = ByteArrayOutputStream()
        out.write(ebml)
        out.write(el(0x18538067, seekHead + tracks + el(0x1F43B675, ByteArray(100)), unknown = true))
        return out.toByteArray() to segmentBody
    }

    @Test
    fun theSeekHeadSaysWhereTheIndexIs() {
        val (f, body) = seekingFilm(3_000_000_000)
        assertEquals(body + 3_000_000_000L, MatroskaRate.cuesAt(f))
        // the frame rate still comes from the tracks after the seek head
        assertEquals(MatroskaRate.Read.Rate(23.976f), MatroskaRate.read(f))
        // no index in the seek head, a head cut short, or not Matroska: not known
        assertEquals(-1L, MatroskaRate.cuesAt(seekingFilm(null).first))
        assertEquals(-1L, MatroskaRate.cuesAt(f, 40))
        assertEquals(-1L, MatroskaRate.cuesAt("ftypisom and more".toByteArray()))
    }

    @Test
    fun theIndexsWholeLengthFromItsStart() {
        val cues = el(0x1C53BB6B, ByteArray(5000))
        assertEquals(cues.size.toLong(), MatroskaRate.wholeLength(cues, 12, MatroskaRate.CUES))
        // another element, or too few bytes for its size
        assertEquals(-1L, MatroskaRate.wholeLength(el(0x1F43B675, ByteArray(10)), 12, MatroskaRate.CUES))
        assertEquals(-1L, MatroskaRate.wholeLength(cues, 6, MatroskaRate.CUES))
    }
}
