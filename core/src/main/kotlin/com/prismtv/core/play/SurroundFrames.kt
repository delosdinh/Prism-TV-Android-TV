package com.prismtv.core.play

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Plain surround sound (interleaved PCM, as Android's decoders give it) cut into the frames a Dolby encoder takes:
 * [FRAME] samples of each of 5.1's six channels, one channel after another, as floats (FFmpeg's planar float).
 * Android's 5.1 order (front left, front right, centre, LFE, back left, back right) is FFmpeg's "5.1(back)", so six
 * channels go across as they are; 7.1 (… back left, back right, side left, side right) has each side folded into the
 * back on its side (both at -3 dB, which keeps their loudness). Each frame carries the time of its first sample.
 */
class SurroundFrames(val channels: Int, val rate: Int) {
    private val planar = FloatArray(OUT * FRAME)
    private var filled = 0
    private var firstUs = 0L

    /** Samples held for the next frame (fewer than [FRAME]). */
    val held: Int get() = filled

    /** Forgets what was held (a seek, a new stream). */
    fun clear() {
        filled = 0
    }

    /**
     * Reads every sample of [pcm] (16-bit when [float] is false, else 32-bit float; little-endian) and hands each full
     * frame to [frame] with its time. The frame's array is reused: copy what is needed before returning.
     */
    fun add(pcm: ByteBuffer, float: Boolean, timeUs: Long, frame: (FloatArray, Long) -> Unit) {
        val b = pcm.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bytes = if (float) 4 else 2
        val count = b.remaining() / (bytes * channels)
        val one = FloatArray(channels)
        for (i in 0 until count) {
            for (c in 0 until channels) one[c] = if (float) b.getFloat() else b.getShort() / 32768f
            if (filled == 0) firstUs = timeUs + i * 1_000_000L / rate
            put(one)
            if (filled == FRAME) {
                frame(planar, firstUs)
                filled = 0
            }
        }
    }

    private fun put(s: FloatArray) {
        val at = filled
        when (channels) {
            6 -> for (c in 0 until 6) planar[c * FRAME + at] = s[c]
            8 -> {
                for (c in 0 until 4) planar[c * FRAME + at] = s[c]
                planar[4 * FRAME + at] = (s[4] + s[6]) * FOLD
                planar[5 * FRAME + at] = (s[5] + s[7]) * FOLD
            }
        }
        filled++
    }

    companion object {
        /** Samples a channel in one AC-3 or E-AC-3 frame (six blocks of 256). */
        const val FRAME = 1536
        const val OUT = 6
        private const val FOLD = 0.70710677f

        /** Channel counts that can be made 5.1 here. */
        fun takes(channels: Int, rate: Int): Boolean = channels in setOf(6, 8) && rate in setOf(32_000, 44_100, 48_000)
    }
}
