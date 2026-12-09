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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.prismtv.core.play.Engine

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
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(context: Context) : Engine {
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

    /** The box's decoders for Dolby Vision, then its HEVC ones (for the HDR10 base layer of profiles 7 and 8). */
    private val selector = MediaCodecSelector { mime, secure, tunnel ->
        val own = MediaCodecUtil.getDecoderInfos(mime, secure, tunnel)
        if (mime != MimeTypes.VIDEO_DOLBY_VISION || (dolbyOnly && own.isNotEmpty())) {
            own
        } else {
            val names = own.map { it.name }.toSet()
            own + MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_H265, secure, tunnel).filter { it.name !in names }
        }
    }

    private val player: ExoPlayer = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setEnableDecoderFallback(true).setMediaCodecSelector(selector),
    )
        .setMediaSourceFactory(DefaultMediaSourceFactory(web))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    override var listener: Engine.Listener? = null

    /** The video's format and the decoder chosen for it (Stream Info, and the Dolby Vision check). */
    private var videoFormat: Format? = null
    private var decoder: String = ""

    /** The names of the box's Dolby Vision decoders. */
    private val dolbyDecoders: Set<String> by lazy {
        runCatching { MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).map { it.name }.toSet() }.getOrDefault(emptySet())
    }

    init {
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                videoFormat = format
                checkDolbyVision()
            }

            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                decoder = decoderName
                checkDolbyVision()
            }
        })
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = tell()
            override fun onPlaybackStateChanged(playbackState: Int) = tell()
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
        if (view == null) player.clearVideoSurface() else player.setVideoSurfaceView(view)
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
