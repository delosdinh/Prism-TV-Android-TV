package com.prismtv.core.watch

import java.util.Locale

/**
 * One film repackaged for an iPhone (Watch here): the MKV's picture and its sounds, cut at keyframes into pieces of
 * about six seconds, each piece fragmented MP4, listed in HLS playlists that Safari's own player reads. Nothing is
 * re-encoded: the picture must be H.264 or HEVC and at least one sound AAC, Dolby Digital or Dolby Digital Plus
 * ([Codecs]); otherwise [NotPlayable] says what the file has.
 */
class WatchFilm(
    val mkv: Matroska,
    /** The most bytes of frames kept read for the pieces asked for next (a share of the box's memory). */
    private val keepBytes: Long = Runtime.getRuntime().maxMemory() / 8,
) {
    /** Can't play on an iPhone as it is; [why] is said on the phone. */
    class NotPlayable(val why: String) : Exception(why)

    class Sound(val track: MkvTrack, val codec: Codec, val firstNs: Long) {
        val rate: Int get() = when (val c = codec) {
            is Codec.Aac -> c.rate
            is Codec.Ac3 -> c.rate
            is Codec.Eac3 -> c.rate
            else -> 48000
        }
        val samplesPerFrame: Int get() = when (val c = codec) {
            is Codec.Aac -> 1024
            is Codec.Ac3 -> 1536
            is Codec.Eac3 -> c.samplesPerFrame
            else -> 1024
        }
        val channels: Int get() = when (val c = codec) {
            is Codec.Aac -> c.channels
            is Codec.Ac3 -> c.channels
            is Codec.Eac3 -> c.channels
            else -> 2
        }
    }

    /** A subtitle the main playlist names: its [language] (ISO 639-1), the [name] its menu shows, its playlist. */
    data class Sub(val language: String, val name: String, val uri: String)

    /** A piece: from keyframe [startNs] to [endNs]; its cluster starts at [cluster], the next piece's at [nextCluster]. */
    data class Piece(val startNs: Long, val endNs: Long, val cluster: Long, val nextCluster: Long)

    val video: MkvTrack
    val videoCodec: Codec
    val sounds: List<Sound>
    /** Sound tracks that can't play on an iPhone (DTS, TrueHD and the like), by plain name. */
    val left: List<String>
    val pieces: List<Piece>
    private val frameNs: Long

    companion object {
        const val TARGET_NS = 6_000_000_000L
        const val VIDEO_SCALE = 90000
        /** A piece's sound is looked for this far past its end, then given up (a sound that stops early). */
        private const val SOUND_SLACK_NS = 3_000_000_000L
        /**
         * Everything is shown this much later than the file says, picture and sound alike, so a frame is never shown
         * before it is decoded (B-frames are decoded ahead of the frames shown before them) without an edit list.
         */
        const val DELAY_NS = 200_000_000L

        /** Why a film with none of the sounds an iPhone plays is refused ([left]: the sounds it has). */
        fun noSound(left: List<String>): String =
            if (left.isEmpty()) "This file has no sound."
            else "Its sound is ${left.distinct().joinToString(" and ")}, which the phone’s own player can’t play. Open it in another app " +
                "such as Infuse, or choose a source with Dolby Digital, Dolby Digital Plus or AAC sound."
    }

    init {
        video = mkv.tracks.filter { it.isVideo }.let { v -> v.firstOrNull { it.isDefault } ?: v.firstOrNull() }
            ?: throw NotPlayable("This file has no picture.")
        videoCodec = Codecs.video(video) ?: throw NotPlayable(
            "Its picture is ${video.codec.removePrefix("V_").substringBefore('/')}, which an iPhone can't play here.",
        )
        val audio = mkv.tracks.filter { it.isAudio }
        val firsts = firstFrames(audio.map { it.number }.toSet())
        val ok = ArrayList<Sound>()
        val no = ArrayList<String>()
        for (t in audio) {
            val f = firsts[t.number]
            val c = Codecs.audio(t, f?.data)
            if (c == null || f == null) no += Codecs.soundName(t.codec) else ok += Sound(t, c, f.timeNs)
        }
        if (ok.isEmpty()) throw NotPlayable(noSound(no))
        // the default sound first (Safari starts with the first), then the file's order
        sounds = ok.sortedByDescending { it.track.isDefault }
        left = no
        frameNs = video.defaultDurationNs
        pieces = cut()
    }

    /** Each sound track's first frame (Dolby's headers, and where the sound starts). */
    private fun firstFrames(wanted: Set<Int>): Map<Int, Frame> {
        val got = HashMap<Int, Frame>()
        if (wanted.isEmpty()) return got
        var read = 0
        mkv.src.want(mkv.firstCluster, mkv.firstCluster + 4L * Blocks.BLOCK)
        mkv.frames(mkv.firstCluster, wanted) { f ->
            got.putIfAbsent(f.track, f)
            read++
            got.size < wanted.size && read < 4000
        }
        return got
    }

    /** The pieces: from keyframe to keyframe, as near six seconds as the keyframes allow. */
    private fun cut(): List<Piece> {
        val keys = mkv.cues.filter { it.track == video.number || it.track == 0 }.ifEmpty { mkv.cues }
            .distinctBy { it.timeNs }.sortedBy { it.timeNs }
        if (keys.isEmpty()) throw NotPlayable("This file has no keyframe list (Cues), so it can't be cut for the phone.")
        val total = mkv.durationNs.takeIf { it > keys.last().timeNs } ?: (keys.last().timeNs + TARGET_NS)
        val starts = ArrayList<Cue>()
        starts += keys[0]
        var at = 1
        while (at < keys.size) {
            val s = starts.last().timeNs
            // the last keyframe that keeps the piece within six seconds; if even the next is further, that one
            var pick = at
            while (pick + 1 < keys.size && keys[pick + 1].timeNs - s <= TARGET_NS) pick++
            if (keys[pick].timeNs - s > TARGET_NS && pick > at) pick--
            starts += keys[pick]
            at = pick + 1
        }
        // the end: a last piece shorter than a second joins the one before
        if (starts.size > 1 && total - starts.last().timeNs < 1_000_000_000L) starts.removeAt(starts.size - 1)
        return starts.mapIndexed { i, c ->
            val next = starts.getOrNull(i + 1)
            Piece(c.timeNs, next?.timeNs ?: total, c.cluster, next?.cluster ?: mkv.segmentEnd)
        }
    }

    val durationNs: Long get() = pieces.last().endNs

    /**
     * The biggest piece's bytes in the file, every track's (those not sent included): what one piece's frames come
     * near in the box's memory while it is read and sent.
     */
    val biggestPiece: Long get() = pieces.maxOf { it.nextCluster - it.cluster }

    /**
     * The picture's range for the playlist's VIDEO-RANGE (Safari wants it for HDR): PQ (HDR10, Dolby Vision 8.1 and
     * 5), HLG or SDR, from the SPS's colour description, else Dolby Vision's configuration, else the file's Colour.
     */
    val videoRange: String by lazy {
        val hevc = videoCodec as? Codec.Hevc
        val transfer = hevc?.let { HevcSps.transfer(it.config) }
        val compat = hevc?.dolbyVision?.takeIf { it.size >= 5 }?.let { (it[4].toInt() and 0xFF) shr 4 }
        when {
            transfer == 16 -> "PQ"
            transfer == 18 -> "HLG"
            hevc?.dvProfile == 5 || compat == 1 || compat == 6 -> "PQ"
            compat == 4 -> "HLG"
            video.transfer == 16 -> "PQ"
            video.transfer == 18 -> "HLG"
            else -> "SDR"
        }
    }

    // -- playlists ----------------------------------------------------------------------------------------------

    private fun secs(ns: Long) = String.format(Locale.ROOT, "%.3f", ns / 1e9)

    private fun media(prefix: String): String {
        val target = Math.ceil(pieces.maxOf { it.endNs - it.startNs } / 1e9).toInt().coerceAtLeast(1)
        val b = StringBuilder()
        b.append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n")
        b.append("#EXT-X-INDEPENDENT-SEGMENTS\n#EXT-X-MAP:URI=\"$prefix-init.mp4\"\n")
        pieces.forEachIndexed { i, p -> b.append("#EXTINF:${secs(p.endNs - p.startNs)},\n$prefix-$i.m4s\n") }
        b.append("#EXT-X-ENDLIST\n")
        return b.toString()
    }

    fun videoPlaylist(): String = media("v")

    fun soundPlaylist(n: Int): String = media("a$n")

    /** The main playlist: the picture once for each kind of sound, every sound a choice in Safari's player. */
    /**
     * The main playlist. [prefer]: the viewer's languages (ISO 639-1), best first: the first sound in one of them is
     * the default of its group, and its group's picture comes first (Safari starts there); else the file's default.
     */
    fun mainPlaylist(prefer: List<String> = emptyList(), subs: List<Sub> = emptyList()): String {
        val b = StringBuilder("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-INDEPENDENT-SEGMENTS\n")
        val chosen = prefer.firstNotNullOfOrNull { want -> sounds.indexOfFirst { com.prismtv.core.sources.Languages.code(it.track.language) == want }.takeIf { it >= 0 } } ?: 0
        val kinds = (listOf(sounds[chosen].codec.hls) + sounds.map { it.codec.hls }).distinct()
        val bytesPerSec = (mkv.src.size * 1e9 / durationNs.coerceAtLeast(1)).toLong()
        val w = video.displayWidth.takeIf { it > 0 } ?: video.width
        val h = video.displayHeight.takeIf { it > 0 } ?: video.height
        for ((g, kind) in kinds.withIndex()) {
            val lead = if (g == 0) chosen else sounds.indexOfFirst { it.codec.hls == kind }
            for ((n, s) in sounds.withIndex()) {
                if (s.codec.hls != kind) continue
                val lang = s.track.language.takeIf { it.isNotEmpty() && it != "und" }
                val name = soundName(s, n)
                b.append("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a$g\",NAME=\"${name.replace("\"", "'")}\"")
                if (lang != null) b.append(",LANGUAGE=\"${Languages.tag(lang)}\"")
                b.append(",DEFAULT=${if (n == lead) "YES" else "NO"},AUTOSELECT=YES,CHANNELS=\"${s.channels}\",URI=\"a$n.m3u8\"\n")
            }
        }
        for (t in subs) {
            b.append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"s\",NAME=\"${t.name.replace("\"", "'")}\"")
            if (t.language.isNotEmpty()) b.append(",LANGUAGE=\"${Languages.tag(t.language)}\"")
            b.append(",DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,URI=\"${t.uri}\"\n")
        }
        val rate = if (frameNs > 0) ",FRAME-RATE=%.3f".format(java.util.Locale.ROOT, 1e9 / frameNs) else ""
        for ((g, kind) in kinds.withIndex()) {
            b.append("#EXT-X-STREAM-INF:BANDWIDTH=${(bytesPerSec * 8 * 1.3).toLong().coerceAtLeast(64000)},CODECS=\"${videoCodec.hls},$kind\",")
            if (w > 0 && h > 0) b.append("RESOLUTION=${w}x$h,")
            b.append("VIDEO-RANGE=$videoRange$rate,AUDIO=\"a$g\"${if (subs.isNotEmpty()) ",SUBTITLES=\"s\"" else ""}\nv.m3u8\n")
        }
        return b.toString()
    }

    private fun soundName(s: Sound, n: Int): String {
        val lang = Languages.name(s.track.language)
        val ch = when (s.channels) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${s.channels} ch" }
        val codec = Codecs.soundName(s.track.codec)
        val extra = s.track.name.takeIf { it.isNotBlank() && it.length <= 40 }
        return listOfNotNull(lang ?: "Sound ${n + 1}", extra, "$codec $ch").distinct().joinToString(" · ")
    }

    // -- pieces -------------------------------------------------------------------------------------------------

    /** A piece's frames: the picture's in decoding order and each sound's. */
    class Frames(val video: List<Frame>, val sounds: Map<Int, List<Frame>>) {
        val bytes: Long = video.sumOf { it.data.size.toLong() } + sounds.values.sumOf { fs -> fs.sumOf { it.data.size.toLong() } }
    }

    private val carry = HashMap<Int, Map<Int, List<Frame>>>()

    /**
     * This piece and the next, while they fit in [keepBytes] (the newest is always kept: its picture and its sounds
     * are asked for apart). The box's memory is kept for the TV: a 4K film at 100 Mbit/s has 100 MB pieces.
     */
    private val built = object : LinkedHashMap<Int, Frames>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Frames>?) =
            size > 2 || (size > 1 && values.sumOf { it.bytes } > keepBytes)
    }

    /** One piece read at a time: the phone asks for several at once, and each read holds a whole piece. */
    private val reading = Any()

    /** The frames of piece [i], read once for the picture and every sound (they are asked for apart). */
    fun frames(i: Int): Frames {
        synchronized(built) { built[i]?.let { return it } }
        synchronized(reading) {
            synchronized(built) { built[i]?.let { return it } }
            val f = read(i)
            synchronized(built) { built[i] = f }
            return f
        }
    }

    /** Lets go of the pieces read (the box ran short of memory). */
    fun forgetFrames() {
        synchronized(built) { built.clear() }
    }

    private fun read(i: Int): Frames {
        val p = pieces[i]
        val soundTracks = sounds.map { it.track.number }.toSet()
        val wanted = soundTracks + video.number
        mkv.src.want(p.cluster, minOf(mkv.src.size, p.nextCluster + 512 * 1024))
        val pic = ArrayList<Frame>()
        val heard = HashMap<Int, ArrayList<Frame>>()
        val after = HashMap<Int, ArrayList<Frame>>()
        synchronized(carry) { carry.remove(i) }?.forEach { (t, fs) -> heard.getOrPut(t) { ArrayList() } += fs.filter { it.timeNs >= p.startNs && it.timeNs < p.endNs } }
        val passed = HashSet<Int>()
        var started = false
        var pictureDone = false
        mkv.frames(p.cluster, wanted) { f ->
            if (f.track == video.number) {
                if (!pictureDone) {
                    if (!started && f.key && f.timeNs >= p.startNs) started = true
                    if (started) {
                        if (f.key && f.timeNs >= p.endNs && pic.isNotEmpty()) pictureDone = true else pic += f
                    }
                }
                if (pictureDone && f.timeNs > p.endNs + SOUND_SLACK_NS) return@frames false
            } else {
                when {
                    f.timeNs < p.startNs -> {}
                    f.timeNs < p.endNs -> heard.getOrPut(f.track) { ArrayList() } += f
                    else -> { after.getOrPut(f.track) { ArrayList() } += f; passed += f.track }
                }
            }
            !(pictureDone && passed.containsAll(soundTracks))
        }
        if (i + 1 < pieces.size) synchronized(carry) { carry[i + 1] = after }
        val sounds = heard.mapValues { (_, fs) -> fs.distinctBy { it.timeNs }.sortedBy { it.timeNs } }
        return Frames(pic, sounds)
    }

    private fun ticks(ns: Long, scale: Int): Long = Math.round(ns * (scale / 1e9))

    fun videoInit(): ByteArray = Fmp4.init(videoCodec, VIDEO_SCALE, video.displayWidth.takeIf { it > 0 } ?: video.width,
        video.displayHeight.takeIf { it > 0 } ?: video.height, "und")

    fun soundInit(n: Int): ByteArray {
        val s = sounds[n]
        return Fmp4.init(s.codec, s.rate, 0, 0, Languages.three(s.track.language))
    }

    /**
     * Piece [i] of the picture. A constant frame rate (the file's frame length) gives decoding times one frame apart
     * from the keyframe, so pieces join exactly even with open GOPs; otherwise the sorted presentation times are used.
     * Presentation offsets may be negative (trun version 1).
     */
    fun videoPiece(i: Int): ByteArray = videoPieceOut(i).bytes()

    /** [videoPiece], to be written as it goes (no whole copy of it in memory). */
    fun videoPieceOut(i: Int): Fmp4.Out {
        val p = pieces[i]
        val fs = frames(i).video
        if (fs.isEmpty()) return Fmp4.segmentOut(i + 1, ticks(p.startNs, VIDEO_SCALE), emptyList(), true)
        val dts: LongArray
        val end: Long
        if (frameNs > 0) {
            // Decode times on the film's own frame grid: the keyframe's place counted from the first frame, less
            // the frames decoded after it but shown before it (an open GOP's leading pictures). Counting frames
            // in the piece alone would run into the next piece when GOPs hold more or fewer frames in decode order.
            val origin = pieces[0].startNs
            val lead = fs.count { it.timeNs < fs[0].timeNs - frameNs / 2 }
            val k = Math.round((fs[0].timeNs - origin).toDouble() / frameNs) - lead
            dts = LongArray(fs.size) { ticks(origin + (k + it) * frameNs, VIDEO_SCALE) }
            end = ticks(origin + (k + fs.size) * frameNs, VIDEO_SCALE)
        } else {
            val sorted = fs.map { it.timeNs }.sorted()
            dts = LongArray(fs.size) { ticks(sorted[it], VIDEO_SCALE) }
            end = ticks(p.endNs, VIDEO_SCALE)
        }
        val samples = fs.mapIndexed { j, f ->
            val next = if (j + 1 < fs.size) dts[j + 1] else maxOf(end, dts[j] + 1)
            Fmp4.Sample(f.data, (next - dts[j]).toInt().coerceAtLeast(1), (ticks(f.timeNs + DELAY_NS, VIDEO_SCALE) - dts[j]).toInt(), f.key)
        }
        return Fmp4.segmentOut(i + 1, dts[0], samples, true)
    }

    /** Piece [i] of sound [n]: its frames one after another on the sound's own sample grid, so pieces join exactly. */
    fun soundPiece(n: Int, i: Int): ByteArray {
        val s = sounds[n]
        val p = pieces[i]
        val fs = frames(i).sounds[s.track.number].orEmpty()
        val base = ticks(s.firstNs + DELAY_NS, s.rate)
        val spf = s.samplesPerFrame
        fun gridOf(ns: Long): Long = base + Math.round((ns - s.firstNs) * (s.rate / 1e9) / spf) * spf
        val start = if (fs.isEmpty()) gridOf(maxOf(p.startNs, s.firstNs)) else gridOf(fs[0].timeNs)
        return Fmp4.segment(i + 1, start, fs.map { Fmp4.Sample(it.data, spf, 0, true) }, false)
    }
}

