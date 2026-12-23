package com.prismtv.core.watch

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** Reads bits, most significant first (the sound formats' headers). */
class Bits(private val b: ByteArray, private var pos: Int = 0) {
    fun read(n: Int): Int {
        var v = 0
        repeat(n) {
            val byte = if (pos / 8 < b.size) b[pos / 8].toInt() and 0xFF else 0
            v = (v shl 1) or ((byte shr (7 - pos % 8)) and 1)
            pos++
        }
        return v
    }

    fun skip(n: Int) { pos += n }
    val at: Int get() = pos
}

/** Writes bits, most significant first. */
class BitWriter {
    private val out = ByteArrayOutputStream()
    private var cur = 0
    private var n = 0
    fun write(v: Int, bits: Int) {
        for (k in bits - 1 downTo 0) {
            cur = (cur shl 1) or ((v shr k) and 1)
            if (++n == 8) { out.write(cur); cur = 0; n = 0 }
        }
    }
    fun bytes(): ByteArray {
        if (n > 0) { out.write(cur shl (8 - n)); cur = 0; n = 0 }
        return out.toByteArray()
    }
}

/** A codec Watch here can hand to an iPhone as it is, with what its MP4 sample description needs. */
sealed class Codec {
    abstract val hls: String

    /** H.264: the file's avcC goes into an 'avc1' description. */
    class Avc(val config: ByteArray) : Codec() {
        override val hls: String get() = "avc1.%02X%02X%02X".format(config[1].toInt() and 0xFF, config[2].toInt() and 0xFF, config[3].toInt() and 0xFF)
    }

    /** HEVC: the file's hvcC into 'hvc1' (or 'dvh1' with Dolby Vision profile 5, whose colours need it). */
    class Hevc(val config: ByteArray, val dolbyVision: ByteArray?) : Codec() {
        val dvProfile: Int get() = dolbyVision?.takeIf { it.size >= 4 }?.let { (it[2].toInt() and 0xFF) shr 1 } ?: -1
        private val dvLevel: Int get() = dolbyVision?.takeIf { it.size >= 4 }?.let { ((it[2].toInt() and 1) shl 5) or ((it[3].toInt() and 0xFF) shr 3) } ?: 0
        val asDolbyVision: Boolean get() = dvProfile == 5
        override val hls: String
            get() {
                if (asDolbyVision) return "dvh1.%02d.%02d".format(dvProfile, dvLevel)
                val c = config
                val b1 = c[1].toInt() and 0xFF
                val space = listOf("", "A", "B", "C")[b1 shr 6]
                val tier = if (b1 and 0x20 != 0) "H" else "L"
                val profile = b1 and 0x1F
                var compat = 0L
                for (k in 2..5) compat = (compat shl 8) or (c[k].toLong() and 0xFF)
                val reversed = java.lang.Long.reverse(compat) ushr 32
                val level = c[12].toInt() and 0xFF
                val cons = (6..11).map { c[it].toInt() and 0xFF }.dropLastWhile { it == 0 }
                return "hvc1.$space$profile.${java.lang.Long.toHexString(reversed).uppercase()}.$tier$level" +
                    cons.joinToString("") { ".%02X".format(it) }
            }
    }

    /** AAC: its AudioSpecificConfig into an 'esds'. */
    class Aac(val asc: ByteArray, val rate: Int, val channels: Int, val objectType: Int) : Codec() {
        override val hls: String get() = "mp4a.40.$objectType"
        val samplesPerFrame: Int get() = if (objectType == 5 || objectType == 29) 2048 else 1024
    }

    /** Dolby Digital: 'ac-3' with a 'dac3' read from the first frame. */
    class Ac3(val dac3: ByteArray, val rate: Int, val channels: Int) : Codec() {
        override val hls: String get() = "ac-3"
    }

    /** Dolby Digital Plus: 'ec-3' with a 'dec3' read from the first frame. */
    class Eac3(val dec3: ByteArray, val rate: Int, val channels: Int, val samplesPerFrame: Int) : Codec() {
        override val hls: String get() = "ec-3"
    }
}

/** The codecs of Matroska tracks, as an iPhone's player takes them (Apple's HLS authoring rules). */
object Codecs {
    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    private val AC3_RATES = intArrayOf(48000, 44100, 32000)
    private val AC3_CHANNELS = intArrayOf(2, 1, 2, 3, 3, 4, 4, 5)
    private val AC3_RATE_KBPS = intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 448, 512, 576, 640)

    /** The video codecs that play on an iPhone: H.264 and HEVC. */
    fun video(t: MkvTrack): Codec? = when {
        t.codec == "V_MPEG4/ISO/AVC" && (t.private?.size ?: 0) >= 7 -> Codec.Avc(t.private!!)
        t.codec == "V_MPEGH/ISO/HEVC" && (t.private?.size ?: 0) >= 23 -> Codec.Hevc(t.private!!, t.dolbyVision)
        else -> null
    }

    /** The sound codecs that play on an iPhone as they are; [first] is the track's first frame (Dolby's headers). */
    fun audio(t: MkvTrack, first: ByteArray?): Codec? = when {
        t.codec.startsWith("A_AAC") -> aac(t)
        t.codec == "A_AC3" && first != null -> ac3(first)
        t.codec == "A_EAC3" && first != null -> eac3(first)
        else -> null
    }

    /** A plain name for a sound codec (the phone says why a source can't play there). */
    fun soundName(codec: String): String = when {
        codec.startsWith("A_DTS") -> "DTS"
        codec == "A_TRUEHD" -> "Dolby TrueHD"
        codec.startsWith("A_AAC") -> "AAC"
        codec == "A_AC3" -> "Dolby Digital"
        codec == "A_EAC3" -> "Dolby Digital Plus"
        codec == "A_FLAC" -> "FLAC"
        codec == "A_OPUS" -> "Opus"
        codec.startsWith("A_PCM") -> "PCM"
        codec.startsWith("A_MPEG") -> "MP3"
        else -> codec.removePrefix("A_")
    }

    fun aac(t: MkvTrack): Codec.Aac? {
        val asc = t.private?.takeIf { it.size >= 2 } ?: run {
            // A_AAC/MPEG4/LC and the like: no config in the file, so one is written from the codec's name
            val type = when {
                t.codec.endsWith("/SBR") -> 5
                t.codec.endsWith("/MAIN") -> 1
                t.codec.endsWith("/SSR") -> 3
                t.codec.endsWith("/LTP") -> 4
                else -> 2
            }
            val idx = RATES.indexOfFirst { it == t.rate.toInt() }.takeIf { it >= 0 } ?: return null
            val w = BitWriter()
            w.write(type, 5); w.write(idx, 4); w.write(t.channels, 4); w.write(0, 3)
            w.bytes()
        }
        val r = Bits(asc)
        var type = r.read(5)
        if (type == 31) type = 32 + r.read(6)
        val idx = r.read(4)
        val rate = if (idx == 15) r.read(24) else RATES.getOrElse(idx) { t.rate.toInt() }
        val ch = r.read(4).let { if (it == 0) t.channels else if (it == 7) 8 else it }
        return Codec.Aac(asc, rate, ch, if (type == 5 || type == 29) type else if (type in 1..4) 2 else type)
    }

    fun ac3(f: ByteArray): Codec.Ac3? {
        if (f.size < 8 || (f[0].toInt() and 0xFF) != 0x0B || (f[1].toInt() and 0xFF) != 0x77) return null
        val r = Bits(f, 32)
        val fscod = r.read(2)
        val frmsizecod = r.read(6)
        val bsid = r.read(5)
        if (bsid > 10) return null
        val bsmod = r.read(3)
        val acmod = r.read(3)
        if (acmod and 1 != 0 && acmod != 1) r.skip(2)
        if (acmod and 4 != 0) r.skip(2)
        if (acmod == 2) r.skip(2)
        val lfe = r.read(1)
        val w = BitWriter()
        w.write(fscod, 2); w.write(bsid, 5); w.write(bsmod, 3); w.write(acmod, 3); w.write(lfe, 1); w.write(frmsizecod shr 1, 5); w.write(0, 5)
        return Codec.Ac3(w.bytes(), AC3_RATES.getOrElse(fscod) { 48000 }, AC3_CHANNELS[acmod] + lfe)
    }

    fun eac3(f: ByteArray): Codec.Eac3? {
        if (f.size < 8 || (f[0].toInt() and 0xFF) != 0x0B || (f[1].toInt() and 0xFF) != 0x77) return null
        val r = Bits(f, 16)
        r.skip(2) // strmtyp
        r.skip(3) // substreamid
        val frmsiz = r.read(11)
        val fscod = r.read(2)
        val numblks: Int
        val rate: Int
        if (fscod == 3) {
            val fscod2 = r.read(2)
            numblks = 6
            rate = intArrayOf(24000, 22050, 16000).getOrElse(fscod2) { 24000 }
        } else {
            numblks = intArrayOf(1, 2, 3, 6)[r.read(2)]
            rate = AC3_RATES[fscod]
        }
        val acmod = r.read(3)
        val lfe = r.read(1)
        val bsid = r.read(5)
        if (bsid !in 11..16) return null
        val samples = numblks * 256
        val bytes = (frmsiz + 1) * 2
        // the whole access unit (independent frame and any dependent ones) counts toward the data rate
        val kbps = ((f.size.coerceAtLeast(bytes).toLong() * 8 * rate) / samples / 1000).toInt()
        val w = BitWriter()
        w.write(kbps.coerceAtMost(8191), 13); w.write(0, 3) // data_rate, num_ind_sub - 1
        w.write(if (fscod == 3) 0 else fscod, 2); w.write(bsid, 5); w.write(0, 1); w.write(0, 1) // fscod, bsid, reserved, asvc
        w.write(0, 3); w.write(acmod, 3); w.write(lfe, 1); w.write(0, 3); w.write(0, 4); w.write(0, 1) // bsmod, acmod, lfeon, reserved, num_dep_sub, reserved
        return Codec.Eac3(w.bytes(), rate, AC3_CHANNELS[acmod] + lfe, samples)
    }

    /** How long a sound frame lasts, from its codec (laced frames with no length in the file). */
    fun frameNs(t: MkvTrack, head: ByteArray): Long {
        val rate = t.rate.takeIf { it > 0 } ?: 48000.0
        val samples = when {
            t.codec.startsWith("A_AAC") -> aac(t)?.samplesPerFrame?.let { if (it == 2048) 1024 else it } ?: 1024
            t.codec == "A_AC3" -> 1536
            t.codec == "A_EAC3" -> eac3(head)?.samplesPerFrame ?: 1536
            t.codec.startsWith("A_MPEG/L3") -> 1152
            else -> 1024
        }
        return (samples * 1_000_000_000.0 / rate).toLong()
    }
}

