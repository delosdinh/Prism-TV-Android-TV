package com.prismtv.core.play

import kotlin.math.abs

/**
 * A Matroska file's video frame rate, from the file's own header: its video track's DefaultDuration (how long each
 * frame lasts, in nanoseconds). Media3 1.11.1 reads that value only to time laced frames and leaves the video's frame
 * rate unset, so a Matroska film said nothing of its rate until about four seconds of it had shown ([FrameRate]), and
 * Match frame rate then switched the TV while it played (24 Dec 2026, the AM9 Pro). Read from the first bytes of the
 * file as they go by, the rate is known before the first frame.
 */
object MatroskaRate {
    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val TRACKS = 0x1654AE6BL
    private const val CLUSTER = 0x1F43B675L
    private const val TRACK_ENTRY = 0xAEL
    private const val TRACK_TYPE = 0x83L
    private const val DEFAULT_DURATION = 0x23E383L
    private const val VIDEO_SETTINGS = 0xE0L
    private const val PIXEL_WIDTH = 0xB0L
    private const val PIXEL_HEIGHT = 0xBAL
    private const val VIDEO = 1L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val INFO = 0x1549A966L
    private const val TIMECODE_SCALE = 0x2AD7B1L
    private const val DURATION = 0x4489L

    /** Matroska's index (Cues): where each part of the film starts. */
    const val CUES = 0x1C53BB6BL

    /** The file starts as a Matroska (or WebM) file does. */
    fun isMatroska(head: ByteArray, length: Int = head.size): Boolean =
        length >= 4 && (head[0].toInt() and 0xFF) == 0x1A && (head[1].toInt() and 0xFF) == 0x45 &&
            (head[2].toInt() and 0xFF) == 0xDF && (head[3].toInt() and 0xFF) == 0xA3

    /**
     * What [head] (the file's first [length] bytes) says: [Read.Rate] with the rate put on the common one it is within
     * [FrameRate.CLOSE] of, [Read.More] when the tracks lie further on, [Read.None] when it can't be told (not Matroska,
     * no frame length, a rate that isn't a common one, or a cluster before the tracks).
     */
    fun read(head: ByteArray, length: Int = head.size): Read {
        if (!isMatroska(head, length)) return Read.None
        val p = Parser(head, length)
        val ebml = p.element() ?: return Read.More
        if (ebml.id != EBML || ebml.size < 0) return Read.None
        p.at = ebml.body + ebml.size
        val segment = p.element() ?: return Read.More
        if (segment.id != SEGMENT) return Read.None
        val segmentEnd = if (segment.size < 0) Long.MAX_VALUE else segment.body + segment.size
        // the film's length, from its Info (before the tracks in the files seen): a place in per cent can be opened at
        var lengthMs = 0L
        while (p.at < segmentEnd) {
            val e = p.element() ?: return Read.More
            when (e.id) {
                TRACKS -> {
                    if (e.size < 0) return Read.None
                    val r = tracks(p, e.body, e.body + e.size)
                    return if (r is Read.Rate && lengthMs > 0) r.copy(durationMs = lengthMs) else r
                }
                INFO -> {
                    if (e.size < 0) return Read.None
                    lengthMs = info(p, e.body, e.body + e.size)
                    p.at = e.body + e.size
                }
                CLUSTER -> return Read.None
                else -> {
                    if (e.size < 0) return Read.None
                    p.at = e.body + e.size
                }
            }
        }
        return Read.None
    }

    /**
     * Where in the file the index ([CUES]) starts, from the seek head in [head] (the file's first [length] bytes); -1
     * when the head doesn't say. Media3 goes there before the first frame (the index lies at the end of most films), so
     * it can be read while the TV takes the film's mode.
     */
    fun cuesAt(head: ByteArray, length: Int = head.size): Long {
        if (!isMatroska(head, length)) return -1
        val p = Parser(head, length)
        val ebml = p.element() ?: return -1
        if (ebml.id != EBML || ebml.size < 0) return -1
        p.at = ebml.body + ebml.size
        val segment = p.element() ?: return -1
        if (segment.id != SEGMENT) return -1
        // a seek head's positions count from the start of the segment's body
        val base = segment.body
        val segmentEnd = if (segment.size < 0) Long.MAX_VALUE else segment.body + segment.size
        while (p.at < segmentEnd) {
            val e = p.element() ?: return -1
            if (e.size < 0) return -1
            when (e.id) {
                SEEK_HEAD -> seekTo(p, e.body, e.body + e.size, CUES)?.let { return base + it }
                CLUSTER -> return -1
            }
            p.at = e.body + e.size
        }
        return -1
    }

    /** The position a seek head (its body from [from] to [to]) gives for [target], or null. */
    private fun seekTo(p: Parser, from: Long, to: Long, target: Long): Long? {
        p.at = from
        while (p.at < to) {
            val seek = p.element() ?: return null
            if (seek.size < 0) return null
            if (seek.id == SEEK) {
                var id = 0L
                var position = -1L
                p.at = seek.body
                while (p.at < seek.body + seek.size) {
                    val e = p.element() ?: return null
                    if (e.size < 0 || e.body + e.size > p.length) return null
                    when (e.id) {
                        SEEK_ID -> id = p.uint(e.body, e.size)
                        SEEK_POSITION -> position = p.uint(e.body, e.size)
                    }
                    p.at = e.body + e.size
                }
                if (id == target && position >= 0) return position
            }
            p.at = seek.body + seek.size
        }
        return null
    }

