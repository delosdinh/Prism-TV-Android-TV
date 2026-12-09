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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.prismtv.core.play.Engine

/**
 * Prism TV's player on the box: Media3's ExoPlayer, with the box's own decoders. Dolby and DTS sound go to the
 * receiver or TV as they are when the HDMI end takes them (ExoPlayer's audio sink asks the box); a video's own frame
 * rate is asked of the TV when the switch is seamless. The stream's headers (an add-on's) go with every request.
 */
@OptIn(markerClass = [UnstableApi::class])
class ExoEngine(context: Context) : Engine {
    private val web = DefaultHttpDataSource.Factory()
        .setUserAgent("PrismTV-Android")
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
        .setAllowCrossProtocolRedirects(true)

    private val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(web))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    override var listener: Engine.Listener? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = tell()
            override fun onPlaybackStateChanged(playbackState: Int) = tell()
            override fun onPlayerError(error: PlaybackException) {
                listener?.failed(words(error))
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

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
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
        val codec = when (f.sampleMimeType) {
            "video/hevc" -> "HEVC"
            "video/avc" -> "AVC"
            "video/av01" -> "AV1"
            "video/dolby-vision" -> "Dolby Vision"
            "video/x-vnd.on2.vp9" -> "VP9"
            else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
        }
        val hdr = when (f.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "HDR10"
            C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }
        val size = if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else null
        return listOfNotNull(size, codec, hdr.takeIf { codec != "Dolby Vision" }).joinToString(" · ").ifEmpty { null }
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
