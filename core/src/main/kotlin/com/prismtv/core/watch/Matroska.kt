package com.prismtv.core.watch

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.Inflater

/** An MKV file the box can't read (not Matroska, or missing what Watch here needs). */
class NotReadable(why: String) : IOException(why)

/** One EBML element: its id, where its data starts, its size (-1: unknown) and where it ends. */
data class Element(val id: Long, val start: Long, val data: Long, val size: Long, val end: Long)

/**
 * EBML, the grammar of Matroska (the EBML RFC 8794): elements of an id and a size, both written as variable-length
 * numbers, read from a [RangeSource] in small windows.
 */
class Ebml(val src: RangeSource) {
    private var winPos = -1L
    private var win = ByteArray(0)

    private fun byteAt(pos: Long): Int {
        if (pos < winPos || pos >= winPos + win.size) {
            win = src.read(pos, 64 * 1024)
            winPos = pos
            if (win.isEmpty()) throw NotReadable("the file ends early")
        }
        return win[(pos - winPos).toInt()].toInt() and 0xFF
    }

    fun bytes(pos: Long, len: Int): ByteArray {
        if (len <= 0) return ByteArray(0)
        if (pos >= winPos && pos + len <= winPos + win.size) return win.copyOfRange((pos - winPos).toInt(), (pos - winPos).toInt() + len)
        return src.read(pos, len)
    }

    /** The element whose header starts at [pos] (null past [limit] or the end of the file). */
    fun element(pos: Long, limit: Long = src.size): Element? {
        if (pos >= limit || pos >= src.size) return null
        val first = byteAt(pos)
        if (first == 0) throw NotReadable("a broken element")
        val idLen = Integer.numberOfLeadingZeros(first) - 23
        if (idLen > 4) throw NotReadable("a broken element")
        var id = first.toLong()
        for (k in 1 until idLen) id = (id shl 8) or byteAt(pos + k).toLong()
        val s0 = byteAt(pos + idLen)
        if (s0 == 0) throw NotReadable("a broken size")
        val sizeLen = Integer.numberOfLeadingZeros(s0) - 23
        var size = (s0 and (0xFF shr sizeLen)).toLong()
        var allOnes = size == (0xFF shr sizeLen).toLong()
        for (k in 1 until sizeLen) {
            val b = byteAt(pos + idLen + k)
            if (b != 0xFF) allOnes = false
            size = (size shl 8) or b.toLong()
        }
        val data = pos + idLen + sizeLen
        return if (allOnes) Element(id, pos, data, -1, limit) else Element(id, pos, data, size, data + size)
    }

    /** The children of [e] (up to [e]'s end). */
    fun children(e: Element): Sequence<Element> = sequence {
        var at = e.data
        while (at < e.end) {
            val c = element(at, e.end) ?: break
            yield(c)
            if (c.size < 0) break
            at = c.end
        }
    }

    fun uint(e: Element): Long {
        var v = 0L
        for (k in 0 until e.size.toInt().coerceAtMost(8)) v = (v shl 8) or byteAt(e.data + k).toLong()
        return v
    }

    fun float(e: Element): Double = when (e.size.toInt()) {
        4 -> java.lang.Float.intBitsToFloat(uint(e).toInt()).toDouble()
        8 -> java.lang.Double.longBitsToDouble(uint(e))
        else -> 0.0
    }

    fun string(e: Element): String = String(bytes(e.data, e.size.toInt()), Charsets.UTF_8).trimEnd('\u0000')

    fun data(e: Element): ByteArray = bytes(e.data, e.size.toInt())
}

