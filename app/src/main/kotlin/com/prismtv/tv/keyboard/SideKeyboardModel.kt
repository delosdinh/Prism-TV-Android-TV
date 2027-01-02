package com.prismtv.tv.keyboard

import com.prismtv.core.sound.Cue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.keyboard.Accents
import com.prismtv.core.keyboard.Chip
import com.prismtv.core.keyboard.Matching
import com.prismtv.core.keyboard.SideGrid
import com.prismtv.core.keyboard.SideKey
import com.prismtv.core.keyboard.SideKind
import com.prismtv.core.keyboard.Typing
import com.prismtv.core.keyboard.WordPredictor
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** What voice typing tells the keyboard. */
sealed interface Heard {
    /** Android is listening (the remote's microphone). */
    data object Listening : Heard

    /** The words so far, while still listening. */
    data class Partly(val text: String) : Heard

    /** What was said, typed into the field. */
    data class Said(val text: String) : Heard

    /** Nothing was understood, or voice typing could not start: a short notice where the chips are. */
    data class Failed(val notice: String) : Heard

    /** Listening stopped with nothing to type. */
    data object Stopped : Heard
}

/**
 * Search's side keyboard (Trung, 13 Dec 2026: "I still prefer the side keyboard when searching", with auto-correction,
 * prediction and the microphone): the launcher's ABC grid down the left, as the Kodi skin's Search has it. The keys,
 * chips and accents; what a key does to the text is [Typing] (the launcher's rules).
 *
 * Every edge wraps (the launcher's): Left on a row's first key is its last; Up from the switches is the chips while they
 * show, else the last row; Down from the last row the same the other way; a move between rows lands on the key whose
 * middle is nearest. Right from a row's last key goes across to the results while there are some ([toResults]).
 */