/** MP4 boxes. */
object Box {
    fun box(type: String, vararg parts: ByteArray): ByteArray {
        val len = 8 + parts.sumOf { it.size }
        val out = ByteArrayOutputStream(len)
        out.write(u32(len.toLong()))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    fun full(type: String, version: Int, flags: Int, vararg parts: ByteArray): ByteArray =
        box(type, byteArrayOf(version.toByte(), (flags shr 16).toByte(), (flags shr 8).toByte(), flags.toByte()), *parts)

    fun u8(v: Int) = byteArrayOf(v.toByte())
    fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    fun u64(v: Long) = u32(v ushr 32) + u32(v and 0xFFFFFFFFL)
    fun zeros(n: Int) = ByteArray(n)
    fun cat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(parts.sumOf { it.size })
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    val MATRIX: ByteArray = cat(u32(0x00010000), u32(0), u32(0), u32(0), u32(0x00010000), u32(0), u32(0), u32(0), u32(0x40000000))

    /** An MP4 language code from an ISO 639-2 one ("und" when it isn't three letters). */
    fun language(code: String): ByteArray {
        val c = code.lowercase().take(3).takeIf { it.length == 3 && it.all { ch -> ch in 'a'..'z' } } ?: "und"
        val v = ((c[0] - 'a' + 1) shl 10) or ((c[1] - 'a' + 1) shl 5) or (c[2] - 'a' + 1)
        return u16(v)
    }

    private fun descriptor(tag: Int, body: ByteArray): ByteArray {
        val n = body.size
        return cat(u8(tag), u8(0x80 or ((n shr 21) and 0x7F)), u8(0x80 or ((n shr 14) and 0x7F)), u8(0x80 or ((n shr 7) and 0x7F)), u8(n and 0x7F), body)
    }

    fun esds(asc: ByteArray, bitrate: Long): ByteArray {
        val dsi = descriptor(0x05, asc)
        val dcd = descriptor(0x04, cat(u8(0x40), u8(0x15), byteArrayOf(0, 0, 0), u32(bitrate), u32(bitrate), dsi))
        val es = descriptor(0x03, cat(u16(0), u8(0), dcd, descriptor(0x06, u8(0x02))))
        return full("esds", 0, 0, es)
    }
}

/**
 * Fragmented MP4 (CMAF-style) for HLS: an initialisation segment for one track, then pieces of samples, each a
 * 'moof' and its 'mdat'. One track per file: Apple wants the sound apart from the picture.
 */
object Fmp4 {
    /** A sample: its bytes, how long it lasts and its presentation offset (ticks), keyframe or not. */
    class Sample(val data: ByteArray, val duration: Int, val offset: Int, val key: Boolean)

