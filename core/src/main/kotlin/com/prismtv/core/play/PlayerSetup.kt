package com.prismtv.core.play

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What this box and the TV on its HDMI can do, read once when Prism TV starts (and again when the TV changes):
 * the Playback settings show only what can be used here (Trung, 9 Dec 2026: "app should recognise this"), and the
 * player's Auto choices follow it.
 *
 * [tvHdr] is null when Android does not say (some boxes answer nothing at all): then nothing is held back for it.
 */
data class BoxCaps(
    /** Dolby Vision profiles the box's decoders list (5, 7, 8...); empty: no Dolby Vision decoder. */
    val dvProfiles: Set<Int> = emptySet(),
    /** HDR kinds the TV shows, as Android reports them; null when it reports nothing. */
    val tvHdr: Set<Hdr>? = null,
    /** Refresh rates the TV offers at the resolution it is on now (Hz). */
    val refreshRates: List<Float> = emptyList(),
    /** A decoder for HEVC or AVC can play tunnelled (picture and sound timed together by the box's hardware). */
    val tunnelling: Boolean = false,
    /** Surround kinds the HDMI end takes as they are ("Dolby Digital", "Dolby Digital Plus", "DTS", "Dolby TrueHD"...). */
    val passthrough: List<String> = emptyList(),
    /** The most memory the app may use (MB), for the buffer's size. */
    val heapMb: Int = 256,
    /** Every mode the TV offers (resolution and refresh rate), for Match resolution. */
    val modes: List<ScreenMode> = emptyList(),
    /** Prism TV's Dolby Vision library (libdovi) is in the app for this box's processor. */
    val dovi: Boolean = false,
    /** Prism TV's Dolby encoder (FFmpeg's AC-3 and E-AC-3) is in the app for this box's processor. */
    val encoder: Boolean = false,
    /** Prism TV's second player (libmpv) is in the app for this box's processor ([EngineMode]). */
    val mpv: Boolean = false,
    /**
     * False when Android's HDMI plug says no TV is showing the box (the TV off, or an HDMI switch on another box). Android
     * then answers for a stand-in screen (the AM9 Pro, 23 Dec 2026: Dolby Vision, HDR10 and HLG with no TV, HDR10 and
     * HLG on his TV), so the reader leaves the TV's HDR, modes and rates out.
     */
    val tvConnected: Boolean = true,
    /**
     * An Amlogic box (the AM9 Pro, Xiaomi's TV Box S): Dolby and DTS sound sent as they are without tunnelling took the
     * AM9 Pro down whole three times (23-24 Dec 2026), so Settings › Playback › Amlogic sound guard shows.
     */
    val amlogic: Boolean = false,
    /**
     * The box switches the TV's frame rate itself (Amlogic's Automatic frame rate in its Display settings, read from
     * persist.sys.afr_enable; the AM9 Pro: 2 while on). Two switchers can fight: on 24 Dec 2026 the AM9 Pro put a
     * 23.976 fps film on at 60 Hz with both on, and after Prism TV's own switch it sent Dolby Vision in the wrong colour
     * format (black). Prism TV then gives the box a moment first (Dolby Vision always left to it). Whether the box's
     * list of apps takes in Prism TV can't be read.
     */
    val boxSwitches: Boolean = false,
    /**
     * The video the box's own hardware decodes ([VIDEO_KINDS]: "AV1", "VVC", "HEVC", "VP9", "AVC"); null when not read.
     * Check this TV and box suggests hiding AV1 or VVC sources on a box that can't (the Kodi add-on's 0.99.126).
     */
    val videoDecoders: Set<String>? = null,
    /**
     * The HDR brightness the TV states over HDMI (its EDID's desired content peak, in nits; [statedPeak]): null when it
     * states none. Check this TV and box goes by it for Match resolution (Trung, 31 Dec 2026: off for a cheap TV with a
     * good box, on for a high-end TV). EDIDs are often rough, so it is a hint, never set by itself.
     */
    val tvPeakNits: Float? = null,
    /** The black the TV states over HDMI (its EDID's desired content minimum, in nits): an OLED's is near 0.005; null when it states none. */
    val tvBlackNits: Float? = null,
    /** An NVIDIA Shield: the 2019 ones upscale with AI only while the box sends 4K. */
    val shield: Boolean = false,
) {
    enum class Hdr(val title: String) { DOLBY_VISION("Dolby Vision"), HDR10("HDR10"), HDR10_PLUS("HDR10+"), HLG("HLG") }

    val dolbyDecoder: Boolean get() = dvProfiles.isNotEmpty()

    /**
     * The caps with Settings › Playback › The TV takes Dolby Vision ([TvDolby]) applied: Yes adds Dolby Vision to what
     * Android says the TV shows, No takes it out; As Android says (or no TV showing the box) leaves them as read.
     */
    fun withTvDolby(choice: String): BoxCaps = when {
        !tvConnected -> this
        choice == TvDolby.YES -> copy(tvHdr = tvHdr.orEmpty() + Hdr.DOLBY_VISION)
        choice == TvDolby.NO && tvHdr != null -> copy(tvHdr = tvHdr - Hdr.DOLBY_VISION)
        else -> this
    }

    /** Profile 7 can be played as 8.1: the Dolby Vision decoder takes 8 but not 7, and the library is in. */
    val dv7As81: Boolean get() = dovi && 8 in dvProfiles && 7 !in dvProfiles

    /**
     * HDR10+ can be played as Dolby Vision 8.1: the library is in, the Dolby Vision decoder takes profile 8, and the TV
     * says it shows Dolby Vision but not HDR10+ (a TV that shows HDR10+ gets it as it is).
     */
    val hdr10pAsDv: Boolean get() = dovi && 8 in dvProfiles && tvDolby == true && tvHdr?.contains(Hdr.HDR10_PLUS) != true

    /**
     * Plain HDR10 can go to the TV as Dolby Vision 8.1 (the Kodi add-on's 0.99.131, CoreELEC's HDR10 as Dolby Vision):
     * the library is in, the Dolby Vision decoder takes profile 8 and the TV shows Dolby Vision, whatever its HDR10+.
     */
    val hdr10AsDv: Boolean get() = dovi && 8 in dvProfiles && tvDolby == true

    /**
     * Dolby Vision profile 8.1 or 7 can be played as HDR10+ (Trung, 14 Dec 2026, "the reverse for TVs that can only
     * HDR10+"): the library is in and the TV says it shows HDR10+ but not Dolby Vision.
     */
    val dvAsHdr10p: Boolean get() = dovi && tvHdr?.contains(Hdr.HDR10_PLUS) == true && tvDolby == false

    /**
     * Profile 5 can be told to the decoder as 8.1 (Nuvio's "Convert DV5 to DV8.1"): the library is in, and the Dolby
     * Vision decoder takes profile 8 but not 5 (both of Trung's boxes take 5, so it is hidden there).
     */
    val dv5As81: Boolean get() = dovi && 8 in dvProfiles && 5 !in dvProfiles

    /** The TV shows Dolby Vision: true, false, or null when Android doesn't say. */
    val tvDolby: Boolean? get() = tvHdr?.let { Hdr.DOLBY_VISION in it }

    /** More than one refresh rate at this resolution: the frame rate can be matched. */
    val rateSwitching: Boolean get() = refreshRates.distinctBy { (it * 100).roundToInt() }.size > 1

    /** More than one resolution: the video's own can be asked for (Match resolution). */
    val resolutionSwitching: Boolean get() = modes.map { it.width to it.height }.distinct().size > 1

    /**
     * The answers the Playback rows' "shown only when" ask, by made-up setting ids that are never stored ("cap.*"):
     * the catalogue's conditions read them as they read settings.
     */
    fun answer(id: String): String? = when {
        id.startsWith(Surround.CAP) -> Surround.entries.firstOrNull { it.cap == id }?.let { s -> passthrough.any { it in s.boxNames } }?.toString()
        else -> answerOf(id)
    }

    private fun answerOf(id: String): String? = when (id) {
        DOLBY_DECODER -> dolbyDecoder.toString()
        DV_CONVERT -> dv7As81.toString()
        HDR10P_CONVERT -> hdr10pAsDv.toString()
        HDR10_CONVERT -> hdr10AsDv.toString()
        DV_HDR10P_CONVERT -> dvAsHdr10p.toString()
        DV5_CONVERT -> dv5As81.toString()
        DOVI -> dovi.toString()
        RATE_SWITCHING -> rateSwitching.toString()
        TUNNELLING -> tunnelling.toString()
        TV_DOLBY -> tvDolby?.toString() ?: "unknown"
        PASSTHROUGH -> passthrough.isNotEmpty().toString()
        CONVERT -> (encoder && passthrough.any { it == "Dolby Digital" || it == "Dolby Digital Plus" }).toString()
        RESOLUTION_SWITCHING -> resolutionSwitching.toString()
        SWITCHING -> (rateSwitching || resolutionSwitching).toString()
        MPV -> mpv.toString()
        AMLOGIC -> amlogic.toString()
        else -> null
    }

    /** One line on what the TV shows and the box decodes, for Settings › Playback. */
    fun summary(): String {
        val tv = when {
            !tvConnected -> "No TV is showing this box now."
            tvHdr == null -> "The TV doesn’t say which HDR it shows."
            tvHdr.isEmpty() -> "The TV shows no HDR."
            else -> "The TV shows " + Hdr.entries.filter { it in tvHdr }.joinToString(", ") { it.title } + "."
        }
        val box = if (dvProfiles.isEmpty()) {
            "The box has no Dolby Vision decoder."
        } else {
            "The box decodes Dolby Vision profile" + (if (dvProfiles.size > 1) "s " else " ") + dvProfiles.sorted().joinToString(", ") + "."
        }
        val sound = if (passthrough.isEmpty()) "" else " Sound sent as it is: " + passthrough.joinToString(", ") + "."
        return "$tv $box$sound"
    }

    /** The short value on the row's right: what the TV shows. */
    fun shortHdr(): String = when {
        !tvConnected -> "No TV now"
        tvHdr == null -> "Not reported"
        tvHdr.isEmpty() -> "SDR"
        else -> Hdr.entries.filter { it in tvHdr }.joinToString(" · ") { it.title }
    }

    companion object {
        const val DOLBY_DECODER = "cap.dolby_decoder"
        const val DV_CONVERT = "cap.dv_convert"
        /** Android's video types and the names [videoDecoders] keeps, in the order the report lists them. */
        val VIDEO_KINDS = listOf("video/av01" to "AV1", "video/vvc" to "VVC", "video/hevc" to "HEVC", "video/x-vnd.on2.vp9" to "VP9", "video/avc" to "AVC")

        const val HDR10P_CONVERT = "cap.hdr10p_convert"
        const val HDR10_CONVERT = "cap.hdr10_convert"
        const val DV_HDR10P_CONVERT = "cap.dv_hdr10p_convert"
        const val DV5_CONVERT = "cap.dv5_convert"
        /** Prism TV's Dolby Vision library is in the app for this box (HDR10+ can be taken out of the video). */
        const val DOVI = "cap.dovi"
        const val RATE_SWITCHING = "cap.rate_switching"
        const val TUNNELLING = "cap.tunnelling"
        /** The TV shows Dolby Vision: "true", "false", or "unknown" when Android doesn't say. */
        const val TV_DOLBY = "cap.tv_dolby"
        const val PASSTHROUGH = "cap.passthrough"
        /** The HDMI takes Dolby Digital or Dolby Digital Plus: other surround sound can be converted to it. */
        const val CONVERT = "cap.convert"
        const val RESOLUTION_SWITCHING = "cap.resolution_switching"

        /** What Android answers for a TV that states no HDR brightness (SurfaceFlinger's stand-in: 500 nits peak and average, 0 black). */
        const val STAND_IN_NITS = 500f

        /**
         * The peak the TV states ([max], [average], [min] as Android's HdrCapabilities gives them), or null where it is
         * Android's stand-in ([STAND_IN_NITS]) or nothing.
         */
        fun statedPeak(max: Float, average: Float, min: Float): Float? =
            if (max <= 0f || max.isNaN() || (max == STAND_IN_NITS && average == STAND_IN_NITS && min <= 0f)) null else max

        /** The black the TV states, or null where it states none (0). */
        fun statedBlack(min: Float): Float? = min.takeIf { it > 0f && !it.isNaN() }
        /** The second player (libmpv) is in the app for this box: Settings › Playback › Video player shows. */
        const val MPV = "cap.mpv"
        /** An Amlogic box ([amlogic]): Settings › Playback › Amlogic sound guard shows. */
        const val AMLOGIC = "cap.amlogic"

        /** The TV offers more than one rate or more than one resolution. */
        const val SWITCHING = "cap.mode_switching"

        /**
         * The refresh rate to ask of the TV for a video of [fps] frames a second, among [rates]: the same rate, else
         * the lowest whole multiple of it (24 fps on 48 Hz rather than 72), else null (no rate fits: left as it is).
         * 23.976 and 24 are told apart (a 24 Hz TV mode for a 23.976 film drops a frame every 42 seconds).
         */
        fun rateFor(fps: Float, rates: List<Float>): Float? {
            if (fps <= 0f) return null
            fun pick(tolerance: Float): Float? = rates.mapNotNull { r ->
                val n = (r / fps).roundToInt()
                if (n in 1..4 && abs(r - fps * n) <= tolerance * n) n to r else null
            }.minWithOrNull(compareBy<Pair<Int, Float>>({ it.first }, { abs(it.second - fps * it.first) }))?.second
            return pick(0.01f) ?: pick(0.06f)
        }

        /**
         * The mode to ask of the TV for a video of [fps] frames a second and [width] x [height] pixels, from [now]:
         * with [matchSize] the smallest resolution that holds the picture (a 1080p film on a 4K TV: 1080p, so the TV
         * does the upscaling; a scope film 1920 x 800: 1080p too), else the one it is on; with [matchRate] the rate
         * [rateFor] picks at that resolution, else the rate nearest the one it is on. Null: nothing to change.
         */
        fun pickMode(
            modes: List<ScreenMode>, now: ScreenMode, fps: Float?, width: Int, height: Int,
            matchRate: Boolean, matchSize: Boolean,
        ): ScreenMode? {
            val sizes = modes.map { it.width to it.height }.distinct()
            fun area(s: Pair<Int, Int>) = s.first.toLong() * s.second
            val size = if (matchSize && width > 0 && height > 0) {
                sizes.filter { (w, h) -> w >= width * 0.9 && h >= height * 0.9 }.minByOrNull(::area) ?: sizes.maxByOrNull(::area)
            } else {
                null
            } ?: (now.width to now.height)
            val same = modes.filter { it.width == size.first && it.height == size.second }
            if (same.isEmpty()) return null
            val rate = (if (matchRate && fps != null) rateFor(fps, same.map { it.rate }) else null)
                ?: same.minByOrNull { abs(it.rate - now.rate) }!!.rate
            val mode = same.firstOrNull { it.rate == rate } ?: return null
            return mode.takeIf { it.id != now.id }
        }
    }
}

