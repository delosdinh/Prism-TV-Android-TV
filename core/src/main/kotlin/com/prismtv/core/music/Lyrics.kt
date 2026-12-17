package com.prismtv.core.music

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.invoke
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Synced lyrics for Now Playing (lyrics.py, Trung: "possible to replicate the lyrics functionality?"), from LRCLIB
 * (lrclib.net, a free, open lyrics database): GET /api/get with track_name, artist_name, album_name and duration; no
 * key; a User-Agent naming the client. Lines are timed per line; a line that also times its words (enhanced LRC,
 * `<mm:ss.xx>` before each word) keeps those times for the fill. LRCLIB states no licence for its lyrics: whether a
 * public release shows them is the owner's decision.
 */
data class LyricLine(val at: Double, val words: String, val marks: List<LyricMark> = emptyList())

/** A word's start in a line: the letter it starts at in [LyricLine.words] and its time (seconds). */
data class LyricMark(val letter: Int, val at: Double)

data class LyricsFound(val lines: List<LyricLine> = emptyList(), val plain: String = "", val instrumental: Boolean = false) {
    val any: Boolean get() = lines.isNotEmpty() || plain.isNotEmpty()
}

object Lrc {
    private val STAMP = Regex("\\[(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)]")
    private val TAG = Regex("^\\[(ar|ti|al|by|length|re|ve|au|offset)\\s*:(.*)]\\s*$", RegexOption.IGNORE_CASE)
    private val WORD_TIME = Regex("<(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)>")

    /** A plain line is lit over no more than this, plus [SING_PER_LETTER] a letter (seconds). */
    const val SING_START = 0.8
    const val SING_PER_LETTER = 0.16

    /** A plain line is fully lit by this share of the time to the next line. */
    const val SING_SHARE = 0.95

    /** A pause this long between lines shows the three dots, as Apple Music does. */
    const val GAP = 6.0

    /** LRC text: the lines in time order ("" a pause), or none when it carries no timings. */
    fun parse(text: String?): List<LyricLine> {
        var offset = 0.0
        val out = ArrayList<LyricLine>()
        for (raw0 in text.orEmpty().lines()) {
            val raw = raw0.trim()
            val tag = TAG.matchEntire(raw)
            if (tag != null) {
                if (tag.groupValues[1].equals("offset", true)) tag.groupValues[2].trim().toDoubleOrNull()?.let { offset = it / 1000.0 }
                continue
            }
            val stamps = STAMP.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val (words, marks) = wordTimes(STAMP.replace(raw, ""), offset)
            for (s in stamps) {
                val at = seconds(s.groupValues[1], s.groupValues[2]) - offset
                out += LyricLine(maxOf(0.0, at), words, if (stamps.size == 1) marks else emptyList())
            }
        }
        return out.sortedBy { it.at }
    }

    private fun seconds(min: String, sec: String) = min.toInt() * 60 + sec.replace(':', '.').toDouble()

    /** A line's words without their `<mm:ss.xx>` stamps, and where each stamped word starts (none when unstamped). */
    private fun wordTimes(text: String, offset: Double): Pair<String, List<LyricMark>> {
        val out = StringBuilder()
        val marks = ArrayList<LyricMark>()
        var from = 0
        for (m in WORD_TIME.findAll(text)) {
            out.append(text, from, m.range.first)
            marks += LyricMark(out.length, maxOf(0.0, seconds(m.groupValues[1], m.groupValues[2]) - offset))
            from = m.range.last + 1
        }
        out.append(text, from, text.length)
        val raw = out.toString()
        val lead = raw.length - raw.trimStart().length
        val words = raw.trim()
        return words to marks.map { it.copy(letter = (it.letter - lead).coerceIn(0, words.length)) }
            .filter { it.letter < words.length }.distinctBy { it.letter }
    }

