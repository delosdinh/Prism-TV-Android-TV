package com.prismtv.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import android.os.Build
import android.os.Handler
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import com.prismtv.core.play.AudioConvert
import com.prismtv.core.play.Downmix
import com.prismtv.core.play.DvDecoders
import com.prismtv.core.play.DvRoute
import com.prismtv.core.play.Engine
import com.prismtv.core.play.PlayerSetup
import com.prismtv.core.play.Surround
import com.prismtv.core.play.SubtitleStyle
import java.util.Locale

/** How many times a failed read of the film is tried again from where it stopped (Media3's own: 3). */
private const val RETRIES = 6

/** How Prism TV names itself to the servers it reads videos from. */
private const val AGENT = "PrismTV-Android"

/** How often the tunnelled picture is looked at, and how long it may stand still while playing before it counts as stuck. */
private const val TUNNEL_CHECK_MS = 1_000L
private const val TUNNEL_STUCK_MS = 4_000L

/**
 * Media3's sound buffer sizes, with DTS-HD sent as it is held to [DTS_HD_MOST]. Media3 sizes it for DTS-HD's highest
 * rate whenever a file doesn't say its own (Matroska never does): 250 ms x 4 x 18 Mbit/s = 2,250,000 bytes, and
 * Android starts a sound output only once its buffer is full. On the AM9 Pro (23 Dec 2026, his logs) that was 7 to 8 s
 * of a film's DTS-HD, about 100 MB of a 109 Mbit/s file read first, with the picture held until the sound began:
 * 2.4 s in Nuvio, 8.6 s in Prism TV, after which the box restarted.
 */
@OptIn(markerClass = [UnstableApi::class])
private object SoundBuffers : DefaultAudioSink.AudioTrackBufferSizeProvider {
    override fun getBufferSizeInBytes(
        minBufferSizeInBytes: Int,
        encoding: Int,
        outputMode: Int,
        pcmFrameSize: Int,
        sampleRate: Int,
        bitrate: Int,
        maxAudioTrackPlaybackSpeed: Double,
    ): Int {
        val size = DefaultAudioSink.AudioTrackBufferSizeProvider.DEFAULT.getBufferSizeInBytes(
            minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate, maxAudioTrackPlaybackSpeed,
        )
        if (outputMode != DefaultAudioSink.OUTPUT_MODE_PASSTHROUGH || (encoding != C.ENCODING_DTS_HD && encoding != C.ENCODING_DTS_UHD_P2)) return size
        return size.coerceAtMost(DTS_HD_MOST).coerceAtLeast(minBufferSizeInBytes)
    }
}

/** DTS-HD's most sent ahead (bytes): about 0.9 s of a film's DTS-HD Master Audio 5.1, 0.2 s at its highest rate. */
private const val DTS_HD_MOST = 256 * 1024

/** The file that says what is playing while it plays (kinds and decoders only). */
private const val PLAYING_NOW = "playing-now.txt"

/** The last steps of [PlaybackTrail] said in the log after a restart mid-video. */
private const val TRAIL_SAID = 30

/** How long letting go of a player waits for its decoders and sound output (ms; Media3's own wait is 500). */
private const val RELEASE_MS = 2_000L

/** Sound sent as it is whose clock stands this long while the player is ready didn't start ([ExoEngine.watchSound]). */
private const val SOUND_STUCK_MS = 5_000L

/** The sound formats that can go out as they are (Dolby and DTS). */
private val AS_IS_SOUND = setOf(
    MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_TRUEHD,
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X,
)

/**
 * An Amlogic box (the AM9 Pro, Xiaomi's TV Box S): Android 12 on names the chip's maker, older ones the board. On the
 * AM9 Pro, Dolby and DTS sound sent as they are without tunnelling took the whole box down three times (23-24 Dec
 * 2026: DTS-HD twice as a film started, Dolby Digital Plus as one was resumed after a pause); Nuvio, sending the same
 * sound the same way, wasn't seen to. Until the cause is found and tried on the box, Settings › Playback › Amlogic
 * sound guard (on) has the box decode that sound whenever a video isn't tunnelled ([ExoEngine.asIsHeld]), and always
 * in mpv. Read into BoxCaps.amlogic; the player panels' glass takes one copy of the picture a panel here (VideoGlass).
 */
val AMLOGIC: Boolean = runCatching {
    val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else ""
    listOf(soc, Build.HARDWARE, Build.BOARD).any { it.contains("amlogic", ignoreCase = true) }
}.getOrDefault(false)

