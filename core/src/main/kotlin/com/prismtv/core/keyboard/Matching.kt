package com.prismtv.core.keyboard

import java.text.Normalizer

/**
 * How a search matches names as it is typed (Trung, 21 Dec 2026: "make sure the regular search and IPTV search is also
 * smart"): case, accents and marks do not count, the words may come in any order, and the last word may be half typed
 * ("bbc on" finds "BBC One HD", "one bbc" too; "beyonce" finds "Beyoncé").
 */
object Matching {
    private val MARKS = Regex("\\p{M}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** [s] in lower case, without accents, its words split on anything that is not a letter or a digit. */
    fun words(s: String): List<String> =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().split(NOT_WORD).filter { it.isNotEmpty() }

    /** Every word of [query] starts one of [name]'s words; an empty query matches nothing. */
    fun matches(query: String, name: String): Boolean {
        val q = words(query)
        if (q.isEmpty()) return false
        val n = words(name)
        return q.all { w -> n.any { it.startsWith(w) } }
    }

    /**
     * How well [name] answers [query], higher is better (0: not at all): the whole name, then the name starting with
     * the query, then its words in order, then anywhere.
     */
    fun score(query: String, name: String): Int {
        if (!matches(query, name)) return 0
        val q = words(query).joinToString(" ")
        val n = words(name).joinToString(" ")
        return when {
            n == q -> 4
            n.startsWith(q) -> 3
            " $n".contains(" $q") -> 2
            else -> 1
        }
    }

    /** The items whose names match [query], the best first (the list's own order among equals). */
    fun <T> best(query: String, items: List<T>, name: (T) -> String): List<T> =
        items.map { it to score(query, name(it)) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }

    /**
     * Whether [name] completes what is typed, for a chip that puts the whole name in: it holds the text from a word's
     * start, and is more than the text.
     */
    fun completes(typed: String, name: String): Boolean {
        val t = words(typed).joinToString(" ")
        val n = words(name).joinToString(" ")
        return t.isNotEmpty() && n != t && " $n".contains(" $t")
    }
}