    /**
     * The whole length (its id, size and body) of the element that starts [bytes] when it is [id]; -1 when it is
     * another element, its size is unknown, or the first [length] bytes don't hold its id and size.
     */
    fun wholeLength(bytes: ByteArray, length: Int, id: Long): Long {
        val p = Parser(bytes, length)
        val e = p.element() ?: return -1
        if (e.id != id || e.size < 0) return -1
        return e.body + e.size
    }

    /** The film's length in ms from its Info (Duration in TimecodeScale units); 0 when it doesn't say. */
    private fun info(p: Parser, from: Long, to: Long): Long {
        if (to > p.length) return 0
        p.at = from
        var scale = 1_000_000L
        var duration = 0.0
        while (p.at < to) {
            val e = p.element() ?: return 0
            if (e.size < 0) return 0
            when (e.id) {
                TIMECODE_SCALE -> p.uint(e.body, e.size).takeIf { it > 0 }?.let { scale = it }
                DURATION -> duration = p.float(e.body, e.size)
            }
            p.at = e.body + e.size
        }
        if (duration.isNaN() || duration <= 0) return 0
        return (duration * scale / 1_000_000.0).toLong()
    }

    private fun tracks(p: Parser, from: Long, to: Long): Read {
        if (to > p.length) return Read.More
        p.at = from
        while (p.at < to) {
            val e = p.element() ?: return Read.More
            if (e.size < 0) return Read.None
            if (e.id == TRACK_ENTRY) entryRate(p, e.body, e.body + e.size)?.let { return it }
            p.at = e.body + e.size
        }
        return Read.None
    }

    /** A video track's rate: [Read.Rate], [Read.None] for a video track without a usable one, null for another track. */
    private fun entryRate(p: Parser, from: Long, to: Long): Read? {
        p.at = from
        var type = 0L
        var duration = 0L
        var width = 0L
        var height = 0L
        while (p.at < to) {
            val e = p.element() ?: return null
            if (e.size < 0) return null
            when (e.id) {
                TRACK_TYPE -> type = p.uint(e.body, e.size)
                DEFAULT_DURATION -> duration = p.uint(e.body, e.size)
                VIDEO_SETTINGS -> {
                    val end = e.body + e.size
                    p.at = e.body
                    while (p.at < end) {
                        val v = p.element() ?: break
                        if (v.size < 0) break
                        when (v.id) {
                            PIXEL_WIDTH -> width = p.uint(v.body, v.size)
                            PIXEL_HEIGHT -> height = p.uint(v.body, v.size)
                        }
                        p.at = v.body + v.size
                    }
                }
            }
            p.at = e.body + e.size
        }
        if (type != VIDEO) return null
        if (duration <= 0) return Read.None
        return snap(1_000_000_000.0 / duration)?.let { Read.Rate(it, width.toInt(), height.toInt()) } ?: Read.None
    }

    private fun snap(fps: Double): Float? {
        val near = FrameRate.COMMON.minByOrNull { abs(it - fps) } ?: return null
        return if (abs(near - fps) / near <= FrameRate.CLOSE) near.toFloat() else null
    }

    sealed class Read {
        /** The rate, the picture's size in pixels and the film's length in ms (0 where the header doesn't say). */
        data class Rate(val fps: Float, val width: Int = 0, val height: Int = 0, val durationMs: Long = 0) : Read()
        object More : Read()
        object None : Read()
    }

    private class Element(val id: Long, val body: Long, val size: Long)

    private class Parser(val bytes: ByteArray, val length: Int) {
        var at = 0L

        private fun byte(i: Long): Int = bytes[i.toInt()].toInt() and 0xFF

        /** The element at [at] (its id and size read, [at] left at its body), or null when the bytes run out. */
        fun element(): Element? {
            val id = vint(keepMarker = true) ?: return null
            val size = vint(keepMarker = false) ?: return null
            return Element(id.first, at, if (size.second) -1 else size.first)
        }

        /** A variable-length number at [at]: its value and whether it is all ones (an unknown size); null past the end. */
        private fun vint(keepMarker: Boolean): Pair<Long, Boolean>? {
            if (at >= length) return null
            val first = byte(at)
            if (first == 0) return null
            val n = Integer.numberOfLeadingZeros(first) - 23
            if (n > 8 || at + n > length) return null
            var value = if (keepMarker) first.toLong() else (first and (0xFF shr n)).toLong()
            var ones = (first and (0xFF shr n)) == (0xFF shr n)
            for (i in 1 until n) {
                val b = byte(at + i)
                value = (value shl 8) or b.toLong()
                if (b != 0xFF) ones = false
            }
            at += n
            return value to (ones && !keepMarker)
        }

        fun uint(from: Long, size: Long): Long {
            if (size !in 1..8 || from + size > length) return 0
            var v = 0L
            for (i in 0 until size) v = (v shl 8) or byte(from + i).toLong()
            return v
        }

        /** A Matroska float (4 or 8 bytes, big-endian); 0 for any other size. */
        fun float(from: Long, size: Long): Double = when (size) {
            4L -> java.lang.Float.intBitsToFloat(uint(from, 4).toInt()).toDouble()
            8L -> java.lang.Double.longBitsToDouble(uint(from, 8))
            else -> 0.0
        }
    }
}
