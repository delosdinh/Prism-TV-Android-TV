package com.prismtv.core.sources

import com.prismtv.core.net.Http
import com.prismtv.core.stremio.Addon
import com.prismtv.core.stremio.Stream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.ln

/**
 * A stream with what the source list shows and sorts by (the add-on's sources.describe): resolution, the source
 * (Remux, Blu-ray, WEB...), Dolby Vision or HDR, the sound, the size, whether the debrid service has it ready.
 */
data class Source(
    val stream: Stream,
    /** Its place in its add-on's own list, add-on by add-on (the "Add-on order"). */
    val order: Int,
    val resolution: Int,
    val cam: Boolean,
    val dv: Boolean,
    val hdr10plus: Boolean,
    val hdr: Boolean,
    val source: String,
    val audio: List<String>,
    val channels: String,
    val atmos: Boolean,
    val codec: String,
    /** Ready to play at the debrid service: true, false (it would have to download first), or null (not said). */
    val cached: Boolean?,
    val service: String,
    val bytes: Long,
    val multiAudio: Boolean,
    /** The file's name, or the first line of its description. */
    val release: String,
    val tags: List<String>,
    val tenBit: Boolean = false,
    val imax: Boolean = false,
    val usenet: Boolean = false,
    /** Dolby Vision profile 7 (a Blu-ray's two layers): many boxes play only its HDR10 base. */
    val dv7: Boolean = false,
) {
    val quality: String get() = when {
        resolution >= 2160 -> "4K"
        resolution > 0 -> "${resolution}p"
        else -> ""
    }

    /** The resolution's pill: 4K, 1080p, 720p or SD. */
    val pill: String get() = when {
        resolution >= 2160 -> "4K"
        resolution >= 1080 -> "1080p"
        resolution >= 720 -> "720p"
        else -> "SD"
    }

    val size: String get() = when {
        bytes <= 0 -> ""
        bytes >= GB -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / GB.toDouble())
        else -> "${bytes / MB} MB"
    }

    /** Cached, Not cached (the service would download it first) or the service alone (the skin's words). */
    val status: String get() = when (cached) {
        true -> if (service.isNotEmpty()) "Cached · $service" else "Cached"
        false -> if (service.isNotEmpty()) "Not cached · $service" else "Not cached"
        null -> service
    }

    /** The row's name for its quality (the skin's): 4K UHD (2160p), Full HD (1080p), HD (720p), SD. */
    val qualityName: String get() = when {
        resolution >= 2160 -> "4K UHD (2160p)"
        resolution >= 1440 -> "QHD (1440p)"
        resolution >= 1080 -> "Full HD (1080p)"
        resolution >= 720 -> "HD (720p)"
        resolution > 0 -> "SD"
        else -> "Unknown quality"
    }

    /** The coloured tags under the row, in the skin's order and colours (windows.source_tags). */
    val chips: List<Chip>
        get() {
            val text = listOf(stream.name, stream.description, stream.filename).joinToString(" ").uppercase()
            val sound = audio.joinToString(" ")
            val hdr10 = hdr && !hdr10plus && "HDR10" in text
            val on = mapOf(
                "usenet" to usenet, "dv7" to (dv && dv7), "dv" to (dv && !dv7), "hdr10p" to hdr10plus, "hdr10" to hdr10,
                "hdr" to (hdr && !hdr10 && !hdr10plus), "remux" to (source == "remux"), "bluray" to (source == "bluray"),
                "web" to (source == "web-dl" || source == "webrip"), "imax" to imax, "atmos" to ("Atmos" in sound),
                "truehd" to ("TrueHD" in sound), "dtsx" to ("DTS:X" in sound), "dtshd" to ("DTS-HD" in sound), "ddp" to ("DD+" in sound),
                "ch71" to (channels == "7.1"), "ch51" to (channels == "5.1"), "hevc" to (codec == "HEVC"), "av1" to (codec == "AV1"),
                "avc" to (codec == "AVC"), "tenbit" to tenBit, "multi" to multiAudio,
            )
            return Chip.ORDER.filter { on[it] == true }.mapNotNull { Chip.STYLE[it] }
        }

    /** The suggested order, most important first (sources.score, his list of 16 Nov 2026). */
    val score: List<Double>
        get() {
            val direct = cached == null && stream.url.isNotEmpty()
            val playable = if (cam) 0.0 else if (cached == true || direct) 2.0 else 0.0
            val src = (SOURCE_RANK[source] ?: 0.0)
            val picture = if (dv) 2.0 else if (hdr10plus) 1.5 else if (hdr) 1.0 else 0.0
            val sound = if ("DTS:X" in audio) 2.0 else if (atmos) 1.0 else 0.0
            val ch = when (channels) {
                "7.1" -> 2.0
                "5.1" -> 1.0
                else -> 0.0
            }
            val gb = bytes / GB.toDouble()
            // size counts in steps of a quarter (a clearly larger file wins), then exactly as the last word
            val step = if (gb >= 1) (ln(gb) / ln(1.25)).toInt().toDouble() else -1.0
            return listOf(playable, RES_RANK[resolution] ?: 0.0, src, step, picture, ch, sound, Math.round(gb * 100) / 100.0)
        }

    companion object {
        private const val GB = 1024L * 1024 * 1024
        private const val MB = 1024L * 1024
        private val SOURCE_RANK = mapOf("remux" to 4.0, "bluray" to 3.0, "web-dl" to 2.0, "webrip" to 1.5, "hdtv" to 1.0)
        private val RES_RANK = mapOf(2160 to 4.0, 1440 to 3.5, 1080 to 3.0, 720 to 2.0, 480 to 1.0)
    }
}

