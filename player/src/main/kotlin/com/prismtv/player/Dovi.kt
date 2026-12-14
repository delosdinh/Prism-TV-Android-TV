package com.prismtv.player

import java.nio.ByteBuffer

/**
 * Prism TV's Dolby Vision library (native/dovi: libdovi, MIT), built by CI for each processor. Missing (a build
 * without it), nothing is converted and profile 7 plays as before.
 */
internal object Dovi {
    val ready: Boolean = runCatching { System.loadLibrary("prismdovi") }.isSuccess

    /**
     * Rewrites the access unit at [offset] ([length] bytes) of a direct [buffer] in place: the RPU as profile 8.1, the
     * enhancement layer left out ([dropEnhancement]); with [keepMapping] a full enhancement layer's mapping curves stay
     * as made (libdovi's mode 5), else they are set to do nothing (mode 2). Returns its new length, or -1 when it is left
     * as it is.
     */
    @JvmStatic external fun rewrite(buffer: ByteBuffer, offset: Int, length: Int, dropEnhancement: Boolean, keepMapping: Boolean): Int

    /**
     * Takes the HDR10+ messages out of the access unit at [offset] ([length] bytes) of a direct [buffer], in place.
     * Returns its new length, or -1 when it is left as it is (none there).
     */
    @JvmStatic external fun stripHdr10Plus(buffer: ByteBuffer, offset: Int, length: Int): Int

    /**
     * Adds a Dolby Vision 8.1 RPU to the HDR10 access unit at [offset] ([length] bytes) of a direct [buffer], in place:
     * its scene data from the frame's HDR10+ (else the last frame's, else the video's own light levels: [maxDisplay]
     * and [maxCll], [maxFall] in nits, [minDisplay] in 1/10000 nit; 0 when not given). [fresh]: a new video or a seek.
     * Returns its new length, or -1 when it is left as it is.
     */
    @JvmStatic external fun hdr10Plus(
        buffer: ByteBuffer, offset: Int, length: Int, maxDisplay: Int, minDisplay: Int, maxCll: Int, maxFall: Int, fresh: Boolean,
    ): Int

    /**
     * The Dolby Vision access unit at [offset] ([length] bytes) of a direct [buffer] as HDR10+, in place: an HDR10+ SEI
     * made from its RPU's level 1 (else the last frame's, else the light levels as for [hdr10Plus]) before its first
     * slice, the RPU and the enhancement layer left out. Returns its new length, or -1 when it is left as it is.
     */
    @JvmStatic external fun toHdr10Plus(
        buffer: ByteBuffer, offset: Int, length: Int, maxDisplay: Int, minDisplay: Int, maxCll: Int, maxFall: Int, fresh: Boolean,
    ): Int
}

/** Dolby Vision's levels, and the light levels of an HDR10 video, for HDR10+ told as Dolby Vision 8.1. */
internal object DvLevel {
    /** Dolby Vision's levels 1 to 13 by the most pixels a second each takes (width x height x frames a second). */
    private val MAX_RATE = longArrayOf(
        1280L * 720 * 24, 1280L * 720 * 30, 1920L * 1080 * 24, 1920L * 1080 * 30, 1920L * 1080 * 60,
        3840L * 2160 * 24, 3840L * 2160 * 30, 3840L * 2160 * 48, 3840L * 2160 * 60, 3840L * 2160 * 120,
        7680L * 4320 * 30, 7680L * 4320 * 60, 7680L * 4320 * 120,
    )

    /** The lowest level that holds a video of [width] x [height] at [fps]. */
    fun of(width: Int, height: Int, fps: Float): Int {
        val rate = width.coerceAtLeast(1).toLong() * height.coerceAtLeast(1) * fps.coerceIn(1f, 240f).toLong()
        val at = MAX_RATE.indexOfFirst { rate <= it }
        return if (at < 0) MAX_RATE.size else at + 1
    }

    /**
     * Media3's HDR static info (CTA-861.3, little-endian: a type byte, the display's primaries and white point, its peak
     * in nits and its least in 1/10000 nit, then MaxCLL and MaxFALL in nits) as [peak, least, MaxCLL, MaxFALL].
     */
    fun light(info: ByteArray?): IntArray {
        if (info == null || info.size < 25) return IntArray(4)
        fun at(i: Int) = (info[i].toInt() and 0xFF) or ((info[i + 1].toInt() and 0xFF) shl 8)
        return intArrayOf(at(17), at(19), at(21), at(23))
    }
}
