package com.prismtv.player

import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import com.prismtv.core.play.BoxCaps
import com.prismtv.core.play.Engine
import com.prismtv.core.play.ScreenMode

/**
 * What this box and its TV can do, as Android reports it (Settings › Playback shows only what can be used; the
 * player's Auto follows it). Read when Prism TV starts and again when the screen changes (another TV, another mode).
 */
@OptIn(markerClass = [UnstableApi::class])
object BoxCapsReader {
    fun read(context: Context, display: Display?): BoxCaps {
        val decoders = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }
            .getOrDefault(emptyList())
        // With no TV the display is a stand-in whose HDR, modes and rates say nothing about the TV (BoxCaps.tvConnected).
        val tv = tvConnected(context)
        val screen = display?.takeIf { tv }
        return BoxCaps(
            dvProfiles = dolbyProfiles(decoders),
            tvHdr = screen?.let(::tvHdr),
            refreshRates = screen?.let(::rates).orEmpty(),
            modes = screen?.let { d -> runCatching { d.supportedModes.map(::screenMode) }.getOrDefault(emptyList()) }.orEmpty(),
            tvConnected = tv,
            tunnelling = decoders.any { info ->
                listOf("video/hevc", "video/avc").any { mime ->
                    mime in info.supportedTypes.map { it.lowercase() } &&
                        runCatching { info.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback) }.getOrDefault(false)
                }
            },
            passthrough = passthrough(context),
            heapMb = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt(),
            dovi = Dovi.ready,
            encoder = Ac3Native.ready,
            mpv = MpvNative.ready,
            amlogic = AMLOGIC,
            boxSwitches = AMLOGIC && boxSwitches(),
            videoDecoders = videoDecoders(decoders),
            tvPeakNits = screen?.let { d -> luminance(d)?.let { BoxCaps.statedPeak(it[0], it[1], it[2]) } },
            tvBlackNits = screen?.let { d -> luminance(d)?.let { BoxCaps.statedBlack(it[2]) } },
            shield = android.os.Build.MODEL.contains("SHIELD", ignoreCase = true),
        )
    }

    /** The TV's stated HDR peak, average and black (nits), as Android passes on its EDID; null when Android gives none. */
    @Suppress("DEPRECATION")
    private fun luminance(display: Display): FloatArray? = runCatching {
        display.hdrCapabilities?.let { floatArrayOf(it.desiredMaxLuminance, it.desiredMaxAverageLuminance, it.desiredMinLuminance) }
    }.getOrNull()

    /**
     * The video kinds a hardware decoder takes ([BoxCaps.VIDEO_KINDS]). Android 10 says which decoders are hardware;
     * before it, Android's own software decoders are known by their names.
     */
    private fun videoDecoders(decoders: List<MediaCodecInfo>): Set<String> = decoders.filter { info ->
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            info.isHardwareAccelerated
        } else {
            info.name.lowercase().let { !it.startsWith("omx.google.") && !it.startsWith("c2.android.") }
        }
    }.flatMap { info ->
        val types = info.supportedTypes.map { it.lowercase() }
        BoxCaps.VIDEO_KINDS.filter { it.first in types }.map { it.second }
    }.toSet()

    /**
     * Amlogic's own Automatic frame rate is on: persist.sys.afr_enable set and not 0 (2 on the AM9 Pro with it on, 24
     * Dec 2026). Empty, so false, where Android doesn't let an app read it.
     */
    private fun boxSwitches(): Boolean = runCatching {
        val props = Class.forName("android.os.SystemProperties")
        (props.getMethod("get", String::class.java).invoke(null, "persist.sys.afr_enable") as? String).orEmpty().trim()
    }.getOrDefault("").let { it.isNotEmpty() && it != "0" }

    /**
     * A TV is showing the box, as Android's last HDMI plug broadcast says ([AudioManager.ACTION_HDMI_AUDIO_PLUG], sticky; a
     * system broadcast, so no receiver flag is needed to read it). A box that never sends it counts as connected.
     */
    fun tvConnected(context: Context): Boolean = runCatching {
        context.applicationContext.registerReceiver(null, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG))
    }.getOrNull()?.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1) != 0

    /** Dolby Vision profiles the box's Dolby Vision decoders list (Android's profile flags are 1 shl profile). */
    private fun dolbyProfiles(decoders: List<MediaCodecInfo>): Set<Int> = decoders.flatMap { info ->
        info.supportedTypes.filter { it.equals("video/dolby-vision", ignoreCase = true) }.flatMap { mime ->
            runCatching { info.getCapabilitiesForType(mime).profileLevels.toList() }.getOrDefault(emptyList())
                .mapNotNull { pl -> (0..10).firstOrNull { pl.profile == 1 shl it } }
        }
    }.toSet()

    /**
     * HDR kinds the TV shows; null when Android reports none at all (some boxes say nothing, whatever the TV). From
     * Android 14 the display's mode says it too (the older list is deprecated there): both are read.
     */
    @Suppress("DEPRECATION")
    private fun tvHdr(display: Display): Set<BoxCaps.Hdr>? {
        val old = runCatching { display.hdrCapabilities?.supportedHdrTypes?.toList() }.getOrNull().orEmpty()
        val mode = if (android.os.Build.VERSION.SDK_INT >= 34) {
            runCatching { display.mode.supportedHdrTypes.toList() }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        val types = (old + mode).distinct()
        if (types.isEmpty()) return null
        return types.mapNotNull {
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

    private fun screenMode(m: Display.Mode) = ScreenMode(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)

    /**
     * The display mode to ask for, for a video of [shape] ([BoxCaps.pickMode]: its rate with [matchRate], its
     * resolution with [matchSize]), or null when none fits or the TV is on it already.
     */
    fun modeFor(display: Display, shape: Engine.Shape, matchRate: Boolean, matchSize: Boolean): Display.Mode? {
        val modes = display.supportedModes.toList()
        val pick = BoxCaps.pickMode(
            modes.map(::screenMode), screenMode(display.mode), shape.fps, shape.width, shape.height, matchRate, matchSize,
        ) ?: return null
        return modes.firstOrNull { it.modeId == pick.id }
    }
}