/** One of a source's coloured tags: its words, its colour (ARGB) and whether its words are dark. */
data class Chip(val label: String, val colour: Long, val dark: Boolean) {
    companion object {
        val STYLE = mapOf(
            "dv" to Chip("DV", 0xFF8E44EC, false), "hdr10p" to Chip("HDR10+", 0xFFE8862A, false), "hdr10" to Chip("HDR10", 0xFFE8862A, false),
            "hdr" to Chip("HDR", 0xFFE8862A, false), "remux" to Chip("REMUX", 0xFFD9434B, false), "bluray" to Chip("BLURAY", 0xFF5864D6, false),
            "web" to Chip("WEB-DL", 0xFF4B5563, false), "hevc" to Chip("HEVC", 0xFF6B7280, false), "av1" to Chip("AV1", 0xFF6B7280, false),
            "avc" to Chip("AVC", 0xFF6B7280, false), "tenbit" to Chip("10-BIT", 0xFF6B7280, false), "atmos" to Chip("ATMOS", 0xFF22A9A6, false),
            "truehd" to Chip("TrueHD", 0xFFF2F2F7, true), "dtsx" to Chip("DTS:X", 0xFFF2F2F7, true), "dtshd" to Chip("DTS-HD", 0xFFD1D5DB, true),
            "ddp" to Chip("DD+", 0xFFAEB4BE, true), "ch71" to Chip("7.1", 0xFF374151, false), "ch51" to Chip("5.1", 0xFF374151, false),
            "multi" to Chip("MULTI", 0xFF374151, false), "dv7" to Chip("DV P7", 0xFF8E44EC, false), "imax" to Chip("IMAX", 0xFF0F766E, false),
            "usenet" to Chip("USENET", 0xFF4B5563, false),
        )
        val ORDER = listOf(
            "usenet", "dv7", "dv", "hdr10p", "hdr10", "hdr", "remux", "bluray", "web", "imax", "atmos", "truehd", "dtsx",
            "dtshd", "ddp", "ch71", "ch51", "hevc", "av1", "avc", "tenbit", "multi",
        )
    }
}