/** A track of the film: video, sound or subtitles, and what its frames need. */
data class MkvTrack(
    val number: Int,
    /** 1 video, 2 sound, 17 subtitles. */
    val type: Int,
    val codec: String,
    val private: ByteArray?,
    /** Nanoseconds each frame lasts, when the file says (0: it doesn't). */
    val defaultDurationNs: Long,
    val language: String,
    val name: String,
    val isDefault: Boolean,
    val forced: Boolean,
    val width: Int,
    val height: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val rate: Double,
    val channels: Int,
    val bitDepth: Int,
    /** Header stripping: these bytes go back in front of every frame. */
    val stripped: ByteArray?,
    /** Frames squeezed with zlib. */
    val zlib: Boolean,
    /** Dolby Vision's configuration (dvcC / dvvC), when the track has one. */
    val dolbyVision: ByteArray?,
    /** Video's Colour › TransferCharacteristics (16 = PQ, 18 = HLG), 0 when the file doesn't say. */
    val transfer: Int = 0,
) {
    val isVideo: Boolean get() = type == 1
    val isAudio: Boolean get() = type == 2
    val isText: Boolean get() = type == 17
}

/** A keyframe the file lists (Cues): its time and where its cluster starts. */
data class Cue(val timeNs: Long, val cluster: Long, val track: Int)

/** One frame: its track, its time (presentation, nanoseconds), keyframe or not, its bytes. */
class Frame(val track: Int, val timeNs: Long, val key: Boolean, val data: ByteArray, val durationNs: Long = 0)

/**
 * A Matroska / WebM file read for Watch here: its tracks, length and keyframe list (Cues) from its head (and the end,
 * where the Cues usually are), then the frames of any stretch, cluster by cluster.
 */
class Matroska(val src: RangeSource) {
    val ebml = Ebml(src)
    val segmentData: Long
    val segmentEnd: Long
    var timescaleNs = 1_000_000L
        private set
    var durationNs = 0L
        private set
    val tracks = ArrayList<MkvTrack>()
    val cues = ArrayList<Cue>()
    /** Where the first cluster starts. */
    var firstCluster = -1L
        private set

    companion object {
        const val EBML = 0x1A45DFA3L
        const val SEGMENT = 0x18538067L
        const val SEEK_HEAD = 0x114D9B74L
        const val INFO = 0x1549A966L
        const val TRACKS = 0x1654AE6BL
        const val CUES = 0x1C53BB6BL
        const val CLUSTER = 0x1F43B675L
        const val TIMECODE = 0xE7L
        const val SIMPLE_BLOCK = 0xA3L
        const val BLOCK_GROUP = 0xA0L
        const val BLOCK = 0xA1L
        const val BLOCK_DURATION = 0x9BL
        const val REFERENCE_BLOCK = 0xFBL
        private val CLUSTER_CHILDREN = setOf(TIMECODE, SIMPLE_BLOCK, BLOCK_GROUP, 0xA7L, 0xABL, 0xBFL, 0xECL, 0x8EL, 0xAFL)
        private val TOP = setOf(SEEK_HEAD, INFO, TRACKS, CUES, CLUSTER, 0x1043A770L, 0x1254C367L, 0x1941A469L)

        /** True when [head] (the file's first bytes) is Matroska / WebM. */
        fun looksLike(head: ByteArray): Boolean = head.size >= 4 && (head[0].toInt() and 0xFF) == 0x1A &&
            (head[1].toInt() and 0xFF) == 0x45 && (head[2].toInt() and 0xFF) == 0xDF && (head[3].toInt() and 0xFF) == 0xA3
    }

