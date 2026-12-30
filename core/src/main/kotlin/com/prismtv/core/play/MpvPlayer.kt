package com.prismtv.core.play

import com.prismtv.core.sources.Languages
import java.io.File
import java.util.Locale

/**
 * libmpv's client calls, as the app's native glue (native/mpv) gives them: one mpv per handle. On the box it is
 * player/MpvNative; a test can hand in its own.
 */
interface MpvLink {
    fun create(logLevel: String): Long
    fun initialize(handle: Long): Int
    fun destroy(handle: Long)
    fun wakeup(handle: Long)
    fun setOption(handle: Long, name: String, value: String): Int
    fun setProperty(handle: Long, name: String, value: String): Int
    fun getProperty(handle: Long, name: String): String?
    fun command(handle: Long, args: Array<String>): Int
    fun observe(handle: Long, name: String, id: Long): Int
    fun waitEvent(handle: Long, timeout: Double): Array<String?>?
    fun errorWords(code: Int): String
}

/**
 * The second player (Settings › Playback › Video player; [TwoEngines]): mpv playing a video, everything but the
 * picture's surface, which the box's side (player/MpvEngine) hands in with [surface].
 *
 * mpv is made with the first video and kept: [release] ends it. Its events are read on a thread of its own, and every
 * word to [Engine.listener] is posted to the main thread with [post]. [fixed] are the box's own options (the picture
 * and sound outputs, the decoders, the certificate file, the fonts folder); [files] is where an add-on's downloaded
 * subtitles are written for mpv to read. A link and its headers can hold a key: nothing here logs them, and mpv's own
 * log lines are only handed to [log] with every link in them taken out.
 */
