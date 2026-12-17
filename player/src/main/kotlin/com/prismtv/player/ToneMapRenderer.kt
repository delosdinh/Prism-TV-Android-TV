package com.prismtv.player

import android.content.Context
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * HDR to SDR (Settings › Playback; Trung, 14 Dec 2026: "So can we add tone mapping?"): Media3's video renderer whose
 * frames go through Media3's own video graph on the graphics chip, its output asked for as SDR (BT.709), so HDR10 and
 * HLG are tone mapped by OpenGL (Media3's HDR to SDR shader) before they reach the screen, rather than left to the box.
 *
 * It takes only HDR10 and HLG HEVC, AV1 and VP9 (Dolby Vision stays with the box), and only where the graphics chip
 * can read the decoder's 10-bit picture (EXT_YUV_target); anything else goes to the next video renderer, the usual one.
 *
 * Media3 1.8: the renderer is given an empty list of video effects, which is what puts its frames through the video
 * graph (the path of ExoPlayer.setVideoEffects), and the graph it makes is asked for OpenGL tone mapping. The engine
 * still takes the film's shape from its format until a video size comes.
 */
@OptIn(markerClass = [UnstableApi::class])
internal class ToneMapRenderer(
    context: Context,
    adapters: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    joiningMs: Long,
    fallback: Boolean,
    handler: Handler?,
    listener: VideoRendererEventListener?,
    maxDropped: Int,
    /** This renderer has the video (true) or let it go (false): Stream info says the picture is made SDR here. */
    private val inUse: (Boolean) -> Unit,
) : MediaCodecVideoRenderer(
    MediaCodecVideoRenderer.Builder(context)
        .setCodecAdapterFactory(adapters)
        .setMediaCodecSelector(selector)
        .setAllowedJoiningTimeMs(joiningMs)
        .setEnableDecoderFallback(fallback)
        .setEventHandler(handler)
        .setEventListener(listener)
        .setMaxDroppedFramesToNotify(maxDropped),
) {
    init {
        // no effects, but a video graph: the frames go through the graphics chip
        handleMessage(Renderer.MSG_SET_VIDEO_EFFECTS, emptyList<Effect>())
    }

    override fun getName(): String = "ToneMapRenderer"

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        if (!takes(format)) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
        return super.supportsFormat(mediaCodecSelector, format)
    }

    /** Media3's own video graph for this renderer, its output always SDR (BT.709, limited range): HDR in is tone mapped. */
    override fun createPlaybackVideoGraphWrapper(context: Context, videoFrameReleaseControl: VideoFrameReleaseControl): PlaybackVideoGraphWrapper =
        super.createPlaybackVideoGraphWrapper(context, videoFrameReleaseControl).also { it.setRequestOpenGlToneMapping(true) }

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        super.onEnabled(joining, mayRenderStartOfStream)
        inUse(true)
    }

    override fun onDisabled() {
        super.onDisabled()
        inUse(false)
    }

    companion object {
        /** The graphics chip can read the decoder's 10-bit HDR picture (asked once). */
        val gpuReady: Boolean by lazy {
            runCatching { GlUtil.isYuvTargetExtensionSupported() }.getOrDefault(false).also {
                Log.i("PrismTV", "HDR to SDR on the graphics chip: " + if (it) "can" else "can't (no EXT_YUV_target)")
            }
        }

        /** HDR10 or HLG in HEVC, AV1 or VP9 (not Dolby Vision), on a graphics chip that can read it. */
        fun takes(f: Format): Boolean {
            val hdr = f.colorInfo?.colorTransfer.let { it == C.COLOR_TRANSFER_ST2084 || it == C.COLOR_TRANSFER_HLG }
            val codec = f.sampleMimeType in setOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_VP9)
            return hdr && codec && gpuReady
        }
    }
}