/** Finding and ordering streams from the person's Stremio-protocol add-ons (the add-on's sources.py). */
object Sources {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val RES = listOf(2160 to rx("""\b(2160p|4k|uhd)\b"""), 1440 to rx("""\b1440p\b"""), 1080 to rx("""\b(1080p|1080i|fhd)\b"""), 720 to rx("""\b720p\b"""), 480 to rx("""\b(576p|480p|sd)\b"""))
    private val CAM = rx("""\b(cam|camrip|hdcam|ts|telesync|hdts|tc|telecine|scr|screener|dvdscr)\b""")
    private val DV = rx("""\b(dv|dovi|dolby[ .-]?vision)\b""")
    private val HDR10P = rx("""\bhdr10(\+|plus|p)""")
    private val HDR = rx("""\b(hdr10|hdr|hlg)\b""")
    private val SOURCES = listOf(
        "remux" to rx("""\bremux\b"""),
        "bluray" to rx("""\b(blu[ .-]?ray|bdrip|brrip|bd25|bd50|uhd[ .-]?bd)\b"""),
        "web-dl" to rx("""\bweb[ .-]?dl\b|\bweb\b"""),
        "webrip" to rx("""\bweb[ .-]?rip\b"""),
        "hdtv" to rx("""\b(hdtv|pdtv)\b"""),
    )
    private val SOURCE_NAMES = mapOf("remux" to "Remux", "bluray" to "Blu-ray", "web-dl" to "WEB-DL", "webrip" to "WEBRip", "hdtv" to "HDTV")
    private val HYBRID = rx("""\bhybrid\b""")
    private val AUDIO = listOf(
        "Atmos" to rx("""\batmos\b"""), "TrueHD" to rx("""\btrue[ .-]?hd\b"""), "DTS:X" to rx("""\bdts[ .:-]?x\b"""),
        "DTS-HD MA" to rx("""\bdts[ .-]?hd([ .-]?ma)?\b"""), "DD+" to rx("""(\bddp|\bdd\+|\be-?ac-?3\b|dolby digital plus)"""),
        "DTS" to rx("""\bdts\b"""), "DD" to rx("""\b(dd|ac-?3|dolby digital)\b"""), "AAC" to rx("""\baac\b"""),
    )
    private val CHANNELS = Regex("""(?<!\d)([257])[ .]([01])(?!\d)""")
    private val CODEC = listOf("AV1" to rx("""\bav1\b"""), "HEVC" to rx("""\b(hevc|x265|h\.?265)\b"""), "AVC" to rx("""\b(avc|x264|h\.?264)\b"""))
    private val CACHED = rx("""(⚡|\[(rd|ad|pm|tb|dl|ed|oc|pkp|sr)\+\]|\binstant\b|\bcached\b)""")
    private val UNCACHED = rx("""(⏳|❌|\[(rd|ad|pm|tb|dl|ed|oc|pkp|sr) ?download\]|\buncached\b|not cached|not ready)""")
    private val SERVICES = listOf(
        "TorBox" to rx("""\b(torbox|tb)\b"""), "Real-Debrid" to rx("""\b(real[ -]?debrid|rd)\b"""), "AllDebrid" to rx("""\b(alldebrid|ad)\b"""),
        "Premiumize" to rx("""\b(premiumize|pm)\b"""), "Debrid-Link" to rx("""\bdebrid[ -]?link\b"""), "Easynews" to rx("""\beasynews\b"""),
        "StremThru" to rx("""\bstremthru\b"""),
    )
    private val SIZE = rx("""(\d+(?:[.,]\d+)?)\s*(TB|GB|GiB|MB|MiB)\b(?!\s*/\s*s\b)""")
    private val TEN_BIT = rx("""\b(10[ .-]?bit|hi10p?)\b""")
    private val IMAX = rx("""\bimax\b""")
    private val USENET = rx("""\b(usenet|nzb|easynews)\b""")
    private val DV7 = rx("""\b(dv|dovi)[ .-]?(p|profile[ .-]?)7\b|\bprofile[ .-]?7\b|\bfel\b""")
    private val MULTI = rx("""\b(multi(?![ .-]?sub)|dual[ .-]?audio)\b""")