    fun init(codec: Codec, timescale: Int, width: Int, height: Int, language: String): ByteArray {
        val video = codec is Codec.Avc || codec is Codec.Hevc
        val ftyp = Box.box("ftyp", "iso6".toByteArray(), Box.u32(0), "iso6".toByteArray(), "cmfc".toByteArray(), "mp41".toByteArray())
        val mvhd = Box.full(
            "mvhd", 0, 0, Box.u32(0), Box.u32(0), Box.u32(timescale.toLong()), Box.u32(0), Box.u32(0x00010000), Box.u16(0x0100), Box.zeros(10),
            Box.MATRIX, Box.zeros(24), Box.u32(2),
        )
        val tkhd = Box.full(
            "tkhd", 0, 3, Box.u32(0), Box.u32(0), Box.u32(1), Box.u32(0), Box.u32(0), Box.zeros(8), Box.u16(0), Box.u16(0),
            Box.u16(if (video) 0 else 0x0100), Box.u16(0), Box.MATRIX, Box.u32((width.toLong() shl 16)), Box.u32((height.toLong() shl 16)),
        )
        val mdhd = Box.full("mdhd", 0, 0, Box.u32(0), Box.u32(0), Box.u32(timescale.toLong()), Box.u32(0), Box.language(language), Box.u16(0))
        val hdlr = Box.full(
            "hdlr", 0, 0, Box.u32(0), (if (video) "vide" else "soun").toByteArray(), Box.zeros(12),
            (if (video) "VideoHandler" else "SoundHandler").toByteArray() + Box.u8(0),
        )
        val head = if (video) Box.full("vmhd", 0, 1, Box.zeros(8)) else Box.full("smhd", 0, 0, Box.zeros(4))
        val dinf = Box.box("dinf", Box.full("dref", 0, 0, Box.u32(1), Box.full("url ", 0, 1)))
        val stbl = Box.box(
            "stbl", Box.full("stsd", 0, 0, Box.u32(1), sampleEntry(codec, width, height)),
            Box.full("stts", 0, 0, Box.u32(0)), Box.full("stsc", 0, 0, Box.u32(0)), Box.full("stsz", 0, 0, Box.u32(0), Box.u32(0)),
            Box.full("stco", 0, 0, Box.u32(0)),
        )
        val trak = Box.box("trak", tkhd, Box.box("mdia", mdhd, hdlr, Box.box("minf", head, dinf, stbl)))
        val mvex = Box.box("mvex", Box.full("trex", 0, 0, Box.u32(1), Box.u32(1), Box.u32(0), Box.u32(0), Box.u32(0)))
        return Box.cat(ftyp, Box.box("moov", mvhd, trak, mvex))
    }