    /**
     * How much of line [i] has been sung at [seconds], 0..1 of its letters: Apple Music lights a line from the left as
     * it is sung. By its words' own times when it has them; else spread over the line's time, which ends just before
     * the next line and is never longer than such a line would take to sing (a short line before a long pause).
     */
    fun sung(lines: List<LyricLine>, i: Int, seconds: Double): Double {
        val l = lines.getOrNull(i) ?: return 0.0
        val n = l.words.length
        if (n == 0 || seconds <= l.at) return 0.0
        val next = lines.getOrNull(i + 1)?.at
        fun lasting(from: Double, letters: Int): Double {
            val most = SING_START + letters * SING_PER_LETTER
            return if (next != null && next > from) minOf((next - from) * SING_SHARE, most) else most
        }
        if (l.marks.isEmpty()) return ((seconds - l.at) / lasting(l.at, n)).coerceIn(0.0, 1.0)
        // the words' own times: from one word's start to the next's, the last word ending as a plain line would
        val points = ArrayList<LyricMark>()
        if (l.marks[0].letter > 0) points += LyricMark(0, l.at)
        points += l.marks
        val last = points.last()
        points += LyricMark(n, last.at + lasting(last.at, n - last.letter))
        if (seconds <= points[0].at) return 0.0
        for (k in 0 until points.size - 1) {
            val a = points[k]
            val b = points[k + 1]
            if (seconds < b.at) {
                val part = if (b.at > a.at) (seconds - a.at) / (b.at - a.at) else 1.0
                return ((a.letter + part * (b.letter - a.letter)) / n).coerceIn(0.0, 1.0)
            }
        }
        return 1.0
    }

    /** Apple's three dots: before a first line that comes late, and in every long pause. */
    fun withPauses(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        val out = ArrayList<LyricLine>()
        if (lines[0].at >= GAP / 2) out += LyricLine(0.0, "")
        lines.forEachIndexed { i, l ->
            out += l
            val next = lines.getOrNull(i + 1)?.at
            if (l.words.isNotEmpty() && next != null && next - l.at > GAP * 2) out += LyricLine(l.at + GAP, "")
        }
        return out
    }

    /** The line being sung at [seconds] (-1 before the first): a touch early, as the eye wants it. */
    fun lineAt(lines: List<LyricLine>, seconds: Double): Int {
        var found = -1
        for (i in lines.indices) if (lines[i].at <= seconds + 0.15) found = i else break
        return found
    }
}

class Lyrics(private val http: Http, private val cache: Cache, private val version: String, private val clock: () -> Long = System::currentTimeMillis) {
    /**
     * The song's lyrics ([web]: LRCLIB may be asked). Kept a month, a miss a day. Blocking.
     *
     * [seconds]: the length of the stream that plays, when the player knows it. LRCLIB often has several copies of a
     * song, timed to different releases (a radio edit, a remaster, a video's intro); a copy timed to another release
     * runs early or late all through (Trung, 15 Dec 2026: "Lyrics not very in sync"). So every copy is looked at and
     * the timed one closest in length to what plays is taken; one more than [MOST_OFF] seconds off shows as words
     * only, never lines that would run wrong. Without LRCLIB's search, its own match for the length (/api/get).
     */
    fun get(t: MusicItem, web: Boolean, seconds: Int = 0): LyricsFound {
        val length = seconds.takeIf { it > 0 } ?: t.duration
        val own = seconds > 0 && kotlin.math.abs(seconds - t.duration) > 2
        val key = "lyrics:${t.src}:${t.id}" + if (own) "@$seconds" else ""
        cache.read(key)?.takeIf { it.until > clock() }?.let { return of(it.body) }
        if (!web) return LyricsFound()
        val title = MusicWords.plainTitle(t.title)
        val artist = MusicWords.plainTitle(t.artist.split(',')[0])
        if (title.isEmpty() || artist.isEmpty()) return LyricsFound()
        val headers = mapOf("User-Agent" to "Prism TV $version (an Android TV app)")
        val listed = http.get(withQuery(SEARCH, mapOf("track_name" to title, "artist_name" to artist)), headers)
        val found = if (listed.ok && parseJson(listed.body) is JsonArray) {
            pick(parseJson(listed.body).arr.mapNotNull { it as? JsonObject }, title, artist, length)
        } else {
            val params = mutableMapOf<String, Any?>("track_name" to title, "artist_name" to artist)
            if (t.album.isNotEmpty()) params["album_name"] = MusicWords.plainTitle(t.album)
            if (length > 0) params["duration"] = length
            val a = http.get(withQuery(LRCLIB, params), headers)
            if (a.status == 0) return LyricsFound()
            if (a.ok) (parseJson(a.body) as? JsonObject)?.let { pick(listOf(it), title, artist, length) } ?: LyricsFound() else LyricsFound()
        }
        cache.write(key, Kept(text(found), clock() + if (found.any || found.instrumental) MONTH else DAY))
        return found
    }

