package com.prismtv.core.play

/**
 * Prism TV's own sound decoders (FFmpeg's, an LGPL build: the player's FfAudio): which sound formats they take, by
 * Media3's names, and what each decoder needs to start. They decode only what the box can neither decode nor send
 * on as it is (TrueHD and DTS on most boxes, Dolby on a box without Dolby's decoders), as Kodi decodes it itself.
 *
 * Adapted from Media3's decoder_ffmpeg (FfmpegLibrary.getCodecName, FfmpegAudioDecoder.getExtraData; Apache 2.0).
 */
object SoundDecoding {
    /** FFmpeg's decoder for a format (Media3's MIME name), or null for one Prism TV leaves to the box. */
    fun codecOf(mime: String?): String? = when (mime) {
        "audio/ac3" -> "ac3"
        "audio/eac3", "audio/eac3-joc" -> "eac3"
        "audio/true-hd" -> "truehd"
        // DTS, DTS-HD (Master Audio and High Resolution) and DTS Express; DTS:X's own stream (DTS-UHD) FFmpeg can't read
        "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.hd;profile=lbr" -> "dca"
        "audio/flac" -> "flac"
        "audio/alac" -> "alac"
        "audio/opus" -> "opus"
        "audio/vorbis" -> "vorbis"
        else -> null
    }

    /** What FFmpeg's decoder is opened with for a format ("extra data"): null when it needs nothing. */
    fun extraData(mime: String?, init: List<ByteArray>): ByteArray? = when (mime) {
        "audio/opus" -> init.firstOrNull()
        "audio/alac" -> init.firstOrNull()?.let(::alacAtom)
        "audio/vorbis" -> if (init.size >= 2) vorbis(init[0], init[1]) else null
        else -> null
    }

    /** FFmpeg's ALAC decoder wants the whole "alac" atom, where Media3 keeps only the magic cookie inside it. */
    fun alacAtom(cookie: ByteArray): ByteArray {
        val size = 12 + cookie.size
        val out = ByteArray(size)
        putInt(out, 0, size)
        putInt(out, 4, 0x616c6163) // "alac"
        putInt(out, 8, 0) // version and flags
        cookie.copyInto(out, 12)
        return out
    }

    /** The sample rate an ALAC atom names (its last four bytes), for FFmpegs that do not say it themselves. */
    fun alacRate(atom: ByteArray): Int =
        if (atom.size < 4) 0
        else atom.takeLast(4).fold(0L) { n, b -> (n shl 8) or (b.toLong() and 0xFF) }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** Vorbis' first two headers, each after its length in two bytes (as FFmpeg's decoder reads them). */
    private fun vorbis(first: ByteArray, second: ByteArray): ByteArray {
        val out = ByteArray(first.size + second.size + 6)
        out[0] = (first.size shr 8).toByte()
        out[1] = (first.size and 0xFF).toByte()
        first.copyInto(out, 2)
        out[first.size + 2] = 0
        out[first.size + 3] = 0
        out[first.size + 4] = (second.size shr 8).toByte()
        out[first.size + 5] = (second.size and 0xFF).toByte()
        second.copyInto(out, first.size + 6)
        return out
    }

    private fun putInt(a: ByteArray, at: Int, v: Int) {
        a[at] = (v ushr 24).toByte()
        a[at + 1] = (v ushr 16).toByte()
        a[at + 2] = (v ushr 8).toByte()
        a[at + 3] = v.toByte()
    }
}