/**
 * Prism TV's player on the box: Media3's ExoPlayer, with the box's own decoders. Dolby and DTS sound go to the
 * receiver or TV as they are when the HDMI end takes them (ExoPlayer's audio sink asks the box); a video's own frame
 * rate is asked of the TV when the switch is seamless. The stream's headers (an add-on's) go with every request.
 *
 * Dolby Vision: the box's Dolby Vision decoder plays it when it has one for the video's profile, unless Settings ›
 * Playback › Dolby Vision (Auto with a TV that Android says can't show it, or HDR10 picture) wants the picture
 * underneath. Prism TV orders the decoders itself ([DvDecoders]): Media3 alone drops the Dolby Vision decoder whenever
 * Android doesn't list Dolby Vision for the TV. Where the box has no decoder for the profile, profiles 7 (UHD Blu-ray
 * remuxes) and 8 play their HDR10 base layer on the box's HEVC decoder, as Kodi does on the Shield, and AV1's profile
 * 10 its picture on the AV1 decoder. Profile 5 has no HDR10 picture inside: it always goes to a Dolby Vision decoder; on a box with none
 * the colours would be wrong (green and purple), so it is refused in plain words.
 *
 * Settings › Playback ([PlayerSetup], read again for every video): Dolby Vision's way (the HDR10 picture first when the
 * TV says it can't show Dolby Vision, or when chosen), tunnelled playback, surround sound as it is or decoded on the
 * box, stereo sound, skip silence, the buffer, and the audio and subtitle languages. The sound and buffer settings
 * are fixed when Media3's player is made, so a change to them makes it again before the next video.
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(private val context: Context, first: PlayerSetup? = null) : Engine, VideoEngine {
    private val web = DefaultHttpDataSource.Factory()
        .setUserAgent(AGENT)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
        .setAllowCrossProtocolRedirects(true)

    /** The stream's headers (an add-on's), sent with every request but a subtitle add-on's (its server isn't theirs). */
    @Volatile private var streamHeaders: Map<String, String> = emptyMap()
    @Volatile private var subtitleLinks: Set<String> = emptySet()

    /** A film's or an episode's bytes over several connections (Settings › Playback › Network; one for live TV). */
    private val parallel = ParallelDataSource.Factory(web, AGENT) { current.network.connectionsNow }

    /** The disk cache over them, when Settings › Playback › Network › Disk cache has one (made with the player). */
    @Volatile private var cached: DataSource.Factory? = null

    private val network = DataSource.Factory {
        val c = cached
        if (c != null && current.network.cacheNow) c.createDataSource() else parallel.createDataSource()
    }

    private val sources = DefaultDataSource.Factory(context, ResolvingDataSource.Factory(network) { spec ->
        val h = streamHeaders
        if (h.isNotEmpty() && spec.uri.toString() !in subtitleLinks) spec.withAdditionalHeaders(h) else spec
    })

    /** Add-on subtitles for the next video opened. */
    private var outside: List<Engine.OutsideSubtitle> = emptyList()

    /**
     * Profile 5 found on the plain HEVC decoder of a box that has a Dolby Vision one: played again with the Dolby
     * Vision decoders only. (Media3 ranks decoders by the levels they list, and counts any Dolby Vision as HEVC Main 10
     * on an HEVC decoder, so a Dolby decoder that lists fewer levels can come second.)
     */
    @Volatile private var dolbyOnly = false

    /** The video playing is profile 7 going to the decoder as 8.1, or HDR10+ as Dolby Vision 8.1 (Stream info says so). */
    @Volatile private var converted = Converted.NONE

    /** HDR to SDR has the video playing: Prism TV makes its picture SDR on the graphics chip. */
    @Volatile private var toneMapped = false

    /** Surround AAC for soundbars at work: "5.1 converted to Dolby Digital Plus (E-AC-3) at 640 kb/s", else "". */
    @Volatile private var soundConverted = ""

    /** The Playback settings in use, and the ones Media3's player was made with. */
    // the first player is made with the box's Playback settings as they are ([first]), so a film starts on it rather than
    // on one made again (the AM9 Pro, 24 Dec 2026: made with the defaults, then again as the film began, 1.6 s later);
    // without them, on an Amlogic box, with the sound guard on: one made before the film's own setup never sends Dolby
    // or DTS as it is there
    @Volatile private var current = first ?: PlayerSetup(soundGuard = AMLOGIC)
    private var madeWith: List<Any> = keyOf(current)

    /**
     * Sound formats whose sending as they are didn't start in this run of Prism TV: from then on the box decodes them
     * (or another of the video's sound tracks plays). The AM9 Pro (Amlogic, 23 Dec 2026, his log) took DTS-HD sent as
     * it is without tunnelling but never played it: the sound's clock stood still and the picture with it, the output
     * was restarted eight times, and 1.4 s after it finally opened the whole box restarted.
     */
    // before the player: the first one is made with it
    private var soundStuck: Set<String> = emptySet()

    /**
     * The box's decoders for Dolby Vision, then its HEVC ones (for the HDR10 base layer of profiles 7 and 8); the HEVC
     * ones first when the HDR10 picture is wanted (Settings › Playback › Dolby Vision, or Auto with a TV that says it
     * can't show Dolby Vision). Profile 5 then lands on HEVC and is moved to the Dolby Vision decoder (checkDolbyVision).
     * This list only says whether a video can play at all; the decoders it is tried on come from the video renderer
     * ([DoviVideoRenderer.getDecoderInfos]), which knows the video's own codec.
     */
    private val selector = MediaCodecSelector { mime, secure, tunnel ->
        val own = MediaCodecUtil.getDecoderInfos(mime, secure, tunnel)
        if (mime != MimeTypes.VIDEO_DOLBY_VISION || (dolbyOnly && own.isNotEmpty())) {
            own
        } else {
            val names = own.map { it.name }.toSet()
            val hevc = MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_H265, secure, tunnel).filter { it.name !in names }
            if (current.dv == DvRoute.HDR10_FIRST) hevc + own else own + hevc
        }
    }

    /** Media3's track chooser (one per player: made again with it). */
    private lateinit var tracks: DefaultTrackSelector

    /** libass for this player's ASS/SSA subtitles (one per player: made again with it). */
    private lateinit var ass: AssHandler

    init {
        // libass finds the box's fonts with fontconfig, which keeps what it found in the app's cache (not each time)
        runCatching { android.system.Os.setenv("XDG_CACHE_HOME", context.cacheDir.path, true) }
        PlaybackTrail.use(context)
        sayLastStart()
    }

    /** A playback step in [PlaybackTrail] (formats, states and times only). */
    private fun trail(text: String) = PlaybackTrail.note(text)

    /** When [trail] last noted the sound running dry (elapsed ms): once a second at most. */
    private var dryNotedAt = 0L

    /**
     * What the video playing was, kept on the box while it plays ([PLAYING_NOW]): the AM9 Pro restarted whole while a
     * 4K H.264 video started (23 Dec 2026) and kept no record of why, so the next start says what was playing. Kinds,
     * sizes and decoders only, never a link or a title.
     */
    private fun playingNow() = java.io.File(context.filesDir, PLAYING_NOW)

    private fun keepPlayingNow() {
        val f = videoFormat ?: return
        val bootAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val line = "${f.sampleMimeType} ${f.codecs ?: ""} ${f.width}x${f.height} ${f.frameRate.takeIf { it > 0 }?.let { "%.3f fps".format(java.util.Locale.ROOT, it) } ?: ""}" +
            " on $decoder, tunnelled ${current.tunnelling && !tunnelStuck}, sound ${player.audioFormat?.sampleMimeType ?: "?"} on ${audioDecoder.ifEmpty { "passthrough" }}"
        runCatching { playingNow().writeText("$bootAt\n${line.replace(Regex("\\s+"), " ").trim()}\n") }
    }

    private fun forgetPlayingNow() {
        runCatching { playingNow().let { if (it.exists()) it.delete() } }
    }

    /** A video was still playing when Prism TV or the box last stopped: said once in the log, then forgotten. */
    private fun sayLastStart() {
        val kept = runCatching { playingNow().let { if (it.exists()) it.readLines() else null } }.getOrNull() ?: return
        forgetPlayingNow()
        val then = kept.getOrNull(0)?.toLongOrNull() ?: return
        val bootAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val restarted = kotlin.math.abs(bootAt - then) > 60_000L
        Log.i("PrismTV", (if (restarted) "the box restarted while a video played: " else "Prism TV stopped while a video played: ") + kept.getOrNull(1).orEmpty())
        PlaybackTrail.sayLast(TRAIL_SAID)
        trail(if (restarted) "Prism TV started after the box restarted mid-video" else "Prism TV started after it stopped mid-video")
    }

    private var player: ExoPlayer = make(current)

    /** The surface the video is drawn on, kept to give to a player made again. */
    private var surface: SurfaceView? = null

    /** The frame that keeps the picture to the film's shape, and the subtitles drawn over it. */
    private var frame: AspectRatioFrameLayout? = null
    private var subtitleView: SubtitleView? = null

    /** The picture's width over its height (0: not known yet). */
    private var aspect = 0f

    /** The video's rate and size have been told (once a video: Match frame rate and resolution). */
    private var shapeTold = false

    /**
     * A video whose rate Media3 doesn't know, waiting for its rate to be read from its first frames on the screen
     * ([com.prismtv.core.play.FrameRate]); null: none. The AM9 Pro's Dolby Vision film (24 Dec 2026) came in at -1
     * fps, so Match frame rate never asked the TV for 24 Hz.
     */
    private var rateFor: Engine.Shape? = null

    /** The first frames' times (µs), written on Media3's playback thread only. */
    private val rateTimes = LongArray(com.prismtv.core.play.FrameRate.FRAMES)
    @Volatile private var rateSeen = 0

    private val rateClock = VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
        val n = rateSeen
        if (n >= rateTimes.size) return@VideoFrameMetadataListener
        rateTimes[n] = presentationTimeUs
        rateSeen = n + 1
        if (n + 1 == rateTimes.size) {
            val fps = com.prismtv.core.play.FrameRate.fromTimes(rateTimes.copyOf())
            copyHandler.post { rateRead(fps) }
        }
    }

    /** The video goes out as Dolby Vision (the Dolby Vision decoder, not its HDR10 picture). */
    private fun dolbyVision(f: Format): Boolean =
        f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || f.codecs.orEmpty().let { it.startsWith("dvhe") || it.startsWith("dvh1") || it.startsWith("dvav") || it.startsWith("dva1") }

    /** The first frames have told the video's rate (or not): Match frame rate gets the shape with it. */
    private fun rateRead(fps: Float?) {
        player.clearVideoFrameMetadataListener(rateClock)
        val shape = rateFor ?: return
        rateFor = null
        trail(if (fps != null) "video rate read from its first frames: $fps fps" else "video rate not read from its first frames")
        // paused meanwhile, or stopped: left as it is (the TV's switch would set it playing)
        val st = player.playbackState
        if (fps == null || !player.playWhenReady || st == Player.STATE_IDLE || st == Player.STATE_ENDED) return
        listener?.videoShape(shape.copy(fps = fps))
    }

    private fun stopRateReading() {
        rateFor = null
        player.clearVideoFrameMetadataListener(rateClock)
    }

    /** Subtitles › Auto: whether this video's audio language has been looked at yet. */
    private var subtitlesChecked = false

    /**
     * The Amlogic sound guard ([PlayerSetup.soundGuard]): a video that isn't tunnelled has its Dolby and DTS sound
     * decoded by the box, and Surround AAC for soundbars sends no Dolby either, so the box's sound output never switches
     * to sound sent as it is. The other sound settings keep what they say.
     */
    private fun asIsHeld(s: PlayerSetup): Boolean = s.soundGuard && !(s.tunnelling && !tunnelStuck)

    /** What the player is made with: the settings fixed when it's made, and whether [asIsHeld] holds. */
    private fun keyOf(s: PlayerSetup): List<Any> = s.buildKey() + asIsHeld(s)

    private fun make(s: PlayerSetup): ExoPlayer {
        // the disk cache's size is fixed when Media3's cache is made: made again with the player (the old one is
        // released by then, so nothing reads from it)
        cached = VideoCache.use(context, s.network.cache)?.let { VideoCache.factory(it, parallel) }
        val b = s.buffer
        val ahead = b.minAheadMs.coerceAtLeast(15_000)
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(ahead, b.maxAheadMs.coerceAtLeast(ahead), b.startMs.coerceIn(500, ahead), b.afterStallMs.coerceIn(500, ahead))
            .setBackBuffer(b.behindMs, true)
            .setTargetBufferBytes(if (b.bytes > 0) b.bytes else C.LENGTH_UNSET)
            .build()
        val held = asIsHeld(s)
        if (held) Log.i("PrismTV", "Amlogic box without tunnelled playback: Dolby and DTS sound decoded by the box (sent as they are, they restarted the AM9 Pro)")
        trail("player made: sound guard ${if (held) "holding (Dolby and DTS decoded)" else "off"}, as is ${if (s.passthrough) s.surround.joinToString("+") { it.name } else "none"}, decoded after trouble ${soundStuck.ifEmpty { setOf("none") }.joinToString("+")}, Dolby from surround ${if (held) "off" else s.convert.name}, Amlogic $AMLOGIC")
        val renderers = Renderers(
            context, s, convert7 = { current.convert7 }, hdr10pToDv = { current.hdr10pToDv }, now = { current }, converted = { converted = it },
            soundTold = { soundConverted = it }, toneMapping = { toneMapped = it }, dolbyOnly = { dolbyOnly },
            notAsIs = if (held) soundStuck + AS_IS_SOUND else soundStuck, dolbyOut = !held,
        )
            .setEnableDecoderFallback(true).setMediaCodecSelector(selector)
        tracks = DefaultTrackSelector(context)
        // ASS/SSA subtitles drawn by libass, as Kodi draws them (laid over the picture: AssOverlay), when Subtitle
        // style › The subtitles' own style is on; else Media3 reads them as plain lines in your style
        val libass = AssHandler(AssRenderType.OVERLAY_CANVAS, AssHandlerConfig(maxRenderPixels = 1920 * 1080))
        ass = libass
        val readers = SubtitleReaders(AssSubtitleParserFactory(libass)) { current.subtitleStyle.ownStyles }
        val media = DefaultMediaSourceFactory(sources, Extractors(libass, readers))
            .setSubtitleParserFactory(readers)
            // a dropped connection is tried again from where it stopped a few more times than Media3's three (Kodi's
            // reader reconnects too): a debrid server closing a long read stopped the film (Trung, 13 Dec 2026)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(RETRIES))
        return ExoPlayer.Builder(context, renderers.withAssSupport(libass))
            .setTrackSelector(tracks)
            .setLoadControl(load)
            .setMediaSourceFactory(media)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // the TV's mode is Prism TV's own to change (Match frame rate, before the decoders and the sound output are
            // made: PlayerModel.settle); Media3's own frame rate wish on the picture (Surface.setFrameRate, dropped on
            // every pause and made again on every play) stays off, as in Nuvio
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            .setReleaseTimeoutMs(RELEASE_MS)
            .build()
            .also {
                listen(it)
                libass.init(it)
            }
    }

    /**
     * Media3's file readers, with Matroska's read by ass-media's (MIT): it hands an ASS track's lines and the file's
     * own fonts to libass as they are read.
     */
    private class Extractors(private val ass: AssHandler, private val readers: SubtitleParser.Factory) : ExtractorsFactory {
        private val base = DefaultExtractorsFactory()

        private fun withAss(list: Array<Extractor>): Array<Extractor> =
            list.map { if (it is MatroskaExtractor) AssMatroskaExtractor(readers, ass) else it }.toTypedArray()

        override fun createExtractors(): Array<Extractor> = withAss(base.createExtractors())

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            withAss(base.createExtractors(uri, responseHeaders))
    }

    /** Subtitle readers: ASS/SSA to libass when [ownStyles] says so (read as each video opens), the rest Media3's. */
    private class SubtitleReaders(private val libass: SubtitleParser.Factory, private val ownStyles: () -> Boolean) : SubtitleParser.Factory {
        private val plain = DefaultSubtitleParserFactory()

        override fun supportsFormat(format: Format): Boolean = plain.supportsFormat(format)

        override fun getCueReplacementBehavior(format: Format): Int = plain.getCueReplacementBehavior(format)

        override fun create(format: Format): SubtitleParser =
            if (format.sampleMimeType == MimeTypes.TEXT_SSA && ownStyles()) libass.create(format) else plain.create(format)
    }

    /**
     * Media3's renderers, with the sound settings: stereo sound mixes every channel count down to two; with surround
     * sound off (or stereo on), Dolby and DTS are never sent as they are, so the box's own decoders take them.
     */
    private class Renderers(
        context: Context,
        private val s: PlayerSetup,
        private val convert7: () -> Boolean,
        private val hdr10pToDv: () -> Boolean,
        /** The Playback settings in use (Keep the mapping curves, Profile 5 as 8.1, Strip HDR10+). */
        private val now: () -> PlayerSetup,
        private val converted: (Converted) -> Unit,
        /** What Surround AAC for soundbars does with the sound now ("" for nothing). */
        private val soundTold: (String) -> Unit,
        /** HDR to SDR has the video (true) or not. */
        private val toneMapping: (Boolean) -> Unit,
        /** Profile 5 is being played again on the Dolby Vision decoders alone ([checkDolbyVision]). */
        private val dolbyOnly: () -> Boolean,
        /** Sound formats whose sending as they are didn't start in this run ([soundStuck]): decoded by the box. */
        private val notAsIs: Set<String> = emptySet(),
        /** Surround AAC for soundbars may send its Dolby out ([asIsHeld]: not on an Amlogic box without tunnelling). */
        private val dolbyOut: Boolean = true,
    ) : DefaultRenderersFactory(context) {
        /**
         * Media3's video renderer, as Prism TV's ([DoviVideoRenderer]): its own order of decoders for Dolby Vision, and
         * profile 7 as 8.1 and the other conversions where the box has the library.
         */
        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: Handler,
            eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>,
        ) {
            super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
            // HDR to SDR first: it takes HDR10 and HLG where the graphics chip can; the rest goes on to the usual renderer
            if (s.toneMap) {
                out.add(
                    0,
                    ToneMapRenderer(
                        context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
                        eventHandler, eventListener, DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY, toneMapping,
                    ),
                )
            }
            val at = out.indexOfFirst { it.javaClass == MediaCodecVideoRenderer::class.java }
            if (at < 0) return
            out[at] = DoviVideoRenderer(
                context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
                eventHandler, eventListener, DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY, convert7, hdr10pToDv, now, converted,
                dolbyOnly,
            )
        }

        /** Media3's audio renderer, then Prism TV's own decoders for what the box can neither decode nor send as it is ([FfAudioRenderer]). */
        override fun buildAudioRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            audioSink: AudioSink,
            eventHandler: Handler,
            eventListener: AudioRendererEventListener,
            out: ArrayList<Renderer>,
        ) {
            super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
            addSoundDecoders(out, eventHandler, eventListener, audioSink)
        }

        @Suppress("DEPRECATION") // the buffer sizes: Media3's sound output made with them, as before 1.11
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
            val b = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioTrackBufferSizeProvider(SoundBuffers)
            if (s.downmix) {
                val mix = ChannelMixingAudioProcessor()
                Downmix.counts.forEach { n -> mix.putChannelMixingMatrix(ChannelMixingMatrix(n, 2, Downmix.toStereo(n))) }
                b.setAudioProcessors(arrayOf(mix))
            }
            val built = b.build()
            // Surround AAC for soundbars: plain surround sound made Dolby on its way out (ConvertSink)
            val sink = if (dolbyOut && s.convert != AudioConvert.OFF && !s.downmix && Ac3Native.ready) ConvertSink(built, s.convert, soundTold) else built
            val allowed = if (s.passthrough) s.surround.flatMap(::mimesOf).toSet() - notAsIs else emptySet()
            return if (s.passthrough && s.surround.size == Surround.entries.size && notAsIs.isEmpty()) sink else SomeAsIs(sink, allowed)
        }

        /** The sound formats (Media3's names) that one of Settings' switches stands for. */
        private fun mimesOf(f: Surround): List<String> = when (f) {
            Surround.DOLBY_DIGITAL -> listOf(MimeTypes.AUDIO_AC3)
            Surround.DOLBY_DIGITAL_PLUS -> listOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC)
            Surround.TRUEHD -> listOf(MimeTypes.AUDIO_TRUEHD)
            Surround.DTS -> listOf(MimeTypes.AUDIO_DTS)
            Surround.DTS_HD -> listOf(MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X)
        }
    }

    /**
     * Media3's video renderer that plays Dolby Vision profile 7 as 8.1 when [convert7] says so (Settings › Playback ›
     * Profile 7 as 8.1, on a box whose Dolby Vision decoder takes 8 but not 7): the video is told to the decoders as
     * profile 8, and every access unit's RPU is rewritten as 8.1 with the enhancement layer left out on its way in
     * (libdovi, [Dovi]). Anything that can't be converted goes in as it was.
     */
    private class DoviVideoRenderer(
        private val ctx: Context,
        adapters: MediaCodecAdapter.Factory,
        selector: MediaCodecSelector,
        joiningMs: Long,
        fallback: Boolean,
        handler: Handler?,
        listener: VideoRendererEventListener?,
        maxDropped: Int,
        private val convert7: () -> Boolean,
        /** HDR10+ (or HDR10 a source names HDR10+) goes to the decoder as Dolby Vision 8.1 ([PlayerSetup.hdr10pToDv]). */
        private val hdr10pToDv: () -> Boolean,
        private val now: () -> PlayerSetup,
        private val converted: (Converted) -> Unit,
        private val dolbyOnly: () -> Boolean,
    ) : MediaCodecVideoRenderer(ctx, adapters, selector, joiningMs, fallback, handler, listener, maxDropped) {
        private var rewriting = Converted.NONE

        /** HDR10+ is taken out of each access unit, after any conversion (Settings › Playback › Strip HDR10+). */
        private var strip = false

        /** Profile 7 as 8.1 keeps a full enhancement layer's mapping curves (Settings › Playback). */
        private var keepMapping = false

        /** The HDR10 picture's own light levels, for the RPUs made from HDR10+. */
        private var light = IntArray(4)

        /** The next access unit starts the HDR10+ conversion again (a new video, or a seek). */
        private var fresh = true

        /**
         * [f] told as Dolby Vision profile 8.1 when it is HEVC with the HDR10 (PQ) picture and the conversion is on,
         * else null: the level by its size and frame rate (24 frames a second when the file doesn't say).
         */
        private fun asDv(f: Format): Format? {
            if (!hdr10pToDv() || f.sampleMimeType != MimeTypes.VIDEO_H265) return null
            if (f.colorInfo?.colorTransfer != C.COLOR_TRANSFER_ST2084) return null
            val level = DvLevel.of(f.width, f.height, if (f.frameRate > 0f) f.frameRate else 24f)
            return f.buildUpon().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.08.%02d".format(level)).build()
        }

        /**
         * True when [f] is Dolby Vision profile 8 or 7 with an HDR10 (PQ) picture and Dolby Vision as HDR10+ is on: it
         * goes to the HEVC decoder (the route is HDR10 first then) with an HDR10+ SEI made from each RPU.
         */
        private fun dvAsHdr10p(f: Format): Boolean {
            if (!now().dvToHdr10p || f.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return false
            val profile = f.codecs?.split('.')?.getOrNull(1)?.toIntOrNull() ?: return false
            if (profile != 7 && profile != 8) return false
            // profile 8.4 is HLG: not HDR10's picture
            val transfer = f.colorInfo?.colorTransfer
            return transfer == null || transfer == Format.NO_VALUE || transfer == C.COLOR_TRANSFER_ST2084
        }

        /** [f] told as profile 8 when it is profile 7 and the conversion is on, else null. */
        private fun as81(f: Format): Format? {
            if (f.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || !convert7()) return null
            val parts = f.codecs?.split('.') ?: return null
            if (parts.size < 3 || parts[1].toIntOrNull() != 7) return null
            return f.buildUpon().setCodecs(parts[0] + ".08." + parts[2]).build()
        }

        /**
         * [f] told as profile 8 when it is profile 5 and Profile 5 as 8.1 is on (a box whose Dolby Vision decoder takes 8
         * but not 5), else null: its RPU goes in as it is, the decoder reshaping the picture as the RPU says.
         */
        private fun as85(f: Format): Format? {
            if (f.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || !now().convert5) return null
            val parts = f.codecs?.split('.') ?: return null
            if (parts.size < 3 || parts[1].toIntOrNull() != 5) return null
            return f.buildUpon().setCodecs(parts[0] + ".08." + parts[2]).build()
        }

        override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int =
            super.supportsFormat(mediaCodecSelector, as81(format) ?: as85(format) ?: format)

        /**
         * The decoders a video is tried on. Dolby Vision in Prism TV's own order ([DvDecoders.order]): Media3's leaves
         * the Dolby Vision decoder out whenever Android doesn't list Dolby Vision for the TV (some boxes list nothing),
         * whatever Settings › Playback › Dolby Vision says, and the picture underneath goes to its own codec's
         * decoders (AV1's for profile 10, not HEVC's).
         */
        override fun getDecoderInfos(mediaCodecSelector: MediaCodecSelector, format: Format, requiresSecureDecoder: Boolean): List<MediaCodecInfo> {
            val media3 = super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
            if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return media3
            val baseMime = DvDecoders.baseMime(format.codecs) ?: return media3
            return runCatching {
                val tunnel = runCatching { getConfiguration().tunneling }.getOrDefault(false)
                val dolby = MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, requiresSecureDecoder, tunnel)
                val (taking, other) = dolby.partition { it.isFormatFunctionallySupported(ctx, format) }
                val base = MediaCodecUtil.getDecoderInfosSortedByFormatSupport(
                    ctx, MediaCodecUtil.getDecoderInfos(baseMime, requiresSecureDecoder, tunnel), format,
                )
                val colour = format.colorInfo
                val pqFull = colour != null && colour.colorTransfer == C.COLOR_TRANSFER_ST2084 && colour.colorRange == C.COLOR_RANGE_FULL
                DvDecoders.order(now().dv, DvDecoders.hasOwnPicture(format.codecs, pqFull), dolbyOnly(), taking, base, other)
                    .distinctBy { it.name }
                    .ifEmpty { media3 }
            }.getOrDefault(media3)
        }

        override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
            val f = formatHolder.format
            val p7 = f?.let(::as81)
            val p5 = if (p7 == null) f?.let(::as85) else null
            val hdr10p = if (p7 == null && p5 == null) f?.let(::asDv) else null
            val toHdr10p = p7 == null && p5 == null && hdr10p == null && f != null && dvAsHdr10p(f)
            rewriting = when {
                p7 != null -> Converted.PROFILE_7
                hdr10p != null -> Converted.HDR10_PLUS
                toHdr10p -> Converted.DV_AS_HDR10_PLUS
                else -> Converted.NONE
            }
            val setup = now()
            keepMapping = setup.keepMapping
            strip = setup.stripHdr10p && (f?.sampleMimeType == MimeTypes.VIDEO_H265 || f?.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION)
            if (hdr10p != null || toHdr10p) {
                light = DvLevel.light(f?.colorInfo?.hdrStaticInfo)
                fresh = true
            }
            converted(if (p5 != null) Converted.PROFILE_5 else rewriting)
            (p7 ?: p5 ?: hdr10p)?.let { formatHolder.format = it }
            return super.onInputFormatChanged(formatHolder)
        }

        // (Media3 1.11 adds whether the stream starts again at a key frame)
        override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
            super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
            fresh = true
        }

        override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
            super.onQueueInputBuffer(buffer)
            if (!Dovi.ready || (rewriting == Converted.NONE && !strip) || buffer.isEncrypted) return
            val data = buffer.data ?: return
            if (!data.isDirect || !data.hasRemaining()) return
            val at = data.position()
            val n = when (rewriting) {
                Converted.PROFILE_7 -> Dovi.rewrite(data, at, data.remaining(), true, keepMapping)
                Converted.HDR10_PLUS -> Dovi.hdr10Plus(data, at, data.remaining(), light[0], light[1], light[2], light[3], fresh).also { fresh = false }
                Converted.DV_AS_HDR10_PLUS -> Dovi.toHdr10Plus(data, at, data.remaining(), light[0], light[1], light[2], light[3], fresh).also { fresh = false }
                else -> -1
            }
            if (n >= 0) data.limit(at + n)
            // Strip HDR10+ after the conversion, so HDR10+ as Dolby Vision has read it first
            if (strip && data.hasRemaining()) {
                val m = Dovi.stripHdr10Plus(data, at, data.remaining())
                if (m >= 0) data.limit(at + m)
            }
        }
    }

    /** What the video renderer does to the video on its way to the decoder (Stream info says so). */
    enum class Converted { NONE, PROFILE_7, HDR10_PLUS, PROFILE_5, DV_AS_HDR10_PLUS }

    /**
     * A sound output that sends only [asIs] as they are (with none: decoded sound only, no Dolby or DTS sent as it is);
     * any other surround format is decoded by the box's own decoders, or another sound track is chosen.
     */
    private class SomeAsIs(sink: AudioSink, private val asIs: Set<String>) : ForwardingAudioSink(sink) {
        private fun allowed(format: Format) = format.sampleMimeType == MimeTypes.AUDIO_RAW || format.sampleMimeType in asIs

        override fun supportsFormat(format: Format): Boolean = allowed(format) && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (allowed(format)) super.getFormatSupport(format) else AudioSink.SINK_FORMAT_UNSUPPORTED
    }

    override var listener: Engine.Listener? = null

    /** The video's format and the decoder chosen for it (Stream Info, and the Dolby Vision check). */
    private var videoFormat: Format? = null
    private var decoder: String = ""

    /** The sound's decoder ("" while the sound goes out as it is), and frames dropped (Stream info). */
    private var audioDecoder: String = ""
    private var dropped = 0

    /** The names of the box's Dolby Vision decoders. */
    private val dolbyDecoders: Set<String> by lazy {
        runCatching { MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).map { it.name }.toSet() }.getOrDefault(emptySet())
    }

    private fun listen(p: ExoPlayer) {
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                trail("video in: ${format.sampleMimeType} ${format.codecs ?: ""} ${format.width}x${format.height} ${format.frameRate} fps, transfer ${format.colorInfo?.colorTransfer ?: "?"}")
                videoFormat = format
                tellShape(format)
                // HDR to SDR's path reports no video size: the film's shape from its format until a size comes
                if (aspect == 0f && format.width > 0 && format.height > 0) {
                    aspect = format.width * format.pixelWidthHeightRatio / format.height
                    frame?.setAspectRatio(aspect)
                }
                checkDolbyVision()
            }

            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                trail("video decoder: $decoderName ($initializationDurationMs ms)")
                decoder = decoderName
                tellDolbyVision()
                checkDolbyVision()
                keepPlayingNow()
            }

            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                trail("sound decoder: $decoderName")
                audioDecoder = decoderName
            }

            override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                trail("sound in: ${format.sampleMimeType} ${format.channelCount} ch ${format.sampleRate} Hz")
                soundIn = format.sampleMimeType
            }

            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                val c = audioTrackConfig
                trail("sound output opened: encoding ${c.encoding}, ${c.sampleRate} Hz, channel mask ${c.channelConfig}, ${c.bufferSize} bytes, tunnelled ${c.tunneling}")
            }

            override fun onAudioTrackReleased(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                trail("sound output closed: encoding ${audioTrackConfig.encoding}")
            }

            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - dryNotedAt < 1_000L) return
                dryNotedAt = now
                trail("sound ran dry: buffer $bufferSizeMs ms, last fed $elapsedSinceLastFeedMs ms ago")
            }

            override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
                trail("sound output error: ${audioSinkError.javaClass.simpleName}")
            }

            override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                trail("first frame shown")
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                dropped += droppedFrames
            }
        })
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                trail(if (isPlaying) "playing" else "not playing (asked to play ${player.playWhenReady}, held back ${player.playbackSuppressionReason})")
                if (isPlaying) keepPlayingNow()
                tell()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                trail("state " + when (playbackState) {
                    Player.STATE_IDLE -> "idle"
                    Player.STATE_BUFFERING -> "buffering"
                    Player.STATE_READY -> "ready"
                    else -> "ended"
                })
                if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) forgetPlayingNow()
                tell()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = awake()
            override fun onTracksChanged(tracks: Tracks) {
                pickWanted(tracks)
                subtitlesForAudio(tracks)
                val read = chaptersOf(tracks)
                chapterTitles = read.map { it.second }
                chapterStarts = read.map { it.first }
            }
            override fun onCues(cueGroup: CueGroup) {
                subtitleView?.setCues(cueGroup.cues)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                aspect = if (videoSize.width > 0 && videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 0f
                frame?.setAspectRatio(aspect)
            }
            override fun onPlayerError(error: PlaybackException) {
                trail("error: ${error.errorCodeName}")
                if (soundOutFailed(error)) return
                val unreachable = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                listener?.failed(words(error), unreachable)
            }
        })
    }

    /**
     * Tunnelled playback found stuck in this run of Prism TV: the rest of the run plays without it. In tunnelled mode
     * the AM9 Pro's firmware (Amlogic) passed the player's pause to the box's clock but dropped the resume (his log, 23
     * Dec 2026: 400 pauses sent, 399 resumes dropped), so after the first stall or seek the picture stayed on one frame,
     * the sound ran on, and the buffer filled with video that was never shown.
     */
    private var tunnelStuck = false

    /** The frames shown when [watchTunnel] last saw them move, and when (elapsed ms). */
    private var shownFrames = -1
    private var shownAt = 0L

    /**
     * The position when [watchSound] last looked, how long it has stood still while playing (ms), and when it last
     * looked (elapsed ms).
     */
    private var heardPosition = -1L
    private var silentFor = 0L
    private var heardAt = 0L

    private val tunnelWatch = object : Runnable {
        override fun run() {
            watchSound()
            watchTunnel()
            copyHandler.postDelayed(this, TUNNEL_CHECK_MS)
        }
    }

    /** The sound format of the video playing (Media3's name), as it reached the sound renderer; null before. */
    private var soundIn: String? = null

    /**
     * Sound sent as it is whose output the box wouldn't open, or that died while playing (a write refused, Android's
     * "dead object" after the output was taken away): the box decodes it and the video starts again from the same
     * place, instead of failing over to the second player. On the AM9 Pro (24 Dec 2026) Nuvio, stopped with a media
     * key, kept the box's DTS-HD output; Prism TV's Dolby Digital Plus output was refused five times, mpv's sound failed
     * too, and the loading page said "Starting…" for ever.
     */
    private fun soundOutFailed(error: PlaybackException): Boolean {
        if (error.errorCode != PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED &&
            error.errorCode != PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        ) {
            return false
        }
        val mime = soundIn ?: return false
        if (audioDecoder.isNotEmpty() || mime !in AS_IS_SOUND || mime in soundStuck) return false
        val how = if (error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED) "stopped taking" else "didn't open for"
        Log.i("PrismTV", "the box's sound output $how $mime sent as it is (another app may be holding it): the box decodes it instead")
        soundStuck = soundStuck + mime
        playAgain()
        return true
    }

    /** The sound now going out as it is (Dolby or DTS sent to the TV or amplifier), or null. */
    private fun soundAsIs(p: ExoPlayer): String? {
        val mime = p.audioFormat?.sampleMimeType ?: return null
        return mime.takeIf { audioDecoder.isEmpty() && it in AS_IS_SOUND }
    }

    /**
     * Once a second while a video is open: sound sent as it is whose clock hasn't moved for [SOUND_STUCK_MS] of
     * playing (the player ready, its buffer full enough) didn't start. A safety net: with [SoundBuffers] the sound
     * starts within a second of the player being ready. Its format is decoded by the box for the rest of the run, and
     * the video starts again from the same place. Time spent buffering doesn't count, and doesn't start the count
     * again either: the box's output restarting over and over, or the player going between ready and buffering,
     * can't hide a clock that stands still.
     */
    private fun watchSound() {
        val p = player
        val s = p.playbackState
        val now = android.os.SystemClock.elapsedRealtime()
        val since = (now - heardAt).coerceIn(0L, 2 * TUNNEL_CHECK_MS)
        heardAt = now
        val mime = soundAsIs(p)
        val at = p.currentPosition
        val wanted = p.playWhenReady && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (s == Player.STATE_READY || s == Player.STATE_BUFFERING)
        // moved: a quarter of the time gone by at least (a clock that creeps a few ms, as the AM9 Pro's did, stands
        // still), or a seek
        val last = heardPosition
        heardPosition = at
        val moved = last < 0 || at < last || at - last >= since / 4
        if (mime == null || mime in soundStuck || !wanted || moved) {
            silentFor = 0L
            return
        }
        if (s == Player.STATE_READY) silentFor += since
        if (silentFor < SOUND_STUCK_MS) return
        Log.i("PrismTV", "sound sent as it is did not start ($mime, still at ${at / 1000} s for ${silentFor / 1000} s of playing): the box decodes it instead")
        heardPosition = -1L
        silentFor = 0L
        soundStuck = soundStuck + mime
        playAgain()
    }

    /** The video made again from where it is (a player made with the sound formats of [soundStuck] decoded). */
    private fun playAgain() {
        val item = player.currentMediaItem ?: return
        val at = player.currentPosition
        trail("player made again at ${at / 1000} s")
        madeWith = emptyList()
        setup(current)
        decoder = ""
        audioDecoder = ""
        shownFrames = -1
        player.setMediaItem(item, at)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * Once a second while a video is open: with tunnelled playback asked for, a picture that hasn't moved for
     * [TUNNEL_STUCK_MS] while the player is playing (the sound runs) or waiting with loading stopped (the buffer is
     * full of video that isn't being shown) is stuck: the video goes on without tunnelling from the same place. A
     * player waiting on the network (still loading) is left alone.
     */
    private fun watchTunnel() {
        val p = player
        val s = p.playbackState
        val now = android.os.SystemClock.elapsedRealtime()
        val counters = p.videoDecoderCounters
        counters?.ensureUpdated()
        val frames = counters?.renderedOutputBufferCount ?: -1
        val watching = current.tunnelling && !tunnelStuck && p.playWhenReady &&
            p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (s == Player.STATE_READY || s == Player.STATE_BUFFERING)
        if (!watching || frames <= 0 || frames != shownFrames) {
            shownFrames = frames
            shownAt = now
            return
        }
        if (now - shownAt < TUNNEL_STUCK_MS || (s == Player.STATE_BUFFERING && p.isLoading)) return
        tunnelStuck = true
        shownFrames = -1
        val mime = soundAsIs(p)
        if ((mime != null && mime !in soundStuck) || current.soundGuard) {
            // the same video without tunnelling but with its sound still sent as it is took the AM9 Pro down whole
            // (23 Dec 2026): its sound is decoded by the box from here (with the Amlogic sound guard, Dolby made from
            // surround sound too: the player is made again without tunnelling, asIsHeld)
            Log.i("PrismTV", "tunnelled playback stuck (the picture stopped after $frames frames while playing): the video goes on without it, its sound (${mime ?: "decoded"}) decoded by the box")
            if (mime != null) soundStuck = soundStuck + mime
            playAgain()
            return
        }
        Log.i("PrismTV", "tunnelled playback stuck (the picture stopped after $frames frames while playing): the video goes on without it")
        val at = p.currentPosition
        tracks.setParameters(tracks.buildUponParameters().setTunnelingEnabled(false))
        p.seekTo(at)
    }

    private fun tell() {
        val s = player.playbackState
        listener?.state(player.isPlaying, s == Player.STATE_BUFFERING, s == Player.STATE_ENDED)
        awake()
    }

    /**
     * While a film plays (or is buffering to play) the screen stays on: no screensaver and no sleep over it (Trung,
     * 13 Dec 2026: it went to the screensaver a few minutes into a film). Paused or ended, the box's own timers run
     * again, as Kodi's screensaver does over a paused film. The same rule as Media3's PlayerView.
     */
    private fun awake() {
        val s = player.playbackState
        surface?.keepScreenOn = player.playWhenReady && s != Player.STATE_IDLE && s != Player.STATE_ENDED
    }

    /** The surface the video is drawn on (a SurfaceView: HDR and Dolby Vision need one), or none. */
    fun attach(view: SurfaceView?) {
        surface?.keepScreenOn = false
        surface = view
        if (view == null) player.clearVideoSurface() else player.setVideoSurfaceView(view)
        awake()
    }

    /**
     * The video as the player screen shows it: black all round, the picture in the middle at the film's own shape (a
     * scope film keeps its bars; nothing is stretched), the subtitles at the foot of the picture, as Kodi's "bottom of
     * the video".
     */
    override fun videoView(context: Context, behind: Boolean): View {
        // True black bars (Settings › Playback): the bars left undrawn while full screen, so the screen's own black shows
        val outer = FrameLayout(context).apply { setBackgroundColor(if (!behind && current.trueBlack) Color.TRANSPARENT else Color.BLACK) }
        if (!behind) fullIn = outer
        // [behind]: behind the pages while browsing, grown to fill the screen with no bars and no subtitles (the skin's
        // videowindow on Home)
        val box = AspectRatioFrameLayout(context).apply {
            setResizeMode(if (behind) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT)
        }
        val view = SurfaceView(context)
        val subs = SubtitleView(context).apply { if (behind) visibility = View.GONE }
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        box.addView(view, FrameLayout.LayoutParams(fill, fill))
        box.addView(subs, FrameLayout.LayoutParams(fill, fill))
        if (!behind) {
            fullBox = box
            putAss(box)
        }
        outer.addView(box, FrameLayout.LayoutParams(fill, fill, Gravity.CENTER))
        frame = box
        subtitleView = subs
        shownIn = outer
        if (aspect > 0f) box.setAspectRatio(aspect)
        style(subs, current.subtitleStyle)
        attach(view)
        return outer
    }

    /** The two pictures [copyPicture] writes into in turn (one may still be on the screen while the other is written). */
    private val copies = arrayOfNulls<android.graphics.Bitmap>(2)
    private var copyNext = 0
    private val copyHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /**
     * The thread a picture copy waits on. Before Android 14 [android.view.PixelCopy] holds the thread that asks until
     * the copy is made, and the graphics chip first waits for the video's last frame to be let go of: up to half a
     * second where the box keeps it (Android's own limit). Asked on the main thread, that wait froze the whole screen:
     * on the AM9 Pro (24 Dec 2026) the paused screen came up 0.7 to 1.2 s after the key.
     */
    private val readMade = lazy { android.os.Handler(android.os.HandlerThread("prism-copy").apply { start() }.looper) }
    private val readHandler by readMade

    /**
     * A small copy of the picture on the screen now, [width] px wide at the surface's shape, and where the surface
     * stands in the window (px), for the glass of the player's panels (his ask, 16 Dec 2026: the long-press menu's
     * glass over the video too). Android copies the surface's last picture on its graphics chip
     * ([android.view.PixelCopy]); null where it gives none: tunnelled playback and some hardware video paths hand the
     * picture to the screen without the app ever seeing it, a protected film, no picture yet.
     */
    override fun copyPicture(width: Int, done: (android.graphics.Bitmap?, android.graphics.Rect?) -> Unit) {
        val view = surface
        if (view == null || !view.holder.surface.isValid || view.width <= 0 || view.height <= 0 || width <= 0) {
            done(null, null)
            return
        }
        val height = (width.toLong() * view.height / view.width).toInt().coerceIn(1, width * 4)
        val k = copyNext
        copyNext = 1 - k
        val bitmap = copies[k]?.takeIf { it.width == width && it.height == height && !it.isRecycled }
            ?: android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888).also { copies[k] = it }
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        val at = android.graphics.Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
        val target = view.holder.surface
        val asked = android.os.SystemClock.elapsedRealtime()
        readHandler.post {
            try {
                // the surface's own copy (what PixelCopy does for a SurfaceView), off the main thread
                android.view.PixelCopy.request(target, bitmap, { result ->
                    // on Amlogic boxes, where it is asked once a pause: how it went (a few lines a film)
                    if (AMLOGIC) {
                        val took = android.os.SystemClock.elapsedRealtime() - asked
                        trail(if (result == android.view.PixelCopy.SUCCESS) "picture copy for the glass made in $took ms" else "no picture copy for the glass (Android's code $result) after $took ms")
                    }
                    done(if (result == android.view.PixelCopy.SUCCESS) bitmap else null, at)
                }, readHandler)
            } catch (e: Exception) {
                done(null, null)
            }
        }
    }

    /** The full-screen view [videoView] made last, whose bars True black bars leaves undrawn. */
    private var fullIn: View? = null

    /** The full-screen view's picture frame, where libass's subtitles are laid over the video. */
    private var fullBox: FrameLayout? = null

    /** libass's subtitles over [box] for the player now (one made with a player made again replaces the last). */
    private fun putAss(box: FrameLayout) {
        (0 until box.childCount).map { box.getChildAt(it) }.filterIsInstance<AssOverlay>().forEach { box.removeView(it) }
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        box.addView(AssOverlay(box.context, ass), FrameLayout.LayoutParams(fill, fill))
    }

    /** The view [videoView] made last: the one the video is drawn in now. */
    private var shownIn: View? = null

    /**
     * [view] (one [videoView] made) went: the surface and the subtitles let go, unless the video has moved on to a newer
     * view already (full screen and behind the pages swap views; the new one is made before the old one goes).
     */
    override fun detachVideo(view: View?) {
        if (view != null && view !== shownIn) return
        attach(null)
        subtitleView = null
        frame = null
        shownIn = null
    }

    /** Settings › Playback › Subtitle style on the subtitles drawn. */
    private fun style(v: SubtitleView, st: SubtitleStyle) {
        val edge = when (st.edge) {
            SubtitleStyle.Edge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            SubtitleStyle.Edge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            SubtitleStyle.Edge.RAISED -> CaptionStyleCompat.EDGE_TYPE_RAISED
            SubtitleStyle.Edge.SUNKEN -> CaptionStyleCompat.EDGE_TYPE_DEPRESSED
            SubtitleStyle.Edge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
        }
        val face = Typeface.create(Typeface.SANS_SERIF, if (st.bold) Typeface.BOLD else Typeface.NORMAL)
        v.setStyle(CaptionStyleCompat(st.colour, st.background.argb, Color.TRANSPARENT, edge, Color.BLACK, face))
        v.setFractionalTextSize(st.size)
        v.setBottomPaddingFraction(st.bottom)
        v.setApplyEmbeddedStyles(st.ownStyles)
        v.setApplyEmbeddedFontSizes(st.ownStyles)
    }

    /** The video's rate and its largest size (an adaptive stream starts small), told once a video. */
    private fun tellShape(format: Format) {
        if (shapeTold) return
        shapeTold = true
        val sizes = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } } + format
        val big = sizes.maxByOrNull { it.width.coerceAtLeast(0).toLong() * it.height.coerceAtLeast(0) } ?: format
        // Media3 leaves a Matroska film's rate unset: read from the file's own header as it went by (MatroskaRate)
        val headFps = if (format.frameRate > 0f) null else player.currentMediaItem?.localConfiguration?.uri?.toString()?.let { ParallelDataSource.headRate(it) }
        if (headFps != null) trail("video rate from the file's header: $headFps fps")
        val shape = Engine.Shape(format.frameRate.takeIf { it > 0f } ?: headFps, big.width.coerceAtLeast(0), big.height.coerceAtLeast(0))
        if (AMLOGIC && dolbyVision(format)) {
            // the AM9 Pro (preview 327, 24 Dec 2026): after Prism TV's own switch to 23.976 Hz the box sent Dolby Vision
            // as 4:2:2 12-bit, not the 4:4:4 8-bit its Standard mode and the TV want, and the TV showed black (the TV
            // said Dolby Vision). Once it plays the TV's mode is left to the box; Match frame rate asks only before the
            // film opens, from its header, while no Dolby Vision decoder exists yet (PlayerModel's preflight).
            trail("TV mode left to the box (Dolby Vision on an Amlogic box)")
            return
        }
        listener?.videoShape(shape)
        if (shape.fps == null) {
            // the file doesn't say its rate: read from the frames' times once about four seconds have shown
            trail("video rate not in the file: reading it from the first frames")
            rateFor = shape
            rateSeen = 0
            player.setVideoFrameMetadataListener(rateClock)
        }
    }

    override fun probeShape(url: String, headers: Map<String, String>): Engine.Shape? {
        if (!url.startsWith("http")) return null
        val started = android.os.SystemClock.elapsedRealtime()
        val r = ParallelDataSource.probe(url, headers, AGENT)
        val took = android.os.SystemClock.elapsedRealtime() - started
        trail(if (r != null) "header read before the player: ${r.fps} fps, ${r.width}x${r.height}, ${r.durationMs / 1000} s long (in $took ms)" else "header read before the player: no rate (after $took ms)")
        probed = if (r != null && r.durationMs > 0) url to r.durationMs else null
        return r?.let { Engine.Shape(it.fps, it.width, it.height) }
    }

    /** The link [probeShape] last read a length for, and that length (ms). */
    @Volatile private var probed: Pair<String, Long>? = null

    override fun probedLengthMs(url: String): Long = probed?.takeIf { it.first == url }?.second ?: 0L

    override fun fileName(url: String): String = ParallelDataSource.fileName(url)

    /** The label of the subtitle just added from an add-on: chosen once the player lists it. */
    private var wanted: String? = null

    override fun addSubtitleNow(sub: Engine.OutsideSubtitle): Boolean {
        val item = player.currentMediaItem ?: return false
        val had = item.localConfiguration?.subtitleConfigurations.orEmpty()
        val uri = if (sub.text != null) saved(100 + had.size, sub) ?: return false else Uri.parse(sub.url)
        val config = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(if (sub.text != null) mimeOfKind(sub.kind) else subtitleMime(sub.url))
            .setLanguage(sub.language.ifEmpty { null })
            .setLabel(sub.label)
            .build()
        subtitleLinks = subtitleLinks + sub.url
        wanted = sub.label
        // the video opens again where it was (Media3 takes subtitles from outside as the item is prepared)
        val at = player.currentPosition
        val going = player.playWhenReady
        player.setMediaItem(item.buildUpon().setSubtitleConfigurations(had + config).build(), at)
        player.prepare()
        player.playWhenReady = going
        return true
    }

    /** The subtitle just added, chosen as soon as the player lists it (its label is its add-on's name). */
    private fun pickWanted(tracks: Tracks) {
        val label = wanted ?: return
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until g.length) {
                if (g.getTrackFormat(i).label != label || !g.isTrackSupported(i)) continue
                wanted = null
                subtitlesChecked = true
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
                return
            }
        }
    }

    override fun addSubtitles(list: List<Engine.OutsideSubtitle>) {
        outside = list
    }

    private fun mimeOfKind(kind: String) = when (kind) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    /** A downloaded subtitle in the app's cache (the last video's go first), as a file address. */
    private fun saved(i: Int, o: Engine.OutsideSubtitle): Uri? = runCatching {
        val dir = java.io.File(context.cacheDir, "subtitles").apply { mkdirs() }
        if (i == 0) dir.listFiles()?.forEach { it.delete() }
        val f = java.io.File(dir, "add-on-$i.${o.kind}")
        f.writeText(o.text.orEmpty(), Charsets.UTF_8)
        Uri.fromFile(f)
    }.getOrNull()

    /** An add-on subtitle's kind, by its address (most are SRT, and their addresses often name none). */
    private fun subtitleMime(url: String): String {
        val path = Uri.parse(url).path.orEmpty().lowercase()
        return when {
            path.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            path.endsWith(".ttml") || path.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    override fun setup(s: PlayerSetup) {
        current = s
        fullIn?.setBackgroundColor(if (s.trueBlack) Color.TRANSPARENT else Color.BLACK)
        if (keyOf(s) != madeWith) {
            // the sound and buffer settings are fixed when the player is made: made again, on the same surface. The old
            // one is let go of as Nuvio lets go: stopped, off the surface, then released, its decoders given up to
            // RELEASE_MS (Media3's own wait is 0.5 s), so the new decoder isn't made while the old one still holds the box's
            // video hardware
            val oldAss = ass
            player.stop()
            player.clearVideoSurface()
            player.release()
            player = make(s)
            madeWith = keyOf(s)
            surface?.let { player.setVideoSurfaceView(it) }
            fullBox?.let(::putAss)
            oldAss.release()
        }
        subtitleView?.let { style(it, s.subtitleStyle) }
        tracks.setParameters(tracks.buildUponParameters().setTunnelingEnabled(s.tunnelling && !tunnelStuck))
        player.skipSilenceEnabled = s.skipSilence
        val p = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredAudioLanguages(*s.audioLanguages.toTypedArray())
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, s.subtitles == "off")
        if (s.subtitles == "always") {
            // subtitles in your languages; a track marked as the film's default counts too
            p.setPreferredTextLanguages(*s.myLanguages.toTypedArray()).setIgnoredTextSelectionFlags(0)
        } else {
            // forced subtitles only (the parts spoken in another language); Auto adds yours once the audio is known
            p.setPreferredTextLanguages().setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        }
        player.trackSelectionParameters = p.build()
    }

    /**
     * Subtitles › Auto: when the audio playing isn't in one of your languages, subtitles in your language come on
     * (looked at once a video, when its tracks are first known).
     */
    private fun subtitlesForAudio(t: Tracks) {
        if (current.subtitles != "auto" || subtitlesChecked) return
        val audio = t.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        subtitlesChecked = true
        val lang = (0 until audio.length).firstOrNull { audio.isTrackSelected(it) }?.let { audio.getTrackFormat(it).language }
            ?.substringBefore('-')?.lowercase()
        // (Kodi 0.99.146) audio tagged with no language of its own ("und", "mul", "zxx"...) is no foreign language
        if (com.prismtv.core.sources.Languages.noLanguage(lang) || lang in current.myLanguages) return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguages(*current.myLanguages.toTypedArray())
            .build()
    }

    /** Dolby Vision's profile (5, 7, 8...), or null when the video is not Dolby Vision. */
    private fun dvProfile(f: Format?): Int? {
        if (f?.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return null
        return f.codecs?.split('.')?.getOrNull(1)?.toIntOrNull()
    }

    /** Dolby Vision decoded as Dolby Vision (true), as its HDR10 base layer (false), or not known yet (null). */
    private fun dvDecoded(): Boolean? = if (decoder.isEmpty()) null else decoder in dolbyDecoders

    /**
     * One line in the log for a Dolby Vision video: what it is, what Android says of the TV and the box, the decoder it
     * went to and, when that is the picture underneath, why (his masked log answers "why did it play as HDR10?").
     */
    private fun tellDolbyVision() {
        val f = videoFormat ?: return
        if (f.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || decoder.isEmpty()) return
        val line = DvDecoders.logLine(f.codecs, current.dvMode, current.dvCaps, decoder, dvDecoded() == true, dvProfile(f))
        Log.i("PrismTV", if (converted == Converted.NONE) line else "$line · converted: ${converted.name.lowercase()}")
    }

    /**
     * Profile 5 on a decoder that is not Dolby Vision's: played again on the box's Dolby Vision decoder when it has
     * one, else stopped before its wrong colours show.
     */
    private fun checkDolbyVision() {
        if ((dvProfile(videoFormat) != 5 && converted != Converted.PROFILE_5) || dvDecoded() != false) return
        val item = player.currentMediaItem
        if (dolbyDecoders.isNotEmpty() && !dolbyOnly && item != null) {
            dolbyOnly = true
            val at = player.currentPosition
            decoder = ""
            player.setMediaItem(item, at)
            player.prepare()
            return
        }
        player.stop()
        listener?.failed("This box has no Dolby Vision decoder for profile 5, so its colours would be wrong. Choose another source (HDR10, or Dolby Vision from a Blu-ray).")
    }

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
        trail("open at ${startMs / 1000} s (tunnelled asked ${current.tunnelling && !tunnelStuck}, sound guard ${current.soundGuard})")
        asleep = false
        videoFormat = null
        decoder = ""
        dolbyOnly = false
        converted = Converted.NONE
        toneMapped = false
        subtitlesChecked = false
        lent = null
        audioDecoder = ""
        soundIn = null
        dropped = 0
        shapeTold = false
        stopRateReading()
        aspect = 0f
        chapterStarts = emptyList()
        chapterTitles = emptyList()
        subtitleView?.setCues(emptyList())
        wanted = null
        streamHeaders = headers
        subtitleLinks = outside.map { it.url }.toSet()
        val subs = outside.mapIndexedNotNull { i, o ->
            // downloaded already (an add-on's, checked to be a subtitle): read from a file, so a slow or broken
            // subtitle server can't hold up or stop the video
            val uri = if (o.text != null) saved(i, o) ?: return@mapIndexedNotNull null else Uri.parse(o.url)
            MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(if (o.text != null) mimeOfKind(o.kind) else subtitleMime(o.url))
                .setLanguage(o.language.ifEmpty { null })
                .setLabel(o.label)
                .build()
        }
        outside = emptyList()
        val item = MediaItem.Builder().setUri(url).setSubtitleConfigurations(subs).build()
        player.setMediaItem(item, startMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = true
        shownFrames = -1
        heardPosition = -1L
        silentFor = 0L
        copyHandler.removeCallbacks(tunnelWatch)
        copyHandler.postDelayed(tunnelWatch, TUNNEL_CHECK_MS)
    }

    override fun play() {
        trail("play asked")
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        freshSoundAfterPause()
        player.play()
    }

    override fun pause() {
        trail("pause asked")
        pausedAt = android.os.SystemClock.elapsedRealtime()
        player.pause()
    }

    /** When the video was last paused (elapsed ms); 0 while it plays. */
    private var pausedAt = 0L

    /**
     * On an Amlogic box with the sound guard off (a try): sound sent as it is gets a new output when the video goes on
     * after a pause, instead of the paused one being resumed. On the AM9 Pro (24 Dec 2026) the box's sound driver resumed
     * a paused Dolby Digital Plus output by itself 3 ms after the pause, as data reached it, then refused Android's
     * resume ("isn't in standby or paused state"); the whole box went down half a second later. A seek to where the
     * video is lets Media3 close the paused output and open another (the picture waits for a moment), so nothing asks
     * the driver to resume.
     */
    private fun freshSoundAfterPause() {
        val since = pausedAt
        pausedAt = 0L
        if (since == 0L || !AMLOGIC || current.soundGuard || player.playWhenReady) return
        // Surround AAC for soundbars' Dolby goes out the same way as sound sent as it is
        val mime = soundAsIs(player) ?: soundConverted.takeIf { it.isNotEmpty() }?.let { "Dolby made from surround sound" } ?: return
        if (current.tunnelling && !tunnelStuck) return
        Log.i("PrismTV", "going on after a pause with $mime sent as it is on an Amlogic box: a new sound output, not the paused one resumed")
        trail("new sound output after the pause ($mime)")
        player.seekTo(player.currentPosition)
    }

    override fun seekTo(ms: Long) {
        trail("seek asked to ${ms.coerceAtLeast(0) / 1000} s")
        player.seekTo(ms.coerceAtLeast(0))
    }

    override fun stop() {
        trail("stop")
        asleep = false
        copyHandler.removeCallbacks(tunnelWatch)
        forgetPlayingNow()
        player.stop()
        player.clearMediaItems()
    }

    /** Asleep ([sleep]): stopped, with the video, its place and its tracks kept for [wake]. */
    private var asleep = false

    override fun sleep(): Boolean {
        val s = player.playbackState
        if (player.currentMediaItem == null || s == Player.STATE_IDLE || s == Player.STATE_ENDED) return false
        player.playWhenReady = false
        trail("decoders and sound output let go (asleep)")
        // Media3: stop() lets go of the decoders and the buffer, and keeps the playlist, the place and the track choices
        player.stop()
        asleep = true
        // the sound output made on waking is a new one: nothing paused to replace
        pausedAt = 0L
        return true
    }

    override fun wake() {
        if (!asleep) return
        asleep = false
        trail("awake: decoders and sound output made again")
        player.prepare()
    }

    override val positionMs: Long get() = player.currentPosition
    override val durationMs: Long get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    override val bufferedMs: Long get() = player.bufferedPosition

    override val about: String
        get() = listOfNotNull(video(player.videoFormat), audio(player.audioFormat)).joinToString(" · ")

    /** The chapters' starts (Media3 1.11 puts Matroska's and MP4's in each track's metadata), read as tracks change. */
    @Volatile private var chapterStarts: List<Long> = emptyList()
    @Volatile private var chapterTitles: List<String> = emptyList()

    override val chapters: List<Long> get() = chapterStarts
    override val chapterNames: List<String> get() = chapterTitles

    /**
     * Every track's chapters, once each, in order, with their names (the first track's that has one; "" for none);
     * hidden ones left out (not for a list of chapters, says Media3).
     */
    private fun chaptersOf(tracks: Tracks): List<Pair<Long, String>> {
        val found = sortedMapOf<Long, String>()
        for (g in tracks.groups) for (i in 0 until g.length) {
            val m = g.getTrackFormat(i).metadata ?: continue
            for (k in 0 until m.length()) {
                val e = m.get(k)
                if (e is Chapter && !e.isHidden && e.startTimeMs != C.TIME_UNSET && e.startTimeMs >= 0) {
                    val name = e.title?.value.orEmpty().trim()
                    if (found[e.startTimeMs].isNullOrEmpty()) found[e.startTimeMs] = name
                }
            }
        }
        return found.map { it.key to it.value }
    }

    override fun release() {
        trail("player released")
        copyHandler.removeCallbacks(tunnelWatch)
        forgetPlayingNow()
        player.release()
        ass.release()
        // its thread goes with the player (one was left behind each time the page was made again)
        if (readMade.isInitialized()) readHandler.looper.quitSafely()
    }

    /** The video's tracks of one kind that the box can play, each with an id ("group:track") for choosing it. */
    private fun refs(type: Int): List<Triple<String, Tracks.Group, Int>> =
        player.currentTracks.groups.withIndex().filter { it.value.type == type }.flatMap { (gi, g) ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { Triple("$gi:$it", g, it) }
        }

    override val audioTracks: List<Engine.Track>
        get() = refs(C.TRACK_TYPE_AUDIO).map { (id, g, i) -> Engine.Track(id, trackName(g.getTrackFormat(i), sound = true), g.isTrackSelected(i), g.getTrackFormat(i).language.orEmpty()) }

    override val subtitleTracks: List<Engine.Track>
        get() = refs(C.TRACK_TYPE_TEXT).map { (id, g, i) ->
            val f = g.getTrackFormat(i)
            Engine.Track(
                id, trackName(f, sound = false), g.isTrackSelected(i), f.language.orEmpty(),
                forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0, described = f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0,
            )
        }

    override fun chooseAudio(id: String) {
        val (_, g, i) = refs(C.TRACK_TYPE_AUDIO).firstOrNull { it.first == id } ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            .build()
    }

    /** What chose the subtitles before [lendSubtitles]; null: nothing lent. */
    private var lent: TrackSelectionParameters? = null

    override fun lendSubtitles(id: String): Boolean {
        val (_, g, i) = refs(C.TRACK_TYPE_TEXT).firstOrNull { it.first == id } ?: return false
        if (lent == null) lent = player.trackSelectionParameters
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            .build()
        return true
    }

    override fun takeBackSubtitles() {
        val was = lent ?: return
        lent = null
        // the subtitles' part alone: a sound track chosen meanwhile stays
        val b = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, C.TRACK_TYPE_TEXT in was.disabledTrackTypes)
        was.overrides.values.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { b.addOverride(it) }
        player.trackSelectionParameters = b.build()
    }

    override fun chooseSubtitles(id: String?) {
        lent = null
        val b = player.trackSelectionParameters.buildUpon()
        if (id == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val (_, g, i) = refs(C.TRACK_TYPE_TEXT).firstOrNull { it.first == id } ?: return
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
        }
        // a choice made here stays: Subtitles › Auto leaves it alone
        subtitlesChecked = true
        player.trackSelectionParameters = b.build()
    }

    /** "English · DD+ Atmos 5.1", "French · Forced", "English · SDH". */
    private fun trackName(f: Format, sound: Boolean): String {
        val code = f.language?.takeIf { it.isNotEmpty() && it != "und" }
        val lang = code?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.UK).ifEmpty { it } }
        val parts = mutableListOf(lang ?: "Unknown language")
        f.label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(lang, ignoreCase = true) }?.let { parts += it }
        if (sound) {
            audio(f)?.let { parts += it }
        } else {
            if (f.selectionFlags and C.SELECTION_FLAG_FORCED != 0) parts += "Forced"
            if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0) parts += "SDH"
        }
        return parts.joinToString(" · ")
    }

    override val details: List<Pair<String, String>>
        get() {
            val out = mutableListOf<Pair<String, String>>()
            val v = player.videoFormat
            video(v)?.let { out += "Video" to it }
            v?.frameRate?.takeIf { it > 0 }?.let { out += "Frame rate" to String.format(Locale.ROOT, "%.3f", it).trimEnd('0').trimEnd('.') + " fps" }
            v?.let { listOf(it.bitrate, it.peakBitrate, it.averageBitrate).firstOrNull { b -> b > 0 } }?.let { out += "Bit rate" to "${(it + 500_000) / 1_000_000} Mb/s" }
            if (decoder.isNotEmpty()) out += "Video decoder" to decoder
            player.audioFormat?.let { f ->
                val how = when {
                    f.sampleMimeType == MimeTypes.AUDIO_RAW -> ""
                    audioDecoder.isEmpty() -> " · sent as it is"
                    audioDecoder.startsWith(FfAudioDecoder.NAME) -> " · decoded by Prism TV"
                    else -> " · decoded on the box"
                }
                audio(f)?.let { out += "Audio" to it + how }
                if (soundConverted.isNotEmpty()) out += "Sound out" to soundConverted
            }
            subtitleKind()?.let { out += "Subtitles" to it }
            out += "Loaded ahead" to "${(player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000} s"
            // Settings › Playback › Network: how the film is loading
            val ways = ParallelDataSource.lastWay
            if (ways > 0) {
                out += "Loading" to listOfNotNull(
                    if (ways > 1) "$ways connections" else if (ParallelDataSource.lastSlow) "One connection (the server is slow to answer)" else "One connection",
                    if (cached != null && current.network.cacheNow) "kept in the disk cache" else null,
                ).joinToString(" · ")
            }
            out += "Dropped frames" to dropped.toString()
            return out
        }

    /** The subtitles shown, when they are ASS/SSA: drawn by libass, or read as plain lines in your style. */
    private fun subtitleKind(): String? {
        val g = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected } ?: return null
        val f = (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } ?: return null
        if (f.sampleMimeType != MimeTypes.TEXT_SSA && f.codecs != MimeTypes.TEXT_SSA) return null
        return if (ass.track != null) "ASS, drawn as the file makes them (libass)" else "ASS, in your subtitle style"
    }

    private fun video(f: Format?): String? {
        f ?: return null
        val dv = dvProfile(f)
        val codec = when {
            f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> {
                // the codec of the picture underneath first (Trung, 25 Dec 2026: "Stream info doesn't tell what codec
                // it is ... Like AV1"), then the profile with its kind of picture (8.1, 8.4, 10.1)
                val transfer = f.colorInfo?.colorTransfer
                val picture = when (transfer) {
                    C.COLOR_TRANSFER_ST2084 -> DvDecoders.Picture.HDR10.takeUnless { dv == 10 && f.colorInfo?.colorRange == C.COLOR_RANGE_FULL }
                    C.COLOR_TRANSFER_HLG -> DvDecoders.Picture.HLG
                    C.COLOR_TRANSFER_SDR -> DvDecoders.Picture.SDR
                    else -> null
                }
                val base = DvDecoders.baseName(f.codecs)?.let { "$it · " }.orEmpty()
                val name = base + "Dolby Vision" + when {
                    converted == Converted.PROFILE_7 -> " profile 7, played as 8.1"
                    converted == Converted.HDR10_PLUS -> if (current.dvFromHdr10) " 8.1, made from HDR10" else " 8.1, made from HDR10+"
                    converted == Converted.PROFILE_5 -> " profile 5, played as 8.1"
                    dv != null -> " profile " + DvDecoders.profileName(dv, picture)
                    else -> ""
                }
                when {
                    converted == Converted.DV_AS_HDR10_PLUS -> "$name, played as HDR10+ made from it"
                    dvDecoded() == false -> {
                        val picture = if (f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG) "HLG" else "HDR10"
                        "$name, played as $picture (" + DvDecoders.whyHdr10(dv, current.dvMode, current.dvCaps) + ")"
                    }
                    else -> name
                }
            }
            f.sampleMimeType == "video/hevc" -> "HEVC"
            f.sampleMimeType == "video/avc" -> "AVC"
            f.sampleMimeType == "video/av01" -> "AV1"
            f.sampleMimeType == "video/x-vnd.on2.vp9" -> "VP9"
            else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
        }
        val hdr = when (f.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "HDR10"
            C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }?.let { if (toneMapped) "$it, made SDR by Prism TV" else it }
        val size = if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else null
        return listOfNotNull(size, codec, hdr.takeIf { codec?.contains("Dolby Vision") != true }).joinToString(" · ").ifEmpty { null }
    }

    private fun audio(f: Format?): String? {
        f ?: return null
        val codec = when (f.sampleMimeType) {
            "audio/eac3-joc" -> "DD+ Atmos"
            "audio/eac3" -> "DD+"
            "audio/ac3" -> "DD"
            "audio/true-hd" -> "TrueHD"
            "audio/vnd.dts" -> "DTS"
            "audio/vnd.dts.hd" -> "DTS-HD"
            "audio/mp4a-latm" -> "AAC"
            "audio/opus" -> "Opus"
            "audio/flac" -> "FLAC"
            else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
        }
        val ch = when (f.channelCount) {
            8 -> "7.1"
            6 -> "5.1"
            2 -> "2.0"
            1 -> "1.0"
            else -> null
        }
        return listOfNotNull(codec, ch).joinToString(" ").ifEmpty { null }
    }

    /** A failure in plain words (never the link). */
    private fun words(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The source refused to play (it may have expired). Try another source."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Couldn’t reach the source. Check the box’s network, or try another source."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "This box can’t play this source’s video or sound. Try another source."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
            "This source’s file can’t be read. Try another source."
        else -> "This source didn’t play (${e.errorCodeName}). Try another source."
    }
}
