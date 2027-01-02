package com.prismtv.core.music

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Kept
import com.prismtv.core.net.arr
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.settings.Choice
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Who translates the lyrics ([BoxTranslator]). One small face, so another can take its place (Google Cloud Translation,
 * Microsoft's or DeepL's with a key of the user's own) with nothing else changed. ML Kit's translation can't be one
 * (Google's terms for it leave TVs out), and the free one behind Google's own web page refuses everyone since September
 * 2026 (HTTP 429).
 */
interface Translator {
    /** The letters asked for at once (a longer line alone): a service has its limit, the box none. */
    val most: Int get() = Int.MAX_VALUE

    /** [lines] in the language [to] ("vi", "zh-CN"), as many as were asked; null when nothing answered. Blocking. */
    fun translate(lines: List<String>, to: String): Said?

    /** [from]: the language the words were found to be in ("" when not said). */
    data class Said(val lines: List<String>, val from: String)
}

/**
 * A translation under each line of the lyrics on Now Playing, as Apple Music shows it (Trung, 29 Dec 2026: "Lyrics
 * translation ... Handy with Vietnamese as your second language"; the Kodi add-on's lyrics.translate, 0.99.141). A song
 * already in the language asked for shows none, nor one whose language isn't certain, nor does a line that comes back as it was ("Oh, oh", a name). Every
 * answer is kept for a month under the song's words and the language, so a song is asked for once.
 */
class LyricsTranslation(private val by: Translator, private val cache: Cache, private val clock: () -> Long = System::currentTimeMillis) {
    /** The translation of each of [lines] ("" for none); empty: nothing to show; null: no answer. Blocking. */
    fun of(lines: List<String>, to: String): List<String>? {
        if (to.isEmpty() || to == OFF) return emptyList()
        val asked = lines.withIndex().filter { (_, l) -> l.any { it.isLetter() } }.map { (i, l) -> i to l.trim() }
        if (asked.isEmpty()) return emptyList()
        // "lyrtr2": the answers kept before 2 Jan 2027 hold songs taken for the wrong language
        val key = "lyrtr2:$to:" + sha1(asked.joinToString("\n") { it.second })
        cache.read(key)?.takeIf { it.until > clock() }?.let { k ->
            val kept = runCatching { parseJson(k.body).arr.map { it.str } }.getOrNull().orEmpty()
            return kept.takeIf { it.size == lines.size }.orEmpty()
        }
        val out = arrayOfNulls<String>(lines.size)
        val from = ArrayList<String>()
        for (group in groups(asked)) {
            val said = by.translate(group.map { it.second }, to) ?: return null
            from += said.from
            // a line missing would put every one after it under the wrong words
            if (said.lines.size != group.size) continue
            group.zip(said.lines).forEach { (at, line) -> if (!line.equals(at.second, ignoreCase = true)) out[at.first] = line }
        }
        val same = from.all { it.isNotEmpty() && it.substringBefore('-').equals(to.substringBefore('-'), ignoreCase = true) }
        val found = if (same || out.all { it.isNullOrEmpty() }) emptyList() else out.map { it.orEmpty() }
        cache.write(key, Kept(JsonArray(found.map(::JsonPrimitive)).toString(), clock() + Lyrics.MONTH))
        return found
    }

    /** The lines in groups of at most the translator's [Translator.most] letters (a longer line alone). */
    private fun groups(lines: List<Pair<Int, String>>): List<List<Pair<Int, String>>> {
        val out = ArrayList<MutableList<Pair<Int, String>>>()
        var size = 0
        for (l in lines) {
            if (out.isEmpty() || size + l.second.length + 1L > by.most) {
                out += ArrayList<Pair<Int, String>>()
                size = 0
            }
            out.last() += l
            size += l.second.length + 1
        }
        return out
    }

    private fun sha1(s: String) = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** Settings › Music › Translate lyrics: [OFF] or a language of [CHOICES]. */
        const val ID = "lyrics_translate"
        const val OFF = "off"

        val CHOICES = listOf(
            Choice(OFF, "Off"), Choice("en", "English"), Choice("vi", "Vietnamese"), Choice("de", "German"), Choice("es", "Spanish"), Choice("fr", "French"),
            Choice("it", "Italian"), Choice("pt", "Portuguese"), Choice("ru", "Russian"), Choice("zh-CN", "Chinese (Simplified)"), Choice("ja", "Japanese"),
            Choice("ko", "Korean"),
        )
    }
}