/** A mode the TV offers: its resolution and refresh rate (Android's Display.Mode, without Android). */
data class ScreenMode(val id: Int, val width: Int, val height: Int, val rate: Float)

/**
 * Settings › Playback › The TV takes Dolby Vision (Trung, 23 Dec 2026: Dolby Vision rows showed on a TV that Android
 * says doesn't take it, and he couldn't tell whether it does). Android reads it from the TV over HDMI, and an HDMI
 * switch, a soundbar or an amplifier in between can hide it; this says otherwise.
 */
object TvDolby {
    const val ID = "tv_dolby"
    const val AUTO = "auto"
    const val YES = "yes"
    const val NO = "no"
}

/** Match resolution (Settings › Playback › Video): the TV switches to the video's own resolution. */
object ResolutionMatch {
    const val ID = "match_resolution"
}

/**
 * How subtitles look (Settings › Playback › Subtitle style; Kodi's own subtitle settings don't come across, and
 * Nuvio has the same set). Subtitles that carry their own look keep it when [ownStyles] is on: ASS/SSA drawn by libass
 * (laid over the picture, as Kodi draws them), styled SRT with its colours.
 */
data class SubtitleStyle(
    /** Text height as a share of the picture's height. */
    val size: Float = 0.0533f,
    /** ARGB. */
    val colour: Int = WHITE,
    val edge: Edge = Edge.OUTLINE,
    val background: Back = Back.NONE,
    /** The lowest line's distance from the foot of the picture, as a share of its height. */
    val bottom: Float = 0.08f,
    val bold: Boolean = false,
    val ownStyles: Boolean = true,
) {
    enum class Edge(val stored: String, val title: String) {
        OUTLINE("outline", "Outline"),
        SHADOW("shadow", "Drop shadow"),
        RAISED("raised", "Raised"),
        SUNKEN("sunken", "Sunken"),
        NONE("none", "None"),
    }

    enum class Back(val stored: String, val title: String, val argb: Int) {
        NONE("none", "None", 0),
        SHADED("shaded", "See-through box", 0x99000000.toInt()),
        SOLID("solid", "Solid box", 0xFF000000.toInt()),
    }

    /** A choice of a pick row: stored value, its words, and what it sets. */
    data class Option<T>(val stored: String, val title: String, val value: T)

    companion object {
        const val SIZE = "sub_size"
        const val COLOUR = "sub_colour"
        const val EDGE = "sub_edge"
        const val BACKGROUND = "sub_background"
        const val POSITION = "sub_position"
        const val BOLD = "sub_bold"
        const val OWN = "sub_own_style"

        const val WHITE = 0xFFFFFFFF.toInt()

        val SIZES = listOf(
            Option("small", "Small", 0.045f),
            Option("medium", "Medium", 0.0533f),
            Option("large", "Large", 0.065f),
            Option("huge", "Extra large", 0.08f),
        )
        val COLOURS = listOf(
            Option("white", "White", WHITE),
            Option("yellow", "Yellow", 0xFFFFE600.toInt()),
            Option("grey", "Light grey", 0xFFD2D2D7.toInt()),
            Option("cyan", "Cyan", 0xFF64D2FF.toInt()),
            Option("green", "Green", 0xFF4CD964.toInt()),
        )
        val POSITIONS = listOf(
            Option("low", "Lower", 0.04f),
            Option("normal", "Normal", 0.08f),
            Option("raised", "Higher", 0.14f),
            Option("high", "Highest", 0.22f),
        )

        fun from(values: (String) -> String) = SubtitleStyle(
            size = SIZES.firstOrNull { it.stored == values(SIZE) }?.value ?: SIZES[1].value,
            colour = COLOURS.firstOrNull { it.stored == values(COLOUR) }?.value ?: WHITE,
            edge = Edge.entries.firstOrNull { it.stored == values(EDGE) } ?: Edge.OUTLINE,
            background = Back.entries.firstOrNull { it.stored == values(BACKGROUND) } ?: Back.NONE,
            bottom = POSITIONS.firstOrNull { it.stored == values(POSITION) }?.value ?: POSITIONS[1].value,
            bold = values(BOLD) == "true",
            ownStyles = values(OWN) != "false",
        )
    }
}

