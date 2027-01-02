package com.prismtv.core.sources

import com.prismtv.core.net.Http
import com.prismtv.core.net.answersWithin
import com.prismtv.core.stremio.Addon
import com.prismtv.core.stremio.Stream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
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
    /** A hybrid release (a Remux's picture with another's HDR): ranked as a Remux. */
    val hybrid: Boolean = false,
    /** The audio languages its name and description name (Languages.audioIn), in the order found. */
    val langs: List<String> = emptyList(),
    /** Its server didn't answer a moment ago: last, and said so. */
    val silent: Boolean = false,
    /** The version played last time (or the one most like it): straight after the suggestion. */
    val remembered: Boolean = false,
    /** Too big for the connection (Fit sources to my connection): after the sources that fit, and tagged so. */
    val heavy: Boolean = false,
    /**
     * Its file is another episode than the one asked for ([EpisodeNames]): which ("S01E01"), or [Sources.ANOTHER] when its
     * season pack sent another one before; last, and tagged so.
     */
    val otherEpisode: String = "",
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

    /**
     * In thousands, as the add-ons write it (Trung, 13 Dec 2026: the row said 53.9 GB where AIOStreams' own line said
     * 57.9 GB, the same file counted in 1024s): a written "57.9 GB" and a file of 57.9 billion bytes both read 57.9 GB.
     */
    val size: String get() = when {
        bytes <= 0 -> ""
        bytes >= GB_SHOWN -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / GB_SHOWN.toDouble())
        else -> "${bytes / MB_SHOWN} MB"
    }

    /** Cached, Not cached (the service would download it first) or the service alone (the skin's words). */
    val status: String get() = if (holdsOther) "Holds $otherEpisode" else if (silent) "Server not answering" else when (cached) {
        true -> if (service.isNotEmpty()) "Cached · $service" else "Cached"
        false -> if (service.isNotEmpty()) "Not cached · $service" else "Not cached"
        null -> service
    }

    /** Its status is a warning (drawn in orange, not in "Cached"'s green). */
    val warns: Boolean get() = holdsOther || silent || cached == false

    /** Another episode's file: never played by itself. */
    val holdsOther: Boolean get() = otherEpisode.isNotEmpty()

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
                "avc" to (codec == "AVC"), "tenbit" to tenBit, "multi" to multiAudio, "heavy" to heavy,
            )
            // another episode's file says which one first of all, in Too big's amber (as Kodi's 0.99.140)
            val other = if (holdsOther) listOf(Chip(if (otherEpisode == Sources.ANOTHER) "OTHER EP" else otherEpisode, Chip.STYLE.getValue("heavy").colour, false)) else emptyList()
            return other + Chip.ORDER.filter { on[it] == true }.mapNotNull { Chip.STYLE[it] }
        }

    /**
     * Dolby Vision with no HDR10 picture underneath, by its name: Dolby Vision named without HDR, not profile 7, not a
     * hybrid, not a disc's remux (those carry HDR10). Most often profile 5, from streaming services.
     */
    val dvAlone: Boolean get() = dv && !hdr && !dv7 && !hybrid && source != "remux"

    /**
     * The suggested order, most important first (sources.score, his list of 16 Nov 2026). Dolby Vision before a larger
     * file without it (Trung, 25 Dec 2026: a 75.5 GB Dolby Vision remux should come before a 123.6 GB HDR10 one with
     * DTS:X), so the picture counts before the size.
     */
    val score: List<Double>
        get() {
            // a direct link (no cached / not cached mark) plays now, the same as a cached one
            val direct = cached == null && stream.url.isNotEmpty()
            val playable = if (cam || silent) 0.0 else if (cached == true || direct) 2.0 else if (cached == null) 1.0 else 0.0
            val src = (SOURCE_RANK[source] ?: 0.0).let { if (hybrid) maxOf(it, 4.0) else it }
            // Dolby Vision profile 7 first (its full enhancement layer), then other Dolby Vision, HDR10+, HDR
            val picture = if (dv) (if (dv7) 3.0 else 2.0) else if (hdr10plus) 1.5 else if (hdr) 1.0 else 0.0
            val sound = if ("DTS:X" in audio) 2.0 else if (atmos) 1.0 else 0.0
            val ch = when (channels) {
                "7.1" -> 2.0
                "5.1" -> 1.0
                else -> 0.0
            }
            // the size as written (thousands): the add-on's steps for its written sizes
            val gb = bytes / GB_SHOWN.toDouble()
            // size counts in steps of a quarter (a clearly larger file wins), then exactly as the last word
            val step = if (gb >= 1) (ln(gb) / ln(1.25)).toInt().toDouble() else -1.0
            // 4K in H.264 after 4K in HEVC or AV1 (23 Dec 2026): H.264 needs a much bigger file for the same picture,
            // and the AM9 Pro stuck on one (109 Mbit/s, DTS-HD sound) and then restarted whole
            val codecFits = if (resolution >= 2160 && codec == "AVC") 0.0 else 1.0
            return listOf(playable, RES_RANK[resolution] ?: 0.0, codecFits, src, picture, step, if (imax) 1.0 else 0.0, ch, sound, Math.round(gb * 100) / 100.0)
        }

    companion object {
        private const val GB_SHOWN = 1_000_000_000L
        private const val MB_SHOWN = 1_000_000L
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
            "usenet" to Chip("USENET", 0xFF4B5563, false), "heavy" to Chip("TOO BIG", 0xFFB45309, false),
        )
        val ORDER = listOf(
            "heavy", "usenet", "dv7", "dv", "hdr10p", "hdr10", "hdr", "remux", "bluray", "web", "imax", "atmos", "truehd", "dtsx",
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
    // VVC first, as the Kodi add-on (0.99.126, for Hide sources by format)
    private val CODEC = listOf("VVC" to rx("""\b(vvc|x266|h\.?266)\b"""), "AV1" to rx("""\bav1\b"""), "HEVC" to rx("""\b(hevc|x265|h\.?265)\b"""), "AVC" to rx("""\b(avc|x264|h\.?264)\b"""))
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
    /** A source from Usenet (sources._USENET: its add-on's words for it). */
    private val USENET = rx("""(usenet|\bnzbs?\b|nzbdav|nzbhydra|\bnewsgroups?\b|\beasynews\b|\bnntp\b)""")
    private val DV7 = rx("""\b(dv|dovi|dolby[ .-]?vision)[ .-]?(p|profile[ .-]?)?0?7\b|\bdv7\b|\bp7\b|\b(fel|mel)\b""")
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
        // GB, TB and MB are thousands (as the add-ons count them); GiB and MiB 1024s
        val k = when (unit.uppercase()) {
            "TB" -> 1e12
            "GB" -> 1e9
            "GIB" -> 1024.0 * 1024 * 1024
            "MIB" -> 1024.0 * 1024
            else -> 1e6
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
        val dv7 = DV7.containsMatchIn(text)
        val dv = DV.containsMatchIn(text) || dv7
        val langs = Languages.audioIn(s.name, s.description, s.filename)
        val hdr10p = HDR10P.containsMatchIn(text)
        val hybrid = HYBRID.containsMatchIn(text)
        val two = audio.take(2)
        val codec = CODEC.firstOrNull { it.second.containsMatchIn(text) }?.first ?: ""
        val multi = langs.size >= 2 || MULTI.containsMatchIn(text)
        val tags = buildList {
            if (source.isNotEmpty()) add((if (hybrid) "Hybrid " else "") + SOURCE_NAMES.getValue(source))
            when {
                dv -> add("Dolby Vision" + if (hdr10p) " · HDR10+" else "")
                hdr10p -> add("HDR10+")
                HDR.containsMatchIn(text) -> add("HDR")
            }
            if (two.isNotEmpty()) add(two[0] + if (channels.isNotEmpty()) " $channels" else "") else if (channels.isNotEmpty()) add(channels)
            if (codec == "AV1" || codec == "AVC" || codec == "VVC") add(codec)
            if (multi) add("Multi-audio")
        }
        return Source(
            stream = s, order = order, resolution = res, cam = CAM.containsMatchIn(text), dv = dv, hdr10plus = hdr10p,
            hdr = HDR.containsMatchIn(text) || hdr10p, source = if (hybrid && source.isEmpty()) "remux" else source,
            audio = two, channels = channels, atmos = two.any { "Atmos" in it || it == "DTS:X" }, codec = codec, cached = cached,
            service = SERVICES.firstOrNull { it.second.containsMatchIn(raw) }?.first ?: "", bytes = bytes, multiAudio = multi,
            release = clean(s.filename).ifEmpty { clean(s.description).substringBefore('\n') }, tags = tags,
            tenBit = TEN_BIT.containsMatchIn(text), imax = IMAX.containsMatchIn(text), usenet = USENET.containsMatchIn(raw + " " + s.addon),
            dv7 = dv7, hybrid = hybrid, langs = langs,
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

    /** The Sort by choices (sources.SORTS; setting source_sort). */
    val SORTS = listOf("recommended" to "Recommended", "size" to "Size", "quality" to "Quality", "addon" to "Add-on order")

    private val BY_QUALITY = Comparator<Source> { a, b ->
        val x = a.score
        val y = b.score
        for (i in 1 until x.size) {
            val c = y[i].compareTo(x[i])
            if (c != 0) return@Comparator c
        }
        0
    }

    /**
     * Recommended with Fit sources to my connection: playable now first as ever, then the sources that fit before
     * those too big for the connection, then the suggested order.
     */
    private val BY_FIT = Comparator<Source> { a, b -> b.score[0].compareTo(a.score[0]) }.thenBy { it.heavy }.then(BY_SCORE)

    /**
     * A source's average bit rate (Mbit/s): its size over the title's running time; null when either isn't known.
     */
    fun mbit(s: Source, runtimeMinutes: Int): Double? =
        if (s.bytes <= 0 || runtimeMinutes <= 0) null else s.bytes * 8.0 / (runtimeMinutes * 60.0) / 1_000_000.0

    /**
     * Sources whose average bit rate is over [limitMbit] marked too big (Fit sources to my connection); [limitMbit]
     * null or a running time not known: none marked.
     */
    fun markHeavy(all: List<Source>, runtimeMinutes: Int, limitMbit: Double?): List<Source> = all.map { s ->
        val heavy = limitMbit != null && (mbit(s, runtimeMinutes) ?: 0.0) > limitMbit
        if (heavy != s.heavy) s.copy(heavy = heavy) else s
    }

    /**
     * The list (sources.arrange): filtered, then sorted. Recommended: the suggested (best) source first, the one played
     * last time straight after it, then the sources with audio in the [second] language, then the rest; an entry with
     * neither a resolution nor a size (a notice, a bare link) at the very end, unless it has the second language.
     */
    fun arrange(all: List<Source>, filter: String = "all", sort: String = "recommended", second: String? = null): List<Source> {
        val shown = all.filter { matches(it, filter) }
        // another episode's file: after every other source, however they are sorted
        val others = shown.filter { it.holdsOther }
        if (others.isNotEmpty() && others.size < shown.size) {
            return arrange(shown - others.toSet(), "all", sort, second) + arrange(others, "all", sort, second)
        }
        when (sort) {
            "size" -> return shown.sortedByDescending { it.bytes }
            "quality" -> return shown.sortedWith(BY_QUALITY)
            "addon" -> return shown.sortedBy { it.order }
        }
        val vague = shown.filter { it.resolution == 0 && it.bytes == 0L && !(second != null && second in it.langs) }
        if (vague.isNotEmpty() && vague.size < shown.size) {
            return arrange(shown - vague.toSet(), "all", sort, second) + vague.sortedBy { it.order }
        }
        val byScore = shown.sortedWith(if (shown.any { it.heavy }) BY_FIT else BY_SCORE)
        val head = byScore.take(1)
        val rest = byScore.drop(1).sortedBy { if (it.remembered) 0 else 1 }
        if (second != null && byScore.size > 2) {
            return head + rest.filter { second in it.langs } + rest.filter { second !in it.langs }
        }
        return head + rest
    }

    /**
     * Which of [list] (as shown, or as Play has it) are tried by themselves after the one at [at] didn't play, in turn
     * (Settings › Playback › Switch sources automatically; Trung, 2 Jan 2027: "it will go down the list of sources until
     * one works (except the secondary language priority unless they’re genuinely the next recommended)"): those below it,
     * best first as Recommended has them. [second]: the language whose sources [arrange] moved up to straight after the
     * top one (null: none were); here they wait for the place they would have without that. Someone who chose a source in
     * that language alone, not the one at the top, is watching in it: its others come first.
     *
     * Left out: a file the debrid service hasn't got (asking for it only starts a download there), another episode's, and
     * a cinema recording after anything better.
     */
    fun inTurn(list: List<Source>, at: Int, sort: String = "recommended", main: String = "en", second: String? = null): List<Int> {
        val from = list.getOrNull(at) ?: return emptyList()
        val below = list.drop(at + 1)
        val order = when {
            second == null || sort in setOf("size", "quality", "addon") -> below
            second in from.langs && main !in from.langs && (at > 0 || from.remembered) -> below.sortedBy { if (second in it.langs) 0 else 1 }
            else -> arrange(below)
        }
        val places = java.util.IdentityHashMap<Source, Int>()
        list.forEachIndexed { i, s -> places[s] = i }
        return order.filter { it.cached != false && !it.holdsOther && (!it.cam || from.cam) }.mapNotNull { places[it] }
    }

    /**
     * Settings-level filters (always applied: no cams unless asked, no Dolby Vision when hidden, nothing under the
     * lowest resolution), then the recommended order (sources.apply_filters).
     */
    fun applyFilters(all: List<Source>, hideCam: Boolean = true, hideDv: Boolean = false, minResolution: Int = 0, second: String? = null): List<Source> =
        arrange(
            all.filter { !(hideCam && it.cam) && !(hideDv && it.dv) && !(it.resolution in 1 until minResolution) },
            second = second,
        )

    /** The server a link points at ("" when it isn't a web link). */
    fun hostOf(url: String): String = Regex("^https?://([^/|?#]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: ""

    /** What a source's file is known by between searches: its file name, else the end of its link. */
    fun fileMark(s: Source): String = s.stream.filename.ifEmpty { s.stream.url.substringBefore('?').substringAfterLast('/') }

    /**
     * One file of one add-on, the same between searches (its name, torrent and pack; without a name, its link's path), as
     * a short number: the link itself can hold a key. The pack too: two packs can both name a file "S01E05.mkv" (his box).
     */
    fun linkMark(s: Source): String =
        (s.stream.addon + "|" + s.stream.filename.ifEmpty { s.stream.url.substringBefore('?') } + "|" + hashOf(s) + "|" + packName(s)).hashCode().toString(36)

    /**
     * One season pack, whoever lists it (sources.pack_id): its torrent, else its add-on and its name, as a short number;
     * "" for a single episode's release.
     */
    fun packMark(s: Source): String =
        hashOf(s).ifEmpty { packName(s).let { if (it.isEmpty()) "" else s.stream.addon + "|" + it } }.let { if (it.isEmpty()) "" else it.hashCode().toString(36) }

    /** [Source.otherEpisode] of a source whose season pack sent another episode's file before, for any of the show's. */
    const val ANOTHER = "another episode"

    /** Sources on a server that just failed to answer go to the end and say so (sources.mark_silent). */
    fun markSilent(all: List<Source>, hosts: Set<String>): List<Source> =
        all.map { s -> (hostOf(s.stream.url) in hosts).let { if (it != s.silent) s.copy(silent = it) else s } }

    /** Sources the debrid service answered with its "downloading" clip lately are not cached (sources.mark_not_ready). */
    fun markNotReady(all: List<Source>, marks: Set<String>): List<Source> =
        if (marks.isEmpty()) all else all.map { s -> if (fileMark(s) in marks && s.cached != false) s.copy(cached = false) else s }

    /**
     * Sources whose file is another episode than [season] [episode] marked ([EpisodeNames]): [wrong] holds the links that
     * led to another episode a while ago ([linkMark]), and which. Going by the names alone, only when at least one of the
     * sources names the episode asked for: a show numbered another way everywhere has no wrong ones. [badPacks]: the
     * show's season packs that sent another episode's file, whichever was asked for ([packMark]; his box, 29 Dec 2026:
     * both packs first in Crazy Ex-Girlfriend's list sent S01E09 for S01E05, and only the file sent said so).
     */
    fun markOtherEpisodes(
        all: List<Source>, season: Int?, episode: Int?, wrong: Map<String, String> = emptyMap(), byName: Boolean = true, badPacks: Set<String> = emptySet(),
    ): List<Source> {
        if (season == null || episode == null || all.isEmpty()) return all
        val fits = all.map { if (byName) EpisodeNames.fit(it, season, episode) else EpisodeFit.UNKNOWN }
        val named = EpisodeFit.SAME in fits
        return all.mapIndexed { i, s ->
            val other = if (named && fits[i] == EpisodeFit.OTHER) EpisodeNames.other(s, season, episode) else wrong[linkMark(s)]
                ?: if (badPacks.isNotEmpty() && packMark(s) in badPacks) ANOTHER else ""
            if (other != s.otherEpisode) s.copy(otherEpisode = other) else s
        }
    }

    /**
     * True when what started playing is far too short to be the title: the debrid service's "not cached yet,
     * downloading" clip. Judged only when the title's running time is known and at least 20 minutes.
     */
    fun isPlaceholder(totalSeconds: Double, runtimeMinutes: Int): Boolean =
        runtimeMinutes >= 20 && totalSeconds > 0 && totalSeconds < minOf(300.0, runtimeMinutes * 60 * 0.25)

    /** The release group at the end of a file name ("...H265-FRQC.mkv" -> "frqc"), or "". */
    fun releaseGroup(s: Source): String {
        val name = s.stream.filename.trim().replace(Regex("\\.(mkv|mp4|avi|m4v|ts|webm)$", RegexOption.IGNORE_CASE), "")
        return Regex("-([A-Za-z0-9]{2,12})$").find(name)?.groupValues?.get(1)?.lowercase() ?: ""
    }

    /**
     * What kind of source this is: add-on, debrid service, resolution, Remux / WEB-DL, Dolby Vision / HDR, codec,
     * release group and main audio (sources.profile). The next episode plays from the source most like it.
     */
    fun profile(s: Source): Map<String, String> = mapOf(
        "addon" to s.stream.addon, "service" to s.service, "resolution" to s.resolution.toString(), "source" to s.source,
        "dv" to (if (s.dv) "1" else ""), "hdr" to (if (s.hdr) "1" else ""), "codec" to s.codec, "group" to releaseGroup(s),
        "lead_audio" to s.audio.firstOrNull().orEmpty(),
    )

    /**
     * What is kept about the source that played (sources.remember): its file, its binge group and its kind; and since 29
     * Dec 2026 where it came from: its torrent's [hash] ([hashOf]), its season [pack]'s own name with the [addon] that
     * wrote it ([packName]), and its [release] (its name but for the episode, [releaseOf]).
     */
    data class Remembered(
        val filename: String, val bingeGroup: String, val profile: Map<String, String>, val hash: String = "",
        val pack: String = "", val addon: String = "", val release: String = "",
    )

    fun remember(s: Source) = Remembered(s.stream.filename, s.stream.bingeGroup, profile(s), hashOf(s), packName(s), s.stream.addon, releaseOf(s))

    private val HASH = Regex("(?<![0-9a-zA-Z])[0-9a-fA-F]{40}(?![0-9a-zA-Z])")

    /**
     * The torrent a source's file is in, by its info hash (sources.info_hash): the add-on's own word for it beside a
     * debrid link, else the one in its binge group (Torrentio's "torrentio|<hash>" for a pack), else the one in the
     * link's path (the last there: an earlier part can be a key). "" when none has one. Never logged.
     */
    fun hashOf(s: Source): String =
        (HASH.find(s.stream.infoHash) ?: HASH.find(s.stream.bingeGroup) ?: HASH.findAll(s.stream.url.substringBefore('?').substringAfter("://").substringAfter('/', "")).lastOrNull())
            ?.value?.lowercase().orEmpty()

    // a season or seasons named without an episode: S01, S01-S04, Season 1, Seasons 1-4, Complete
    private val SEASONISH = Regex("""(?i)(?<![a-z0-9])(s\d{1,2}(?![0-9e])|seasons?[ ._-]*\d|complete|temporada|[Сс]езон)""")
    private val VIDEO_FILE = Regex("""(?i)\.(mkv|mp4|avi|m4v|ts|webm|mov|wmv|mpg|mpeg|iso)$""")
    private val JUST_A_SEASON = Regex("""(seasons?|s)\d+""")

    /**
     * The season pack a source's file is in, as the add-on writes it above the file (Torrentio's first line, "Crazy
     * Ex-Girlfriend (2015) S01-S04 Season 1-4 [1080p WEB-DL x265 AAC 5.1]-CPT"; a folder in AIOStreams' lines), its
     * letters and digits only (sources.pack_name). "" when no line names one: a line with an episode is a single
     * episode's release, and "Season 1" alone says too little to tell packs apart.
     */
    fun packName(s: Source): String {
        for (line in clean(s.stream.description).split('\n').map { it.trim() }) {
            // "folder/file.mkv": the folders may be the pack; a line without a file keeps its slashes (one name)
            val parts = if (VIDEO_FILE.containsMatchIn(line)) line.split('/', '\\').map { it.trim() }.filter { it.isNotEmpty() }.dropLast(1) else listOf(line)
            for (part in parts) {
                val seasons = if (EpisodeNames.named(part).isEmpty()) SEASONISH.containsMatchIn(part) else EpisodeNames.onlyRuns(part)
                if (!seasons) continue
                val plain = part.lowercase().filter { it.isLetterOrDigit() }
                if (plain.length >= 16 && !JUST_A_SEASON.matches(plain)) return plain
            }
        }
        return ""
    }

    private val EPISODE_MARK = Regex("""(?i)(?<![a-z0-9])(?:s\d{1,4}[ .-]{0,3}e\d{1,4}(?:[ .-]?e?\d{1,3}(?![\dpi]))*|\d{1,2}x\d{2,3})(?![0-9])""")
    private val RELEASE_TAIL = Regex("""(?i)\b(?:2160p|1440p|1080[pi]|720p|576p|480p|4k|uhd|amzn|nf|dsnp|hmax|max|atvp|hulu|blu-?ray|b[dr]rip|web-?dl|web-?rip|web|hdtv|remux)\b""")

    /**
     * An episode file's name without its episode: "Show.S02E05.The.Title.1080p.WEB-DL.H264-GRP.mkv" gives the show and
     * "1080p web-dl h264-grp", the same for every episode of that release. "" for a name with no episode, or none of
     * the release's own words after it.
     */
    fun releaseOf(s: Source): String {
        val name = s.stream.filename.ifEmpty { EpisodeNames.linkName(s.stream.url) }.replace('_', ' ').replace(Regex("\\.(mkv|mp4|avi|m4v|ts|webm)$", RegexOption.IGNORE_CASE), "")
        val at = EPISODE_MARK.find(name) ?: return ""
        val after = name.substring(at.range.last + 1)
        val tail = RELEASE_TAIL.find(after) ?: return ""
        fun plain(t: String) = t.lowercase().replace(Regex("[ .\\[\\]()]+"), " ").trim(' ', '-')
        return plain(name.substring(0, at.range.first)) + "|" + plain(after.substring(tail.range.first))
    }

    /**
     * The source to carry on from, marked and first: the list shows it straight after the suggestion ([arrange]), and
     * Next Episode (and Play the first source) plays it ([carriedFirst]), so an episode carries on from the one before.
     * Trung, 29 Dec 2026: "can it already detect the same source origin of the playing episode and just continue from
     * there? Like when sources have multiple files of different episodes". In turn, as the add-on's
     * sources.prefer_remembered since 0.99.140: the same torrent, the same file, the same add-on's season pack of that
     * name, its binge group, the same release (the app's own step), then the source most like it (the same resolution
     * and most of the rest: [likeness]); of several, the one most like it. Never one that isn't ready, is on a server
     * that doesn't answer or is another episode's file.
     */
    fun carryOn(all: List<Source>, kept: Remembered?): List<Source> {
        if (kept == null || all.isEmpty()) return all
        fun ready(s: Source) = s.cached != false && !s.silent && !s.holdsOther && !s.cam
        val ways = listOf<Pair<String, (Source) -> String>>(
            kept.hash to ::hashOf, kept.filename to { it.stream.filename },
            kept.pack to { if (it.stream.addon == kept.addon) packName(it) else "" }, kept.bingeGroup to { it.stream.bingeGroup }, kept.release to ::releaseOf,
        )
        var pick = -1
        for ((value, of) in ways) {
            if (value.isEmpty()) continue
            pick = all.indices.filter { ready(all[it]) && of(all[it]) == value }.maxByOrNull { likeness(all[it], kept.profile) } ?: -1
            if (pick >= 0) break
        }
        if (pick < 0) {
            pick = all.indices.filter { ready(all[it]) }.maxByOrNull { likeness(all[it], kept.profile) } ?: -1
            if (pick < 0 || kept.profile.isEmpty() || likeness(all[pick], kept.profile) < 6) return all
        }
        return listOf(all[pick].copy(remembered = true)) + all.filterIndexed { j, _ -> j != pick }.map { if (it.remembered) it.copy(remembered = false) else it }
    }

    private val WEIGHTS = mapOf("addon" to 2, "service" to 2, "source" to 3, "dv" to 2, "hdr" to 1, "codec" to 1, "group" to 4, "lead_audio" to 1)

    /** The source marked as the one to carry on from ([carryOn]) before the suggestion, for playing without the list. */
    fun carriedFirst(all: List<Source>): List<Source> {
        val i = all.indexOfFirst { it.remembered }
        return if (i <= 0) all else listOf(all[i]) + all.filterIndexed { j, _ -> j != i }
    }

    /** How alike a source is to the remembered kind; 0 when it isn't the same resolution or can't play now. */
    private fun likeness(s: Source, wanted: Map<String, String>): Int {
        val mine = profile(s)
        if (mine["resolution"] != wanted["resolution"] || s.cached == false || s.cam) return 0
        return 1 + WEIGHTS.entries.sumOf { (k, w) -> if (!mine[k].isNullOrEmpty() && mine[k] == wanted[k]) w else 0 } +
            listOf("dv", "hdr").count { mine[it].isNullOrEmpty() && wanted[it].isNullOrEmpty() }
    }

    /** One add-on's answer: its name, its streams, and whether it answered at all. */
    data class Found(val addon: String, val sources: List<Source>, val answered: Boolean)

    /**
     * Asks every add-on that gives streams for this title, all at once (at most [waitS] seconds for the whole list,
     * not each add-on in turn): a film's IMDb id, or an episode's "tt…:season:episode". [manifests] keeps the add-ons
     * read before.
     */
    fun find(http: Http, links: List<String>, type: String, imdb: String, season: Int? = null, episode: Int? = null, manifests: MutableMap<String, Addon> = mutableMapOf(), waitS: Long = 20): List<Found> {
        if (imdb.isEmpty() || links.isEmpty()) return emptyList()
        val id = Addon.streamId(type, imdb, season, episode)
        // every add-on at once (more than eight queued behind the first ones and lost their time)
        val pool = Executors.newFixedThreadPool(links.distinct().size.coerceIn(1, 16))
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
            return answersWithin(jobs, waitS * 1000).filterNotNull()
        } finally {
            pool.shutdownNow()
        }
    }
}
