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
 * key; a User-Agent naming the client. Lines are timed per line; word timings are not used. LRCLIB states no licence
 * for its lyrics: whether a public release shows them is the owner's decision.
 */
data class LyricLine(val at: Double, val words: String)

data class LyricsFound(val lines: List<LyricLine> = emptyList(), val plain: String = "", val instrumental: Boolean = false) {
    val any: Boolean get() = lines.isNotEmpty() || plain.isNotEmpty()
}

object Lrc {
    private val STAMP = Regex("\\[(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)]")
    private val TAG = Regex("^\\[(ar|ti|al|by|length|re|ve|au|offset)\\s*:(.*)]\\s*$", RegexOption.IGNORE_CASE)
    private val WORD_STAMP = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")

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
            val words = WORD_STAMP.replace(STAMP.replace(raw, "").trim(), "").trim()
            for (s in stamps) {
                val at = s.groupValues[1].toInt() * 60 + s.groupValues[2].replace(':', '.').toDouble() - offset
                out += LyricLine(maxOf(0.0, at), words)
            }
        }
        return out.sortedBy { it.at }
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
    /** The song's lyrics ([web]: LRCLIB may be asked). Kept a month, a miss a day. Blocking. */
    fun get(t: MusicItem, web: Boolean): LyricsFound {
        val key = "lyrics:${t.src}:${t.id}"
        cache.read(key)?.takeIf { it.until > clock() }?.let { return of(it.body) }
        if (!web) return LyricsFound()
        val title = MusicWords.plainTitle(t.title)
        val artist = MusicWords.plainTitle(t.artist.split(',')[0])
        if (title.isEmpty() || artist.isEmpty()) return LyricsFound()
        val params = mutableMapOf<String, Any?>("track_name" to title, "artist_name" to artist)
        if (t.album.isNotEmpty()) params["album_name"] = MusicWords.plainTitle(t.album)
        if (t.duration > 0) params["duration"] = t.duration
        val a = http.get(withQuery(LRCLIB, params), mapOf("User-Agent" to "Prism TV $version (an Android TV app)"))
        if (a.status == 0) return LyricsFound()
        val d = parseJson(a.body) as? JsonObject
        val found = when {
            !a.ok -> LyricsFound()
            d("instrumental").bool == true -> LyricsFound(instrumental = true)
            else -> {
                val synced = d("syncedLyrics").str
                LyricsFound(Lrc.withPauses(Lrc.parse(synced)), if (synced.isNotEmpty()) "" else d("plainLyrics").str)
            }
        }
        cache.write(key, Kept(text(found), clock() + if (found.any) MONTH else DAY))
        return found
    }

    private fun text(f: LyricsFound) = JsonObject(mapOf(
        "lines" to JsonArray(f.lines.map { JsonArray(listOf(JsonPrimitive(it.at), JsonPrimitive(it.words))) }),
        "plain" to JsonPrimitive(f.plain), "instrumental" to JsonPrimitive(f.instrumental),
    )).toString()

    private fun of(text: String): LyricsFound {
        val o = parseJson(text) as? JsonObject
        return LyricsFound(
            o("lines").arr.mapNotNull { (it as? JsonArray)?.let { p -> LyricLine(p.getOrNull(0).double ?: 0.0, p.getOrNull(1).str) } },
            o("plain").str, o("instrumental").bool == true,
        )
    }

    companion object {
        const val LRCLIB = "https://lrclib.net/api/get"
        const val DAY = 24 * 3_600_000L
        const val MONTH = 30 * DAY
    }
}