/** How Dolby Vision is played (Settings › Playback › Dolby Vision; Nuvio's "Dolby Vision handling"). */
enum class DvMode(val stored: String, val title: String) {
    /** The box's Dolby Vision decoder when the TV shows Dolby Vision, else the HDR10 picture inside (profiles 7, 8). */
    AUTO("auto", "Auto (recommended)"),

    /** Always the HDR10 picture inside (profiles 7 and 8), on the box's HEVC decoder. Profile 5 has none. */
    HDR10("hdr10", "HDR10 picture"),

    /** Always the box's Dolby Vision decoder, as it is. */
    NATIVE("native", "Dolby Vision as it is");

    companion object {
        const val ID = "dv_mode"
        fun of(stored: String): DvMode = entries.firstOrNull { it.stored == stored } ?: AUTO
    }
}

/**
 * Which decoders a Dolby Vision video is offered to first. Profile 5 has no HDR10 picture inside, so it always goes to
 * a Dolby Vision decoder when there is one (the player checks it after the decoder is chosen).
 */
enum class DvRoute { DOLBY_FIRST, HDR10_FIRST }

object DvPlan {
    /**
     * Auto: the Dolby Vision decoder first when the TV shows Dolby Vision or doesn't say; when it says it doesn't,
     * the HDR10 picture first, so the box doesn't hand the TV a picture it can't show. (Profile conversions, such as
     * 7 to 8.1, come into this ladder when they are built.)
     */
    fun route(mode: DvMode, caps: BoxCaps): DvRoute = when (mode) {
        DvMode.HDR10 -> DvRoute.HDR10_FIRST
        DvMode.NATIVE -> DvRoute.DOLBY_FIRST
        DvMode.AUTO -> if (caps.tvDolby == false) DvRoute.HDR10_FIRST else DvRoute.DOLBY_FIRST
    }