class SideKeyboardModel(
    private val motion: FocusMotion,
    /** The word lists, once read (null until then: no chips, no corrections). */
    private val predictor: () -> WordPredictor?,
    /** Voice typing on (true) or off (false); what is heard comes back through [heard]. */
    private val dictate: (Boolean) -> Unit,
    /** Right from a row's last key: true when the results took the focus. */
    private val toResults: () -> Boolean,
    /** The blue Search key. */
    private val search: () -> Unit,
) {
    val typing = Typing()

    /** The field's text (Compose state, copied from [typing] after every change): the whole of it. */
    var text by mutableStateOf("")
        private set

    /** How many characters stand after the cursor (the cursor keys; 0: at the end). */
    var back by mutableIntStateOf(0)
        private set
    var chips by mutableStateOf<List<Chip>>(emptyList())
        private set

    var layer by mutableIntStateOf(SideGrid.LETTERS)
        private set
    var shift by mutableStateOf(false)
        private set
    var capsLock by mutableStateOf(false)
        private set

    /** The row in focus (-1: the chips) and the key in it. */
    var row by mutableIntStateOf(SideGrid.START_ROW)
        private set
    var col by mutableIntStateOf(SideGrid.START_COL)
        private set

    /** A held key's variants, in a strip where the chips are (null: closed), and the one in focus. */
    var accents by mutableStateOf<List<String>?>(null)
        private set
    var accentAt by mutableIntStateOf(0)
        private set

    var listening by mutableStateOf(false)
        private set
    var partial by mutableStateOf("")
        private set

    /** A short line where the chips are ("Didn't catch that"), for a few seconds. */
    var notice by mutableStateOf<String?>(null)
        private set
    private var noticeAt = 0L

    private var lastAbcAt = 0L

    val rows: List<List<SideKey>> get() = SideGrid.rows(layer)

    fun open(start: String = "", autoCorrect: Boolean = true, predictive: Boolean = true, online: Boolean = false) {
        this.online = online
        onlineFor = ""
        onlineWords = emptyList()
        foundFor = ""
        foundNames = emptyList()
        askedFor = null
        typing.autoCorrect = autoCorrect
        typing.predictive = predictive
        typing.predictor = predictor()
        typing.setText(start)
        layer = SideGrid.LETTERS
        shift = false
        capsLock = false
        row = SideGrid.START_ROW
        col = SideGrid.START_COL
        accents = null
        listening = false
        partial = ""
        notice = null
        copy()
    }

    /** The word lists came in after the keyboard opened. */
    fun listsReady() {
        typing.predictor = predictor()
        typing.refresh()
        copy()
    }

    /** The words of what is on show changed (the titles found): such a word is never "corrected". */
    fun knows(words: (String) -> Boolean) {
        typing.known = words
        typing.refresh()
        copy()
    }

    /** The field's text from somewhere else (a voice search, the phone). */
    fun replaceText(t: String) {
        typing.setText(t)
        copy()
    }

    /**
     * The focus on the blue Search key: a recent search picked into the field (the Kodi skin's 0.99.141; Trung, 30 Dec
     * 2026: "pressing on a recent search it populates the current text field instead"). OK runs it, or the text is
     * edited first.
     */
    fun focusSearch() {
        accents = null
        row = 0
        col = rows[0].indexOfFirst { it.kind == SideKind.SEARCH }.coerceAtLeast(0)
    }

    private fun copy() {
        text = typing.field
        back = typing.after.length
        chips = merged()
        val asked = typing.field.trim()
        if (online && asked != askedFor) {
            askedFor = asked
            askOnline?.invoke(asked)
        }
        if (row == -1 && !chipsShown) {
            row = 0
            col = SideGrid.nearest(layer, 0, slotX(col))
        } else if (row == -1) {
            col = col.coerceAtMost(chips.size - 1)
        }
    }

    private val chipsShown: Boolean get() = chips.isNotEmpty() && !listening && accents == null

    /** The key in focus (null on the chips). */
    val focusedKey: SideKey? get() = if (row >= 0) rows.getOrNull(row)?.getOrNull(col) else null

    /** A key of the remote. False: not the keyboard's (Back, which leaves Search). */
    fun onKey(k: Nav, now: Long = FocusMotion.now()): Boolean {
        if (notice != null && now - noticeAt > NOTICE_MS) notice = null
        accents?.let { list -> return accentKey(k, list) }
        if (row == -1 && !chipsShown) row = 0
        val last = rows.size - 1
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val max = if (row == -1) chips.size - 1 else rows[row].size - 1
                val right = k == Nav.RIGHT
                if (right && col >= max && toResults()) return true
                if (max <= 0) {
                    motion.bumped(if (right) 1f else -1f, 0f)
                    return true
                }
                col = if (right) (if (col < max) col + 1 else 0) else (if (col > 0) col - 1 else max)
                motion.moved(if (right) 1f else -1f, 0f)
            }
            Nav.UP -> {
                when {
                    row == -1 -> {
                        row = last
                        col = SideGrid.nearest(layer, last, slotX(col))
                    }
                    row == 0 && chipsShown -> {
                        val x = rows[0][col].centre
                        row = -1
                        col = slotFor(x)
                    }
                    row == 0 -> {
                        val x = rows[0][col].centre
                        row = last
                        col = SideGrid.nearest(layer, last, x)
                    }
                    else -> {
                        val x = rows[row][col].centre
                        row--
                        col = SideGrid.nearest(layer, row, x)
                    }
                }
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> {
                when {
                    row == -1 -> {
                        row = 0
                        col = SideGrid.nearest(layer, 0, slotX(col))
                    }
                    row < last -> {
                        val x = rows[row][col].centre
                        row++
                        col = SideGrid.nearest(layer, row, x)
                    }
                    chipsShown -> {
                        val x = rows[row][col].centre
                        row = -1
                        col = slotFor(x)
                    }
                    else -> {
                        val x = rows[row][col].centre
                        row = 0
                        col = SideGrid.nearest(layer, 0, x)
                    }
                }
                motion.moved(0f, 1f)
            }
            Nav.OK -> if (row == -1) {
                pickChip(col)
            } else {
                press(rows[row][col], now)
            }
            Nav.PLAY_PAUSE -> {
                typing.space()
                copy()
            }
            else -> return false
        }
        return true
    }

    /** OK held: a letter's accents (a letter with none types its capital), Delete a word, abc caps lock. */
    fun hold(): Boolean {
        if (accents != null || row < 0) return false
        val key = rows[row][col]
        when (key.kind) {
            SideKind.CHAR -> {
                val variants = Accents.of(key.label, shift || capsLock, predictor()?.language?.accentsFirst.orEmpty())
                if (variants != null) {
                    accents = variants
                    accentAt = 0
                } else {
                    type(key.label.uppercase())
                }
            }
            SideKind.DELETE -> {
                typing.deleteWord()
                copy()
            }
            SideKind.ABC -> {
                capsLock = !capsLock
                shift = capsLock
                if (layer != SideGrid.LETTERS) layer = SideGrid.LETTERS
            }
            SideKind.SPACE -> type(".")
            else -> press(key, FocusMotion.now())
        }
        return true
    }

    /** Back with a strip open: it closes. True when there was one. */
    fun closeAccents(): Boolean {
        if (accents == null) return false
        accents = null
        copy()
        return true
    }

    private fun accentKey(k: Nav, list: List<String>): Boolean {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> if (list.size > 1) {
                val right = k == Nav.RIGHT
                accentAt = if (right) (if (accentAt < list.size - 1) accentAt + 1 else 0) else (if (accentAt > 0) accentAt - 1 else list.size - 1)
                motion.moved(if (right) 1f else -1f, 0f)
            } else {
                motion.bumped(if (k == Nav.RIGHT) 1f else -1f, 0f)
            }
            Nav.OK -> {
                accents = null
                type(list[accentAt])
            }
            Nav.BACK -> closeAccents()
            else -> closeAccents()
        }
        return true
    }

    /** Where a key's own sound goes (the launcher's keyboard sounds). */
    var sound: (Cue) -> Unit = {}

    /**
     * Settings › Keyboard › Keyboard suggestions (the add-on's suggest.py): told the text each time it changes while
     * [open] said so (a search, a name); the app asks Google's suggestion service on its own thread and hands the
     * completions back through [heardOnline]. They follow the keyboard's own chips, three chips at most, none twice.
     */
    var askOnline: ((String) -> Unit)? = null
    private var online = false
    private var onlineFor = ""
    private var onlineWords: List<String> = emptyList()
    private var askedFor: String? = null

    /** The service's completions of [forText]; dropped when the text has moved on since. */
    fun heardOnline(forText: String, words: List<String>) {
        if (!online || !forText.equals(typing.field.trim(), ignoreCase = true)) return
        onlineFor = forText
        onlineWords = words
        copy()
    }

    /**
     * The names the page found for [forText] (its titles, songs, channels): those that complete the text are offered
     * whole in the chips, first (Trung, 21 Dec 2026: "birds of a fea" offered only words, not "Birds of a Feather").
     * Dropped when the text has moved on since.
     */
    fun heardFound(forText: String, names: List<String>) {
        if (!forText.trim().equals(typing.field.trim(), ignoreCase = true)) return
        foundFor = forText.trim()
        foundNames = names
        copy()
    }
    private var foundFor = ""
    private var foundNames: List<String> = emptyList()

    /**
     * Whole names first, so a title or song can be had before it is all typed: what the page found that completes the
     * text, then the suggestion service's completions; then the keyboard's own chips (the word as typed, its
     * correction, the words it could become) in the slots left, at least one of them while it has any.
     */
    private fun merged(): List<Chip> {
        val own = typing.chips
        // (whole names complete the whole text: not while the cursor stands inside it)
        if (typing.after.isNotEmpty()) return own
        val t = typing.text.trim()
        val whole = ArrayList<String>()
        if (foundNames.isNotEmpty() && foundFor.equals(t, ignoreCase = true)) {
            foundNames.filter { Matching.completes(t, it) }.forEach { whole += it }
        }
        if (online && onlineWords.isNotEmpty() && onlineFor.equals(t, ignoreCase = true)) whole += onlineWords
        if (whole.isEmpty()) return own
        val word = typing.currentWord()
        val before = typing.text.dropLast(word.length)
        val seen = own.map { (if (it.kind == Chip.Kind.TYPED) typing.text else before + it.text).trim().lowercase() }.toMutableSet()
        seen += t.lowercase()
        val room = if (own.isEmpty()) MAX_CHIPS else MAX_CHIPS - 1
        val out = ArrayList<Chip>()
        for (w in whole) {
            if (out.size >= room) break
            if (seen.add(w.trim().lowercase())) out += Chip(w.trim(), Chip.Kind.WHOLE)
        }
        return (out + own).take(MAX_CHIPS)
    }

    /**
     * What a chip shows: a whole name without the words already typed in front of it ("…bts live" while "spring day b"
     * is typed), so three completions of one text differ where they differ (box test of preview 509: all three read
     * "spring day bt…"). OK still puts the whole name in.
     */
    fun shown(c: Chip): String {
        if (c.kind != Chip.Kind.WHOLE) return c.shown
        val done = typing.text.dropLast(typing.currentWord().length).trimEnd()
        if (done.isEmpty() || !c.text.startsWith(done, ignoreCase = true)) return c.text
        val rest = c.text.drop(done.length)
        // only at a word's end ("spring days" is not "spring" and more)
        if (rest.isNotEmpty() && !rest.first().isWhitespace()) return c.text
        return rest.trim().ifEmpty { return c.text }.let { "…$it" }
    }

    /** OK on a chip: the keyboard's own as [Typing.pick]; a completion puts its whole text in (as the add-on's pick). */
    private fun pickChip(slot: Int) {
        val c = chips.getOrNull(slot) ?: return
        if (c.kind == Chip.Kind.WHOLE) typing.setText(c.text + " ") else typing.pick(typing.chips.indexOf(c).coerceAtLeast(0))
        copy()
    }

    private fun press(key: SideKey, now: Long) {
        sound(
            when (key.kind) {
                SideKind.CHAR, SideKind.SPACE -> Cue.Key
                SideKind.DELETE -> Cue.Delete
                SideKind.CLEAR -> Cue.Clear
                SideKind.ABC, SideKind.NUMBERS -> Cue.Toggle
                SideKind.LEFT, SideKind.RIGHT -> Cue.Key
                SideKind.MIC, SideKind.SEARCH -> Cue.Click
            },
        )
        when (key.kind) {
            SideKind.CHAR -> type(if (shift || capsLock) key.label.uppercase() else key.label)
            SideKind.ABC -> if (layer != SideGrid.LETTERS) {
                layer = SideGrid.LETTERS
            } else {
                // abc again: a capital for one letter; twice quickly: caps lock; once more: small letters
                when {
                    capsLock -> { capsLock = false; shift = false }
                    shift && now - lastAbcAt < CAPS_MS -> capsLock = true
                    else -> shift = !shift
                }
                lastAbcAt = now
            }
            // one switch for numbers and symbols (the Kodi skin's 0.99.141): 123 from the letters, then #+= and 123 by turns
            SideKind.NUMBERS -> layer = if (layer == SideGrid.NUMBERS) SideGrid.SYMBOLS else SideGrid.NUMBERS
            SideKind.LEFT, SideKind.RIGHT -> {
                typing.move(if (key.kind == SideKind.LEFT) -1 else 1)
                copy()
            }
            SideKind.MIC -> if (listening) dictate(false) else {
                notice = null
                dictate(true)
            }
            SideKind.SEARCH -> pressSearch()
            SideKind.SPACE -> {
                typing.space()
                copy()
            }
            SideKind.DELETE -> {
                typing.delete()
                copy()
            }
            SideKind.CLEAR -> {
                typing.clear()
                copy()
            }
        }
    }

    /** The focus comes round from the results on the right: the first key of the row it left from. */
    fun fromTheRight() {
        if (row >= 0) col = 0
    }

    /** Types [s] as keys would (a space is the space key): debug builds' `prism.type`. */
    fun typeKeys(s: String) {
        for (c in s) if (c == ' ') typing.space() else typing.type(c.toString())
        copy()
    }

    /** The Search key: debug builds' `prism.done`. */
    fun pressSearch() {
        typing.finish()
        copy()
        search()
    }

    private fun type(c: String) {
        typing.type(c)
        if (shift && !capsLock) shift = false
        copy()
    }

    /** What voice typing heard. */
    fun heard(h: Heard, now: Long = FocusMotion.now()) {
        when (h) {
            Heard.Listening -> {
                listening = true
                partial = ""
                notice = null
            }
            is Heard.Partly -> partial = h.text
            is Heard.Said -> {
                listening = false
                partial = ""
                typing.insertDictated(h.text)
            }
            is Heard.Failed -> {
                listening = false
                partial = ""
                notice = h.notice
                noticeAt = now
            }
            Heard.Stopped -> {
                listening = false
                partial = ""
            }
        }
        copy()
    }

    /** The chips stand over the left, middle and right thirds of the keys. */
    private fun slotFor(x: Float): Int = (x / (SideGrid.COLS / 3f)).toInt().coerceIn(0, (chips.size - 1).coerceAtLeast(0))
    private fun slotX(slot: Int): Float = slot * (SideGrid.COLS / 3f) + SideGrid.COLS / 6f

    private companion object {
        const val CAPS_MS = 450L
        const val NOTICE_MS = 2_500L
        // the chips stand over the left, middle and right thirds of the keys
        const val MAX_CHIPS = 3
    }
}
