package com.prismtv.core.keyboard

import kotlin.math.abs
import kotlin.math.ln

/**
 * Suggestions and auto-correction for the keyboards: the Prism TV Launcher's WordPredictor, one per language
 * ([KeyboardLanguage]; Trung's pick A7 of 1 Jan 2027 brought the launcher's other four), so the launcher, the Kodi skin
 * and the app correct and predict alike. From a list of the 56,000 (English) or 60,000 most common words in frequency
 * order (resources/keyboard; who made the lists and their licences: CREDITS.txt there). On a TV the usual slip is
 * landing on the key next to the one meant, so neighbouring-key mistakes are the cheapest corrections.
 *
 * Next-word predictions come from the most common two- and three-word phrases, with what was typed after a word
 * before ahead of them. What it learns stays on the box ([Store]), each language apart; nothing typed is logged or
 * sent anywhere.
 *
 * Accents are hard work with a remote (hold the letter, then pick), so outside English they are matched loosely:
 * "ecole" completes and corrects to "école", "strasse" to "Straße", and "esta" offers "está". Words keep the capital
 * they are written with (German nouns: "haus" becomes "Haus").
 */
class WordPredictor(private val store: Store, val language: KeyboardLanguage = KeyboardLanguage.English) {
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

    private val english = language == KeyboardLanguage.English

    /** By rank (0 = the commonest): each word in lowercase, as written where that differs ("Haus"), quiet, firm capital. */
    private var words: Array<String> = emptyArray()
    private var written: Array<String?> = emptyArray()

    /** Known words that are never suggested. */
    private var quietByRank = BooleanArray(0)

    /** A capital that is nearly always there, so a lowercase "haus" is corrected to it. */
    private var firmCapital = BooleanArray(0)

    /**
     * Every word without its accents, alphabetical, with its rank alongside: flat arrays instead of a hash map (a few MB
     * less in memory), and look-ups are a binary search. English words have no accents, so this is the list itself.
     */
    private var folded: Array<String> = emptyArray()
    private var foldedRank = IntArray(0)
    private val userWords = HashSet<String>()

    /** Context ("of", "i am") → likely next words, the likeliest first. */
    private val nextByContext = HashMap<String, Array<String>>(4_000)

    /** "previous\tnext" → times typed, the most recently used last (capped). */
    private val learnedNext = LinkedHashMap<String, Int>(256, 0.75f, true)

    // English keeps the keys it always had, so nothing learnt before the languages came is lost
    private val userWordsKey = if (english) USER_WORDS else "${USER_WORDS}_${language.tag}"
    private val learnedNextKey = if (english) LEARNED_NEXT else "${LEARNED_NEXT}_${language.tag}"