    /** Settings › Playback › Profile 7 as 8.1 (on by default). */
    const val CONVERT_7 = "dv_p7_81"

    /**
     * Profile 7 (UHD Blu-ray remuxes) played as Dolby Vision 8.1 (libdovi, as dovi_tool's mode 2 and Kodi's own
     * conversion): only in Auto, when Dolby Vision is going to the Dolby Vision decoder, that decoder takes profile 8 but
     * not 7, and Settings allow it. Otherwise profile 7 plays as before (its HDR10 picture on a box without a decoder
     * for it). "As it is" leaves the video as it is.
     */
    fun convert7(mode: DvMode, caps: BoxCaps, allowed: Boolean): Boolean =
        allowed && mode == DvMode.AUTO && caps.dv7As81 && route(mode, caps) == DvRoute.DOLBY_FIRST

    /**
     * Settings › Playback › Keep the mapping curves (Nuvio's "Preserve DV mapping"): profile 7 as 8.1 with the
     * reshaping curves kept as made also for a full enhancement layer (libdovi's mode 5; on by default, Trung 21 Dec
     * 2026); off, as Kodi and dovi_tool's mode 2, a full enhancement layer's curves are set to do nothing. Minimal
     * enhancement layers are the same either way.
     */
    const val KEEP_MAPPING = "dv_keep_mapping"

    /** Settings › Playback › Profile 5 as 8.1 (Nuvio's "Convert DV5 to DV8.1"; off until tried on a box). */
    const val CONVERT_5 = "dv_p5_81"