    /** The copy for a song of [length] seconds among LRCLIB's: the same song by the same artist, timed and closest in length. */
    private fun pick(all: List<JsonObject>, title: String, artist: String, length: Int): LyricsFound {
        val name = MusicWords.songName(title)
        val by = MusicWords.plain(artist)
        val same = all.filter { MusicWords.songName(it("trackName").str) == name && by in MusicWords.plain(it("artistName").str) }
            .ifEmpty { all.filter { by in MusicWords.plain(it("artistName").str) } }
            .ifEmpty { all }
        fun off(o: JsonObject) = if (length > 0) kotlin.math.abs((o("duration").double ?: 0.0) - length) else 0.0
        val timed = same.filter { it("syncedLyrics").str.isNotEmpty() }.minByOrNull(::off)
        if (timed != null && (length <= 0 || off(timed) <= MOST_OFF)) return LyricsFound(Lrc.withPauses(Lrc.parse(timed("syncedLyrics").str)))
        val worded = (listOfNotNull(timed) + same.filter { it("plainLyrics").str.isNotEmpty() }.sortedBy(::off)).firstOrNull()
        if (worded != null) return LyricsFound(plain = worded("plainLyrics").str.ifEmpty { Lrc.parse(worded("syncedLyrics").str).joinToString("\n") { it.words } })
        return if (same.isNotEmpty() && same.minByOrNull(::off)?.let { it("instrumental").bool } == true) LyricsFound(instrumental = true) else LyricsFound()
    }

    private fun text(f: LyricsFound) = JsonObject(mapOf(
        "lines" to JsonArray(f.lines.map { l ->
            JsonArray(listOf(JsonPrimitive(l.at), JsonPrimitive(l.words)) + l.marks.flatMap { listOf(JsonPrimitive(it.letter), JsonPrimitive(it.at)) })
        }),
        "plain" to JsonPrimitive(f.plain), "instrumental" to JsonPrimitive(f.instrumental),
    )).toString()

    private fun of(text: String): LyricsFound {
        val o = parseJson(text) as? JsonObject
        return LyricsFound(
            o("lines").arr.mapNotNull {
                (it as? JsonArray)?.let { p ->
                    val marks = p.drop(2).chunked(2).mapNotNull { m ->
                        val letter = m.getOrNull(0).double ?: return@mapNotNull null
                        LyricMark(letter.toInt(), m.getOrNull(1).double ?: return@mapNotNull null)
                    }
                    LyricLine(p.getOrNull(0).double ?: 0.0, p.getOrNull(1).str, marks)
                }
            },
            o("plain").str, o("instrumental").bool == true,
        )
    }

    companion object {
        const val LRCLIB = "https://lrclib.net/api/get"
        const val SEARCH = "https://lrclib.net/api/search"

        /** A timed copy this many seconds longer or shorter than the song is another release's: words only. */
        const val MOST_OFF = 8.0
        const val DAY = 24 * 3_600_000L
        const val MONTH = 30 * DAY
    }
}