    init {
        val head = ebml.element(0) ?: throw NotReadable("an empty file")
        if (head.id != EBML) throw NotReadable("not a Matroska file")
        val seg = ebml.element(head.end) ?: throw NotReadable("no segment")
        if (seg.id != SEGMENT) throw NotReadable("no segment")
        segmentData = seg.data
        segmentEnd = if (seg.size < 0) src.size else minOf(seg.end, src.size)
        val seen = HashSet<Long>()
        val seek = HashMap<Long, Long>()
        var at = segmentData
        // the head: everything up to the first cluster (SeekHead, Info, Tracks, sometimes the Cues)
        while (at < segmentEnd) {
            val e = ebml.element(at, segmentEnd) ?: break
            when (e.id) {
                SEEK_HEAD -> readSeekHead(e, seek)
                INFO -> readInfo(e)
                TRACKS -> readTracks(e)
                CUES -> readCues(e)
                CLUSTER -> { firstCluster = e.start; break }
            }
            seen += e.id
            if (e.size < 0) break
            at = e.end
        }
        for ((id, pos) in seek) {
            if (id in seen || id !in setOf(INFO, TRACKS, CUES)) continue
            val e = runCatching { ebml.element(pos, segmentEnd) }.getOrNull() ?: continue
            if (e.id != id) continue
            when (id) {
                INFO -> readInfo(e)
                TRACKS -> readTracks(e)
                CUES -> readCues(e)
            }
        }
        if (tracks.isEmpty()) throw NotReadable("no tracks")
        if (firstCluster < 0) throw NotReadable("no clusters")
        cues.sortBy { it.timeNs }
    }

    private fun readSeekHead(e: Element, into: MutableMap<Long, Long>) {
        for (s in ebml.children(e)) {
            if (s.id != 0x4DBBL) continue
            var id = 0L
            var pos = -1L
            for (c in ebml.children(s)) when (c.id) {
                0x53ABL -> id = ebml.data(c).fold(0L) { a, b -> (a shl 8) or (b.toLong() and 0xFF) }
                0x53ACL -> pos = ebml.uint(c)
            }
            if (id != 0L && pos >= 0) into.putIfAbsent(id, segmentData + pos)
        }
    }

    private fun readInfo(e: Element) {
        var duration = 0.0
        for (c in ebml.children(e)) when (c.id) {
            0x2AD7B1L -> timescaleNs = ebml.uint(c).takeIf { it > 0 } ?: 1_000_000L
            0x4489L -> duration = ebml.float(c)
        }
        durationNs = (duration * timescaleNs).toLong()
    }

    private fun readTracks(e: Element) {
        tracks.clear()
        for (t in ebml.children(e)) {
            if (t.id != 0xAEL) continue
            var number = 0
            var type = 0
            var codec = ""
            var priv: ByteArray? = null
            var dur = 0L
            var lang = "eng"
            var bcp = ""
            var name = ""
            var def = true
            var forced = false
            var w = 0
            var h = 0
            var dw = 0
            var dh = 0
            var rate = 8000.0
            var ch = 1
            var depth = 0
            var stripped: ByteArray? = null
            var zlib = false
            var dv: ByteArray? = null
            var transfer = 0
            for (c in ebml.children(t)) when (c.id) {
                0xD7L -> number = ebml.uint(c).toInt()
                0x83L -> type = ebml.uint(c).toInt()
                0x86L -> codec = ebml.string(c)
                0x63A2L -> priv = ebml.data(c)
                0x23E383L -> dur = ebml.uint(c)
                0x22B59CL -> lang = ebml.string(c)
                0x22B59DL -> bcp = ebml.string(c)
                0x536EL -> name = ebml.string(c)
                0x88L -> def = ebml.uint(c) != 0L
                0x55AAL -> forced = ebml.uint(c) != 0L
                0xE0L -> for (v in ebml.children(c)) when (v.id) {
                    0xB0L -> w = ebml.uint(v).toInt()
                    0xBAL -> h = ebml.uint(v).toInt()
                    0x54B0L -> dw = ebml.uint(v).toInt()
                    0x54BAL -> dh = ebml.uint(v).toInt()
                    0x55B0L -> for (k in ebml.children(v)) if (k.id == 0x55BAL) transfer = ebml.uint(k).toInt()
                }
                0xE1L -> for (a in ebml.children(c)) when (a.id) {
                    0xB5L -> rate = ebml.float(a)
                    0x9FL -> ch = ebml.uint(a).toInt()
                    0x6264L -> depth = ebml.uint(a).toInt()
                }
                0x6D80L -> for (enc in ebml.children(c)) {
                    if (enc.id != 0x6240L) continue
                    for (x in ebml.children(enc)) {
                        if (x.id == 0x5035L) throw NotReadable("an encrypted track")
                        if (x.id != 0x5034L) continue
                        var algo = 0L
                        var settings: ByteArray? = null
                        for (y in ebml.children(x)) when (y.id) {
                            0x4254L -> algo = ebml.uint(y)
                            0x4255L -> settings = ebml.data(y)
                        }
                        when (algo) {
                            3L -> stripped = settings
                            0L -> zlib = true
                            else -> throw NotReadable("a squeezed track")
                        }
                    }
                }
                0x41E4L -> {
                    var kind = 0L
                    var extra: ByteArray? = null
                    for (m in ebml.children(c)) when (m.id) {
                        0x41E7L -> kind = ebml.uint(m)
                        0x41EDL -> extra = ebml.data(m)
                    }
                    // 'dvcC' / 'dvvC'
                    if (kind == 0x64766343L || kind == 0x64767643L) dv = extra
                }
            }
            if (number <= 0) continue
            tracks += MkvTrack(
                number, type, codec, priv, dur, bcp.ifEmpty { lang }, name, def, forced, w, h,
                if (dw > 0) dw else w, if (dh > 0) dh else h, rate, ch, depth,
                stripped, zlib, dv, transfer,
            )
        }
    }