    /**
     * Profile 5 told to the decoder as 8.1, its picture data left as it is (the decoder does the reshaping as the data
     * says): only in Auto, on a box whose Dolby Vision decoder takes 8 but not 5, and when Settings allow it. Otherwise
     * such a box stops profile 5 before its wrong colours show.
     */
    fun convert5(mode: DvMode, caps: BoxCaps, allowed: Boolean): Boolean = allowed && mode == DvMode.AUTO && caps.dv5As81

    /** Settings › Playback › Strip HDR10+ (Nuvio's "Strip HDR10+ metadata"). */
    const val STRIP_HDR10P = "hdr10p_strip"

    /** Settings › Playback › HDR10+ as Dolby Vision (off until tried on a box). */
    const val HDR10P_TO_DV = "dv_hdr10p_81"

    /**
     * HDR10+ played as Dolby Vision 8.1 (Trung, 9 Dec 2026: "convert HDR10+ to DV 8.1", for a TV with Dolby Vision but
     * no HDR10+): only in Auto, when Settings allow it and the box and TV can ([BoxCaps.hdr10pAsDv]). The player does it
     * only for a source whose name says HDR10+ and not Dolby Vision.
     */
    fun hdr10pToDv(mode: DvMode, caps: BoxCaps, allowed: Boolean): Boolean =
        allowed && mode == DvMode.AUTO && caps.hdr10pAsDv && route(mode, caps) == DvRoute.DOLBY_FIRST

    /** Settings › Playback › HDR10 as Dolby Vision (off: not yet tried on a box). */
    const val HDR10_TO_DV = "dv_hdr10_81"

    /**
     * Plain HDR10 (a source named neither HDR10+ nor Dolby Vision) played as Dolby Vision 8.1, an RPU made for every
     * frame from the video's own light levels (MaxCLL and MaxFALL), so a Dolby Vision TV maps it its own way: a
     * separate setting from HDR10+ as Dolby Vision (the Kodi add-on's 0.99.131, Trung's notes of 27 Dec 2026). Only in
     * Auto, when Settings allow it and the box and TV can ([BoxCaps.hdr10AsDv]).
     */
    fun hdr10ToDv(mode: DvMode, caps: BoxCaps, allowed: Boolean): Boolean =
        allowed && mode == DvMode.AUTO && caps.hdr10AsDv && route(mode, caps) == DvRoute.DOLBY_FIRST

    /** Settings › Playback › Dolby Vision as HDR10+ (off until tried on a box; shown only on a TV with HDR10+ and no Dolby Vision). */
    const val DV_TO_HDR10P = "dv_to_hdr10p"

    /**
     * Dolby Vision profile 8.1 or 7 played as HDR10+ (Trung, 14 Dec 2026): its HDR10 picture with each frame's level 1
     * (the shot's darkest, brightest and average) as HDR10+ scene data, so an HDR10+ TV adjusts it scene by scene
     * instead of once for the film. Only in Auto, when Settings allow it and the TV shows HDR10+ but not Dolby Vision
     * ([BoxCaps.dvAsHdr10p]); the HDR10 picture goes to the box's HEVC decoder then (route HDR10 first).
     */
    fun dvToHdr10p(mode: DvMode, caps: BoxCaps, allowed: Boolean): Boolean =
        allowed && mode == DvMode.AUTO && caps.dvAsHdr10p && route(mode, caps) == DvRoute.HDR10_FIRST
}

/**
 * HDR to SDR (Trung, 14 Dec 2026: "So can we add tone mapping?"): HDR10 and HLG video turned into SDR by Prism TV on the
 * box's graphics chip (Media3's OpenGL tone mapping), for a TV that shows no HDR, instead of leaving it to the box.
 * Dolby Vision and tunnelled playback are left as they are.
 */
enum class ToneMap(val stored: String, val title: String) {
    OFF("off", "Off"),
    AUTO("auto", "When the TV shows no HDR"),
    ALWAYS("always", "Always");

    /** Tone mapping for this video's player, with what the TV says it shows. */
    fun wanted(caps: BoxCaps): Boolean = when (this) {
        OFF -> false
        AUTO -> caps.tvHdr?.isEmpty() == true
        ALWAYS -> true
    }

    companion object {
        const val ID = "hdr_to_sdr"
        fun of(stored: String): ToneMap = entries.firstOrNull { it.stored == stored } ?: OFF
    }
}

/**
 * Settings › Playback › Video player (Nuvio's "ExoPlayer or libmpv, auto-switch on error"; his call of 10 Dec 2026, mpv
 * "later", then 16 Dec "continue building and porting to full"). Media3 plays everything it can, with all its Dolby
 * Vision, HDR and sound work; mpv (LGPL libmpv and FFmpeg, built by CI) takes over a video Media3 can't play (an old
 * format, a file it reads wrong) from the same place. mpv draws the picture itself, so HDR reaches the TV as SDR and
 * Dolby Vision isn't converted: it is the second player, not the first.
 */
enum class EngineMode(val stored: String, val title: String) {
    AUTO("auto", "Media3, then mpv"),
    MEDIA3("media3", "Media3 only"),
    MPV("mpv", "mpv for every video"),
    ;

    companion object {
        const val ID = "player_engine"
        fun of(stored: String): EngineMode = entries.firstOrNull { it.stored == stored } ?: AUTO
    }
}

/** When the TV's refresh rate is changed to the video's (Nuvio's "Refresh rate switching"). */
enum class RateMatch(val stored: String, val title: String) {
    OFF("off", "Off"),
    START("start", "When a video starts"),
    START_STOP("start_stop", "When it starts and stops");

    companion object {
        const val ID = "frame_rate"
        fun of(stored: String): RateMatch = entries.firstOrNull { it.stored == stored } ?: OFF
    }
}

