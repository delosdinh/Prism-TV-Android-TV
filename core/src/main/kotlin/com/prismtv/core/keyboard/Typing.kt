package com.prismtv.core.keyboard

/** A suggestion chip over the side keyboard's keys. */
data class Chip(val text: String, val kind: Kind) {
    /** WHOLE: the suggestion service's completion of the whole text (Settings › Keyboard › Keyboard suggestions). */
    enum class Kind { TYPED, CORRECTION, COMPLETION, PREDICTION, WHOLE }

    /** What the chip shows: the word as typed in quotes, as on the launcher. */
    val shown: String get() = if (kind == Kind.TYPED) "“$text”" else text
}

/**
 * A text field typed into the launcher's way (its KeyboardController's typing rules, as the Kodi skin's side keyboard
 * has them): what a space, a mark, Delete, Clear and a picked suggestion do to the text. [text] is the field up to the
 * cursor and [after] what stands after it (the cursor keys, the Kodi skin's 0.99.141: Trung, 30 Dec 2026, "keyboard
 * missing a move cursor right and left"); [field] is the whole text. Every rule works on the text before the cursor,
 * as on iOS: the word being typed is the one the cursor ends.
 *
 * A slip is fixed at a space or a mark; Delete straight after puts it back, and the word is then left alone and learnt;
 * two spaces are a full stop; Delete straight after Clear puts the text back. A word of a title on show ([known]) is
 * never "corrected" (the list alone would make "bluey" into "blue"), unless the fix is one of the commonest words there
 * are: "teh" is still "the" when a title found for it holds "Teh" (the skin's 0.99.22).
 */