    /** Symbols a TV font may not draw (emoji, flags, dingbats), and the separators they leave behind. */
    fun clean(text: String): String = text.split('\n').map { line ->
        line.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{2300}-\\x{23FF}\\x{2190}-\\x{21FF}\\x{FE00}-\\x{FE0F}\\x{200B}-\\x{200F}\\x{20E3}]"), " ")
            .replace(Regex("[ \\t]*[|/·•](?:[ \\t]*[|/·•])+[ \\t]*"), " · ")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim(' ', '\t', '|', '/', '·', '•', ',', '-')
    }.filter { it.isNotEmpty() }.joinToString("\n")

    private fun bytesOf(value: String, unit: String): Long {
        val v = value.replace(',', '.').toDoubleOrNull() ?: return 0
        val k = when (unit.uppercase()) {
            "TB" -> 1024.0 * 1024 * 1024 * 1024
            "GB", "GIB" -> 1024.0 * 1024 * 1024
            else -> 1024.0 * 1024
        }
        return (v * k).toLong()
    }

    fun describe(s: Stream, order: Int = 0): Source {
        val raw = listOf(s.name, s.description, s.filename).joinToString(" ")
        val text = raw.replace('_', ' ')
        val res = RES.firstOrNull { it.second.containsMatchIn(text) }?.first ?: 0
        val bytes = if (s.size > 0) s.size else SIZE.find(text)?.let { bytesOf(it.groupValues[1], it.groupValues[2]) } ?: 0
        val source = SOURCES.firstOrNull { it.second.containsMatchIn(text) }?.first ?: ""
        val audio = AUDIO.filter { it.second.containsMatchIn(text) }.map { it.first }.toMutableList()
        if ("TrueHD" in audio && "Atmos" in audio) {
            audio.remove("TrueHD")
            audio[audio.indexOf("Atmos")] = "TrueHD Atmos"
        }
        if ("Atmos" in audio && "DD+" in audio) {
            audio.remove("DD+")
            audio[audio.indexOf("Atmos")] = "DD+ Atmos"
        }
        for ((weaker, stronger) in listOf("DTS" to "DTS-HD MA", "DTS" to "DTS:X", "DD" to "DD+")) {
            if (weaker in audio && stronger in audio) audio.remove(weaker)
        }
        val channels = CHANNELS.findAll(text).map { it.groupValues[1] + "." + it.groupValues[2] }.maxOrNull() ?: ""
        // "not cached" has the word cached in it: the not-ready marks are looked for first
        val cached = if (UNCACHED.containsMatchIn(raw)) false else if (CACHED.containsMatchIn(raw)) true else null
        val dv = DV.containsMatchIn(text)
        val hdr10p = HDR10P.containsMatchIn(text)
        val hybrid = HYBRID.containsMatchIn(text)
        val two = audio.take(2)
        val codec = CODEC.firstOrNull { it.second.containsMatchIn(text) }?.first ?: ""
        val multi = MULTI.containsMatchIn(text)
        val tags = buildList {
            if (source.isNotEmpty()) add((if (hybrid) "Hybrid " else "") + SOURCE_NAMES.getValue(source))
            when {
                dv -> add("Dolby Vision" + if (hdr10p) " · HDR10+" else "")
                hdr10p -> add("HDR10+")
                HDR.containsMatchIn(text) -> add("HDR")
            }
            if (two.isNotEmpty()) add(two[0] + if (channels.isNotEmpty()) " $channels" else "") else if (channels.isNotEmpty()) add(channels)
            if (codec == "AV1" || codec == "AVC") add(codec)
            if (multi) add("Multi-audio")
        }
        return Source(
            stream = s, order = order, resolution = res, cam = CAM.containsMatchIn(text), dv = dv, hdr10plus = hdr10p,
            hdr = HDR.containsMatchIn(text) || hdr10p, source = if (hybrid && source.isEmpty()) "remux" else source,
            audio = two, channels = channels, atmos = two.any { "Atmos" in it || it == "DTS:X" }, codec = codec, cached = cached,
            service = SERVICES.firstOrNull { it.second.containsMatchIn(raw) }?.first ?: "", bytes = bytes, multiAudio = multi,
            release = clean(s.filename).ifEmpty { clean(s.description).substringBefore('\n') }, tags = tags,
            tenBit = TEN_BIT.containsMatchIn(text), imax = IMAX.containsMatchIn(text), usenet = USENET.containsMatchIn(raw),
            dv7 = dv && DV7.containsMatchIn(text),
        )
    }

    /** The source list's filters (sources.FILTERS). */
    val FILTERS = listOf("all" to "All", "4k" to "4K", "1080" to "1080p", "720" to "720p", "sd" to "SD", "dv" to "DV", "hdr" to "HDR", "remux" to "Remux", "atmos" to "Atmos", "cached" to "Cached")

    fun matches(s: Source, key: String): Boolean = when (key) {
        "4k" -> s.resolution >= 2160
        "1080" -> s.resolution in 1080 until 2160
        "720" -> s.resolution in 720 until 1080
        "sd" -> s.resolution < 720
        "dv" -> s.dv
        "hdr" -> s.hdr || s.dv
        "remux" -> s.source == "remux"
        "atmos" -> s.atmos
        "cached" -> s.cached == true
        else -> true
    }

    private val BY_SCORE = Comparator<Source> { a, b ->
        val x = a.score
        val y = b.score
        for (i in x.indices) {
            val c = y[i].compareTo(x[i])
            if (c != 0) return@Comparator c
        }
        a.order.compareTo(b.order)
    }

    /**
     * The list in the recommended order (sources.arrange): the best first; an entry with neither a resolution nor a
     * size (a notice, a bare link) at the very end; a cam never ahead of a real copy.
     */
    fun arrange(all: List<Source>, filter: String = "all"): List<Source> {
        val shown = all.filter { matches(it, filter) }
        val vague = shown.filter { it.resolution == 0 && it.bytes == 0L }
        val firm = if (vague.size < shown.size) shown - vague.toSet() else shown
        return firm.sortedWith(BY_SCORE) + if (firm === shown) emptyList() else vague.sortedBy { it.order }
    }

    /** One add-on's answer: its name, its streams, and whether it answered at all. */
    data class Found(val addon: String, val sources: List<Source>, val answered: Boolean)

    /**
     * Asks every add-on that gives streams for this title, all at once (each at most [waitS] seconds): a film's IMDb
     * id, or an episode's "tt…:season:episode". [manifests] keeps the add-ons read before.
     */
    fun find(http: Http, links: List<String>, type: String, imdb: String, season: Int? = null, episode: Int? = null, manifests: MutableMap<String, Addon> = mutableMapOf(), waitS: Long = 20): List<Found> {
        if (imdb.isEmpty() || links.isEmpty()) return emptyList()
        val id = Addon.streamId(type, imdb, season, episode)
        val pool = Executors.newFixedThreadPool(links.size.coerceIn(1, 8))
        try {
            val jobs = links.distinct().map { link ->
                pool.submit(
                    Callable {
                        val addon = synchronized(manifests) { manifests[link] } ?: Addon.load(http, link)?.also { synchronized(manifests) { manifests[link] = it } }
                        when {
                            addon == null -> Found(link.substringAfter("//").substringBefore('/'), emptyList(), false)
                            !addon.supports("stream", type, id) -> null
                            else -> {
                                val streams = addon.streams(http, type, id)
                                Found(addon.name, streams.mapIndexed { i, s -> describe(s, i) }, true)
                            }
                        }
                    },
                )
            }
            return jobs.mapNotNull { job -> runCatching { job.get(waitS, TimeUnit.SECONDS) }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
    }
}
