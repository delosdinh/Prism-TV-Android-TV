package com.prismtv.core.keyboard

import kotlin.math.abs
import kotlin.math.ln

/**
 * Suggestions and auto-correction for the side keyboard: the Prism TV Launcher's WordPredictor (English), so the
 * launcher, the Kodi skin and the app correct and predict alike. From a list of the 56,000 most common English words
 * in frequency order (resources/keyboard; who made the lists and their licences: CREDITS.txt there). On a TV the
 * usual slip is landing on the key next to the one meant, so neighbouring-key mistakes are the cheapest corrections.
 *
 * Next-word predictions come from the most common two- and three-word phrases, with what was typed after a word
 * before ahead of them. What it learns stays on the box ([Store]); nothing typed is logged or sent anywhere.
 */
class WordPredictor(private val store: Store) {
    /** Where what the keyboard learns is kept (its own file on the box, in no backup; a map in tests). */
    interface Store {
        fun strings(key: String): Set<String>
        fun putStrings(key: String, value: Set<String>)
        fun string(key: String): String?
        fun putString(key: String, value: String)
    }

    /** A [Store] in memory (tests, and while the box's own is not there). */
    class MemoryStore : Store {
        private val sets = HashMap<String, Set<String>>()
        private val texts = HashMap<String, String>()
        override fun strings(key: String) = sets[key].orEmpty()
        override fun putStrings(key: String, value: Set<String>) { sets[key] = value }
        override fun string(key: String) = texts[key]
        override fun putString(key: String, value: String) { texts[key] = value }
    }

    /** By rank (0 = the commonest): each word in lowercase, and whether it is a known word never suggested. */
    private var words: Array<String> = emptyArray()
    private var quietByRank = BooleanArray(0)

    /** Every word, alphabetical, with its rank alongside (look-ups are a binary search). */
    private var sorted: Array<String> = emptyArray()
    private var sortedRank = IntArray(0)
    private val userWords = HashSet<String>()

    /** Context ("of", "i am") → likely next words, the likeliest first. */
    private val nextByContext = HashMap<String, Array<String>>(4_000)

    /** "previous\tnext" → times typed, the most recently used last (capped). */
    private val learnedNext = LinkedHashMap<String, Int>(256, 0.75f, true)