    private fun readCues(e: Element) {
        for (p in ebml.children(e)) {
            if (p.id != 0xBBL) continue
            var time = -1L
            for (c in ebml.children(p)) when (c.id) {
                0xB3L -> time = ebml.uint(c)
                0xB7L -> {
                    var track = 0
                    var pos = -1L
                    for (x in ebml.children(c)) when (x.id) {
                        0xF7L -> track = ebml.uint(x).toInt()
                        0xF1L -> pos = ebml.uint(x)
                    }
                    if (time >= 0 && pos >= 0) cues += Cue(time * timescaleNs, segmentData + pos, track)
                }
            }
        }
    }

    fun track(number: Int): MkvTrack? = tracks.firstOrNull { it.number == number }

    /**
     * The frames from the cluster at [from] on, in the file's order (decoding order), each given to [take] until it
     * says false or the segment ends. Laced frames get their times from the frame length.
     */
    fun frames(from: Long, wanted: Set<Int>, take: (Frame) -> Boolean) {
        var at = from
        while (at < segmentEnd) {
            val e = ebml.element(at, segmentEnd) ?: return
            if (e.id != CLUSTER) {
                if (e.size < 0) return
                at = e.end
                continue
            }
            var clusterTime = 0L
            var c = e.data
            val end = if (e.size < 0) segmentEnd else e.end
            // a cluster of unknown size (a file written as it streamed) ends where something else begins
            var next = end
            while (c < end) {
                val x = ebml.element(c, end) ?: break
                if (e.size < 0 && x.id !in CLUSTER_CHILDREN) { next = x.start; break }
                when (x.id) {
                    TIMECODE -> clusterTime = ebml.uint(x)
                    SIMPLE_BLOCK -> if (!block(x, clusterTime, null, true, wanted, take)) return
                    BLOCK_GROUP -> {
                        var blk: Element? = null
                        var dur: Long? = null
                        var ref = false
                        for (g in ebml.children(x)) when (g.id) {
                            BLOCK -> blk = g
                            BLOCK_DURATION -> dur = ebml.uint(g)
                            REFERENCE_BLOCK -> ref = true
                        }
                        val b = blk
                        if (b != null && !block(b, clusterTime, dur, !ref, wanted, take)) return
                    }
                }
                if (x.size < 0) return
                c = x.end
            }
            at = next
        }
    }