/** The buffer: how much of the video is loaded ahead, how much before it starts, and what is kept behind. */
data class BufferSetup(
    val minAheadMs: Int = 50_000,
    val maxAheadMs: Int = 50_000,
    val startMs: Int = 2_500,
    val afterStallMs: Int = 5_000,
    val behindMs: Int = 0,
    /** The most memory the buffer takes (bytes); 0: Media3 works it out from the tracks (about 130 MB for video). */
    val bytes: Int = 0,
) {
    companion object {
        /** "Auto" memory: a share of what the app may use, kept clear of the pictures' own memory. */
        fun autoBytes(heapMb: Int): Int = (heapMb * 0.4).toInt().coerceIn(64, 400) * 1024 * 1024
    }
}

/**
 * Settings › Playback › Network (Nuvio's VOD disk cache and parallel connections): films and episodes kept on the
 * box's storage as they load ([cache]), and how many connections load one at once ([connections]). Live TV has
 * neither ([live]).
 */
data class NetworkSetup(
    val cache: DiskCache = DiskCache.OFF,
    val connections: Int = 1,
    /** A live channel: never cached, one connection. */
    val live: Boolean = false,
) {
    /** Connections for this video (one for live TV). */
    val connectionsNow: Int get() = if (live) 1 else connections.coerceIn(1, MOST)

    /** The disk cache is used for this video. */
    val cacheNow: Boolean get() = !live && cache != DiskCache.OFF

    companion object {
        const val CACHE_ID = "net_cache"
        const val CONNECTIONS_ID = "net_connections"
        const val MOST = 4
    }
}

/** How much of the box's storage the disk cache may take. */
enum class DiskCache(val stored: String, val title: String, val megabytes: Int) {
    OFF("off", "Off", 0),
    AUTO("auto", "Auto", -1),
    ONE("1024", "1 GB", 1024),
    TWO("2048", "2 GB", 2048),
    FOUR("4096", "4 GB", 4096);

    /**
     * Bytes, from the storage free where the cache lives ([free]): Auto about a tenth of it (Nuvio's), 256 MB to
     * 8 GB; a size chosen at most half of it, so the box keeps room for itself.
     */
    fun bytes(free: Long): Long {
        val mb = 1024L * 1024
        return when (this) {
            OFF -> 0
            AUTO -> (free / 10).coerceIn(256 * mb, 8192 * mb)
            else -> minOf(megabytes * mb, maxOf(free / 2, 256 * mb))
        }
    }

    companion object {
        fun of(stored: String?): DiskCache = entries.firstOrNull { it.stored == stored } ?: OFF
    }
}

/**
 * The player's settings at the moment a video starts (Settings › Playback), with what the box can do. Read from the
 * settings each time, so a change applies to the next video.
 */
