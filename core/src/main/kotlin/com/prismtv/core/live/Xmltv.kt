package com.prismtv.core.live

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream

/**
 * XMLTV programme guides (the add-on's live/xmltv.py), read as they arrive: a guide can be tens of megabytes, so it
 * is never held whole. Plain or gzipped. Only <programme> elements are read; a programme's start, stop and channel,
 * its title, sub-title and episode numbers.
 */
object Xmltv {
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    /** XMLTV time "20261104193000 +1000" → seconds since 1970 (UTC when no offset); null when unreadable. */
    fun parseTime(value: String): Long? {
        val v = value.trim()
        if (v.length < 14) return null
        val at = runCatching { LocalDateTime.parse(v.substring(0, 14), STAMP) }.getOrNull() ?: return null
        val off = v.substring(14).trim()
        val zone = if (off.length == 5 && (off[0] == '+' || off[0] == '-') && off.substring(1).all { it.isDigit() }) {
            val minutes = off.substring(1, 3).toInt() * 60 + off.substring(3, 5).toInt()
            ZoneOffset.ofTotalSeconds((if (off[0] == '+') minutes else -minutes) * 60)
        } else {
            ZoneOffset.UTC
        }
        return at.toEpochSecond(zone)
    }

    private val ON_SCREEN = Regex("""S(?:eason)?\s*(\d{1,3})\s*[,:.\-]?\s*E(?:p(?:isode)?)?\.?\s*(\d{1,4})""", RegexOption.IGNORE_CASE)
    private val EPISODE_ONLY = Regex("""^\s*E(?:p(?:isode)?)?\.?\s*(\d{1,4})\s*$""", RegexOption.IGNORE_CASE)

    /**
     * (season, episode) from a programme's <episode-num> lines (system, text); either can be null. "xmltv_ns" counts
     * from nought ("1.4.0/1" is season 2, episode 5); "onscreen" is written for people ("S02E05", "S2 Ep5", "Ep 5").
     */
    fun episodeOf(nums: List<Pair<String, String>>): Pair<Int?, Int?> {
        var season: Int? = null
        var episode: Int? = null
        for ((system, raw) in nums) {
            val text = raw.trim()
            if (text.isEmpty()) continue
            if (system.lowercase() == "xmltv_ns") {
                val parts = text.split('.').map { it.substringBefore('/').trim() }
                if (parts.size >= 2) {
                    parts[0].toIntOrNull()?.let { season = it + 1 }
                    parts[1].toIntOrNull()?.let { episode = it + 1 }
                    if (episode != null) return season to episode
                }
            } else {
                ON_SCREEN.find(text)?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
                EPISODE_ONLY.find(text)?.let { if (episode == null) episode = it.groupValues[1].toInt() }
            }
        }
        return season to episode
    }

    /** "S2 E5 · The One With the Guide": what goes beside a programme's name ("" when the guide says nothing). */
    fun episodeLine(season: Int?, episode: Int?, sub: String): String {
        val code = when {
            season != null && season > 0 && episode != null && episode > 0 -> "S$season E$episode"
            episode != null && episode > 0 -> "Episode $episode"
            else -> ""
        }
        return listOf(code, sub.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private val ATTR = Regex("""([\w:-]+)\s*=\s*"([^"]*)"""")
    private val ATTR1 = Regex("""([\w:-]+)\s*=\s*'([^']*)'""")

    private fun attrs(tag: String): Map<String, String> =
        (ATTR.findAll(tag) + ATTR1.findAll(tag)).associate { it.groupValues[1] to unescape(it.groupValues[2]) }

    private fun child(block: String, name: String): String? {
        val open = Regex("<$name(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(block) ?: return null
        val close = block.indexOf("</$name>", open.range.last + 1, ignoreCase = true)
        if (close < 0) return null
        return text(block.substring(open.range.last + 1, close))
    }

    private val EPNUM = Regex("""<episode-num(\s[^>]*)?>(.*?)</episode-num>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun text(s: String): String {
        val t = s.trim()
        return if (t.startsWith("<![CDATA[") && t.endsWith("]]>")) t.substring(9, t.length - 3).trim() else unescape(t)
    }

    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")

    fun unescape(s: String): String = if ('&' !in s) s else ENTITY.replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> runCatching {
                val code = if (e.startsWith("#x")) e.substring(2).toInt(16) else e.substring(1).toInt()
                String(Character.toChars(code))
            }.getOrDefault(m.value)
        }
    }

    /** One <programme> element (its whole text) as a programme of [channel], or null when it has no times. */
    fun programme(block: String): Pair<String, Programme>? {
        val head = block.substring(0, block.indexOf('>').let { if (it < 0) block.length else it })
        val a = attrs(head)
        val start = parseTime(a["start"].orEmpty()) ?: return null
        val stop = parseTime(a["stop"].orEmpty()) ?: return null
        val nums = EPNUM.findAll(block).map { m -> (attrs(m.groupValues[1])["system"].orEmpty()) to text(m.groupValues[2]) }.toList()
        val (season, episode) = episodeOf(nums)
        val title = child(block, "title").orEmpty()
        val sub = child(block, "sub-title").orEmpty()
        return a["channel"].orEmpty() to Programme(start, stop, title, episodeLine(season, episode, sub))
    }

    /**
     * Every programme in [input] that overlaps [from]..[to] (seconds), by channel id ([wanted]: only those channels;
     * null: all). The input is closed.
     */
    fun read(input: InputStream, from: Long, to: Long, wanted: Set<String>? = null): Map<String, List<Programme>> {
        val out = HashMap<String, MutableList<Programme>>()
        val head = BufferedInputStream(input, 65_536)
        head.mark(4)
        val b0 = head.read()
        val b1 = head.read()
        head.reset()
        val raw: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(head, 65_536) else head
        InputStreamReader(raw, Charsets.UTF_8).buffered(65_536).use { reader ->
            val chunk = CharArray(65_536)
            val pending = StringBuilder()
            while (true) {
                val n = reader.read(chunk)
                if (n < 0) break
                pending.append(chunk, 0, n)
                var at = 0
                while (true) {
                    val start = pending.indexOf("<programme", at)
                    if (start < 0) {
                        // keep a tail that could be the start of the next tag
                        at = (pending.length - 12).coerceAtLeast(at)
                        break
                    }
                    val gt = pending.indexOf(">", start)
                    if (gt < 0) {
                        at = start
                        break
                    }
                    val end: Int = if (pending[gt - 1] == '/') {
                        gt + 1
                    } else {
                        val close = pending.indexOf("</programme>", gt)
                        if (close < 0) {
                            at = start
                            break
                        }
                        close + "</programme>".length
                    }
                    programme(pending.substring(start, end))?.let { (channel, p) ->
                        if ((wanted == null || channel in wanted) && p.stop > from && p.start < to) out.getOrPut(channel) { ArrayList() } += p
                    }
                    at = end
                }
                pending.delete(0, at)
                // a programme can't be this long: a broken file, not a guide
                if (pending.length > MAX_PENDING) pending.setLength(0)
            }
        }
        return out
    }

    private const val MAX_PENDING = 4_000_000
}