    /** Reads the word list and the phrases (each a line of the files). */
    fun load(wordLines: Sequence<String>, nextLines: Sequence<String>) {
        val list = ArrayList<String>(60_000)
        val quiet = ArrayList<Boolean>(60_000)
        wordLines.forEach { raw ->
            if (raw.isBlank()) return@forEach
            var w = raw.trim()
            val q = w.startsWith("!")
            if (q) w = w.substring(1)
            if (w.startsWith("~")) w = w.substring(1)
            list += w.lowercase()
            quiet += q
        }
        words = list.toTypedArray()
        quietByRank = BooleanArray(list.size) { quiet[it] }
        val order = list.indices.sortedWith(compareBy<Int> { list[it] }.thenBy { it })
        sorted = Array(order.size) { list[order[it]] }
        sortedRank = IntArray(order.size) { order[it] }
        userWords += store.strings(USER_WORDS)
        nextLines.forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) nextByContext[line.substring(0, tab)] = line.substring(tab + 1).split(' ').toTypedArray()
        }
        store.string(LEARNED_NEXT)?.lineSequence()?.forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) parts[2].toIntOrNull()?.let { learnedNext[parts[0] + "\t" + parts[1]] = it }
        }
    }

    /** First index in [sorted] at or after [key]. */
    private fun lowerBound(key: String): Int {
        val i = sorted.binarySearch(key)
        if (i < 0) return -i - 1
        var j = i
        while (j > 0 && sorted[j - 1] == key) j--
        return j
    }

    /** How common [w] is (0 = the commonest), or -1 when it is not in the list. */
    fun rankOf(w: String): Int {
        val low = w.lowercase()
        val i = lowerBound(low)
        return if (i < sorted.size && sorted[i] == low) sortedRank[i] else -1
    }

    /**
     * What usually follows [prev1] (with [prev2] before it, if any), best first: what was typed after it before, then
     * common three-word phrases, then two-word ones.
     */
    @Synchronized
    fun nextWords(prev2: String?, prev1: String, n: Int): List<String> {
        val p1 = prev1.lowercase()
        val out = ArrayList<String>(n)
        fun add(w: String) {
            if (out.size < n && out.none { it.equals(w, ignoreCase = true) }) out += w
        }
        val phrase = prev2?.let { nextByContext[it.lowercase() + " " + p1]?.asList() }.orEmpty()
        val pair = nextByContext[p1]?.asList().orEmpty()
        val spelt = (phrase + pair).associateBy { it.lowercase() }
        learnedNext.entries.filter { it.key.startsWith(p1 + "\t") }.sortedByDescending { it.value }
            .forEach { e -> e.key.substringAfter('\t').let { add(spelt[it] ?: shownNext(it)) } }
        phrase.forEach(::add)
        pair.forEach(::add)
        return out
    }

    /** Remembers that [word] was typed after [prev], so it is offered there next time. */
    @Synchronized
    fun learnNext(prev: String, word: String) {
        val a = prev.lowercase()
        val b = word.lowercase()
        if (a.isEmpty() || b.isEmpty() || a.length > 30 || b.length > 30) return
        if (!(a.all { it.isLetter() || it == '\'' } && b.all { it.isLetter() || it == '\'' })) return
        val key = a + "\t" + b
        learnedNext[key] = (learnedNext[key] ?: 0) + 1
        while (learnedNext.size > MAX_LEARNED_NEXT) learnedNext.remove(learnedNext.keys.first())
        store.putString(LEARNED_NEXT, learnedNext.entries.joinToString("\n") { it.key + "\t" + it.value })
    }

    /** A learnt word as it is written ("I", "I'm"; otherwise lowercase, cased later to fit). */
    private fun shownNext(w: String): String = if (w == "i" || w.startsWith("i'")) "I" + w.substring(1) else w

    fun isWord(word: String): Boolean {
        val w = word.lowercase()
        return rankOf(w) >= 0 || w in userWords || w.all { it.isDigit() }
    }

    /** Remembers a word kept as typed, so it is never corrected again. */
    @Synchronized
    fun learn(word: String) {
        val w = word.lowercase()
        if (w.length < 2 || w.length > 30 || w in userWords) return
        // known words need not be learnt, unless auto-correction would change them (commonSlip)
        if (isWord(w) && autoCorrection(w) == null) return
        userWords += w
        store.putStrings(USER_WORDS, HashSet(userWords))
    }

    private fun score(r: Int): Double = ln((if (r < 0) 200_000 else r) + 10.0)

    /** The commonest words starting with [prefix] (not the prefix itself). */
    fun complete(prefix: String, n: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        var lo = lowerBound(p)
        val found = ArrayList<Pair<String, Int>>()
        while (lo < sorted.size && sorted[lo].startsWith(p)) {
            val r = sortedRank[lo]
            if (words[r] != p && !quietByRank[r]) found += words[r] to r
            lo++
        }
        userWords.filter { it.startsWith(p) && it != p }.forEach { found += it to 150_000 }
        found.sortBy { it.second }
        return found.take(n).map { shownNext(it.first) }
    }

    /**
     * Likely meant words for [typed], best first: one slip away (a neighbouring key, two keys swapped, a doubled or a
     * missed letter), weighted by how common each is.
     */
    fun corrections(typed: String, n: Int): List<String> {
        val w = typed.lowercase()
        if (w.length < 2 || w.any { it.code > 127 }) return emptyList()
        CONTRACTIONS[w]?.let { return listOf(it) }
        return correctionRanks(w, n).map { words[it] }
    }

    private fun correctionRanks(w: String, n: Int): List<Int> {
        if (w.length < 2) return emptyList()
        val best = HashMap<Int, Double>()
        fun offer(key: String, cost: Double) {
            var i = lowerBound(key)
            while (i < sorted.size && sorted[i] == key) {
                val r = sortedRank[i++]
                if (quietByRank[r] || words[r] == w) continue
                val s = score(r) + cost
                if (s < (best[r] ?: Double.MAX_VALUE)) best[r] = s
            }
        }
        for (i in 0..w.length) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if (b.isNotEmpty()) {
                // an extra letter (often a doubled press)
                offer(a + b.substring(1), if (i > 0 && w[i - 1] == b[0]) 0.7 else 1.4)
                for (ch in 'a'..'z') {
                    if (ch == b[0]) continue
                    offer(a + ch + b.substring(1), if (neighbours(b[0], ch)) 0.6 else 2.2)
                }
            }
            if (b.length > 1) offer(a + b[1] + b[0] + b.substring(2), 1.0)
            // a missed letter
            for (ch in 'a'..'z') offer(a + ch + b, 1.3)
        }
        return best.entries.sortedBy { it.value }.take(n).map { it.key }
    }

    /**
     * The correction auto-correction would make for [typed], or null: only for a word it does not know (or barely
     * knows, [commonSlip]), and only when the fix is clearly likely (a common word one slip away).
     */
    fun autoCorrection(typed: String): String? {
        val w = typed.lowercase()
        if (w == "i") return "I"
        if (w.length < 2 || w.any { !it.isLetter() && it != '\'' }) return null
        // an accent was chosen on purpose (café, naïve): never "corrected" away
        if (w.any { it.code > 127 }) return null
        if (w in userWords) return null
        if (rankOf(w) >= 0) return commonSlip(w)
        CONTRACTIONS[w]?.let { return it }
        val c = correctionRanks(w, 1).firstOrNull() ?: return null
        return words[c].takeIf { c < SURE_RANK }
    }

    /**
     * The word list comes from scanned books, so it also holds misreadings such as "rhe", "tou" and "yoy". A rare
     * three-letter word like that, one neighbouring key from one of the hundred commonest words, is almost always that
     * word mistyped ("rhe" → "the"). Words kept as typed are never changed.
     */
    private fun commonSlip(w: String): String? {
        if (w.length != 3 || w in userWords || rankOf(w) < RARE_RANK) return null
        var best: String? = null
        var bestRank = COMMON_RANK
        for (i in w.indices) {
            for (ch in 'a'..'z') {
                if (ch == w[i] || !neighbours(w[i], ch)) continue
                val c = w.substring(0, i) + ch + w.substring(i + 1)
                val r = rankOf(c)
                if (r in 0 until bestRank && !quietByRank[r]) {
                    best = c
                    bestRank = r
                }
            }
        }
        return best
    }

    companion object {
        private const val USER_WORDS = "userWords"
        private const val LEARNED_NEXT = "learnedNext"

        /** See [commonSlip]: rarer than this, and one slip from a word commoner than [COMMON_RANK]. */
        private const val RARE_RANK = 30_000
        private const val COMMON_RANK = 100

        /** An unknown word is only changed into one of the commonest this many. */
        private const val SURE_RANK = 30_000

        /** Phrases learnt from typing, at most (the least recently used go first). */
        private const val MAX_LEARNED_NEXT = 1_500

        /** The predictor with the lists bundled in Prism TV (about a quarter of a second: call it off the main thread). */
        fun bundled(store: Store): WordPredictor = WordPredictor(store).also { p ->
            fun lines(name: String): Sequence<String> {
                val stream = WordPredictor::class.java.getResourceAsStream("/keyboard/$name") ?: return emptySequence()
                return stream.bufferedReader(Charsets.UTF_8).use { it.readLines() }.asSequence()
            }
            p.load(lines("en_words.txt"), lines("en_next.txt"))
        }

        /** Apostrophe-less contractions, as iOS fixes them ("id" and "ill" are words). */
        private val CONTRACTIONS = mapOf(
            "im" to "I'm", "ive" to "I've",
            "dont" to "don't", "cant" to "can't", "wont" to "won't", "didnt" to "didn't", "doesnt" to "doesn't",
            "isnt" to "isn't", "wasnt" to "wasn't", "arent" to "aren't", "werent" to "weren't", "havent" to "haven't",
            "hasnt" to "hasn't", "hadnt" to "hadn't", "wouldnt" to "wouldn't", "couldnt" to "couldn't",
            "shouldnt" to "shouldn't", "thats" to "that's", "whats" to "what's", "youre" to "you're",
            "theyre" to "they're", "youve" to "you've", "youll" to "you'll", "theyve" to "they've",
            "theyll" to "they'll", "theres" to "there's", "heres" to "here's", "wheres" to "where's",
            "hes" to "he's", "shes" to "she's", "weve" to "we've", "aint" to "ain't", "yall" to "y'all",
        )

        private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

        /**
         * Keys touching each other on a QWERTY keyboard (the same row, or the row above or below). The slips the list
         * was built to catch are QWERTY's; on the side keyboard's ABC grid they are simply the cheaper guesses.
         */
        fun neighbours(a: Char, b: Char): Boolean {
            val ra = ROWS.indexOfFirst { a in it }
            val rb = ROWS.indexOfFirst { b in it }
            if (ra < 0 || rb < 0 || abs(ra - rb) > 1) return false
            val xa = ROWS[ra].indexOf(a) + ra * 0.5f
            val xb = ROWS[rb].indexOf(b) + rb * 0.5f
            return abs(xa - xb) <= 1.01f
        }
    }
}
