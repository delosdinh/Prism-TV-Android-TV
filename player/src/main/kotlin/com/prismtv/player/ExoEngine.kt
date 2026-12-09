package com.prismtv.player

import android.content.Context
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.prismtv.core.play.Downmix
import com.prismtv.core.play.DvRoute
import com.prismtv.core.play.Engine
import com.prismtv.core.play.PlayerSetup
import java.util.Locale

/**
 * Prism TV's player on the box: Media3's ExoPlayer, with the box's own decoders. Dolby and DTS sound go to the
 * receiver or TV as they are when the HDMI end takes them (ExoPlayer's audio sink asks the box); a video's own frame
 * rate is asked of the TV when the switch is seamless. The stream's headers (an add-on's) go with every request.
 *
 * Dolby Vision: the box's Dolby Vision decoder plays it when it has one for the video's profile (and Media3 already
 * plays profile 8's HDR10 picture when the TV cannot show Dolby Vision). Where the box has no decoder for the
 * profile, profiles 7 (UHD Blu-ray remuxes) and 8 play their HDR10 base layer on the box's HEVC decoder, as Kodi does
 * on the Shield. Profile 5 has no HDR10 picture inside: it always goes to a Dolby Vision decoder; on a box with none
 * the colours would be wrong (green and purple), so it is refused in plain words.
 *
 * Settings › Playback ([PlayerSetup], read again for every video): Dolby Vision's way (the HDR10 picture first when the
 * TV says it can't show Dolby Vision, or when chosen), tunnelled playback, surround sound as it is or decoded on the
 * box, stereo sound, skip silence, the buffer, and the audio and subtitle languages. The sound and buffer settings
 * are fixed when Media3's player is made, so a change to them makes it again before the next video.
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(private val context: Context) : Engine {
    private val web = DefaultHttpDataSource.Factory()
        .setUserAgent("PrismTV-Android")
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
        .setAllowCrossProtocolRedirects(true)

    /**
     * Profile 5 found on the plain HEVC decoder of a box that has a Dolby Vision one: played again with the Dolby
     * Vision decoders only. (Media3 ranks decoders by the levels they list, and counts any Dolby Vision as HEVC Main 10
     * on an HEVC decoder, so a Dolby decoder that lists fewer levels can come second.)
     */
    @Volatile private var dolbyOnly = false

    /** The Playback settings in use, and the ones Media3's player was made with. */
    @Volatile private var current = PlayerSetup()
    private var madeWith: List<Any> = current.buildKey()

    /**
     * The box's decoders for Dolby Vision, then its HEVC ones (for the HDR10 base layer of profiles 7 and 8); the HEVC
     * ones first when the HDR10 picture is wanted (Settings › Playback › Dolby Vision, or Auto with a TV that says it
     * can't show Dolby Vision). Profile 5 then lands on HEVC and is moved to the Dolby Vision decoder (checkDolbyVision).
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

    private var player: ExoPlayer = make(current)

    /** The surface the video is drawn on, kept to give to a player made again. */
    private var surface: SurfaceView? = null

    /** Subtitles › Auto: whether this video's audio language has been looked at yet. */
    private var subtitlesChecked = false

    private fun make(s: PlayerSetup): ExoPlayer {
        val b = s.buffer
        val ahead = b.minAheadMs.coerceAtLeast(15_000)
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(ahead, b.maxAheadMs.coerceAtLeast(ahead), b.startMs.coerceIn(500, ahead), b.afterStallMs.coerceIn(500, ahead))
            .setBackBuffer(b.behindMs, true)
            .setTargetBufferBytes(if (b.bytes > 0) b.bytes else C.LENGTH_UNSET)
            .build()
        val renderers = Renderers(context, s).setEnableDecoderFallback(true).setMediaCodecSelector(selector)
        tracks = DefaultTrackSelector(context)
        return ExoPlayer.Builder(context, renderers)
            .setTrackSelector(tracks)
            .setLoadControl(load)
            .setMediaSourceFactory(DefaultMediaSourceFactory(web))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { listen(it) }
    }

    /**
     * Media3's renderers, with the sound settings: stereo sound mixes every channel count down to two; with surround
     * sound off (or stereo on), Dolby and DTS are never sent as they are, so the box's own decoders take them.
     */
    private class Renderers(context: Context, private val s: PlayerSetup) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
            val b = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            if (s.downmix) {
                val mix = ChannelMixingAudioProcessor()
                Downmix.counts.forEach { n -> mix.putChannelMixingMatrix(ChannelMixingMatrix(n, 2, Downmix.toStereo(n))) }
                b.setAudioProcessors(arrayOf(mix))
            }
            val sink = b.build()
            return if (s.passthrough) sink else PcmOnly(sink)
        }
    }

    /** A sound output that takes decoded sound only (no Dolby or DTS sent as it is). */
    private class PcmOnly(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun supportsFormat(format: Format): Boolean =
            format.sampleMimeType == MimeTypes.AUDIO_RAW && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (format.sampleMimeType == MimeTypes.AUDIO_RAW) super.getFormatSupport(format) else AudioSink.SINK_FORMAT_UNSUPPORTED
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
                videoFormat = format
                if (format.frameRate > 0) listener?.frameRate(format.frameRate)
                checkDolbyVision()
            }

            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                decoder = decoderName
                checkDolbyVision()
            }

            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                audioDecoder = decoderName
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                dropped += droppedFrames
            }
        })
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = tell()
            override fun onPlaybackStateChanged(playbackState: Int) = tell()
            override fun onTracksChanged(tracks: Tracks) = subtitlesForAudio(tracks)
            override fun onPlayerError(error: PlaybackException) {
                val unreachable = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                listener?.failed(words(error), unreachable)
            }
        })
    }

    private fun tell() {
        val s = player.playbackState
        listener?.state(player.isPlaying, s == Player.STATE_BUFFERING, s == Player.STATE_ENDED)
    }

    /** The surface the video is drawn on (a SurfaceView: HDR and Dolby Vision need one), or none. */
    fun attach(view: SurfaceView?) {
        surface = view
        if (view == null) player.clearVideoSurface() else player.setVideoSurfaceView(view)
    }

    override fun setup(s: PlayerSetup) {
        current = s
        if (s.buildKey() != madeWith) {
            // the sound and buffer settings are fixed when the player is made: made again, on the same surface
            player.release()
            player = make(s)
            madeWith = s.buildKey()
            surface?.let { player.setVideoSurfaceView(it) }
        }
        tracks.setParameters(tracks.buildUponParameters().setTunnelingEnabled(s.tunnelling))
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
        if (lang.isNullOrEmpty() || lang == "und" || lang in current.myLanguages) return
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
     * Profile 5 on a decoder that is not Dolby Vision's: played again on the box's Dolby Vision decoder when it has
     * one, else stopped before its wrong colours show.
     */
    private fun checkDolbyVision() {
        if (dvProfile(videoFormat) != 5 || dvDecoded() != false) return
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
        videoFormat = null
        decoder = ""
        dolbyOnly = false
        subtitlesChecked = false
        audioDecoder = ""
        dropped = 0
        web.setDefaultRequestProperties(headers)
        player.setMediaItem(MediaItem.fromUri(url), startMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = true
    }

    override fun play() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }

    override fun pause() = player.pause()

    override fun seekTo(ms: Long) = player.seekTo(ms.coerceAtLeast(0))

    override fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    override val positionMs: Long get() = player.currentPosition
    override val durationMs: Long get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    override val bufferedMs: Long get() = player.bufferedPosition

    override val about: String
        get() = listOfNotNull(video(player.videoFormat), audio(player.audioFormat)).joinToString(" · ")

    fun release() = player.release()

    /** The video's tracks of one kind that the box can play, each with an id ("group:track") for choosing it. */
    private fun refs(type: Int): List<Triple<String, Tracks.Group, Int>> =
        player.currentTracks.groups.withIndex().filter { it.value.type == type }.flatMap { (gi, g) ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { Triple("$gi:$it", g, it) }
        }

    override val audioTracks: List<Engine.Track>
        get() = refs(C.TRACK_TYPE_AUDIO).map { (id, g, i) -> Engine.Track(id, trackName(g.getTrackFormat(i), sound = true), g.isTrackSelected(i)) }

    override val subtitleTracks: List<Engine.Track>
        get() = refs(C.TRACK_TYPE_TEXT).map { (id, g, i) -> Engine.Track(id, trackName(g.getTrackFormat(i), sound = false), g.isTrackSelected(i)) }

    override fun chooseAudio(id: String) {
        val (_, g, i) = refs(C.TRACK_TYPE_AUDIO).firstOrNull { it.first == id } ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            .build()
    }

    override fun chooseSubtitles(id: String?) {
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
                    else -> " · decoded on the box"
                }
                audio(f)?.let { out += "Audio" to it + how }
            }
            out += "Loaded ahead" to "${(player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000} s"
            out += "Dropped frames" to dropped.toString()
            return out
        }

    private fun video(f: Format?): String? {
        f ?: return null
        val dv = dvProfile(f)
        val codec = when {
            f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> {
                val name = "Dolby Vision" + if (dv != null) " profile $dv" else ""
                if (dvDecoded() == false) "$name, played as HDR10" else name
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
        }
        val size = if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else null
        return listOfNotNull(size, codec, hdr.takeIf { codec?.startsWith("Dolby Vision") != true }).joinToString(" · ").ifEmpty { null }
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
