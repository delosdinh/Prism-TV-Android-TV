package com.prismtv.tv.keyboard

import com.prismtv.core.sound.Cue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.keyboard.WordPredictor
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/**
 * One of a search's results beside the side keyboard: a square picture (round for a person or an artist; kept whole
 * for a channel's logo), the name and a line under it. [item] is the page's own thing, given back on OK.
 */
data class PreviewCard(
    val title: String,
    val line: String = "",
    val picture: String = "",
    val round: Boolean = false,
    val fit: Boolean = false,
    val item: Any? = null,
)

/** What a key does. */
enum class KeyKind { CHAR, SHIFT, DELETE, LAYER, LEFT, SPACE, RIGHT, CLEAR, DONE }

/** One key: what it types or does, and how wide it is in key widths (a row is ten). */
data class Key(val label: String, val kind: KeyKind = KeyKind.CHAR, val units: Float = 1f, val inset: Float = 0f)

/** A request for text: the field's title, what is in it to start, and what to do with the text on Done. */
data class TextAsk(
    val title: String,
    val text: String = "",
    val hint: String = "",
    /** The blue key's word (Search on the search page). */
    val doneLabel: String = "Done",
    /** The keyboard stays after the blue key (the search page's own keyboard). */
    val stays: Boolean = false,
    /** A password: shown as dots, and Android's keyboard keeps it out of its suggestions. Never kept or logged. */
    val secret: Boolean = false,
    /**
     * A search's results as it is typed, beside the side keyboard (as Search's): what the text finds, the best first.
     * Their names are offered whole in the chips. Null: none (every ask but a search).
     */
    val preview: (suspend (String) -> List<PreviewCard>)? = null,
    /** OK on one of [preview]'s cards (the keyboard has closed). */
    val pick: (PreviewCard, String) -> Unit = { _, _ -> },
    /**
     * The search whose recent searches show while nothing is typed and keep what it searches for
     * ([com.prismtv.core.keyboard.RecentSearches.KINDS]); empty: none (every ask but a search).
     */
    val recent: String = "",
    val done: (String) -> Unit,
) {
    /** What kind of text it wants, for the keyboard's help ([Words]). */
    val words: Words
        get() = when {
            secret -> Words.SECRET
            doneLabel == "Search" || title.startsWith("Search") -> Words.SEARCH
            PLAIN_WORDS.containsMatchIn("$title $hint") -> Words.PLAIN
            else -> Words.TEXT
        }

    private companion object {
        val PLAIN_WORDS = Regex("\\b(link|links|address|url|code|key|id|token|pin|digits|minutes|user name|https?)\\b|://|\\.json", RegexOption.IGNORE_CASE)
    }
}

/**
 * What kind of text an ask wants. A search is corrected and completed; a name gets word suggestions but is never
 * corrected; a link, an address, a code or a key is taken letter for letter (no suggestions, no capitals); a password
 * is never suggested, remembered or dictated.
 */
enum class Words { SEARCH, TEXT, PLAIN, SECRET }

/**
 * Prism TV's keyboard (the Kodi skin's, gen_keyboard.py, which follows the launcher's bottom keyboard): a row of
 * digits over the letters as on an iPhone (Q to P, A to L set in by half a key, shift and delete either side of Z to
 * M), then 123, space, Clear and Done. Up and Down go to the key nearest above or below. Back leaves without
 * keeping the text. It opens on G, as the skin's does.
 *
 * With [system] (Trung's pick, 9 Dec 2026) Android's keyboard types instead, as in every other app, so the Google
 * Home app's remote, a phone and voice can type too: Prism TV keeps the title and the text field, and its keys are
 * not drawn. Back still leaves; OK asks for Android's keyboard again if it was put away.
 */
