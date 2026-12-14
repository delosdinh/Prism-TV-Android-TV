package com.prismtv.player

import android.content.Context
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PreviewingVideoGraph
import androidx.media3.common.VideoGraph
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.effect.PreviewingSingleInputVideoGraph
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.concurrent.Executor

/**
 * HDR to SDR (Settings › Playback; Trung, 14 Dec 2026: "So can we add tone mapping?"): Media3's video renderer whose
 * frames go through Media3's own video graph on the graphics chip, its output asked for as SDR (BT.709), so HDR10 and
 * HLG are tone mapped by OpenGL (Media3's HDR to SDR shader) before they reach the screen, rather than left to the box.
 *
 * It takes only HDR10 and HLG HEVC, AV1 and VP9 (Dolby Vision stays with the box), and only where the graphics chip
 * can read the decoder's 10-bit picture (EXT_YUV_target); anything else goes to the next video renderer, the usual one.
 * Media3 reports no video size on this path, so the engine takes the film's shape from its format.
 */
@OptIn(markerClass = [UnstableApi::class])
internal class ToneMapRenderer private constructor(
    context: Context,
    adapters: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    joiningMs: Long,
    fallback: Boolean,
    handler: Handler?,
    listener: VideoRendererEventListener?,
    maxDropped: Int,
    private val graph: PlaybackVideoGraphWrapper,
    /** This renderer has the video (true) or let it go (false): Stream info says the picture is made SDR here. */
    private val inUse: (Boolean) -> Unit,
) : MediaCodecVideoRenderer(context, adapters, selector, joiningMs, fallback, handler, listener, maxDropped, 30f, graph.sink) {

    override fun getName(): String = "ToneMapRenderer"

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        if (!takes(format)) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
        return super.supportsFormat(mediaCodecSelector, format)
    }

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        super.onEnabled(joining, mayRenderStartOfStream)
        inUse(true)
    }

    override fun onDisabled() {
        super.onDisabled()
        inUse(false)
    }

    override fun onRelease() {
        super.onRelease()
        // the renderer doesn't own a video sink it was handed: the graph is let go here
        runCatching { graph.release() }
    }

    /**
     * The frame timing the graph's release control asks about: the renderer's own answers (it is made after the
     * control, so it is handed in once made).
     */
    private class Timing : VideoFrameReleaseControl.FrameTimingEvaluator {
        lateinit var renderer: MediaCodecVideoRenderer

        override fun shouldForceReleaseFrame(earlyUs: Long, elapsedSinceLastReleaseUs: Long): Boolean =
            renderer.shouldForceReleaseFrame(earlyUs, elapsedSinceLastReleaseUs)

        override fun shouldDropFrame(earlyUs: Long, elapsedRealtimeUs: Long, isLastFrame: Boolean): Boolean =
            renderer.shouldDropFrame(earlyUs, elapsedRealtimeUs, isLastFrame)

        override fun shouldIgnoreFrame(
            earlyUs: Long, positionUs: Long, elapsedRealtimeUs: Long, isLastFrame: Boolean, treatDroppedBuffersAsSkipped: Boolean,
        ): Boolean = renderer.shouldIgnoreFrame(earlyUs, positionUs, elapsedRealtimeUs, isLastFrame, treatDroppedBuffersAsSkipped)
    }

    /** Media3's single-input video graph, its output always SDR (BT.709, limited range): HDR in is tone mapped. */
    private class SdrGraph : PreviewingVideoGraph.Factory {
        private val inner = PreviewingSingleInputVideoGraph.Factory(DefaultVideoFrameProcessor.Factory.Builder().build())

        override fun create(
            context: Context,
            outputColorInfo: ColorInfo,
            debugViewProvider: DebugViewProvider,
            listener: VideoGraph.Listener,
            listenerExecutor: Executor,
            compositionEffects: List<Effect>,
            initialTimestampOffsetUs: Long,
        ): PreviewingVideoGraph = inner.create(
            context, ColorInfo.SDR_BT709_LIMITED, debugViewProvider, listener, listenerExecutor, compositionEffects, initialTimestampOffsetUs,
        )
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

        fun make(
            context: Context,
            adapters: MediaCodecAdapter.Factory,
            selector: MediaCodecSelector,
            joiningMs: Long,
            fallback: Boolean,
            handler: Handler?,
            listener: VideoRendererEventListener?,
            maxDropped: Int,
            inUse: (Boolean) -> Unit,
        ): ToneMapRenderer {
            val timing = Timing()
            val release = VideoFrameReleaseControl(context.applicationContext, timing, joiningMs)
            val graph = PlaybackVideoGraphWrapper.Builder(context, release).setPreviewingVideoGraphFactory(SdrGraph()).build()
            return ToneMapRenderer(context, adapters, selector, joiningMs, fallback, handler, listener, maxDropped, graph, inUse).also {
                timing.renderer = it
            }
        }
    }
}