data class PlayerSetup(
    val dv: DvRoute = DvRoute.DOLBY_FIRST,
    /** Settings › Playback › Dolby Vision, and what the box and TV say: Stream info and the log tell why from them. */
    val dvMode: DvMode = DvMode.AUTO,
    val dvCaps: BoxCaps = BoxCaps(),
    /** Profile 7 goes to the decoder as 8.1 ([DvPlan.convert7]). */
    val convert7: Boolean = false,
    /**
     * HEVC with the HDR10 picture goes to the decoder as Dolby Vision 8.1 ([DvPlan.hdr10pToDv], [DvPlan.hdr10ToDv]:
     * narrowed to the source playing by [forSource]).
     */
    val hdr10pToDv: Boolean = false,
    /** HDR10 as Dolby Vision is on for this box ([DvPlan.hdr10ToDv]), before [forSource] narrows it. */
    val hdr10ToDv: Boolean = false,
    /** What the conversion is made from, for Stream info: true while [hdr10pToDv] stands for plain HDR10. */
    val dvFromHdr10: Boolean = false,
    /** Profile 7 as 8.1 keeps a full enhancement layer's mapping curves ([DvPlan.KEEP_MAPPING]). */
    val keepMapping: Boolean = false,
    /** Profile 5 goes to the decoder as 8.1 ([DvPlan.convert5]). */
    val convert5: Boolean = false,
    /** Dolby Vision 8.1 or 7 goes to the decoder as HDR10+ ([DvPlan.dvToHdr10p]). */
    val dvToHdr10p: Boolean = false,
    /** HDR10+ is taken out of the video on its way to the decoder, after any conversion ([DvPlan.STRIP_HDR10P]). */
    val stripHdr10p: Boolean = false,
    /** The bars round the picture are left undrawn, so the screen's own black shows there ([TRUE_BLACK]). */
    val trueBlack: Boolean = false,
    /** HDR10 and HLG video made SDR by Prism TV on the graphics chip ([ToneMap]). */
    val toneMap: Boolean = false,
    val tunnelling: Boolean = false,
    val passthrough: Boolean = true,
    /**
     * Settings › Playback › Amlogic sound guard, on an Amlogic box: Dolby and DTS sound is decoded by the box unless the
     * video plays tunnelled, and Surround AAC for soundbars sends no Dolby (the box's sound output never switches to
     * sound sent as it is). Off only to try a fix.
     */
    val soundGuard: Boolean = false,
    /** With [passthrough]: the formats that go out as they are (Settings › Formats sent as they are); the rest are decoded. */
    val surround: Set<Surround> = Surround.entries.toSet(),
    val downmix: Boolean = false,
    /** Surround sound that would go out as plain sound (AAC 5.1 and 7.1 most of all) made Dolby for a soundbar. */
    val convert: AudioConvert = AudioConvert.OFF,
    val skipSilence: Boolean = false,
    val buffer: BufferSetup = BufferSetup(),
    /** Audio languages in the order wanted (ISO 639-1). */
    val audioLanguages: List<String> = listOf("en"),
    /** Subtitles: auto, forced, always, off (the add-on's subtitle_mode). */
    val subtitles: String = "auto",
    /** Your languages, for subtitles and to tell whether the audio is in one of them. */
    val myLanguages: List<String> = listOf("en"),
    /** How subtitles look. */
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    /** The disk cache and connections (Settings › Playback › Network). */
    val network: NetworkSetup = NetworkSetup(),
    /** Which player plays (Settings › Playback › Video player): Media3, and mpv when Media3 can't. */
    val engine: EngineMode = EngineMode.MEDIA3,
) {
    /** The parts that need the player made again (Media3 fixes them when it is built; the disk cache's size too). */
    fun buildKey(): List<Any> = listOf(passthrough, surround, downmix, convert, buffer, toneMap, network.cache)

    /**
     * This setup for a source with these names: HDR10+ as Dolby Vision for one named HDR10+, HDR10 as Dolby Vision for
     * one named neither HDR10+ nor Dolby Vision (whether it is HDR at all the player sees from its picture); a source
     * that is Dolby Vision already stays as it is.
     */
    fun forSource(hdr10plus: Boolean, dv: Boolean): PlayerSetup {
        val fromPlus = hdr10pToDv && hdr10plus && !dv
        val fromHdr10 = hdr10ToDv && !hdr10plus && !dv
        return copy(hdr10pToDv = fromPlus || fromHdr10, dvFromHdr10 = fromHdr10 && !fromPlus)
    }

    companion object {
        const val TUNNELLING = "tunnelling"
        /** Settings › Playback › True black bars (Nuvio's). */
        const val TRUE_BLACK = "true_black"
        const val PASSTHROUGH = "passthrough"
        /** Settings › Playback › Amlogic sound guard ([soundGuard]). */
        const val SOUND_GUARD = "sound_guard"
        const val DOWNMIX = "downmix"
        const val SKIP_SILENCE = "skip_silence"
        const val BUF_AHEAD = "buf_ahead"
        const val BUF_START = "buf_start"
        const val BUF_STALL = "buf_stall"
        const val BUF_BEHIND = "buf_behind"
        const val BUF_MEMORY = "buf_memory"

        /**
         * From the settings ([values]: id -> stored text) and the box. [original] is the language the title was made
         * in (TMDb's original_language), for Audio language › Original first.
         */
        fun from(values: (String) -> String, caps: BoxCaps, original: String? = null, live: Boolean = false): PlayerSetup {
            val main = values("lang_main").ifEmpty { "en" }
            val second = values("lang_second").takeIf { it.isNotEmpty() && it != "none" }
            val mine = listOfNotNull(main, second).distinct()
            val audio = if (values("audio_order") == "original" && !original.isNullOrEmpty()) {
                (listOf(original) + mine).distinct()
            } else {
                mine
            }
            val ahead = values(BUF_AHEAD).toIntOrNull()?.coerceIn(15, 600) ?: 50
            val memory = values(BUF_MEMORY)
            val bytes = when {
                memory == "auto" || memory.isEmpty() -> BufferSetup.autoBytes(caps.heapMb)
                else -> (memory.toIntOrNull() ?: 0).coerceAtMost((caps.heapMb * 0.6).toInt()).coerceAtLeast(32) * 1024 * 1024
            }
            return PlayerSetup(
                dv = DvPlan.route(DvMode.of(values(DvMode.ID)), caps),
                dvMode = DvMode.of(values(DvMode.ID)),
                dvCaps = BoxCaps(dvProfiles = caps.dvProfiles, tvHdr = caps.tvHdr),
                convert7 = DvPlan.convert7(DvMode.of(values(DvMode.ID)), caps, values(DvPlan.CONVERT_7) != "false"),
                hdr10pToDv = DvPlan.hdr10pToDv(DvMode.of(values(DvMode.ID)), caps, values(DvPlan.HDR10P_TO_DV) == "true"),
                hdr10ToDv = DvPlan.hdr10ToDv(DvMode.of(values(DvMode.ID)), caps, values(DvPlan.HDR10_TO_DV) == "true"),
                keepMapping = values(DvPlan.KEEP_MAPPING) == "true",
                convert5 = DvPlan.convert5(DvMode.of(values(DvMode.ID)), caps, values(DvPlan.CONVERT_5) == "true"),
                dvToHdr10p = DvPlan.dvToHdr10p(DvMode.of(values(DvMode.ID)), caps, values(DvPlan.DV_TO_HDR10P) == "true"),
                stripHdr10p = caps.dovi && values(DvPlan.STRIP_HDR10P) == "true",
                trueBlack = values(TRUE_BLACK) == "true",
                toneMap = ToneMap.of(values(ToneMap.ID)).wanted(caps),
                // tunnelled video goes straight to the screen: no tone mapping on the way
                tunnelling = caps.tunnelling && values(TUNNELLING) == "true" && !ToneMap.of(values(ToneMap.ID)).wanted(caps),
                passthrough = values(PASSTHROUGH) != "false" && values(DOWNMIX) != "true",
                surround = Surround.entries.filter { values(it.id) != "false" }.toSet(),
                soundGuard = caps.amlogic && values(SOUND_GUARD) != "false",
                downmix = values(DOWNMIX) == "true",
                convert = if (values(DOWNMIX) == "true" || caps.answer(BoxCaps.CONVERT) != "true") AudioConvert.OFF else AudioConvert.of(values(AudioConvert.ID)),
                skipSilence = values(SKIP_SILENCE) == "true",
                buffer = BufferSetup(
                    minAheadMs = ahead * 1000,
                    maxAheadMs = ahead * 1000,
                    startMs = ((values(BUF_START).toDoubleOrNull() ?: 2.5) * 1000).toInt().coerceIn(500, 30_000),
                    afterStallMs = ((values(BUF_STALL).toDoubleOrNull() ?: 5.0) * 1000).toInt().coerceIn(1_000, 60_000),
                    behindMs = (values(BUF_BEHIND).toIntOrNull() ?: 0).coerceIn(0, 300) * 1000,
                    bytes = bytes,
                ),
                audioLanguages = audio,
                subtitles = values("subtitle_mode").ifEmpty { "auto" },
                myLanguages = mine,
                subtitleStyle = SubtitleStyle.from(values),
                network = NetworkSetup(
                    cache = DiskCache.of(values(NetworkSetup.CACHE_ID)),
                    connections = values(NetworkSetup.CONNECTIONS_ID).toIntOrNull() ?: 1,
                    live = live,
                ),
                engine = if (caps.mpv) EngineMode.of(values(EngineMode.ID)) else EngineMode.MEDIA3,
            )
        }
    }
}

