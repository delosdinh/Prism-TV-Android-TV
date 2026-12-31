package com.prismtv.core.play

import com.prismtv.core.sources.SourceFilters
import com.prismtv.core.sources.SourceFit
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings › Playback › This TV and box (Trung, 23 Dec 2026: "a setting button to check capabilities and it should
 * report back what HDR formats the box and TV supports", then "recommend the settings to pick, which users can
 * acknowledge or select", and "extend to the buffer and network"): what Android says of the box and of the TV it is
 * showing on, the network's speed as measured, and the Playback settings that fit them, each to take or leave.
 */
object CapsCheck {
    /**
     * The network as measured: [mbps] the downloads' speed, [pingMs] a small answer's time (null: not measured), and
     * the box's own [link] to the router (null: not known).
     */
    data class Net(val mbps: Double?, val pingMs: Long?, val link: Link? = null)

    /**
     * The box's connection as Android tells it: [wired] (Ethernet) or Wi-Fi, with its signal ([signalDbm]), the speed
     * Wi-Fi agreed with the router ([linkMbps]) and its frequency ([mhz]) where Android says them.
     */
    data class Link(val wired: Boolean, val signalDbm: Int? = null, val linkMbps: Int? = null, val mhz: Int? = null) {
        val band: String? get() = when {
            mhz == null -> null
            mhz >= 5_925 -> "6 GHz"
            mhz >= 4_900 -> "5 GHz"
            else -> "2.4 GHz"
        }

        /** Wi-Fi that often can't hold a 4K remux (60 to 110 Mbit/s) steady: 2.4 GHz, a slow link or a weak signal. */
        val weak: Boolean get() = !wired && ((mhz != null && mhz < 4_900) || (linkMbps != null && linkMbps < WEAK_LINK_MBPS) || (signalDbm != null && signalDbm < WEAK_DBM))

        val words: String get() = if (wired) "wired (Ethernet)" else listOfNotNull(
            "Wi-Fi" + (band?.let { " $it" } ?: ""),
            linkMbps?.let { "link $it Mbit/s" },
            signalDbm?.let { "signal $it dBm (" + (if (it >= -60) "good" else if (it >= WEAK_DBM) "fair" else "weak") + ")" },
        ).joinToString(", ")
    }

    /** Wi-Fi agreed below this speed (Mbit/s), or a signal below this (dBm), is too little for a 4K remux. */
    const val WEAK_LINK_MBPS = 300
    const val WEAK_DBM = -70

    /** A setting worth changing: its [label], what it is [now] and what is [suggested] (stored values, with titles), and why. */
    data class Suggestion(
        val id: String,
        val label: String,
        val now: String,
        val nowTitle: String,
        val suggested: String,
        val suggestedTitle: String,
        val why: String,
    )

    /**
     * [lines] the whole report, its parts (THE BOX…) separated by blank lines; [summary] a few lines that fit over the
     * pop-up's buttons (the whole report didn't: his photo, 23 Dec 2026, cut off with "…").
     */
    class Report(val lines: List<String>, val suggestions: List<Suggestion>, val summary: List<String> = emptyList()) {
        /** The report's parts, each its heading and its lines, for a page each. */
        val sections: List<Pair<String, List<String>>>
            get() {
                val out = ArrayList<Pair<String, List<String>>>()
                var block = ArrayList<String>()
                fun flush() {
                    if (block.isNotEmpty()) out += (TITLES[block.first()] ?: block.first()) to block.drop(1)
                    block = ArrayList()
                }
                for (l in lines) if (l.isEmpty()) flush() else block += l
                flush()
                return out
            }
    }

    /** A speed this low (Mbit/s) wants more loaded ahead: a 4K remux runs at 40 to 80. */
    const val SLOW_MBPS = 40.0
    /** Below this speed (Mbit/s) most 4K sources stop to load: Highest quality 1080p is suggested. */
    const val SLOW_4K_MBPS = 25.0
    /** A link this fast needs no second connection: one carries a 4K remux with room to spare. */
    const val FAST_MBPS = 150.0
    /** Free storage (MB) from which the disk cache's Auto (a tenth of it) is worth having. */
    const val CACHE_FREE_MB = 8_000L

    /**
     * The report: [caps] as read now, [values] the settings (id -> stored), [net] the network measured (null: not),
     * [freeMb] the storage free where the disk cache lives (null: unknown).
     */
    fun report(seen: BoxCaps, values: (String) -> String, net: Net?, freeMb: Long?): Report {
        val lines = ArrayList<String>()
        // what Android says of the TV, and what Prism TV goes by (The TV takes Dolby Vision said by hand)
        val told = values(TvDolby.ID)
        val caps = seen.withTvDolby(told)
        val noTv = !seen.tvConnected || (seen.tvHdr == null && seen.modes.isEmpty() && seen.refreshRates.isEmpty())

        lines += "THE BOX"
        lines += if (caps.dvProfiles.isEmpty()) "Dolby Vision decoder: none"
        else "Dolby Vision decoder: profile" + (if (caps.dvProfiles.size > 1) "s " else " ") + caps.dvProfiles.sorted().joinToString(", ")
        if (caps.dovi) lines += "Prism TV’s Dolby Vision tools: in the app for this box (profile 7 and HDR10+ conversions)"
        caps.videoDecoders?.let { kinds ->
            lines += "Video it decodes itself: " + BoxCaps.VIDEO_KINDS.map { it.second }.filter { it in kinds }.ifEmpty { listOf("none reported") }.joinToString(", ")
        }
        lines += "Tunnelled playback: " + if (caps.tunnelling) "yes" else "no"
        if (caps.boxSwitches) lines += "The box’s own Automatic frame rate: on"
        lines += "Sound sent as it is: " + caps.passthrough.ifEmpty { listOf("nothing reported (stereo and multichannel PCM)") }.joinToString(", ")
        lines += "Memory Android gives Prism TV: ${caps.heapMb} MB"
        if (freeMb != null) lines += "Free storage: " + gb(freeMb)

        lines += ""
        lines += "THE TV, AS THE BOX SEES IT"
        if (noTv) {
            lines += "No TV is showing this box now (the TV is off, or an HDMI switch is on another box). Check again with the TV " +
                "showing this box: the HDR suggestions need it."
        } else {
            lines += "HDR: " + when {
                seen.tvHdr == null -> "not reported"
                seen.tvHdr.isEmpty() -> "none (SDR only)"
                else -> BoxCaps.Hdr.entries.filter { it in seen.tvHdr }.joinToString(", ") { it.title }
            }
            if (told == TvDolby.YES || told == TvDolby.NO) {
                lines += "Dolby Vision: you’ve said the TV " + (if (told == TvDolby.YES) "takes" else "doesn’t take") +
                    " it (Settings › Playback › The TV takes Dolby Vision), so Prism TV goes by that."
            }
            val biggest = caps.modes.maxByOrNull { it.width.toLong() * it.height }
            val rates = caps.refreshRates.map { hz(it) }.distinct()
            if (biggest != null || rates.isNotEmpty()) {
                lines += listOfNotNull(biggest?.let { "Picture: ${it.width} × ${it.height}" }, rates.takeIf { it.isNotEmpty() }?.let { "Refresh rates: " + it.joinToString(", ") + " Hz" })
                    .joinToString(" · ")
            }
            if (!seen.tvHdr.isNullOrEmpty()) {
                lines += when (val peak = caps.tvPeakNits) {
                    null -> "HDR brightness: the TV doesn’t state it."
                    else -> "HDR brightness the TV states: up to ${peak.roundToInt()} nits."
                }
            }
            if (caps.dvProfiles.isNotEmpty() && caps.tvDolby == false) {
                lines += "The box decodes Dolby Vision but the TV doesn’t say it takes it, so Dolby Vision films play in HDR10. An HDMI " +
                    "switch, a soundbar or an amplifier in between, or the TV’s HDMI input setting (often called Enhanced or Deep Colour), " +
                    "can hide it. If the TV does take it, set The TV takes Dolby Vision to Yes (Settings › Playback)."
            }
            if (caps.amlogic && caps.dvProfiles.isNotEmpty() && caps.tvDolby == true) {
                // the AM9 Pro, 24 Dec 2026: Android said the TV takes Dolby Vision and Prism TV used the Dolby Vision
                // decoder, but the box's own Dolby Vision mode had neither choice ticked, so the TV got HDR10
                lines += "On this Amlogic box, Dolby Vision also needs the box’s own Dolby Vision output: if Dolby Vision films " +
                    "show as HDR10 on the TV, pick Standard under Dolby Vision mode in the box’s Display settings."
            }
            if (caps.boxSwitches) {
                // the AM9 Pro, 24 Dec 2026: with both switching a film ended up at the wrong rate, and after Prism TV's own
                // switch Dolby Vision went out in the wrong colour format (a black picture)
                lines += "This box switches the TV’s frame rate itself (Automatic frame rate in its Display settings), so Prism TV " +
                    "gives it a moment first and switches only if the box hasn’t (Dolby Vision films are left to the box)."
            }
        }

        lines += ""
        lines += "THE NETWORK"
        lines += when {
            net?.mbps == null -> "Speed: couldn’t be measured (no answer from the speed test)"
            else -> "Speed: ${net.mbps.roundToInt()} Mbit/s down" + (net.pingMs?.let { ", $it ms to answer" } ?: "") +
                when {
                    net.mbps < 25 -> ". Enough for 1080p; 4K remuxes will stop to load."
                    net.mbps < SLOW_MBPS -> ". Enough for most 4K streams; large 4K remuxes may stop to load."
                    else -> ". Enough for 4K remuxes."
                }
        }
        net?.link?.let { link ->
            lines += "Connection: " + link.words +
                if (link.weak) ". Wi-Fi like this often can’t hold a 4K remux (60 to 110 Mbit/s) steady: a network cable, 5 GHz, or the box nearer the router helps." else "."
        }
        fitLine(values, net)?.let { lines += it }

        val summary = ArrayList<String>()
        summary += "Box: " + (if (caps.dvProfiles.isEmpty()) "no Dolby Vision decoder" else "Dolby Vision " + caps.dvProfiles.sorted().joinToString(", ")) +
            " · ${caps.heapMb} MB for Prism TV" + (freeMb?.let { " · ${gb(it)} free" } ?: "")
        summary += "TV: " + when {
            noTv -> "none is showing this box now"
            caps.tvHdr == null -> "HDR not reported"
            caps.tvHdr.isEmpty() -> "no HDR (SDR only)"
            else -> BoxCaps.Hdr.entries.filter { it in caps.tvHdr }.joinToString(", ") { it.title } +
                (if (!noTv && told == TvDolby.YES && seen.tvDolby != true) " (Dolby Vision as you said)" else "")
        } + (caps.modes.maxByOrNull { it.width.toLong() * it.height }?.takeIf { !noTv }?.let { " · ${it.width} × ${it.height}" } ?: "")
        summary += "Network: " + (net?.mbps?.let { "${it.roundToInt()} Mbit/s down" } ?: "not measured (the speed test didn’t answer)") +
            (net?.link?.let { " · " + if (it.wired) "wired" else "Wi-Fi" + (it.band?.let { b -> " $b" } ?: "") + if (it.weak) " (weak for 4K)" else "" } ?: "") +
            (fitLimit(values, net)?.let { " · sources up to ${it.roundToInt()} Mbit/s first" } ?: "")
        if (!noTv && caps.dvProfiles.isNotEmpty() && caps.tvDolby == false) summary += "Dolby Vision films play in HDR10: the TV doesn’t say it takes Dolby Vision."
        return Report(lines, suggestions(caps, values, net, freeMb, noTv), summary)
    }

    /** The most a source's average may be with this check's speed (Fit sources to my connection), or null. */
    private fun fitLimit(values: (String) -> String, net: Net?): Double? {
        val choice = values(SourceFit.ID)
        val speed = if (choice == SourceFit.MEASURED || choice.isEmpty()) net?.mbps?.roundToInt()?.toString().orEmpty() else values(SourceFit.SPEED)
        return SourceFit.limitMbit(choice, speed)
    }

    private fun fitLine(values: (String) -> String, net: Net?): String? {
        val limit = fitLimit(values, net) ?: return null
        val chosen = values(SourceFit.ID).toIntOrNull()
        return "Sources: those over ${limit.roundToInt()} Mbit/s on average go after the ones that fit, tagged TOO BIG (" +
            (if (chosen != null) "the $chosen Mbit/s chosen" else "60 % of this speed") + "; Settings › Sources › Fit sources to my connection)."
    }

    private fun suggestions(caps: BoxCaps, values: (String) -> String, net: Net?, freeMb: Long?, noTv: Boolean): List<Suggestion> {
        val out = ArrayList<Suggestion>()
        fun suggest(id: String, label: String, to: String, title: (String) -> String, why: String) {
            val now = values(id)
            if (now != to) out += Suggestion(id, label, now, title(now), to, title(to), why)
        }
        val onOff: (String) -> String = { if (it == "true") "On" else "Off" }

        // the picture: only with a TV to read
        if (!noTv) {
            if (caps.dvProfiles.isNotEmpty()) {
                suggest(DvMode.ID, "Dolby Vision", DvMode.AUTO.stored, { s -> DvMode.entries.firstOrNull { it.stored == s }?.title ?: s },
                    "Auto sends Dolby Vision when the TV takes it and the HDR10 picture when it doesn’t.")
            }
            if (caps.dv7As81 && caps.tvDolby == true) {
                suggest(DvPlan.CONVERT_7, "Profile 7 as 8.1", "true", onOff, "UHD Blu-ray remuxes play in Dolby Vision on this box’s decoder.")
            }
            if (caps.hdr10pAsDv) {
                suggest(DvPlan.HDR10P_TO_DV, "HDR10+ as Dolby Vision", "true", onOff, "The TV takes Dolby Vision but not HDR10+. Not yet tried on your boxes: turn it off if a film looks wrong.")
            }
            if (caps.dvAsHdr10p) {
                suggest(DvPlan.DV_TO_HDR10P, "Dolby Vision as HDR10+", "true", onOff, "The TV takes HDR10+ but not Dolby Vision. Not yet tried on your boxes: turn it off if a film looks wrong.")
            }
            if (caps.tvHdr?.isEmpty() == true) {
                suggest(ToneMap.ID, "HDR to SDR", ToneMap.AUTO.stored, { s -> ToneMap.entries.firstOrNull { it.stored == s }?.title ?: s },
                    "The TV shows no HDR: HDR films are turned into SDR on the box, so their colours aren’t washed out.")
            }
            // profile 5 only, never all Dolby Vision (the Kodi add-on's 0.99.126: some want it turned into HDR10)
            if (caps.dvProfiles.isNotEmpty() && caps.tvDolby == false && values(SourceFilters.HIDE_DV) != "true") {
                suggest(SourceFilters.HIDE_DV5, "Hide Dolby Vision without HDR10 (profile 5)", "true", onOff,
                    "The TV doesn’t say it takes Dolby Vision. Sources with Dolby Vision alone (most often profile 5) have no HDR10 picture underneath, so their colours may show wrong; those with HDR10 still play, in HDR10.")
            }
            val biggest = caps.modes.maxByOrNull { it.width.toLong() * it.height }
            if (biggest != null && biggest.height in 1..1080 && SourceFilters.most(values(SourceFilters.MAX_QUALITY)) == 0) {
                suggest(SourceFilters.MAX_QUALITY, "Highest quality", "1080p", ::mostTitle,
                    "The TV shows at most ${biggest.width} × ${biggest.height}: a 4K source brings four times the data for no more detail on it.")
            }
            // Match resolution by the kind of TV (Trung, 31 Dec 2026: off for a cheap TV with a good box, on for a high-end TV)
            if (caps.resolutionSwitching) tvKind(caps)?.let { (highEnd, why) ->
                val on = values(ResolutionMatch.ID) == "true"
                if (highEnd != on) suggest(ResolutionMatch.ID, "Match resolution", highEnd.toString(), onOff, why)
            }
            // not where the box switches the TV itself: two switchers can fight
            if (caps.rateSwitching && !caps.boxSwitches && values(RateMatch.ID) == RateMatch.OFF.stored) {
                suggest(RateMatch.ID, "Match frame rate", RateMatch.START_STOP.stored, { s -> RateMatch.entries.firstOrNull { it.stored == s }?.title ?: s },
                    "The TV offers " + caps.refreshRates.map { hz(it) }.distinct().joinToString(", ") + " Hz: films play at their own rate, without judder.")
            }
        }

        // the video the box can't decode itself: such a source would stutter or fall back to a slower player
        caps.videoDecoders?.let { kinds ->
            if ("AV1" !in kinds) {
                suggest(SourceFilters.HIDE_AV1, "Hide AV1 sources", "true", onOff,
                    "This box has no AV1 decoder of its own: an AV1 source would be decoded by the processor, too slowly for 4K.")
            }
            if ("VVC" !in kinds) {
                suggest(SourceFilters.HIDE_VVC, "Hide VVC (H.266) sources", "true", onOff,
                    "This box has no VVC decoder of its own, so VVC sources don’t play smoothly on it.")
            }
        }

        // the sound: plain surround made Dolby for a soundbar, where the box can (his default, turned off)
        if (caps.answer(BoxCaps.CONVERT) == "true" && values(PlayerSetup.DOWNMIX) != "true" && values(AudioConvert.ID) == AudioConvert.OFF.stored) {
            suggest(AudioConvert.ID, "Surround AAC for soundbars", AudioConvert.EAC3.stored, { s -> AudioConvert.entries.firstOrNull { it.stored == s }?.title ?: s },
                "Most streams’ surround sound is AAC, which a soundbar on the TV’s ARC plays only as stereo; made Dolby Digital Plus on the way out, it plays in full.")
        }

        // the buffer: within the memory Android gives Prism TV, and more ahead on a slow network
        val memory = values(PlayerSetup.BUF_MEMORY).toIntOrNull()
        if (memory != null && memory > caps.heapMb / 3) {
            suggest(PlayerSetup.BUF_MEMORY, "Memory for the buffer", "auto", { if (it == "auto") "Auto" else "$it MB" },
                "$memory MB is more than this box can spare (it gives Prism TV ${caps.heapMb} MB); too much makes Android close Prism TV.")
        }
        val mbps = net?.mbps
        if (mbps != null && mbps < SLOW_MBPS) {
            if ((values(PlayerSetup.BUF_AHEAD).toIntOrNull() ?: 0) < 120) {
                suggest(PlayerSetup.BUF_AHEAD, "Load ahead", "120", { "$it s" }, "At ${mbps.roundToInt()} Mbit/s, more loaded ahead rides out slow moments.")
            }
            if ((values(PlayerSetup.BUF_START).toDoubleOrNull() ?: 0.0) < 5.0) {
                suggest(PlayerSetup.BUF_START, "Load before starting", "5", { "$it s" }, "A slower start, then fewer stops to load.")
            }
            if ((values(PlayerSetup.BUF_STALL).toDoubleOrNull() ?: 0.0) < 10.0) {
                suggest(PlayerSetup.BUF_STALL, "Load after a stall", "10", { "$it s" }, "After a stop, enough is loaded that it doesn’t stop again at once.")
            }
        }

        // the network: the disk cache where there is room, one connection where the link is fast
        if (freeMb != null && freeMb >= CACHE_FREE_MB && values(NetworkSetup.CACHE_ID) == DiskCache.OFF.stored) {
            suggest(NetworkSetup.CACHE_ID, "Disk cache", DiskCache.AUTO.stored, { s -> DiskCache.entries.firstOrNull { it.stored == s }?.title ?: s },
                "The box has ${gb(freeMb)} free: going back plays from the box instead of loading again.")
        }
        if (mbps != null && mbps < SLOW_4K_MBPS && SourceFilters.most(values(SourceFilters.MAX_QUALITY)).let { it == 0 || it > 1080 }) {
            suggest(SourceFilters.MAX_QUALITY, "Highest quality", "1080p", ::mostTitle,
                "At ${mbps.roundToInt()} Mbit/s most 4K sources stop to load; 1080p ones play straight through.")
        }
        if (mbps != null && values(SourceFit.ID) == SourceFit.OFF) {
            suggest(SourceFit.ID, "Fit sources to my connection", SourceFit.MEASURED, { s -> SourceFit.CHOICES.firstOrNull { it.first == s }?.second ?: s },
                "Sources too big for ${mbps.roundToInt()} Mbit/s go after those that fit, so a film doesn’t stop to load.")
        }
        // one connection on a fast link (Nuvio's default): each extra connection's piece waits for the server first,
        // and on the AM9 Pro (23 Dec 2026, two connections) a 109 Mbit/s film took 8.6 s to start against Nuvio's 2.4 s
        if (mbps != null && mbps >= FAST_MBPS && (values(NetworkSetup.CONNECTIONS_ID).toIntOrNull() ?: 1) > 1) {
            suggest(NetworkSetup.CONNECTIONS_ID, "Connections per video", "1", { CONNECTION_WORDS[it] ?: it },
                "One connection is plenty at ${mbps.roundToInt()} Mbit/s, and big films start sooner on it.")
        }
        return out
    }

    /** A stated peak from this (nits) counts as a high-end TV's: a first guess, to be set by real TVs' readings (EDIDs are rough). */
    const val HIGH_END_NITS = 600f
    /** A stated black under this (nits) counts as an OLED's (an OLED panel's EDID seen: 0.0047); as the Kodi add-on. */
    const val OLED_BLACK_NITS = 0.005f
    /** A mode at this rate or more (Hz): 100 or 120 Hz, a high-end TV's (a box lists only what it can send too: the Shield none). */
    const val HIGH_RATE_HZ = 99f

    /**
     * Whether the TV looks high-end (true) or cheaper (false), with why, for Match resolution (the same rules as the Kodi
     * add-on, 31 Dec 2026): a TV that shows at most 1080p or no HDR is a cheaper one; else the HDR brightness it states
     * over HDMI (an OLED's black, or [HIGH_END_NITS] and up; less: cheaper); a TV that states none: 100 or 120 Hz and
     * Dolby Vision or HDR10+ is high-end, neither a cheaper one, one of the two no tip (null).
     */
    internal fun tvKind(caps: BoxCaps): Pair<Boolean, String>? {
        val biggest = caps.modes.maxByOrNull { it.width.toLong() * it.height } ?: return null
        val shieldNote = if (caps.shield) " On a 2019 Shield, its AI upscaling is then left out for those videos." else ""
        val black = caps.tvBlackNits
        val peak = caps.tvPeakNits
        return when {
            biggest.height <= 1080 -> false to "The TV shows at most 1080p: there is little to upscale, and a switch only blanks the screen for a moment."
            caps.tvHdr?.isEmpty() == true -> false to "The TV shows no HDR, as cheaper TVs: a good box upscales better, without the black moment."
            black != null && black < OLED_BLACK_NITS -> true to "The TV states an OLED’s deep black: it upscales 1080p and smaller videos better than the box." + shieldNote
            peak == null -> {
                val fast = caps.modes.any { it.rate >= HIGH_RATE_HZ }
                val formats = caps.tvHdr.orEmpty().any { it == BoxCaps.Hdr.DOLBY_VISION || it == BoxCaps.Hdr.HDR10_PLUS }
                when {
                    fast && formats -> true to "The TV takes 100 or 120 Hz and Dolby Vision or HDR10+, as high-end TVs do: it upscales 1080p and smaller videos better than the box." + shieldNote
                    !fast && !formats -> false to "This box and TV offer no 100 or 120 Hz, and the TV shows neither Dolby Vision nor HDR10+, as cheaper TVs: a good box upscales better, without the black moment."
                    else -> null
                }
            }
            peak >= HIGH_END_NITS -> true to "The TV states up to ${peak.roundToInt()} nits in HDR, as high-end TVs do: it upscales 1080p and smaller videos better than the box." + shieldNote
            else -> false to "The TV states only ${peak.roundToInt()} nits in HDR, as cheaper TVs do: a good box upscales better, without the black moment."
        }
    }

    /**
     * The settings the check can change (its suggestions'): "Back to Prism TV's defaults" puts only these back, so
     * accounts, rows and looks stay as they are (Trung, 23 Dec 2026: "an option to revert to the default settings / or
     * previous settings. Especially for the recommend sorting for the sources").
     */
    val IDS = listOf(
        DvMode.ID, DvPlan.CONVERT_7, DvPlan.HDR10P_TO_DV, DvPlan.DV_TO_HDR10P, ToneMap.ID, RateMatch.ID, ResolutionMatch.ID, PlayerSetup.BUF_MEMORY,
        PlayerSetup.BUF_AHEAD, PlayerSetup.BUF_START, PlayerSetup.BUF_STALL, NetworkSetup.CACHE_ID, NetworkSetup.CONNECTIONS_ID, SourceFit.ID,
        SourceFilters.HIDE_DV5, SourceFilters.HIDE_AV1, SourceFilters.HIDE_VVC, SourceFilters.MAX_QUALITY, AudioConvert.ID,
    )

    private fun mostTitle(s: String): String = SourceFilters.MOST.firstOrNull { it.first == s }?.second ?: "Any"

    /** Where the settings as they were before the check last changed them are kept, for "Put back what I changed". */
    const val UNDO = "caps_undo"

    /** [before] (id -> the value it had) as one stored text. */
    fun undoText(before: Map<String, String>): String = before.entries.joinToString(RS) { it.key + US + it.value }

    /** The kept settings, read back; an empty or broken text: none. */
    fun undoOf(text: String): Map<String, String> = text.split(RS).mapNotNull { e ->
        val i = e.indexOf(US)
        if (i <= 0) null else e.substring(0, i) to e.substring(i + 1)
    }.toMap()

    private const val RS = "\u001E"
    private const val US = "\u001F"

    /** The report's headings as its pages' names. */
    private val TITLES = mapOf("THE BOX" to "The box", "THE TV, AS THE BOX SEES IT" to "The TV, as the box sees it", "THE NETWORK" to "The network")

    private val CONNECTION_WORDS = mapOf("1" to "One", "2" to "Two", "3" to "Three", "4" to "Four")

    private fun hz(rate: Float): String {
        val r = (rate * 1000).roundToInt() / 1000.0
        return if (r == r.roundToInt().toDouble()) r.roundToInt().toString() else String.format(Locale.ROOT, "%.3f", r).trimEnd('0').trimEnd('.')
    }

    private fun gb(mb: Long): String = if (mb >= 1024) String.format(Locale.ROOT, "%.0f GB", mb / 1024.0) else "$mb MB"

    /** The speed test's address: Cloudflare's public one (nothing of the box or its owner is sent). */
    private const val SPEED = "https://speed.cloudflare.com/__down?bytes="

    /**
     * Measures the network: a small answer's time (the best of three), then how fast downloads come in over [streams]
     * connections at once for [maxMs], counted from each one's first byte (a single download, timed from before its
     * connection, read 10 Mbit/s on his SHIELD where 270 was right, 23 Dec 2026). Null fields where nothing answered.
     * Blocking.
     */
    fun measure(streams: Int = 4, maxMs: Long = 6_000L): Net {
        fun open(n: Long): HttpURLConnection = (URL(SPEED + n).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "PrismTV")
        }
        val ping = (1..3).mapNotNull {
            runCatching {
                val c = open(0)
                c.connect()
                val t0 = System.nanoTime()
                c.inputStream.use { it.readBytes() }
                ((System.nanoTime() - t0) / 1_000_000).also { c.disconnect() }
            }.getOrNull()
        }.minOrNull()
        val got = java.util.concurrent.atomic.AtomicLong()
        val firstByte = java.util.concurrent.atomic.AtomicLong(Long.MAX_VALUE)
        val stop = System.nanoTime() + (maxMs + 4_000) * 1_000_000
        val workers = (1..streams).map {
            Thread {
                val buf = ByteArray(64 * 1024)
                while (System.nanoTime() < stop) {
                    val ok = runCatching {
                        val c = open(CHUNK)
                        try {
                            c.inputStream.use { input ->
                                while (System.nanoTime() < stop) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    firstByte.accumulateAndGet(System.nanoTime()) { a, b -> minOf(a, b) }
                                    got.addAndGet(n.toLong())
                                }
                            }
                        } finally {
                            c.disconnect()
                        }
                    }.isSuccess
                    if (!ok) break
                }
            }.apply { isDaemon = true; start() }
        }
        // counted for maxMs from the first byte (connections take their time to open first)
        while (System.nanoTime() < stop) {
            val first = firstByte.get()
            if (first != Long.MAX_VALUE && System.nanoTime() - first >= maxMs * 1_000_000) break
            if (workers.none { it.isAlive }) break
            Thread.sleep(50)
        }
        val bytes = got.get()
        val first = firstByte.get()
        val secs = if (first == Long.MAX_VALUE) 0.0 else (System.nanoTime() - first) / 1e9
        val mbps = if (bytes < MIN_BYTES || secs <= 0.5) null else bytes * 8 / secs / 1e6
        return Net(mbps, ping)
    }

    /** One download's size (the test asks again while there's time) and the least that counts as a measure. */
    private const val CHUNK = 25_000_000L
    private const val MIN_BYTES = 2_000_000L
}