    private fun sampleEntry(codec: Codec, width: Int, height: Int): ByteArray = when (codec) {
        is Codec.Avc -> visual("avc1", width, height, Box.box("avcC", codec.config))
        is Codec.Hevc -> if (codec.asDolbyVision) {
            val dv = codec.dolbyVision!!
            visual("dvh1", width, height, Box.box("hvcC", codec.config), Box.box(if (codec.dvProfile > 7) "dvvC" else "dvcC", dv))
        } else visual("hvc1", width, height, Box.box("hvcC", codec.config))
        is Codec.Aac -> sound("mp4a", codec.channels, codec.rate, Box.esds(codec.asc, 0))
        is Codec.Ac3 -> sound("ac-3", 2, codec.rate, Box.box("dac3", codec.dac3))
        is Codec.Eac3 -> sound("ec-3", 2, codec.rate, Box.box("dec3", codec.dec3))
    }

    private fun visual(type: String, w: Int, h: Int, vararg children: ByteArray): ByteArray = Box.box(
        type, Box.zeros(6), Box.u16(1), Box.zeros(16), Box.u16(w), Box.u16(h), Box.u32(0x00480000), Box.u32(0x00480000), Box.u32(0),
        Box.u16(1), Box.zeros(32), Box.u16(0x0018), Box.u16(0xFFFF), *children,
    )

