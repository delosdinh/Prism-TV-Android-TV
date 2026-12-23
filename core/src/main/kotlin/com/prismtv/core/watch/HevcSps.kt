package com.prismtv.core.watch

/**
 * An HEVC film's transfer (its VUI's transfer_characteristics: 16 = PQ, HDR10 and Dolby Vision 8.1; 18 = HLG), read
 * from the SPS in its hvcC, as H.265 section 7.3.2.2 lays the SPS out. Safari wants it as the playlist's VIDEO-RANGE
 * ("MUST be specified unless all variants and renditions are SDR", Apple's HLS authoring spec 9.16).
 */
object HevcSps {
    /** The SPS's transfer_characteristics, or null when there is no SPS, no colour description, or it can't be read. */
    fun transfer(hvcC: ByteArray): Int? = runCatching { sps(hvcC)?.let(::readTransfer) }.getOrNull()

    /** The first SPS (NAL type 33) in an hvcC, emulation prevention taken out. */
    private fun sps(c: ByteArray): ByteArray? {
        if (c.size < 23) return null
        var at = 22
        val arrays = c[at++].toInt() and 0xFF
        repeat(arrays) {
            if (at + 3 > c.size) return null
            val type = c[at].toInt() and 0x3F
            val count = ((c[at + 1].toInt() and 0xFF) shl 8) or (c[at + 2].toInt() and 0xFF)
            at += 3
            repeat(count) {
                if (at + 2 > c.size) return null
                val len = ((c[at].toInt() and 0xFF) shl 8) or (c[at + 1].toInt() and 0xFF)
                at += 2
                if (at + len > c.size) return null
                if (type == 33) return unescape(c, at, len)
                at += len
            }
        }
        return null
    }

    private fun unescape(c: ByteArray, from: Int, len: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(len)
        var zeros = 0
        for (i in from until from + len) {
            val b = c[i].toInt() and 0xFF
            if (zeros >= 2 && b == 3) { zeros = 0; continue }
            zeros = if (b == 0) zeros + 1 else 0
            out.write(b)
        }
        return out.toByteArray()
    }

    private class Bits(val d: ByteArray, var pos: Int) {
        fun u(n: Int): Int {
            var v = 0
            repeat(n) {
                val byte = pos ushr 3
                if (byte >= d.size) throw IllegalStateException("past the end")
                v = (v shl 1) or ((d[byte].toInt() shr (7 - (pos and 7))) and 1)
                pos++
            }
            return v
        }
        fun flag() = u(1) == 1
        fun skip(n: Int) { pos += n }
        fun ue(): Int {
            var zeros = 0
            while (u(1) == 0) if (++zeros > 31) throw IllegalStateException("bad ue")
            return ((1L shl zeros) - 1 + u(zeros)).toInt()
        }
        fun se(): Int = ue().let { if (it and 1 == 1) (it + 1) / 2 else -(it / 2) }
    }

    private fun readTransfer(sps: ByteArray): Int? {
        val r = Bits(sps, 16)                       // after the two-byte NAL header
        r.skip(4)                                   // sps_video_parameter_set_id
        val maxSub = r.u(3)
        r.skip(1)                                   // sps_temporal_id_nesting_flag
        // profile_tier_level(1, maxSub)
        r.skip(2 + 1 + 5 + 32 + 4 + 43 + 1 + 8)
        val profilePresent = BooleanArray(maxSub)
        val levelPresent = BooleanArray(maxSub)
        for (i in 0 until maxSub) { profilePresent[i] = r.flag(); levelPresent[i] = r.flag() }
        if (maxSub > 0) for (i in maxSub until 8) r.skip(2)
        for (i in 0 until maxSub) {
            if (profilePresent[i]) r.skip(88)
            if (levelPresent[i]) r.skip(8)
        }
        r.ue()                                      // sps_seq_parameter_set_id
        if (r.ue() == 3) r.skip(1)                  // chroma_format_idc, separate_colour_plane_flag
        r.ue(); r.ue()                              // width, height
        if (r.flag()) repeat(4) { r.ue() }          // conformance window
        r.ue(); r.ue()                              // bit depths
        val pocBits = r.ue() + 4
        val ordering = r.flag()
        for (i in (if (ordering) 0 else maxSub)..maxSub) repeat(3) { r.ue() }
        repeat(6) { r.ue() }                        // block sizes, transform hierarchy depths
        if (r.flag() && r.flag()) scalingList(r)    // scaling_list_enabled_flag, sps_scaling_list_data_present_flag
        r.skip(2)                                   // amp, sample_adaptive_offset
        if (r.flag()) { r.skip(8); r.ue(); r.ue(); r.skip(1) }  // pcm
        val sets = r.ue()
        val deltas = IntArray(sets)                 // NumDeltaPocs of each set
        for (i in 0 until sets) deltas[i] = shortTermSet(r, i, deltas)
        if (r.flag()) repeat(r.ue()) { r.skip(pocBits + 1) }   // long-term pictures
        r.skip(2)                                   // temporal_mvp, strong_intra_smoothing
        if (!r.flag()) return null                  // vui_parameters_present_flag
        if (r.flag() && r.u(8) == 255) r.skip(32)   // aspect ratio
        if (r.flag()) r.skip(1)                     // overscan
        if (!r.flag()) return null                  // video_signal_type_present_flag
        r.skip(3 + 1)                               // video_format, video_full_range_flag
        if (!r.flag()) return null                  // colour_description_present_flag
        r.skip(8)                                   // colour_primaries
        return r.u(8)
    }

    private fun scalingList(r: Bits) {
        for (size in 0 until 4) {
            var matrix = 0
            while (matrix < 6) {
                if (!r.flag()) r.ue()               // scaling_list_pred_mode_flag, pred_matrix_id_delta
                else {
                    val coefs = minOf(64, 1 shl (4 + (size shl 1)))
                    if (size > 1) r.se()
                    repeat(coefs) { r.se() }
                }
                matrix += if (size == 3) 3 else 1
            }
        }
    }

    /** st_ref_pic_set(i): the number of pictures it names (later sets can be predicted from it). */
    private fun shortTermSet(r: Bits, i: Int, deltas: IntArray): Int {
        if (i != 0 && r.flag()) {                   // inter_ref_pic_set_prediction_flag
            r.skip(1); r.ue()                       // delta_rps_sign, abs_delta_rps_minus1 (delta_idx only in slices)
            var n = 0
            for (j in 0..deltas[i - 1]) {
                val used = r.flag()
                val use = if (!used) r.flag() else true
                if (used || use) n++
            }
            return n
        }
        val negative = r.ue()
        val positive = r.ue()
        repeat(negative + positive) { r.ue(); r.skip(1) }
        return negative + positive
    }
}
