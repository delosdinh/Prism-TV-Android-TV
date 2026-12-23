package com.prismtv.core.play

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
    /** The network as measured: [mbps] one download's speed, [pingMs] a small answer's time (null: not measured). */
    data class Net(val mbps: Double?, val pingMs: Long?)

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

    class Report(val lines: List<String>, val suggestions: List<Suggestion>)

    /** A speed this low (Mbit/s) wants more loaded ahead: a 4K remux runs at 40 to 80. */
    const val SLOW_MBPS = 40.0
    /** A link this fast has room for a second connection to a debrid server that caps each one. */
    const val FAST_MBPS = 150.0
    /** Free storage (MB) from which the disk cache's Auto (a tenth of it) is worth having. */
    const val CACHE_FREE_MB = 8_000L

    /**
     * The report: [caps] as read now, [values] the settings (id -> stored), [net] the network measured (null: not),
     * [freeMb] the storage free where the disk cache lives (null: unknown).
     */
    fun report(caps: BoxCaps, values: (String) -> String, net: Net?, freeMb: Long?): Report {
        val lines = ArrayList<String>()
        val noTv = !caps.tvConnected || (caps.tvHdr == null && caps.modes.isEmpty() && caps.refreshRates.isEmpty())

        lines += "THE BOX"
        lines += if (caps.dvProfiles.isEmpty()) "Dolby Vision decoder: none"
        else "Dolby Vision decoder: profile" + (if (caps.dvProfiles.size > 1) "s " else " ") + caps.dvProfiles.sorted().joinToString(", ")
        if (caps.dovi) lines += "Prism TV’s Dolby Vision tools: in the app for this box (profile 7 and HDR10+ conversions)"
        lines += "Tunnelled playback: " + if (caps.tunnelling) "yes" else "no"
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
                caps.tvHdr == null -> "not reported"
                caps.tvHdr.isEmpty() -> "none (SDR only)"
                else -> BoxCaps.Hdr.entries.filter { it in caps.tvHdr }.joinToString(", ") { it.title }
            }
            val biggest = caps.modes.maxByOrNull { it.width.toLong() * it.height }
            val rates = caps.refreshRates.map { hz(it) }.distinct()
            if (biggest != null || rates.isNotEmpty()) {
                lines += listOfNotNull(biggest?.let { "Picture: ${it.width} × ${it.height}" }, rates.takeIf { it.isNotEmpty() }?.let { "Refresh rates: " + it.joinToString(", ") + " Hz" })
                    .joinToString(" · ")
            }
            if (caps.dvProfiles.isNotEmpty() && caps.tvDolby == false) {
                lines += "The box decodes Dolby Vision but the TV doesn’t say it takes it, so Dolby Vision films play in HDR10. An HDMI " +
                    "switch, or the TV’s HDMI input setting (often called Enhanced or Deep Colour), can hide it."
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

        return Report(lines, suggestions(caps, values, net, freeMb, noTv))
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
            if (caps.rateSwitching && values(RateMatch.ID) == RateMatch.OFF.stored) {
                suggest(RateMatch.ID, "Match frame rate", RateMatch.START_STOP.stored, { s -> RateMatch.entries.firstOrNull { it.stored == s }?.title ?: s },
                    "The TV offers " + caps.refreshRates.map { hz(it) }.distinct().joinToString(", ") + " Hz: films play at their own rate, without judder.")
            }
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

        // the network: the disk cache where there is room, a second connection where the link is fast
        if (freeMb != null && freeMb >= CACHE_FREE_MB && values(NetworkSetup.CACHE_ID) == DiskCache.OFF.stored) {
            suggest(NetworkSetup.CACHE_ID, "Disk cache", DiskCache.AUTO.stored, { s -> DiskCache.entries.firstOrNull { it.stored == s }?.title ?: s },
                "The box has ${gb(freeMb)} free: going back plays from the box instead of loading again.")
        }
        if (mbps != null && mbps >= FAST_MBPS && values(NetworkSetup.CONNECTIONS_ID) == "1") {
            suggest(NetworkSetup.CONNECTIONS_ID, "Connections per video", "2", { CONNECTION_WORDS[it] ?: it },
                "Your link has room for two: a debrid server that caps each connection gives more over two.")
        }
        return out
    }

    private val CONNECTION_WORDS = mapOf("1" to "One", "2" to "Two", "3" to "Three", "4" to "Four")

    private fun hz(rate: Float): String {
        val r = (rate * 1000).roundToInt() / 1000.0
        return if (r == r.roundToInt().toDouble()) r.roundToInt().toString() else String.format(Locale.ROOT, "%.3f", r).trimEnd('0').trimEnd('.')
    }

    private fun gb(mb: Long): String = if (mb >= 1024) String.format(Locale.ROOT, "%.0f GB", mb / 1024.0) else "$mb MB"

    /** The speed test's address: Cloudflare's public one (nothing of the box or its owner is sent). */
    private const val SPEED = "https://speed.cloudflare.com/__down?bytes="

    /**
     * Measures the network: a small answer's time, then how fast a download of up to [bytes] comes in, given up after
     * [maxMs] (the speed is what came in by then). Null fields where nothing answered. Blocking.
     */
    fun measure(bytes: Long = 25_000_000L, maxMs: Long = 8_000L): Net {
        fun open(n: Long): HttpURLConnection = (URL(SPEED + n).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("User-Agent", "PrismTV")
        }
        val ping = runCatching {
            val c = open(0)
            val t0 = System.nanoTime()
            c.inputStream.use { it.readBytes() }
            ((System.nanoTime() - t0) / 1_000_000).also { c.disconnect() }
        }.getOrNull()
        val mbps = runCatching {
            val c = open(bytes)
            var got = 0L
            val t0 = System.nanoTime()
            val stop = t0 + maxMs * 1_000_000
            c.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (System.nanoTime() < stop) {
                    val n = input.read(buf)
                    if (n < 0) break
                    got += n
                }
            }
            c.disconnect()
            val secs = (System.nanoTime() - t0) / 1e9
            if (got < 256 * 1024 || secs <= 0) null else got * 8 / secs / 1e6
        }.getOrNull()
        return Net(mbps, ping)
    }
}