class KeyboardModel(
    private val motion: FocusMotion,
    /** The side keyboard's word lists, once read. */
    predictor: () -> WordPredictor? = { null },
    /** Voice typing on or off for the side keyboard; what is heard comes back through [side]'s heard. */
    private val dictate: (Boolean) -> Unit = {},
    /** The profile's recent searches ([TextAsk.recent]). */
    recentSearches: () -> com.prismtv.core.keyboard.RecentSearches? = { null },
) {
    /** The ask's recent searches down the side keyboard's right half while nothing is typed (the Kodi skin's 0.99.140). */
    val recent = RecentList(recentSearches, motion)

    /** Android's keyboard types (shown by MainActivity's text box); Prism TV's own keys are not drawn. */
    var system by mutableStateOf(false)

    /** Where a key's own sound goes (typing, delete, clear, shift and 123: the launcher's keyboard sounds). */
    var sound: (Cue) -> Unit = {}
        set(value) {
            field = value
            side.sound = value
        }

    /**
     * Settings › Keyboard: ABC puts every ask on the side keyboard, as the Kodi skin's keyboard is with ABC (Trung,
     * 15 Dec 2026: "I also prefer the side keyboard for music search ... Also server and other pages"): the keys down
     * the left, what it is for over them, the text large on the right, the word chips under it. Asked as each ask
     * opens; false: Android's keyboard (or the bottom keys) as before.
     */
    var sideWanted: () -> Boolean = { false }

    /** Settings › Keyboard › Auto-correction and Predictive text, for a search on the side keyboard. */
    var corrections: () -> Boolean = { true }
    var predictions: () -> Boolean = { true }

    /** Settings › Keyboard › Keyboard suggestions: Google's completions in the chips, for a search or a name. */
    var online: () -> Boolean = { false }

    /** The keyboard's language (Settings › Keyboard › Keyboard language): the QWERTY keys' letters follow it. */
    var language: () -> com.prismtv.core.keyboard.KeyboardLanguage = { com.prismtv.core.keyboard.KeyboardLanguage.English }

    /** The side keyboard: Search's keys, its blue key the ask's (a tick, or the magnifier for a search). */
    val side: SideKeyboardModel = SideKeyboardModel(
        motion, predictor,
        // a password is never said out loud
        dictate = { on -> if (!on || ask?.secret != true) dictate(on) },
        toResults = ::toPreview,
        search = { handOver(side.text) },
    )

    /** The search's results as typed ([TextAsk.preview]), for the text [previewFor]. */
    var previewCards by mutableStateOf<List<PreviewCard>>(emptyList())
        private set
    var previewFor by mutableStateOf("")
        private set

    /** The focus is on the results (Right from the keys' last column), on [previewAt]; [previewFirst] leads the row. */
    var inPreview by mutableStateOf(false)
        private set
    var previewAt by mutableIntStateOf(0)
        private set
    var previewFirst by mutableIntStateOf(0)
        private set

    /** The results of [text] (the page asks a moment after typing rests); a newer text wins. */
    suspend fun lookAhead(text: String) {
        val a = ask ?: return
        val look = a.preview ?: return
        val t = text.trim()
        if (t.isEmpty()) {
            showPreview("", emptyList())
            return
        }
        // off the main thread: a long channel list is matched word by word
        val got = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { look(t) } }
            .getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyList() }
        if (ask !== a || current.trim() != t) return
        showPreview(t, got.take(MAX_PREVIEW))
        side.heardFound(t, got.map { it.title })
    }

    private fun showPreview(t: String, cards: List<PreviewCard>) {
        previewFor = t
        previewCards = cards
        previewAt = previewAt.coerceAtMost((cards.size - 1).coerceAtLeast(0))
        previewFirst = previewFirst.coerceAtMost(previewAt)
        if (cards.isEmpty()) inPreview = false
    }

    private fun toPreview(): Boolean {
        // nothing typed: the recent searches, when the ask keeps some
        if (side.text.isBlank()) return recent.enter()
        if (previewCards.isEmpty() || previewFor != side.text.trim()) return false
        inPreview = true
        previewAt = 0
        previewFirst = 0
        motion.moved(1f, 0f)
        return true
    }

    /** Keys on the results: along the row (Left from the first back to the keys), OK picks, Back to the keys. */
    private fun previewKey(k: Nav) {
        val n = previewCards.size
        when (k) {
            Nav.LEFT -> if (previewAt > 0) movePreview(previewAt - 1, -1f) else {
                inPreview = false
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> if (previewAt < n - 1) movePreview(previewAt + 1, 1f) else motion.bumped(1f, 0f)
            Nav.UP -> motion.bumped(0f, -1f)
            Nav.DOWN -> motion.bumped(0f, 1f)
            Nav.OK, Nav.PLAY_PAUSE -> {
                val a = ask ?: return
                val card = previewCards.getOrNull(previewAt) ?: return
                val text = current.trim()
                close()
                // the text the cards were found for is kept (the Kodi skin's kbpreview: only Search's own page keeps
                // the name of what was picked)
                recent.add(text)
                a.pick(card, text)
            }
            Nav.BACK -> {
                inPreview = false
                motion.moved(-1f, 0f)
            }
            else -> Unit
        }
    }

    private fun movePreview(to: Int, dx: Float) {
        previewAt = to
        previewFirst = when {
            to < previewFirst -> to
            to > previewFirst + PREVIEW_IN_VIEW - 1 -> to - PREVIEW_IN_VIEW + 1
            else -> previewFirst
        }
        motion.moved(dx, 0f)
    }

    /**
     * Settings › Keyboard › Compact keyboard outside Search (kb_card, ABC only): every ask but a search on the
     * launcher's compact ABC card at the bottom centre instead of down the side (the Kodi skin's PTKbCard).
     */
    var cardWanted: () -> Boolean = { false }

    /** This ask is on the side keyboard. */
    var sideOn by mutableStateOf(false)
        private set

    /** This ask's side keyboard is drawn as the compact card ([cardWanted]): the same keys, chips and text. */
    var card by mutableStateOf(false)
        private set

    val isSide: Boolean get() = ask != null && sideOn

    /** The text as it stands, whichever keys type it. */
    val current: String get() = if (sideOn) side.text else text

    /** Counts the asks to show Android's keyboard again (OK on the field once it was put away). */
    var showAgain by mutableIntStateOf(0)
        private set

    var ask by mutableStateOf<TextAsk?>(null)
        private set

    var text by mutableStateOf("")
        private set

    /**
     * How many characters of [text] stand after the cursor: the ‹ and › keys either side of space move it (the Kodi
     * skin's 0.99.141; Trung, 30 Dec 2026: "keyboard missing a move cursor right and left"). 0: at the end, where a
     * whole new text (the phone, Android's keyboard, a recent search) always puts it.
     */
    var back by mutableIntStateOf(0)
        private set

    var symbols by mutableStateOf(false)
        private set

    /** Shift for the next letter; [capsLock] after shift twice. */
    var shift by mutableStateOf(false)
        private set
    var capsLock by mutableStateOf(false)
        private set

    var row by mutableIntStateOf(START_ROW)
        private set
    var col by mutableIntStateOf(START_COL)
        private set

    val isOpen: Boolean get() = ask != null

    /** Where Up and Down aim along the rows: the key last moved to sideways, so a column is kept through the rows. */
    private var aim = 0f

    fun open(a: TextAsk) {
        if (sideOn && side.listening) dictate(false)
        ask = a
        sideOn = sideWanted()
        card = sideOn && a.words != Words.SEARCH && cardWanted()
        if (sideOn) {
            val w = a.words
            side.open(
                a.text,
                autoCorrect = w == Words.SEARCH && corrections(),
                predictive = (w == Words.SEARCH || w == Words.TEXT) && predictions(),
                online = (w == Words.SEARCH || w == Words.TEXT) && online(),
            )
        }
        text = a.text
        back = 0
        symbols = false
        shift = false
        capsLock = false
        row = START_ROW
        col = START_COL
        aim = middle(row, col)
        previewCards = emptyList()
        previewFor = ""
        inPreview = false
        previewAt = 0
        previewFirst = 0
        recent.show(a.recent, across = !sideOn)
    }

    fun close() {
        if (sideOn && side.listening) dictate(false)
        ask = null
    }

    /** Text typed some other way (debug builds' `prism.type`, for CI's pictures). */
    fun type(more: String) {
        if (sideOn) side.typeKeys(more) else insert(more)
    }

    /** The text put in whole (Search's suggestion chosen, the phone). */
    fun replace(with: String) {
        if (sideOn) {
            side.replaceText(with)
        } else {
            text = with
            back = 0
        }
    }

    /**
     * A recent search picked: its text in the field and the focus on the blue key, so OK runs it or the text is edited
     * first (the Kodi skin's 0.99.141; Trung, 30 Dec 2026: "pressing on a recent search it populates the current text
     * field instead"). With Android's keyboard, that keyboard comes back with the text, its own Done to run it.
     */
    fun takeRecent(q: String) {
        recent.leave()
        if (sideOn) {
            side.replaceText(q)
            side.focusSearch()
            return
        }
        replace(q)
        if (system) {
            showAgain++
            return
        }
        row = rows.size - 1
        col = rows[row].indexOfFirst { it.kind == KeyKind.DONE }.coerceAtLeast(0)
        aim = middle(row, col)
    }

    /** [more] typed where the cursor stands. */
    private fun insert(more: String) {
        val at = text.length - back
        text = text.substring(0, at) + more + text.substring(at)
    }

    /** The character before the cursor rubbed out (a pair of halves, an emoji, as one). */
    private fun rubOut() {
        val at = text.length - back
        if (at <= 0) return
        val n = if (at >= 2 && text[at - 1].isLowSurrogate() && text[at - 2].isHighSurrogate()) 2 else 1
        text = text.substring(0, at - n) + text.substring(at)
    }

    /** The cursor one character left (-1) or right (1); false at an end. */
    private fun moveCursor(step: Int): Boolean {
        val at = text.length - back
        if (step < 0) {
            if (at <= 0) return false
            back += if (at >= 2 && text[at - 1].isLowSurrogate() && text[at - 2].isHighSurrogate()) 2 else 1
        } else {
            if (back <= 0) return false
            back -= if (back >= 2 && text[at].isHighSurrogate() && text[at + 1].isLowSurrogate()) 2 else 1
        }
        return true
    }

    /** OK held on the side keyboard: a letter's accents, Delete a word, abc caps lock. */
    fun hold(): Boolean = isSide && side.hold()

    val rows: List<List<Key>>
        get() = if (symbols) SYMBOLS else lettersOf(language())

    val focused: Key get() = rows[row][col]

    /** A letter as it types now (capitals with shift or caps lock). */
    fun shown(k: Key): String = if (k.kind == KeyKind.CHAR && (shift || capsLock)) k.label.uppercase() else k.label

    /** Where a key's middle is along its row, in key widths. */
    private fun middle(r: Int, c: Int): Float {
        var x = 0f
        for (i in 0 until c) x += rows[r][i].inset + rows[r][i].units
        return x + rows[r][c].inset + rows[r][c].units / 2f
    }

    private fun nearest(r: Int, x: Float): Int = rows[r].indices.minBy { kotlin.math.abs(middle(r, it) - x) }

    fun onKey(k: Nav): Boolean {
        if (sideOn) {
            if (inPreview) {
                previewKey(k)
                return true
            }
            if (recent.lit) {
                // OK on a recent search puts it in the field, the focus on the blue key
                recent.key(k)?.let(::takeRecent)
                return true
            }
            when (k) {
                // Back closes a held key's accents first, then leaves without keeping the text
                Nav.BACK -> if (!side.closeAccents()) close()
                Nav.MENU -> Unit
                else -> side.onKey(k)
            }
            return true
        }
        if (system) {
            // the recent searches' bar over the field (as Search's suggestions with Android's keyboard): Up or Back that
            // reaches here goes to it; Back there closes, Down brings Android's keyboard back
            if (recent.lit) {
                when (k) {
                    Nav.BACK -> close()
                    Nav.DOWN -> {
                        recent.leave()
                        showAgain++
                    }
                    else -> recent.key(k)?.let(::takeRecent)
                }
                return true
            }
            if ((k == Nav.UP || k == Nav.BACK) && text.isEmpty() && recent.enter()) return true
            // Android's keyboard has the arrows and OK; one that reaches here was not for it
            when (k) {
                Nav.OK -> showAgain++
                Nav.PLAY_PAUSE -> replace(text.dropLast(1))
                Nav.BACK -> close()
                else -> Unit
            }
            return true
        }
        // the recent searches' bar over the keys while nothing is typed (the Kodi skin's 0.99.140)
        if (recent.lit) {
            recent.key(k)?.let(::takeRecent)
            return true
        }
        if (k == Nav.UP && row == 0 && text.isEmpty() && recent.enter()) return true
        val keys = rows[row]
        when (k) {
            // each row of keys goes round (Trung, 13 Dec 2026: "Most menus should be a rail")
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                if (keys.size > 1) {
                    col = (col + way + keys.size) % keys.size
                    aim = middle(row, col)
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.UP, Nav.DOWN -> {
                val to = row + if (k == Nav.UP) -1 else 1
                if (to in rows.indices) {
                    row = to
                    col = nearest(to, aim)
                    motion.moved(0f, if (k == Nav.UP) -1f else 1f)
                } else {
                    motion.bumped(0f, if (k == Nav.UP) -1f else 1f)
                }
            }
            Nav.OK -> press(focused)
            // Play/Pause rubs out a letter wherever the focus is (the skin's remote has no delete key either)
            Nav.PLAY_PAUSE -> rubOut()
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    private fun press(k: Key) {
        sound(
            when (k.kind) {
                KeyKind.CHAR, KeyKind.SPACE, KeyKind.LEFT, KeyKind.RIGHT -> Cue.Key
                KeyKind.DELETE -> Cue.Delete
                KeyKind.CLEAR -> Cue.Clear
                KeyKind.SHIFT, KeyKind.LAYER -> Cue.Toggle
                KeyKind.DONE -> Cue.Click
            },
        )
        when (k.kind) {
            KeyKind.CHAR -> {
                insert(shown(k))
                if (shift && !capsLock) shift = false
            }
            KeyKind.SPACE -> insert(" ")
            KeyKind.DELETE -> rubOut()
            KeyKind.CLEAR -> replace("")
            KeyKind.LEFT, KeyKind.RIGHT -> moveCursor(if (k.kind == KeyKind.LEFT) -1 else 1)
            KeyKind.SHIFT -> when {
                capsLock -> {
                    capsLock = false
                    shift = false
                }
                shift -> capsLock = true
                else -> shift = true
            }
            KeyKind.LAYER -> {
                symbols = !symbols
                row = row.coerceAtMost(rows.size - 1)
                col = col.coerceAtMost(rows[row].size - 1)
            }
            KeyKind.DONE -> submit()
        }
    }

    /** The blue key: the text is handed over (also Enter or Done typed from a phone). */
    fun submit() {
        if (sideOn) side.pressSearch() else handOver(text)
    }

    private fun handOver(typed: String) {
        val a = ask ?: return
        if (!a.stays) close()
        recent.add(typed)
        a.done(typed.trim())
    }

    companion object {
        const val START_ROW = 2
        const val START_COL = 4

        /** A search's results beside the side keyboard: at most this many, four in view. */
        const val MAX_PREVIEW = 12
        const val PREVIEW_IN_VIEW = 4

        private fun chars(s: String) = s.map { Key(it.toString()) }

        private val BOTTOM_LETTERS = listOf(
            Key("123", KeyKind.LAYER, 1.5f), Key("‹", KeyKind.LEFT), Key("space", KeyKind.SPACE, 3f), Key("›", KeyKind.RIGHT),
            Key("Clear", KeyKind.CLEAR, 1.5f), Key("Done", KeyKind.DONE, 2f),
        )
        private val BOTTOM_SYMBOLS = listOf(
            Key("ABC", KeyKind.LAYER, 1.5f), Key("‹", KeyKind.LEFT), Key("space", KeyKind.SPACE, 3f), Key("›", KeyKind.RIGHT),
            Key("Clear", KeyKind.CLEAR, 1.5f), Key("Done", KeyKind.DONE, 2f),
        )
        /** Twelve narrower keys across the same width (the skin's row of digits). */
        private val DIGITS = (chars("1234567890") + listOf(Key("-"), Key("."))).map { it.copy(units = 10f / 12f) }

        /** A row of letters: up to ten a key wide, more (German's eleven) sharing the width (the launcher's). */
        private fun letterRow(s: String) = if (s.length > 10) s.map { Key(it.toString(), units = 10f / s.length) } else chars(s)

        private val lettersMade = java.util.concurrent.ConcurrentHashMap<com.prismtv.core.keyboard.KeyboardLanguage, List<List<Key>>>()

        /**
         * The letters in [language]'s layout, as iOS and the launcher lay them out (QWERTY; Spanish ñ and Portuguese ç at
         * the end of the middle row, French AZERTY, German QWERTZ with ü ö ä): a middle row shorter than ten is indented.
         */
        fun lettersOf(language: com.prismtv.core.keyboard.KeyboardLanguage): List<List<Key>> = lettersMade.getOrPut(language) {
            val middle = language.rows[1]
            val indent = ((10 - middle.length) / 2f).coerceAtLeast(0f)
            listOf(
                DIGITS,
                letterRow(language.rows[0]),
                letterRow(middle).mapIndexed { i, k -> if (i == 0 && indent > 0f) k.copy(inset = indent) else k },
                listOf(Key("shift", KeyKind.SHIFT, 1.5f)) + chars(language.rows[2]) + Key("delete", KeyKind.DELETE, 1.5f),
                BOTTOM_LETTERS,
            )
        }

        val LETTERS: List<List<Key>> get() = lettersOf(com.prismtv.core.keyboard.KeyboardLanguage.English)
        val SYMBOLS: List<List<Key>> = listOf(
            DIGITS,
            chars("-/:;()$&@\""),
            chars(".,?!'#%*+").mapIndexed { i, k -> if (i == 0) k.copy(inset = 0.5f) else k },
            listOf(Key("=", KeyKind.CHAR, 1.5f)) + chars("_\\|~<>^") + Key("delete", KeyKind.DELETE, 1.5f),
            BOTTOM_SYMBOLS,
        )
    }
}