    private fun sound(type: String, channels: Int, rate: Int, vararg children: ByteArray): ByteArray = Box.box(
        type, Box.zeros(6), Box.u16(1), Box.zeros(8), Box.u16(channels.coerceIn(1, 8)), Box.u16(16), Box.u16(0), Box.u16(0),
        Box.u32(((rate.toLong() and 0xFFFF) shl 16)), *children,
    )

    /**
     * A piece to send as it is written: [length] bytes, the frames' own arrays written one after another (a 4K
     * piece is over 100 MB at 100 Mbit/s: a second whole copy of it ran the box out of memory, 23 Dec 2026).
     */
    class Out(val length: Long, val write: (OutputStream) -> Unit) {
        fun bytes(): ByteArray = ByteArrayOutputStream(length.toInt()).also(write).toByteArray()
    }

    /** One piece: number [sequence] (from 1), its first sample decoded at [decodeTime] ticks. */
    fun segment(sequence: Int, decodeTime: Long, samples: List<Sample>, video: Boolean): ByteArray =
        segmentOut(sequence, decodeTime, samples, video).bytes()

    /** [segment], to be written as it goes. */
    fun segmentOut(sequence: Int, decodeTime: Long, samples: List<Sample>, video: Boolean): Out {
        val flags = 0x1 or 0x100 or 0x200 or (if (video) 0x400 or 0x800 else 0)
        val perSample = if (video) 16 else 8
        val trunLen = 12 + 4 + 4 + samples.size * perSample
        val tfhd = Box.full("tfhd", 0, 0x020000, Box.u32(1))
        val tfdt = Box.full("tfdt", 1, 0, Box.u64(decodeTime))
        val mfhd = Box.full("mfhd", 0, 0, Box.u32(sequence.toLong()))
        val moofLen = 8 + mfhd.size + 8 + tfhd.size + tfdt.size + trunLen
        val trun = ByteArrayOutputStream(trunLen)
        trun.write(Box.u32(trunLen.toLong()))
        trun.write("trun".toByteArray())
        trun.write(byteArrayOf(1, (flags shr 16).toByte(), (flags shr 8).toByte(), flags.toByte()))
        trun.write(Box.u32(samples.size.toLong()))
        trun.write(Box.u32((moofLen + 8).toLong()))
        for (s in samples) {
            trun.write(Box.u32(s.duration.toLong()))
            trun.write(Box.u32(s.data.size.toLong()))
            if (video) {
                trun.write(Box.u32(if (s.key) 0x02000000L else 0x01010000L))
                trun.write(Box.u32(s.offset.toLong() and 0xFFFFFFFFL))
            }
        }
        val moof = Box.box("moof", mfhd, Box.box("traf", tfhd, tfdt, trun.toByteArray()))
        val mdatLen = 8 + samples.sumOf { it.data.size.toLong() }
        val head = moof + Box.u32(mdatLen) + "mdat".toByteArray()
        return Out(moof.size + mdatLen) { out ->
            out.write(head)
            samples.forEach { out.write(it.data) }
        }
    }
}
