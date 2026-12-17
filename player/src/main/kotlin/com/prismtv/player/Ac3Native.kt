package com.prismtv.player

/**
 * Prism TV's Dolby encoder (native/ac3 on FFmpeg's LGPL AC-3 and E-AC-3 encoders, shared libraries), built by CI for
 * each processor. Missing (a build without it), surround sound goes out as plain sound, as before.
 */
internal object Ac3Native {
    val ready: Boolean = runCatching {
        System.loadLibrary("avutil")
        System.loadLibrary("avcodec")
        System.loadLibrary("prismac3")
    }.isSuccess

    /** An encoder for 5.1 at [rate] Hz and [bitrate] bit/s (E-AC-3 when [eac3], else AC-3); 0 when it can't be made. */
    @JvmStatic external fun open(eac3: Boolean, rate: Int, bitrate: Int): Long

    /** Samples a channel in one frame (1536). */
    @JvmStatic external fun frameSize(handle: Long): Int

    /** One frame (six channels one after another) into [out]: the syncframe's length, 0 for none yet, -1 on a failure. */
    @JvmStatic external fun encode(handle: Long, planar: FloatArray, out: ByteArray): Int

    @JvmStatic external fun close(handle: Long)
}