class Typing(
    /** The word lists, or null while they are still being read (no suggestions, no corrections then). */
    var predictor: WordPredictor? = null,
    text: String = "",
    var autoCorrect: Boolean = true,
    var predictive: Boolean = true,
    /** A word the page knows (in a title on show). */
    var known: (String) -> Boolean = { false },
) {
    var text: String = text
        private set

    /** What stands after the cursor (empty: the cursor is at the end). */
    var after: String = ""
        private set

    /** The whole text. */
    val field: String get() = text + after

    /** At most three; while a word is typed they show only when there are two or more. */
    var chips: List<Chip> = emptyList()
        private set

    /** The last auto-correction (typed, fix): the next Delete puts the typed word back. */
    private var lastCorrection: Pair<String, String>? = null

    /** A word whose correction was undone: left alone at the next space, and learnt. */
    private var keepWord: String? = null

    /** What Clear removed: a Delete straight after puts it back. */
    private var lastCleared: String? = null

    init {
        refresh()
    }

    private fun before(n: Int): String = text.takeLast(n)

    private fun deleteBefore(n: Int) {
        text = text.dropLast(n.coerceAtMost(text.length))
    }

    fun currentWord(): String {
        val b = before(48)
        var i = b.length
        while (i > 0 && (b[i - 1].isLetterOrDigit() || b[i - 1] == '\'')) i--
        return b.substring(i).trimStart('\'')
    }

    /** The two words before the cursor (the earlier may be null), when the text ends with a word and one space. */
    private fun wordsBeforeSpace(): Pair<String?, String>? {
        val b = before(64)
        if (b.length < 2 || b.last() != ' ' || b[b.length - 2].isWhitespace()) return null
        val body = b.dropLast(1)
        if (!(body.last().isLetter() || body.last() == '\'')) return null // after "." or "," start afresh
        val words = body.split(' ').filter { it.isNotEmpty() }
        val last = words.lastOrNull()?.trim('\'') ?: return null
        if (last.isEmpty() || !wordy(last)) return null
        val prev = words.getOrNull(words.size - 2)?.takeIf { wordy(it) }
        return prev to last
    }

    /** A character key. */
    fun type(c: String) {
        lastCleared = null
        if (autoCorrect && c in MARKS) applyAutoCorrect()
        text += c
        lastCorrection = null
        if (c == "." || c == "!" || c == "?") keepWord = null
        refresh()
    }

    fun space() {
        lastCleared = null
        val b = before(2)
        if (b.length == 2 && b[1] == ' ' && b[0].isLetterOrDigit()) {
            deleteBefore(1)                     // a double space types a full stop, as on iOS
            text += ". "
            lastCorrection = null
            refresh()
            return
        }
        val corrected = autoCorrect && applyAutoCorrect()
        if (!corrected) lastCorrection = null
        text += " "
        learnLastPair()
        refresh()
    }

    /** The blue key: the word being typed is corrected first, as a space would. */
    fun finish() {
        lastCleared = null
        if (autoCorrect) applyAutoCorrect()
        lastCorrection = null
        refresh()
    }

    private fun learnLastPair() {
        val p = predictor ?: return
        if (!predictive) return
        val (prev, last) = wordsBeforeSpace() ?: return
        if (prev != null) p.learnNext(prev, last)
    }

    private fun applyAutoCorrect(): Boolean {
        val word = currentWord()
        val p = predictor ?: return false
        if (word.isEmpty()) return false
        if (keepWord != null && word.equals(keepWord, ignoreCase = true)) {
            p.learn(word)
            keepWord = null
            return false
        }
        val fix = fix(word) ?: return false
        deleteBefore(word.length)
        text += fix
        lastCorrection = word to fix
        return true
    }

    /** The auto-correction for [word], written as it was typed, or null. */
    private fun fix(word: String): String? {
        val p = predictor ?: return null
        val fix = p.autoCorrection(word) ?: return null
        if (known(word) && p.rankOf(fix) !in 0 until COMMON_FIX) return null
        return matchCase(fix, word).takeIf { it != word }
    }

    /** True when something changed (false: the field was empty already). */
    fun delete(): Boolean {
        lastCleared?.let { gone ->
            text = gone
            after = ""
            lastCleared = null
            refresh()
            return true
        }
        val lc = lastCorrection
        if (lc != null && before(lc.second.length + 1) == lc.second + " ") {
            // Delete right after an auto-correction puts back what was typed (and keeps it next time)
            deleteBefore(lc.second.length + 1)
            text += lc.first
            lastCorrection = null
            keepWord = lc.first
            refresh()
            return true
        }
        if (text.isEmpty()) return false
        deleteBefore(lastCharLength(text))
        lastCorrection = null
        refresh()
        return true
    }

    /** Held Delete: the word before the cursor goes. */
    fun deleteWord(): Boolean {
        if (text.isEmpty()) return false
        val trimmed = text.trimEnd()
        val start = trimmed.indexOfLast { it.isWhitespace() } + 1
        text = text.substring(0, start)
        lastCorrection = null
        lastCleared = null
        refresh()
        return true
    }

    /** The Clear key: empties the field. True when there was something. */
    fun clear(): Boolean {
        if (field.isEmpty()) return false
        lastCleared = field
        text = ""
        after = ""
        lastCorrection = null
        keepWord = null
        refresh()
        return true
    }

    /** The field's text from somewhere else (a suggestion, voice); the cursor at its end. */
    fun setText(t: String) {
        text = t
        after = ""
        lastCorrection = null
        keepWord = null
        lastCleared = null
        refresh()
    }

    /** The cursor keys: one character left ([step] < 0) or right. True when it moved. */
    fun move(step: Int): Boolean {
        when {
            step < 0 && text.isNotEmpty() -> {
                val n = lastCharLength(text)
                after = text.takeLast(n) + after
                text = text.dropLast(n)
            }
            step > 0 && after.isNotEmpty() -> {
                val n = if (after.length > 1 && after[0].isHighSurrogate()) 2 else 1
                text += after.take(n)
                after = after.drop(n)
            }
            else -> return false
        }
        lastCorrection = null
        keepWord = null
        lastCleared = null
        refresh()
        return true
    }

    /** Words heard by voice typing, typed as iOS does: a space before them if needed, a space after. */
    fun insertDictated(heard: String) {
        val clean = heard.trim()
        if (clean.isEmpty()) return
        val lead = if (text.isNotEmpty() && !text.last().isWhitespace()) " " else ""
        text += "$lead$clean "
        lastCorrection = null
        lastCleared = null
        refresh()
    }

    /** A suggestion chosen: it replaces the word being typed and a space follows. True when there was one. */
    fun pick(slot: Int): Boolean {
        val s = chips.getOrNull(slot) ?: return false
        val word = currentWord()
        if (s.kind == Chip.Kind.TYPED) {
            predictor?.learn(word)
            text += " "
        } else {
            deleteBefore(word.length)
            text += s.text + " "
        }
        learnLastPair()
        lastCorrection = null
        keepWord = null
        lastCleared = null
        refresh()
        return true
    }

    /** Reads the word being typed again and works out the chips. */
    fun refresh() {
        val p = predictor
        if (p == null || !(autoCorrect || predictive)) {
            chips = emptyList()
            return
        }
        val word = currentWord()
        val out = ArrayList<Chip>()
        if (word.isEmpty()) {
            // after a word and a space: what usually comes next ("of" → the, a, his)
            val pair = if (predictive) wordsBeforeSpace() else null
            if (pair != null) {
                val (prev, last) = pair
                val loud = last.length > 1 && last.all { !it.isLetter() || it.isUpperCase() }
                p.nextWords(prev, last, 3).forEach { out += Chip(if (loud) it.uppercase() else it, Chip.Kind.PREDICTION) }
            }
            chips = out
            return
        }
        if (word.any { it.isLetter() }) {
            out += Chip(word, Chip.Kind.TYPED)
            val kept = keepWord != null && word.equals(keepWord, ignoreCase = true)
            val f = if (autoCorrect && !kept) fix(word) else null
            if (f != null) out += Chip(f, Chip.Kind.CORRECTION)
            if (predictive) {
                val more = p.complete(word, 3) + if (!p.isWord(word)) p.corrections(word, 3) else emptyList()
                more.map { matchCase(it, word) }.forEach { m ->
                    if (out.size < 3 && m != word && out.none { it.text == m }) out += Chip(m, Chip.Kind.COMPLETION)
                }
            }
        }
        chips = if (out.size > 1) out else emptyList()
    }

    companion object {
        /** Typing one of these corrects the word before it, as a space does. */
        private val MARKS = setOf(".", ",", "!", "?", ";", ":")

        /** A fix among the commonest this many words is made even to a word of a title on show. */
        const val COMMON_FIX = 300

        private fun wordy(s: String) = s.isNotEmpty() && s.all { it.isLetter() || it == '\'' }

        fun matchCase(s: String, typed: String): String = when {
            s == "I" || s.startsWith("I'") -> s
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> s.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> s.replaceFirstChar { it.uppercase() }
            else -> s
        }

        /** Length of the last character as it shows (a surrogate pair is two). */
        private fun lastCharLength(s: String): Int =
            if (s.length >= 2 && s[s.length - 1].isLowSurrogate() && s[s.length - 2].isHighSurrogate()) 2 else 1
    }
}