    /** Reads the word list and the phrases (each a line of the files). */
    fun load(wordLines: Sequence<String>, nextLines: Sequence<String>) {
        val list = ArrayList<String>(64_000)
        val shownList = ArrayList<String?>(64_000)
        val quietList = ArrayList<Boolean>(64_000)
        val firmList = ArrayList<Boolean>(64_000)
        wordLines.forEach { raw ->
            if (raw.isBlank()) return@forEach
            var w = raw.trim()
            val q = w.startsWith("!")
            if (q) w = w.substring(1)
            // ~: a capital that is not certain ("Leben", also the verb "leben"), offered but never forced
            val unsure = w.startsWith("~")
            if (unsure) w = w.substring(1)
            val low = w.lowercase()
            list += low
            shownList += if (low == w) null else w
            quietList += q
            firmList += !unsure && low != w
        }
        words = list.toTypedArray()
        written = shownList.toTypedArray()
        quietByRank = BooleanArray(list.size) { quietList[it] }
        firmCapital = BooleanArray(list.size) { firmList[it] }
        val keys = Array(list.size) { fold(list[it]) }
        val order = list.indices.sortedWith(compareBy<Int> { keys[it] }.thenBy { it })
        folded = Array(order.size) { keys[order[it]] }
        foldedRank = IntArray(order.size) { order[it] }
        userWords += store.strings(userWordsKey)
        nextLines.forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) nextByContext[line.substring(0, tab)] = line.substring(tab + 1).split(' ').toTypedArray()
        }
        store.string(learnedNextKey)?.lineSequence()?.forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) parts[2].toIntOrNull()?.let { learnedNext[parts[0] + "\t" + parts[1]] = it }
        }
    }

    /** First index in [folded] at or after [key]. */
    private fun lowerBound(key: String): Int {
        val i = folded.binarySearch(key)
        if (i < 0) return -i - 1
        var j = i
        while (j > 0 && folded[j - 1] == key) j--
        return j
    }

    /** How common [w] is (0 = the commonest), or -1 when it is not in the list. */
    fun rankOf(w: String): Int {
        val low = w.lowercase()
        val f = fold(low)
        var i = lowerBound(f)
        while (i < folded.size && folded[i] == f) {
            val r = foldedRank[i] // ascending within a key
            if (words[r] == low) return r
            i++
        }
        return -1
    }

    /** The word at rank [r] as it is written. */
    private fun shown(r: Int): String = written[r] ?: words[r]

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
        // learnt words are kept lowercase: written as the phrase lists write them where they can (York)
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
        store.putString(learnedNextKey, learnedNext.entries.joinToString("\n") { it.key + "\t" + it.value })
    }

    /** A learnt word as it is written ("I", "I'm", "Haus"; otherwise lowercase, cased later to fit). */
    private fun shownNext(w: String): String = when {
        english -> if (w == "i" || w.startsWith("i'")) "I" + w.substring(1) else w
        else -> rankOf(w).let { if (it >= 0) shown(it) else w }
    }

    fun isWord(word: String): Boolean {
        val w = word.lowercase()
        return rankOf(w) >= 0 || w in userWords || w.all { it.isDigit() }
    }

    /** Remembers a word kept as typed, so it is never corrected again. */
    @Synchronized
    fun learn(word: String) {
        val w = word.lowercase()
        if (w.length < 2 || w.length > 30 || w in userWords) return
        // known words need not be learnt, unless auto-correction would change them (commonSlip, a capital)
        if (isWord(w) && autoCorrection(w) == null) return
        userWords += w
        store.putStrings(userWordsKey, HashSet(userWords))
    }

    private fun score(r: Int): Double = ln((if (r < 0) 200_000 else r) + 10.0)

    /**
     * True if [cand] keeps every accent typed in [typed]: an accent was chosen on purpose, so "é" never matches a plain
     * "e" (while a plain letter matches any of its accents).
     */
    private fun keepsAccents(typed: String, cand: String): Boolean = typed.all { it.code < 128 || it in cand }

    /** The commonest words starting with [prefix] (not the prefix itself), as they are written. */
    fun complete(prefix: String, n: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        val fp = fold(p)
        var lo = lowerBound(fp)
        val found = ArrayList<Pair<String, Int>>()
        while (lo < folded.size && folded[lo].startsWith(fp)) {
            val r = foldedRank[lo]
            val w = words[r]
            if (w != p && !quietByRank[r] && (english || keepsAccents(p, w))) found += shown(r) to r
            lo++
        }
        userWords.filter { fold(it).startsWith(fp) && it != p && (english || keepsAccents(p, it)) }.forEach { found += it to 150_000 }
        found.sortBy { it.second }
        // a rare spelling of a word already offered (nào after não) is a misspelling, not another word
        val seen = HashSet<String>()
        return found.filter { (w, r) -> seen.add(fold(w.lowercase())) || r < 20_000 }.take(n).map { if (english) shownNext(it.first) else it.first }
    }

    /**
     * Likely meant words for [typed], best first, as they are written: one slip away (a neighbouring key, two keys
     * swapped, a doubled or a missed letter), weighted by how common each is. Outside English the same word with its
     * accents ("ecole" → "école") comes first.
     */
    fun corrections(typed: String, n: Int): List<String> {
        val w = typed.lowercase()
        if (w.length < 2) return emptyList()
        // English: an accent was chosen on purpose: "café" should not offer "caf" (the é dropped as a slip)
        if (english && w.any { it.code > 127 }) return emptyList()
        contraction(w)?.let { return listOf(it) }
        return correctionRanks(w, n).map { shown(it) }
    }

    /** [corrections] as ranks; [w] is lowercase. */
    private fun correctionRanks(w: String, n: Int): List<Int> {
        if (w.length < 2) return emptyList()
        val best = HashMap<Int, Double>()
        fun offer(key: String, cost: Double) {
            var i = lowerBound(key)
            while (i < folded.size && folded[i] == key) {
                val r = foldedRank[i++]
                if (quietByRank[r] || words[r] == w) continue
                // losing an accent typed costs as much as a slip
                val s = score(r) + cost + if (english || keepsAccents(w, words[r])) 0.0 else 1.5
                if (s < (best[r] ?: Double.MAX_VALUE)) best[r] = s
            }
        }
        val f = fold(w)
        // the accents left out (ecole → école, strasse → Straße, ano → año): ahead of any slip, as the letters are
        // all there ("ano" is año, not "no" with an extra letter)
        if (!english) offer(f, -50.0)
        for (i in 0..f.length) {
            val a = f.substring(0, i)
            val b = f.substring(i)
            if (b.isNotEmpty()) {
                // an extra letter (often a doubled press)
                offer(a + b.substring(1), if (i > 0 && f[i - 1] == b[0]) 0.7 else 1.4)
                for (ch in 'a'..'z') {
                    if (ch == b[0]) continue
                    offer(a + ch + b.substring(1), if (near(b[0], ch)) 0.6 else 2.2)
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
     * knows, [commonSlip]), and only when the fix is clearly likely (a common word one slip away, or the same word with
     * its accents). A known word only ever gets its usual capital (haus → Haus).
     */
    fun autoCorrection(typed: String): String? {
        val w = typed.lowercase()
        if (english && w == "i") return "I"
        if (w.length < 2 || w.any { !it.isLetter() && it != '\'' }) return null
        // English: an accent was chosen on purpose (café, naïve), never "corrected" away
        if (english && w.any { it.code > 127 }) return null
        if (w in userWords) return null
        val r = rankOf(w)
        if (r >= 0) {
            if (english) return commonSlip(w)
            return if (firmCapital[r] && typed == w) shown(r) else null
        }
        contraction(w)?.let { return it }
        val c = correctionRanks(w, 1).firstOrNull() ?: return null
        // a common word one slip away, or (outside English) the very word with its accents put back
        val sameWord = !english && fold(words[c]) == fold(w)
        return shown(c).takeIf { c < (if (sameWord) words.size else SURE_RANK) }
    }

    /** Words written without their apostrophe ("dont", "cest"), as iOS fixes them. */
    private fun contraction(w: String): String? = when (language) {
        KeyboardLanguage.English -> CONTRACTIONS[w]
        KeyboardLanguage.French -> FRENCH_CONTRACTIONS[w]
        else -> null
    }

    /**
     * The English word list comes from scanned books, so it also holds misreadings such as "rhe", "tou" and "yoy". A
     * rare three-letter word like that, one neighbouring key from one of the hundred commonest words, is almost always
     * that word mistyped ("rhe" → "the"). Words kept as typed are never changed.
     */
    private fun commonSlip(w: String): String? {
        if (!english || w.length != 3 || w in userWords || rankOf(w) < RARE_RANK) return null
        var best: String? = null
        var bestRank = COMMON_RANK
        for (i in w.indices) {
            for (ch in 'a'..'z') {
                if (ch == w[i] || !near(w[i], ch)) continue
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

    /** Keys touching each other on this language's letter layout (the same row, or the row above or below). */
    private fun near(a: Char, b: Char): Boolean = if (english) neighbours(a, b) else keyNeighbours(language.rows, a, b)

    companion object {
        private const val USER_WORDS = "userWords"
        private const val LEARNED_NEXT = "learnedNext"

        /** See [commonSlip]: rarer than this, and one slip from a word commoner than [COMMON_RANK]. */
        private const val RARE_RANK = 30_000
        private const val COMMON_RANK = 100

        /** An unknown word is only changed into one of the commonest this many (or its own accented spelling). */
        private const val SURE_RANK = 30_000

        /** Phrases learnt from typing, at most (the least recently used go first). */
        private const val MAX_LEARNED_NEXT = 1_500

        /**
         * The predictor of [language] with the lists bundled in Prism TV (a quarter of a second or so: call it off the
         * main thread).
         */
        fun bundled(store: Store, language: KeyboardLanguage = KeyboardLanguage.English): WordPredictor = WordPredictor(store, language).also { p ->
            fun lines(name: String): Sequence<String> {
                val stream = WordPredictor::class.java.getResourceAsStream("/keyboard/$name") ?: return emptySequence()
                return stream.bufferedReader(Charsets.UTF_8).use { it.readLines() }.asSequence()
            }
            p.load(lines("${language.tag}_words.txt"), lines("${language.tag}_next.txt"))
        }

        /** The word without accents, as words are matched outside English (é → e, ß → ss, œ → oe). */
        fun fold(w: String): String {
            if (w.all { it.code < 128 }) return w
            val sb = StringBuilder(w.length + 2)
            for (c in w) when (c) {
                'ß' -> sb.append("ss")
                'æ' -> sb.append("ae")
                'œ' -> sb.append("oe")
                else -> if (c.code < 128) sb.append(c) else {
                    val d = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
                    d.forEach { x -> if (Character.getType(x) != Character.NON_SPACING_MARK.toInt()) sb.append(x) }
                }
            }
            return sb.toString()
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

        /** French elisions typed without their apostrophe (the launcher's tools/keyboard drops these from the list). */
        private val FRENCH_CONTRACTIONS = mapOf(
            "cest" to "c'est", "jai" to "j'ai", "quil" to "qu'il", "quils" to "qu'ils",
            "nest" to "n'est", "jaime" to "j'aime", "jetais" to "j'étais", "cetait" to "c'était",
            "quon" to "qu'on", "jusqua" to "jusqu'à", "daccord" to "d'accord", "aujourdhui" to "aujourd'hui",
            "quelquun" to "quelqu'un", "jarrive" to "j'arrive", "jespere" to "j'espère",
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

        /**
         * The same on another layout, from where its keys really sit (as the launcher draws them): rows of ten or more
         * fill the width, shorter ones are centred, and the bottom row starts after shift.
         */
        fun keyNeighbours(rows: List<String>, a: Char, b: Char): Boolean {
            val ra = rows.indexOfFirst { a in it }
            val rb = rows.indexOfFirst { b in it }
            if (ra < 0 || rb < 0 || abs(ra - rb) > 1) return false
            fun x(r: Int, c: Char): Float {
                val row = rows[r]
                val i = row.indexOf(c)
                return when {
                    r == rows.size - 1 -> 1.5f + i + 0.5f
                    row.length >= 10 -> (i + 0.5f) * 10f / row.length
                    else -> (10 - row.length) / 2f + i + 0.5f
                }
            }
            return abs(x(ra, a) - x(rb, b)) <= 1.01f
        }
    }
}