class MpvPlayer(
    private val link: MpvLink,
    private val post: (() -> Unit) -> Unit,
    private val fixed: List<Pair<String, String>>,
    private val files: File?,
    private val log: (String) -> Unit = {},
    /** Debug builds: mpv's decoder and picture lines at its "v" level too ([TRACED]), so CI shows why hwdec failed. */
    private val trace: Boolean = false,
) : Engine {
    private var h = 0L
    private var events: Thread? = null
    @Volatile private var running = false
    private var setup = PlayerSetup()
    private var outsideNext: List<Engine.OutsideSubtitle> = emptyList()
    private var outsideNow: List<Engine.OutsideSubtitle> = emptyList()
    /** The video last opened, so Play after its end opens it again (mpv lets a finished file go). */
    private var lastUrl: String? = null
    private var lastHeaders: Map<String, String> = emptyMap()
    @Volatile private var decoderTold = false
    override var listener: Engine.Listener? = null

    /** What the event thread last read; the main thread reads it. */
    private class Now(
        val opened: Boolean = false,
        val loaded: Boolean = false,
        val restarted: Boolean = false,
        val paused: Boolean = false,
        val pausedForCache: Boolean = false,
        val seeking: Boolean = false,
        val ended: Boolean = false,
    ) {
        val playing get() = opened && restarted && !paused && !pausedForCache && !seeking && !ended
        val buffering get() = opened && !ended && (!restarted || pausedForCache || seeking)
    }

    @Volatile private var now = Now()
    @Volatile private var pos = 0.0
    @Volatile private var dur = 0.0
    @Volatile private var cacheTime = 0.0
    @Volatile private var tracks: List<MpvTrack> = emptyList()
    @Volatile private var chapterList: List<Pair<Long, String>> = emptyList()
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var fps: Float? = null
    @Volatile private var shapeTold = false
    @Volatile private var told: Triple<Boolean, Boolean, Boolean>? = null
    /** Bumped by each [open], so a late event from the video before is told to no one. */
    @Volatile private var generation = 0
    private var surfaceShown = false

    /** mpv's own words for a track of the video (track-list/N/...). */
    data class MpvTrack(
        val id: String,
        val type: String,
        val lang: String,
        val title: String,
        val codec: String,
        val profile: String,
        val channels: Int,
        val selected: Boolean,
        val forced: Boolean,
        val hearingImpaired: Boolean,
        val external: Boolean,
        val albumArt: Boolean,
    )

    /** mpv is in this build and could be made. */
    val usable: Boolean get() = start()

    private fun start(): Boolean {
        if (h != 0L) return true
        val made = runCatching { link.create(if (trace) "v" else "warn") }.getOrDefault(0L)
        if (made == 0L) return false
        for ((k, v) in BASE + fixed) link.setOption(made, k, v)
        if (link.initialize(made) < 0) {
            link.destroy(made)
            return false
        }
        h = made
        for ((i, name) in WATCHED.withIndex()) link.observe(h, name, i.toLong())
        running = true
        events = Thread({ readEvents() }, "prism-mpv-events").also { it.isDaemon = true; it.start() }
        return true
    }

    override fun setup(s: PlayerSetup) {
        setup = s
    }

    /** Settings › Playback on mpv's options, for the video about to open. */
    private fun apply(s: PlayerSetup) {
        val o = optionsFor(s)
        for ((k, v) in o) link.setProperty(h, k, v)
    }

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
        if (!start()) {
            post { listener?.failed("The second player didn’t start on this box.") }
            return
        }
        generation++
        autoChecked = false
        lastUrl = url
        lastHeaders = headers
        now = Now(opened = true)
        told = null
        decoderTold = false
        pos = startMs / 1000.0
        dur = 0.0
        cacheTime = 0.0
        tracks = emptyList()
        chapterList = emptyList()
        width = 0
        height = 0
        fps = null
        shapeTold = false
        outsideNow = outsideNext
        outsideNext = emptyList()
        apply(setup)
        // each header one item (a value may hold a comma); the user agent as mpv's own option
        link.setProperty(h, "http-header-fields", "")
        for ((k, v) in headers) {
            if (k.equals("User-Agent", ignoreCase = true)) continue
            link.command(h, arrayOf("change-list", "http-header-fields", "append", "$k: $v"))
        }
        link.setProperty(h, "user-agent", headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value ?: USER_AGENT)
        link.setProperty(h, "start", if (startMs > 0) String.format(Locale.ROOT, "%.3f", startMs / 1000.0) else "none")
        link.setProperty(h, "pause", "no")
        link.command(h, arrayOf("loadfile", url, "replace"))
        tellState()
    }

    override fun play() {
        if (h == 0L) return
        val again = lastUrl
        if (now.ended && again != null) {
            // the file was let go at its end: open it again from the start, with the same outside subtitles
            outsideNext = outsideNow
            open(again, lastHeaders, 0)
            return
        }
        link.setProperty(h, "pause", "no")
    }

    override fun pause() {
        if (h != 0L) link.setProperty(h, "pause", "yes")
    }

    override fun seekTo(ms: Long) {
        if (h == 0L) return
        pos = ms.coerceAtLeast(0) / 1000.0
        link.command(h, arrayOf("seek", String.format(Locale.ROOT, "%.3f", ms.coerceAtLeast(0) / 1000.0), "absolute"))
    }

    override fun stop() {
        if (h == 0L) return
        generation++
        now = Now()
        told = null
        link.command(h, arrayOf("stop"))
    }

    override val positionMs: Long get() = (pos * 1000).toLong().coerceAtLeast(0)
    override val durationMs: Long get() = (dur * 1000).toLong().coerceAtLeast(0)
    override val bufferedMs: Long get() = (cacheTime * 1000).toLong().coerceAtLeast(positionMs)

    /** The picture has somewhere to go (a surface the box side gave mpv as its "wid"), or not any more. */
    fun surface(shown: Boolean) {
        if (h == 0L && !start()) return
        surfaceShown = shown
        link.setProperty(h, "force-window", if (shown) "yes" else "no")
        link.setProperty(h, "vo", if (shown) VIDEO_OUT else "null")
    }

    /** The drawing surface's size changed (mpv's Android picture output asks for it). */
    fun surfaceSize(w: Int, hgt: Int) {
        if (h != 0L && w > 0 && hgt > 0) link.setProperty(h, "android-surface-size", "${w}x$hgt")
    }

    /** Behind the pages (Home with the film playing behind): the picture fills the screen, no bars, no subtitles. */
    fun behind(on: Boolean) {
        if (h == 0L) return
        link.setProperty(h, "panscan", if (on) "1.0" else "0.0")
        link.setProperty(h, "sub-visibility", if (on) "no" else "yes")
    }

    /** The handle, for the box side's surface calls (0 before mpv is made). */
    val handle: Long get() = h

    override val audioTracks: List<Engine.Track>
        get() = tracks.filter { it.type == "audio" }.map { Engine.Track(it.id, trackName(it), it.selected, it.lang) }

    override val subtitleTracks: List<Engine.Track>
        get() = tracks.filter { it.type == "sub" }.map { Engine.Track(it.id, trackName(it), it.selected, it.lang, it.forced, it.hearingImpaired) }

    override fun chooseAudio(id: String) {
        if (h != 0L) link.setProperty(h, "aid", id)
    }

    override fun chooseSubtitles(id: String?) {
        lentSid = null
        if (h != 0L) link.setProperty(h, "sid", id ?: "no")
    }

    /** The subtitles before [lendSubtitles] ("no": none); null: nothing lent. */
    private var lentSid: String? = null

    override fun lendSubtitles(id: String): Boolean {
        if (h == 0L) return false
        if (lentSid == null) lentSid = tracks.firstOrNull { it.type == "sub" && it.selected }?.id ?: "no"
        link.setProperty(h, "sid", id)
        return true
    }

    override fun takeBackSubtitles() {
        val was = lentSid ?: return
        lentSid = null
        if (h != 0L) link.setProperty(h, "sid", was)
    }

    override val chapters: List<Long> get() = chapterList.map { it.first }
    override val chapterNames: List<String> get() = chapterList.map { it.second }

    override fun addSubtitles(list: List<Engine.OutsideSubtitle>) {
        outsideNext = list
    }

    override fun addSubtitleNow(sub: Engine.OutsideSubtitle): Boolean {
        if (h == 0L || !now.opened) return false
        val where = place(sub, outsideNow.size) ?: return false
        outsideNow = outsideNow + sub
        return link.command(h, arrayOf("sub-add", where, "select", sub.label, sub.language)) >= 0
    }

    /** An add-on's subtitle for mpv: its downloaded text as a file, else its link. */
    private fun place(sub: Engine.OutsideSubtitle, n: Int): String? {
        val text = sub.text ?: return sub.url
        val dir = files ?: return null
        return runCatching {
            dir.mkdirs()
            File(dir, "outside-$n.${sub.kind.ifEmpty { "srt" }}").also { it.writeText(text) }.path
        }.getOrNull()
    }

    override val about: String
        get() = listOfNotNull(videoWords(), audioWords(tracks.firstOrNull { it.type == "audio" && it.selected })).joinToString(" · ")

    override val details: List<Pair<String, String>>
        get() {
            if (h == 0L) return emptyList()
            val out = mutableListOf<Pair<String, String>>()
            out += "Player" to ("mpv " + (link.getProperty(h, "mpv-version")?.removePrefix("mpv ")?.removePrefix("v")?.substringBefore('-') ?: "")).trim()
            videoWords()?.let { out += "Video" to it }
            fps?.let { out += "Frame rate" to String.format(Locale.ROOT, "%.3f", it).trimEnd('0').trimEnd('.') + " fps" }
            val hw = link.getProperty(h, "hwdec-current").orEmpty()
            if (width > 0) out += "Video decoder" to if (hw.startsWith("mediacodec")) "The box’s (MediaCodec, through mpv)" else "FFmpeg, in software"
            tracks.firstOrNull { it.type == "audio" && it.selected }?.let { a ->
                val outFormat = link.getProperty(h, "audio-out-params/format").orEmpty()
                val how = if (outFormat.startsWith("spdif")) " · sent as it is" else " · decoded by Prism TV (FFmpeg)"
                audioWords(a)?.let { out += "Audio" to it + how }
            }
            tracks.firstOrNull { it.type == "sub" && it.selected }?.let { out += "Subtitles" to trackName(it) }
            out += "Loaded ahead" to "${((cacheTime - pos).coerceAtLeast(0.0)).toLong()} s"
            val dropped = (link.getProperty(h, "frame-drop-count")?.toLongOrNull() ?: 0) + (link.getProperty(h, "decoder-frame-drop-count")?.toLongOrNull() ?: 0)
            out += "Dropped frames" to dropped.toString()
            return out
        }

    private fun videoWords(): String? {
        val v = tracks.firstOrNull { it.type == "video" && it.selected && !it.albumArt } ?: return null
        val codec = VIDEO_CODECS[v.codec] ?: v.codec.uppercase(Locale.ROOT)
        val gamma = if (h != 0L) link.getProperty(h, "video-params/gamma").orEmpty() else ""
        val hdr = when (gamma) {
            "pq" -> "HDR10, shown as SDR"
            "hlg" -> "HLG, shown as SDR"
            else -> null
        }
        val size = if (width > 0 && height > 0) "$width×$height" else null
        return listOfNotNull(size, codec, hdr).joinToString(" · ").ifEmpty { null }
    }

    /** Ends mpv; the engine can't play again after. */
    fun release() {
        if (h == 0L) return
        running = false
        link.wakeup(h)
        events?.join(2000)
        events = null
        link.destroy(h)
        h = 0L
    }

    // --- events ------------------------------------------------------------------------------------------------

    private fun readEvents() {
        val handle = h
        while (running) {
            val e = runCatching { link.waitEvent(handle, 0.5) }.getOrNull() ?: continue
            when (e[0]?.toIntOrNull()) {
                EVENT_PROPERTY_CHANGE -> changed(e[1].orEmpty(), e[2])
                EVENT_FILE_LOADED -> {
                    now = Now(opened = true, loaded = true)
                    readTracks()
                    readChapters()
                    addOutside()
                    tellState()
                }
                EVENT_PLAYBACK_RESTART -> {
                    val n = now
                    if (n.opened) now = Now(n.opened, n.loaded, restarted = true, paused = n.paused, pausedForCache = n.pausedForCache)
                    tellState()
                    tellShape()
                    tellDecoder()
                }
                EVENT_END_FILE -> ended(e[1]?.toIntOrNull() ?: -1, e[2])
                EVENT_LOG_MESSAGE -> {
                    val level = e[1].orEmpty()
                    val module = e[2].orEmpty()
                    if (level == "error" || level == "fatal" || (trace && traced(module))) {
                        log("mpv $module: ${maskLinks(e[3].orEmpty().trim())}")
                    }
                }
                EVENT_SHUTDOWN -> running = false
            }
        }
    }

    private fun changed(name: String, value: String?) {
        val n = now
        when (name) {
            "time-pos" -> value?.toDoubleOrNull()?.let { pos = it }
            "duration" -> dur = value?.toDoubleOrNull() ?: 0.0
            "demuxer-cache-time" -> cacheTime = value?.toDoubleOrNull() ?: 0.0
            "pause" -> now = Now(n.opened, n.loaded, n.restarted, value == "yes", n.pausedForCache, n.seeking, n.ended)
            "paused-for-cache" -> now = Now(n.opened, n.loaded, n.restarted, n.paused, value == "yes", n.seeking, n.ended)
            "seeking" -> now = Now(n.opened, n.loaded, n.restarted, n.paused, n.pausedForCache, value == "yes", n.ended)
            "track-list/count", "aid", "sid", "vid" -> if (n.loaded) readTracks()
            "chapter-list/count" -> if (n.loaded) readChapters()
            "width" -> { width = value?.toIntOrNull() ?: 0; tellShape() }
            "height" -> { height = value?.toIntOrNull() ?: 0; tellShape() }
            "container-fps" -> { fps = value?.toFloatOrNull()?.takeIf { it > 0f }; tellShape() }
        }
        if (name == "pause" || name == "paused-for-cache" || name == "seeking") tellState()
    }

    private fun ended(reason: Int, error: String?) {
        val gen = generation
        when (reason) {
            END_EOF -> {
                now = Now(opened = true, loaded = true, restarted = true, ended = true)
                tellState()
            }
            END_ERROR -> {
                now = Now()
                val words = "mpv couldn’t play this video" + (error?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + "."
                post { if (gen == generation) listener?.failed(words, unreachable = false) }
            }
            // stopped, or replaced by the next video: nothing to tell
            else -> Unit
        }
    }

    private fun tellState() {
        val n = now
        val state = Triple(n.playing, n.buffering, n.ended)
        if (state == told) return
        told = state
        val gen = generation
        post { if (gen == generation) listener?.state(state.first, state.second, state.third) }
    }

    /**
     * The video's rate and size, once a video, when both are known (Match frame rate, Match resolution): the rate comes
     * a moment after the size, so the size alone waits for it until the video starts.
     */
    /** Once a video, in the log: which decoder mpv ended up with (the box's MediaCodec or FFmpeg in software). */
    private fun tellDecoder() {
        if (decoderTold || width <= 0) return
        decoderTold = true
        val hw = link.getProperty(h, "hwdec-current").orEmpty()
        val codec = link.getProperty(h, "video-format").orEmpty()
        log("mpv video decoder: " + (if (hw.isBlank() || hw == "no") "software" else hw) + (if (codec.isNotBlank()) " ($codec)" else ""))
    }

    private fun tellShape() {
        if (shapeTold || width <= 0 || height <= 0) return
        if (fps == null && !now.restarted) return
        // started, and the rate's own event not read yet: asked for (a stream may have none)
        if (fps == null) fps = link.getProperty(h, "container-fps")?.toFloatOrNull()?.takeIf { it > 0f }
        val hasVideo = tracks.any { it.type == "video" && !it.albumArt }
        if (!hasVideo) return
        shapeTold = true
        val shape = Engine.Shape(fps, width, height)
        val gen = generation
        post { if (gen == generation) listener?.videoShape(shape) }
    }

    private fun readTracks() {
        val count = link.getProperty(h, "track-list/count")?.toIntOrNull() ?: 0
        tracks = (0 until count).map { i ->
            fun p(k: String) = link.getProperty(h, "track-list/$i/$k").orEmpty()
            MpvTrack(
                id = p("id"),
                type = p("type"),
                lang = p("lang"),
                title = p("title"),
                codec = p("codec"),
                profile = p("codec-profile"),
                channels = p("demux-channel-count").toIntOrNull() ?: 0,
                selected = p("selected") == "yes",
                forced = p("forced") == "yes",
                hearingImpaired = p("hearing-impaired") == "yes",
                external = p("external") == "yes",
                albumArt = p("albumart") == "yes",
            )
        }
        if (!autoChecked && tracks.any { it.type == "audio" && it.selected }) {
            autoChecked = true
            if (setup.subtitles == "auto") noLanguageSubs(tracks, setup.myLanguages)?.let { link.setProperty(h, "sid", it) }
        }
        tellShape()
    }

    /** The Auto subtitles' first choice was looked at, for this video ([noLanguageSubs]). */
    private var autoChecked = false

    private fun readChapters() {
        val count = link.getProperty(h, "chapter-list/count")?.toIntOrNull() ?: 0
        chapterList = (0 until count).mapNotNull { i ->
            val t = link.getProperty(h, "chapter-list/$i/time")?.toDoubleOrNull() ?: return@mapNotNull null
            (t * 1000).toLong().coerceAtLeast(0) to link.getProperty(h, "chapter-list/$i/title").orEmpty().trim()
        }.distinctBy { it.first }.sortedBy { it.first }
    }

    /** The add-ons' subtitles join the video's own once it is open (not chosen: the Subtitles setting chooses). */
    private fun addOutside() {
        for ((i, sub) in outsideNow.withIndex()) {
            val where = place(sub, i) ?: continue
            link.command(h, arrayOf("sub-add", where, "auto", sub.label, sub.language))
        }
    }

    companion object {
        /** mpv's picture output while a surface is there. */
        const val VIDEO_OUT = "gpu"
        const val USER_AGENT = "Prism TV"

        private const val EVENT_SHUTDOWN = 1
        private const val EVENT_LOG_MESSAGE = 2
        private const val EVENT_END_FILE = 7
        private const val EVENT_FILE_LOADED = 8
        private const val EVENT_PLAYBACK_RESTART = 21
        private const val EVENT_PROPERTY_CHANGE = 22
        private const val END_EOF = 0
        private const val END_ERROR = 4

        private val WATCHED = listOf(
            "time-pos", "duration", "demuxer-cache-time", "pause", "paused-for-cache", "seeking",
            "track-list/count", "aid", "sid", "vid", "chapter-list/count", "width", "height", "container-fps",
        )

        /** Options every mpv here starts with: a player for an app, not mpv's own window, keys, scripts or config. */
        val BASE = listOf(
            "config" to "no",
            "terminal" to "no",
            "input-default-bindings" to "no",
            "input-vo-keyboard" to "no",
            "osc" to "no",
            "load-scripts" to "no",
            "ytdl" to "no",
            "idle" to "yes",
            "keep-open" to "no",
            "force-window" to "no",
            "vo" to "null",
            "save-position-on-quit" to "no",
            "audio-display" to "no",
            "network-timeout" to "30",
            "tls-verify" to "yes",
            "cache" to "yes",
            "demuxer-max-back-bytes" to "${32 * 1024 * 1024}",
            "hr-seek" to "yes",
            "screenshot-format" to "png",
        )

        private val VIDEO_CODECS = mapOf(
            "h264" to "AVC", "hevc" to "HEVC", "av1" to "AV1", "vp9" to "VP9", "vp8" to "VP8", "mpeg2video" to "MPEG-2",
            "mpeg4" to "MPEG-4", "msmpeg4v3" to "DivX 3", "vc1" to "VC-1", "wmv3" to "WMV 9", "wmv2" to "WMV 8",
            "wmv1" to "WMV 7", "theora" to "Theora", "prores" to "ProRes", "mjpeg" to "Motion JPEG", "flv1" to "Flash video",
            "rv40" to "RealVideo 4", "rv30" to "RealVideo 3",
        )

        private val AUDIO_CODECS = mapOf(
            "ac3" to "DD", "eac3" to "DD+", "truehd" to "TrueHD", "mlp" to "MLP", "dts" to "DTS", "aac" to "AAC",
            "opus" to "Opus", "flac" to "FLAC", "alac" to "ALAC", "mp3" to "MP3", "mp2" to "MP2", "vorbis" to "Vorbis",
            "wmav2" to "WMA", "wmapro" to "WMA Pro", "wmalossless" to "WMA Lossless", "cook" to "RealAudio",
            "ape" to "Monkey’s Audio", "wavpack" to "WavPack",
        )

        /** "DTS-HD MA 7.1", "DD+ 5.1", "AAC 2.0", as Media3's Stream info words them. */
        fun audioWords(t: MpvTrack?): String? {
            t ?: return null
            val codec = when {
                t.codec == "dts" && t.profile.contains("MA", ignoreCase = true) -> "DTS-HD MA"
                t.codec == "dts" && t.profile.contains("HRA", ignoreCase = true) -> "DTS-HD HRA"
                t.codec.startsWith("pcm") -> "PCM"
                else -> AUDIO_CODECS[t.codec] ?: t.codec.uppercase(Locale.ROOT).ifEmpty { null }
            }
            val ch = when (t.channels) {
                8 -> "7.1"
                6 -> "5.1"
                2 -> "2.0"
                1 -> "1.0"
                else -> null
            }
            return listOfNotNull(codec, ch).joinToString(" ").ifEmpty { null }
        }

        /**
         * (Kodi 0.99.146) Subtitles › Auto: mpv shows full subtitles when the audio isn't in one of your languages, and
         * audio tagged with no language ("und", "mul"...) counted as such. Its choice put right: a forced track in one of
         * your languages, else none (null: mpv's choice stands).
         */
        fun noLanguageSubs(tracks: List<MpvTrack>, mine: List<String>): String? {
            val audio = tracks.firstOrNull { it.type == "audio" && it.selected } ?: return null
            val sub = tracks.firstOrNull { it.type == "sub" && it.selected } ?: return null
            if (!Languages.noLanguage(audio.lang) || sub.forced) return null
            val forced = tracks.filter { it.type == "sub" && it.forced }
            return mine.firstNotNullOfOrNull { m -> forced.firstOrNull { Languages.code(it.lang) == m }?.id } ?: "no"
        }

        /** "English · DD+ 5.1", "French · Forced", "English · SDH", as the Audio and Subtitles buttons list them. */
        fun trackName(t: MpvTrack): String {
            val code = t.lang.takeIf { it.isNotEmpty() && it != "und" }
            val lang = code?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.UK).ifEmpty { it } }
            val parts = mutableListOf(lang ?: "Unknown language")
            val title = t.title.trim()
            when {
                title.isEmpty() || title.equals(lang, ignoreCase = true) -> Unit
                // an add-on's subtitle is named in full already ("Vietnamese · Subtitles add-on")
                lang != null && title.startsWith(lang, ignoreCase = true) -> parts[0] = title
                else -> parts += title
            }
            if (t.type == "audio") {
                audioWords(t)?.let { parts += it }
            } else {
                if (t.forced) parts += "Forced"
                if (t.hearingImpaired) parts += "SDH"
            }
            return parts.joinToString(" · ")
        }

        /** Any link in a log line taken out (a link can hold a key). */
        /** The modules a trace passes on: the decoders, hardware decoding and the picture output (no links or headers). */
        val TRACED = listOf("vd", "ffmpeg/video", "hwdec", "vo/gpu")

        fun traced(module: String): Boolean = TRACED.any { module == it || module.startsWith("$it/") }

        fun maskLinks(text: String): String = Regex("""[A-Za-z][A-Za-z0-9+.-]*://\S+""").replace(text, "<link>")

        private fun argb(c: Int): String = String.format(Locale.ROOT, "#%08X", c)

        /**
         * Settings › Playback as mpv's options: sound out (passthrough, stereo), languages, which subtitles, how they
         * look, the buffer.
         */
        fun optionsFor(s: PlayerSetup): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            // sound: formats sent as they are go out as passthrough (mpv's spdif), the rest decoded; stereo mixes down.
            // mpv never plays tunnelled, so the Amlogic sound guard has it decode everything
            val spdif = if (s.passthrough && !s.downmix && !s.soundGuard) {
                s.surround.flatMap {
                    when (it) {
                        Surround.DOLBY_DIGITAL -> listOf("ac3")
                        Surround.DOLBY_DIGITAL_PLUS -> listOf("eac3")
                        Surround.TRUEHD -> listOf("truehd")
                        Surround.DTS -> listOf("dts")
                        Surround.DTS_HD -> listOf("dts-hd")
                    }
                }
            } else {
                emptyList()
            }
            out += "audio-spdif" to spdif.joinToString(",")
            out += "audio-channels" to if (s.downmix) "stereo" else "auto-safe"
            // languages: the sound in yours (or the film's own first), subtitles as the add-on's Subtitles setting
            out += "alang" to s.audioLanguages.joinToString(",")
            val mine = s.myLanguages.joinToString(",")
            when (s.subtitles) {
                "off" -> { out += "sid" to "no"; out += "slang" to "" }
                "always" -> { out += "sid" to "auto"; out += "slang" to mine; out += "subs-with-matching-audio" to "yes" }
                "forced" -> { out += "sid" to "auto"; out += "slang" to mine; out += "subs-with-matching-audio" to "forced"; out += "subs-fallback" to "no"; out += "subs-fallback-forced" to "yes" }
                // auto: full subtitles when the sound isn't in one of your languages, only forced ones when it is
                else -> { out += "sid" to "auto"; out += "slang" to mine; out += "subs-with-matching-audio" to "forced"; out += "subs-fallback-forced" to "yes" }
            }
            // how subtitles look (mpv measures text on a 720-line picture)
            val st = s.subtitleStyle
            out += "sub-font-size" to String.format(Locale.ROOT, "%.1f", st.size * 720)
            out += "sub-color" to argb(st.colour)
            out += "sub-bold" to if (st.bold) "yes" else "no"
            out += "sub-margin-y" to (st.bottom * 720).toInt().coerceAtLeast(0).toString()
            val back = st.background.argb
            if ((back ushr 24) != 0) {
                out += "sub-border-style" to "background-box"
                out += "sub-back-color" to argb(back)
            } else {
                out += "sub-border-style" to "outline-and-shadow"
                out += "sub-outline-color" to "#FF000000"
                out += "sub-outline-size" to when (st.edge) {
                    SubtitleStyle.Edge.NONE, SubtitleStyle.Edge.SHADOW -> "0"
                    else -> "3"
                }
                out += "sub-shadow-offset" to if (st.edge == SubtitleStyle.Edge.SHADOW || st.edge == SubtitleStyle.Edge.RAISED) "2" else "0"
            }
            out += "sub-ass-override" to if (st.ownStyles) "scale" else "force"
            // the buffer: as far ahead as Settings › Playback › Buffer says, in at most its memory
            out += "demuxer-readahead-secs" to (s.buffer.maxAheadMs / 1000).coerceAtLeast(5).toString()
            val bytes = if (s.buffer.bytes > 0) s.buffer.bytes else 150 * 1024 * 1024
            out += "demuxer-max-bytes" to bytes.toString()
            out += "cache-pause-wait" to String.format(Locale.ROOT, "%.1f", (s.buffer.afterStallMs / 1000.0).coerceIn(1.0, 60.0))
            return out
        }
    }
}