    private fun block(b: Element, clusterTime: Long, durTicks: Long?, keyIfGroup: Boolean, wanted: Set<Int>, take: (Frame) -> Boolean): Boolean {
        // the track number (a variable-length number), the time against the cluster's, the flags
        val head = ebml.bytes(b.data, minOf(b.size, 16).toInt())
        val t0 = head[0].toInt() and 0xFF
        val nLen = Integer.numberOfLeadingZeros(t0) - 23
        var track = (t0 and (0xFF shr nLen))
        for (k in 1 until nLen) track = (track shl 8) or (head[k].toInt() and 0xFF)
        if (track !in wanted) return true
        val rel = ((head[nLen].toInt() shl 8) or (head[nLen + 1].toInt() and 0xFF)).toShort().toLong()
        val flags = head[nLen + 2].toInt() and 0xFF
        val key = if (b.id == SIMPLE_BLOCK) flags and 0x80 != 0 else keyIfGroup
        val t = track(track) ?: return true
        val body = ebml.bytes(b.data + nLen + 3, (b.size - nLen - 3).toInt())
        val time = (clusterTime + rel) * timescaleNs
        val blockDur = durTicks?.let { it * timescaleNs } ?: 0L
        val lacing = (flags shr 1) and 3
        if (lacing == 0) return take(Frame(track, time, key, prepare(t, body), blockDur))
        val sizes = lacedSizes(body, lacing)
        var off = sizes.first
        val each = when {
            t.defaultDurationNs > 0 -> t.defaultDurationNs
            blockDur > 0 -> blockDur / sizes.second.size
            else -> Codecs.frameNs(t, body.copyOfRange(off, off + minOf(16, body.size - off)))
        }
        for ((n, len) in sizes.second.withIndex()) {
            if (off + len > body.size) throw NotReadable("a broken laced block")
            if (!take(Frame(track, time + n * each, key, prepare(t, body.copyOfRange(off, off + len)), each))) return false
            off += len
        }
        return true
    }

    /** Lacing: where the frames start, and their sizes (Xiph, fixed or EBML lacing). */
    private fun lacedSizes(body: ByteArray, lacing: Int): Pair<Int, List<Int>> {
        val count = (body[0].toInt() and 0xFF) + 1
        var p = 1
        val sizes = ArrayList<Int>(count)
        when (lacing) {
            1 -> { // Xiph
                repeat(count - 1) {
                    var s = 0
                    while (true) {
                        val v = body[p++].toInt() and 0xFF
                        s += v
                        if (v != 255) break
                    }
                    sizes += s
                }
            }
            3 -> { // EBML
                fun vint(signed: Boolean): Long {
                    val f = body[p].toInt() and 0xFF
                    val len = Integer.numberOfLeadingZeros(f) - 23
                    var v = (f and (0xFF shr len)).toLong()
                    for (k in 1 until len) v = (v shl 8) or (body[p + k].toLong() and 0xFF)
                    p += len
                    return if (signed) v - ((1L shl (7 * len - 1)) - 1) else v
                }
                var s = vint(false)
                sizes += s.toInt()
                repeat(count - 2) {
                    s += vint(true)
                    sizes += s.toInt()
                }
            }
            2 -> { // fixed
                val each = (body.size - 1) / count
                return 1 to List(count) { each }
            }
        }
        sizes += body.size - p - sizes.sum()
        return p to sizes
    }

    private fun prepare(t: MkvTrack, data: ByteArray): ByteArray {
        var d = data
        if (t.zlib) d = inflate(d)
        t.stripped?.let { s -> d = s + d }
        return d
    }

    private fun inflate(d: ByteArray): ByteArray {
        val inf = Inflater()
        inf.setInput(d)
        val out = ByteArrayOutputStream(d.size * 2)
        val buf = ByteArray(64 * 1024)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inf.end()
        return out.toByteArray()
    }
}
