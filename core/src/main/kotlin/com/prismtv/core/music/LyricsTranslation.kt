package com.prismtv.core.music

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.arr
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import com.prismtv.core.settings.Choice
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Who translates the lyrics. One small face, so another service can take its place (Google Cloud Translation, Microsoft's
 * or DeepL's with a key of the user's own) with nothing else changed. ML Kit's translation on the box itself can't be
 * one: Google's terms for it leave TVs out.
 */
interface Translator {
    /** [lines] in the language [to] ("vi", "zh-CN"), as many as were asked; null when nothing answered. Blocking. */
    fun translate(lines: List<String>, to: String): Said?

    /** [from]: the language the words were found to be in ("" when not said). */
    data class Said(val lines: List<String>, val from: String)
}

/**
 * Google's translator as its own web page asks it (the Kodi add-on's service, 0.99.141): no key and no sign-in, and only
 * the words and the language are sent. It is not an official service: it may change or stop without a word, and it
 * refuses (HTTP 429) who asks a lot. No answer simply means no translation.
 */
class GoogleWebTranslator(private val http: Http) : Translator {
    override fun translate(lines: List<String>, to: String): Translator.Said? {
        val a = http.get(withQuery(ADDRESS, mapOf("client" to "gtx", "sl" to "auto", "tl" to to, "dt" to "t", "q" to lines.joinToString("\n"))), emptyMap(), WAIT_MS)
        return if (a.ok) read(a.body) else null
    }

    companion object {
        const val ADDRESS = "https://translate.googleapis.com/translate_a/single"
        const val WAIT_MS = 8_000

        /**
         * Its answer, one line for each asked: [[[translation, original], ...], null, "en", ...]. A line can come back in
         * pieces (one for each sentence); a piece whose original ends with a line break ends the line.
         */
        fun read(body: String): Translator.Said? {
            val answer = runCatching { parseJson(body) as? JsonArray }.getOrNull() ?: return null
            val out = ArrayList<String>()
            val now = StringBuilder()
            var open = false
            for (piece in answer.getOrNull(0).arr) {
                val p = piece as? JsonArray ?: continue
                if (p.size < 2 || (p[0] as? JsonPrimitive)?.isString != true) continue
                now.append(p[0].str)
                open = true
                if (p[1].str.endsWith("\n")) {
                    out += now.toString().trim()
                    now.clear()
                    open = false
                }
            }
            if (open) out += now.toString().trim()
            return if (out.isEmpty()) null else Translator.Said(out, (answer.getOrNull(2) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty())
        }
    }
}

/**
 * A translation under each line of the lyrics on Now Playing, as Apple Music shows it (Trung, 29 Dec 2026: "Lyrics
 * translation ... Handy with Vietnamese as your second language"; the Kodi add-on's lyrics.translate, 0.99.141). A song
 * already in the language asked for shows none, nor does a line that comes back as it was ("Oh, oh", a name). Every
 * answer is kept for a month under the song's words and the language, so a song is asked for once.
 */
class LyricsTranslation(private val by: Translator, private val cache: Cache, private val clock: () -> Long = System::currentTimeMillis) {
    /** The translation of each of [lines] ("" for none); empty: nothing to show; null: no answer. Blocking. */
    fun of(lines: List<String>, to: String): List<String>? {
        if (to.isEmpty() || to == OFF) return emptyList()
        val asked = lines.withIndex().filter { (_, l) -> l.any { it.isLetter() } }.map { (i, l) -> i to l.trim() }
        if (asked.isEmpty()) return emptyList()
        val key = "lyrtr:$to:" + sha1(asked.joinToString("\n") { it.second })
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

    /** The lines in groups of at most [GROUP] letters (a longer line alone): a GET's address has a limit. */
    private fun groups(lines: List<Pair<Int, String>>): List<List<Pair<Int, String>>> {
        val out = ArrayList<MutableList<Pair<Int, String>>>()
        var size = 0
        for (l in lines) {
            if (out.isEmpty() || size + l.second.length + 1 > GROUP) {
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
        const val GROUP = 1500

        val CHOICES = listOf(
            Choice(OFF, "Off"), Choice("en", "English"), Choice("vi", "Vietnamese"), Choice("de", "German"), Choice("es", "Spanish"), Choice("fr", "French"),
            Choice("it", "Italian"), Choice("pt", "Portuguese"), Choice("ru", "Russian"), Choice("zh-CN", "Chinese (Simplified)"), Choice("ja", "Japanese"),
            Choice("ko", "Korean"),
        )
    }
}