/**
 * Stereo sound: how each of a video's channels goes into left and right (ITU-R BS.775: centre and surrounds at
 * -3 dB, the bass channel left out), scaled so a loud moment on every channel at once can't clip. Android's channel
 * order for each count: 1 C; 2 L R; 3 L R C; 4 L R BL BR; 5 L R C BL BR; 6 L R C LFE BL BR; 7 L R C LFE BL BR BC;
 * 8 L R C LFE BL BR SL SR.
 */
object Downmix {
    private const val L = 0
    private const val R = 1
    private const val C = 2
    private const val LFE = 3
    private const val BL = 4
    private const val BR = 5
    private const val BC = 6
    private const val SL = 7
    private const val SR = 8

    private val LAYOUTS = mapOf(
        1 to listOf(C), 2 to listOf(L, R), 3 to listOf(L, R, C), 4 to listOf(L, R, BL, BR), 5 to listOf(L, R, C, BL, BR),
        6 to listOf(L, R, C, LFE, BL, BR), 7 to listOf(L, R, C, LFE, BL, BR, BC), 8 to listOf(L, R, C, LFE, BL, BR, SL, SR),
    )

    private const val MINUS_3DB = 0.7071f

    /** Input channel counts there is a mix for. */
    val counts: Set<Int> get() = LAYOUTS.keys

    /**
     * The mix for [channels] channels, row by row (each input channel: its share of left, then of right), as Media3's
     * ChannelMixingMatrix takes it.
     */
    fun toStereo(channels: Int): FloatArray {
        val layout = LAYOUTS[channels] ?: error("no stereo mix for $channels channels")
        if (channels == 1) return floatArrayOf(1f, 1f)
        if (channels == 2) return floatArrayOf(1f, 0f, 0f, 1f)
        val rows = layout.map { ch ->
            when (ch) {
                L -> 1f to 0f
                R -> 0f to 1f
                C -> MINUS_3DB to MINUS_3DB
                LFE -> 0f to 0f
                BL, SL -> MINUS_3DB to 0f
                BR, SR -> 0f to MINUS_3DB
                BC -> 0.5f to 0.5f
                else -> 0f to 0f
            }
        }
        val loudest = maxOf(rows.sumOf { it.first.toDouble() }, rows.sumOf { it.second.toDouble() }).toFloat()
        val scale = if (loudest > 1f) 1f / loudest else 1f
        return rows.flatMap { listOf(it.first * scale, it.second * scale) }.toFloatArray()
    }
}

/**
 * Surround formats that may go to the TV or amplifier as they are (Kodi's own passthrough switches: Dolby Digital,
 * Dolby Digital Plus, Dolby TrueHD, DTS, DTS-HD). [id] is the setting, [boxNames] what the box's HDMI reports for it
 * ([BoxCaps.passthrough]); a format switched off is decoded by the box, or another sound track plays when it can't.
 */
/**
 * Settings › Playback › Surround AAC for soundbars (his ask of 14 Dec 2026: "an option to convert AAC to EC3 as most
 * soundbars can't read aac multichannel"): surround sound the box would send as plain sound (PCM) is made Dolby on
 * its way out, with FFmpeg's LGPL encoders. A soundbar on the TV's ARC takes plain sound as stereo only, but Dolby
 * Digital and Dolby Digital Plus in full. FFmpeg's E-AC-3 encoder stops at 5.1, so 7.1 is folded into 5.1.
 */
enum class AudioConvert(val stored: String, val title: String, val mime: String) {
    OFF("off", "Off", ""),
    EAC3("eac3", "Dolby Digital Plus (E-AC-3)", "audio/eac3"),
    AC3("ac3", "Dolby Digital (AC-3)", "audio/ac3"),
    ;

    companion object {
        const val ID = "audio_convert"
        /** Each 5.1 frame at 640 kb/s: Dolby Digital's most, and plenty for Dolby Digital Plus. */
        const val BITRATE = 640_000
        fun of(stored: String): AudioConvert = entries.firstOrNull { it.stored == stored } ?: OFF
    }
}

enum class Surround(val id: String, val title: String, val boxNames: Set<String>) {
    DOLBY_DIGITAL("pt_ac3", "Dolby Digital", setOf("Dolby Digital")),
    DOLBY_DIGITAL_PLUS("pt_eac3", "Dolby Digital Plus (Atmos included)", setOf("Dolby Digital Plus", "Dolby Atmos")),
    TRUEHD("pt_truehd", "Dolby TrueHD (Atmos included)", setOf("Dolby TrueHD")),
    DTS("pt_dts", "DTS", setOf("DTS")),
    DTS_HD("pt_dtshd", "DTS-HD Master Audio and DTS:X", setOf("DTS-HD")),
    ;

    /** The made-up setting the switch's "shown only when" asks: the box's HDMI takes this format. */
    val cap: String get() = CAP + id

    companion object {
        const val CAP = "cap.pt."
        const val MENU = "surround_formats"
    }
}
