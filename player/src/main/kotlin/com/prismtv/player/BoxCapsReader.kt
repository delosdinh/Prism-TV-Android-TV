package com.prismtv.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import com.prismtv.core.play.BoxCaps

/**
 * What this box and its TV can do, as Android reports it (Settings › Playback shows only what can be used; the
 * player's Auto follows it). Read when Prism TV starts and again when the screen changes (another TV, another mode).
 */
@OptIn(markerClass = [UnstableApi::class])
object BoxCapsReader {
    fun read(context: Context, display: Display?): BoxCaps {
        val decoders = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }
            .getOrDefault(emptyList())
        return BoxCaps(
            dvProfiles = dolbyProfiles(decoders),
            tvHdr = display?.let(::tvHdr),
            refreshRates = display?.let(::rates).orEmpty(),
            tunnelling = decoders.any { info ->
                listOf("video/hevc", "video/avc").any { mime ->
                    mime in info.supportedTypes.map { it.lowercase() } &&
                        runCatching { info.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback) }.getOrDefault(false)
                }
            },
            passthrough = passthrough(context),
            heapMb = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt(),
        )
    }

    /** Dolby Vision profiles the box's Dolby Vision decoders list (Android's profile flags are 1 shl profile). */
    private fun dolbyProfiles(decoders: List<MediaCodecInfo>): Set<Int> = decoders.flatMap { info ->
        info.supportedTypes.filter { it.equals("video/dolby-vision", ignoreCase = true) }.flatMap { mime ->
            runCatching { info.getCapabilitiesForType(mime).profileLevels.toList() }.getOrDefault(emptyList())
                .mapNotNull { pl -> (0..10).firstOrNull { pl.profile == 1 shl it } }
        }
    }.toSet()

    /** HDR kinds the TV shows; null when Android reports none at all (some boxes say nothing, whatever the TV). */
    @Suppress("DEPRECATION")
    private fun tvHdr(display: Display): Set<BoxCaps.Hdr>? {
        val types = runCatching { display.hdrCapabilities?.supportedHdrTypes }.getOrNull() ?: return null
        if (types.isEmpty()) return null
        return types.toList().mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> BoxCaps.Hdr.DOLBY_VISION
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> BoxCaps.Hdr.HDR10
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> BoxCaps.Hdr.HDR10_PLUS
                Display.HdrCapabilities.HDR_TYPE_HLG -> BoxCaps.Hdr.HLG
                else -> null
            }
        }.toSet()
    }

    /** The refresh rates the TV offers at the resolution it is on now. */
    private fun rates(display: Display): List<Float> {
        val now = display.mode
        return display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .map { it.refreshRate }
            .sorted()
    }

    /** Surround kinds the HDMI end takes as they are. */
    private fun passthrough(context: Context): List<String> {
        val caps = runCatching { AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null) }.getOrNull() ?: return emptyList()
        return listOf(
            C.ENCODING_AC3 to "Dolby Digital",
            C.ENCODING_E_AC3 to "Dolby Digital Plus",
            C.ENCODING_E_AC3_JOC to "Dolby Atmos",
            C.ENCODING_DOLBY_TRUEHD to "Dolby TrueHD",
            C.ENCODING_DTS to "DTS",
            C.ENCODING_DTS_HD to "DTS-HD",
        ).filter { (enc, _) -> caps.supportsEncoding(enc) }.map { it.second }
    }

    /**
     * The display mode to ask for, for a video of [fps] frames a second (the same resolution, the refresh rate
     * [BoxCaps.rateFor] picks), or null when none fits or the TV is on it already.
     */
    fun modeFor(display: Display, fps: Float): Display.Mode? {
        val now = display.mode
        val same = display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        val rate = BoxCaps.rateFor(fps, same.map { it.refreshRate }) ?: return null
        val mode = same.firstOrNull { it.refreshRate == rate } ?: return null
        return mode.takeIf { it.modeId != now.modeId }
    }
}