/** Language codes and names for the sound choices (Matroska's ISO 639-2, or BCP 47). */
object Languages {
    private val TWO = mapOf(
        "eng" to "en", "fre" to "fr", "fra" to "fr", "ger" to "de", "deu" to "de", "spa" to "es", "ita" to "it", "jpn" to "ja",
        "kor" to "ko", "chi" to "zh", "zho" to "zh", "rus" to "ru", "por" to "pt", "dut" to "nl", "nld" to "nl", "swe" to "sv",
        "nor" to "no", "dan" to "da", "fin" to "fi", "pol" to "pl", "tur" to "tr", "ara" to "ar", "hin" to "hi", "vie" to "vi",
        "tha" to "th", "heb" to "he", "gre" to "el", "ell" to "el", "hun" to "hu", "cze" to "cs", "ces" to "cs", "ind" to "id",
        "may" to "ms", "msa" to "ms", "ukr" to "uk", "rum" to "ro", "ron" to "ro", "tam" to "ta", "tel" to "te", "fil" to "fil",
    )

    /** A BCP 47 tag ("en") for HLS. */
    fun tag(code: String): String = TWO[code.lowercase()] ?: code.lowercase().substringBefore('-').take(3).ifEmpty { "und" }

    /** The three-letter code an MP4 track keeps. */
    fun three(code: String): String {
        val c = code.lowercase()
        if (c.length == 3) return c
        return TWO.entries.firstOrNull { it.value == c.substringBefore('-') }?.key ?: "und"
    }

    /** The language's English name, or null when unknown. */
    fun name(code: String): String? {
        val t = tag(code)
        if (t == "und" || t.isEmpty()) return null
        return Locale.forLanguageTag(t).getDisplayLanguage(Locale.UK).takeIf { it.isNotEmpty() && it.lowercase() != t }
    }
}
