package com.prismtv.core.keyboard

import com.prismtv.core.net.Http
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Settings › Keyboard › Keyboard suggestions (the add-on's suggest.py): completions of what is typed from Google's
 * public suggestion service, after the keyboard's own corrections and predictions in the chips.
 *
 * Only plain words are looked up: text with digits, @, /, : or dots (keys, links, e-mail addresses, codes), a word
 * with a capital inside it (eyJhbGci...: looks like a code) or longer than 20 letters never leaves the box, and the
 * keyboard never asks for a password, a link or a code at all. Nothing typed is logged.
 */
class Suggest(private val http: Http, private val now: () -> Long = System::currentTimeMillis) {
    /** Answers by the text asked, lower case, kept a day (the add-on's cache) and at most [KEEP] of them. */
    private val kept = object : LinkedHashMap<String, Pair<Long, List<String>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<String>>>?) = size > KEEP
    }

    /**
     * The service's completions of [text] (at most eight, not the text itself), in the keyboard's language [hl] ("en",
     * "de"); empty when not allowed or no answer.
     */
    fun words(text: String, hl: String = "en"): List<String> {
        val t = text.trim()
        if (!allowed(t)) return emptyList()
        val key = hl + "\u0000" + t.lowercase()
        synchronized(kept) { kept[key]?.let { (at, list) -> if (now() - at < DAY_MS) return list } }
        val answer = runCatching {
            http.get(withQuery(URL, mapOf("client" to "firefox", "hl" to hl, "ie" to "utf-8", "oe" to "utf-8", "q" to t)))
        }.getOrNull() ?: return emptyList()
        if (!answer.ok) return emptyList()
        val list = parse(answer.body, t)
        synchronized(kept) { kept[key] = now() to list }
        return list
    }

    companion object {
        const val URL = "https://suggestqueries.google.com/complete/search"
        private const val DAY_MS = 24L * 3600 * 1000
        private const val KEEP = 200

        /** Letters, with ' - & and spaces between, 2 to 40 long (the add-on's WORDS). */
        private val WORDS = Regex("""^[\p{L}\p{M}](?:[\p{L}\p{M}]|['\- &]){1,39}$""")

        /** A capital after letters at a word's start: a code, not a word (the add-on's MIXED). */
        private val MIXED = Regex("""^[\p{L}\p{M}]+[A-Z]""")

        fun allowed(text: String): Boolean {
            val t = text.trim()
            if (!WORDS.matches(t) || "**" in t) return false
            return t.split(' ').filter { it.isNotEmpty() }.none { MIXED.containsMatchIn(it) || it.length > 20 }
        }

        /** The service's answer, ["text", ["one", "two", ...]]: the words, not [text] again, at most eight. */
        fun parse(body: String, text: String): List<String> {
            val all = (parseJson(body) as? JsonArray) ?: return emptyList()
            val found = all.getOrNull(1) as? JsonArray ?: return emptyList()
            return found.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                .filter { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
                .take(8)
        }
    }
}
