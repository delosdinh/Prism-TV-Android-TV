package com.prismtv.tv.keyboard

import com.prismtv.core.sound.Cue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** What a key does. */
enum class KeyKind { CHAR, SHIFT, DELETE, LAYER, SPACE, CLEAR, DONE }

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
    val done: (String) -> Unit,
)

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
class KeyboardModel(private val motion: FocusMotion) {
    /** Android's keyboard types (shown by MainActivity's text box); Prism TV's own keys are not drawn. */
    var system by mutableStateOf(false)

    /** Where a key's own sound goes (typing, delete, clear, shift and 123: the launcher's keyboard sounds). */
    var sound: (Cue) -> Unit = {}

    /** Counts the asks to show Android's keyboard again (OK on the field once it was put away). */
    var showAgain by mutableIntStateOf(0)
        private set

    var ask by mutableStateOf<TextAsk?>(null)
        private set

    var text by mutableStateOf("")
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
        ask = a
        text = a.text
        symbols = false
        shift = false
        capsLock = false
        row = START_ROW
        col = START_COL
        aim = middle(row, col)
    }

    fun close() {
        ask = null
    }

    /** Text typed some other way (debug builds' `prism.type`, for CI's pictures). */
    fun type(more: String) {
        text += more
    }

    /** The text put in whole (Search's suggestion chosen). */
    fun replace(with: String) {
        text = with
    }

    val rows: List<List<Key>>
        get() = if (symbols) SYMBOLS else LETTERS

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
        if (system) {
            // Android's keyboard has the arrows and OK; one that reaches here was not for it
            when (k) {
                Nav.OK -> showAgain++
                Nav.PLAY_PAUSE -> text = text.dropLast(1)
                Nav.BACK -> close()
                else -> Unit
            }
            return true
        }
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
            Nav.PLAY_PAUSE -> text = text.dropLast(1)
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    private fun press(k: Key) {
        sound(
            when (k.kind) {
                KeyKind.CHAR, KeyKind.SPACE -> Cue.Key
                KeyKind.DELETE -> Cue.Delete
                KeyKind.CLEAR -> Cue.Clear
                KeyKind.SHIFT, KeyKind.LAYER -> Cue.Toggle
                KeyKind.DONE -> Cue.Click
            },
        )
        when (k.kind) {
            KeyKind.CHAR -> {
                text += shown(k)
                if (shift && !capsLock) shift = false
            }
            KeyKind.SPACE -> text += " "
            KeyKind.DELETE -> text = text.dropLast(1)
            KeyKind.CLEAR -> text = ""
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
        val a = ask ?: return
        if (!a.stays) close()
        a.done(text.trim())
    }

    companion object {
        const val START_ROW = 2
        const val START_COL = 4

        private fun chars(s: String) = s.map { Key(it.toString()) }

        private val BOTTOM_LETTERS = listOf(
            Key("123", KeyKind.LAYER, 1.5f), Key("space", KeyKind.SPACE, 5f), Key("Clear", KeyKind.CLEAR, 1.5f), Key("Done", KeyKind.DONE, 2f),
        )
        private val BOTTOM_SYMBOLS = listOf(
            Key("ABC", KeyKind.LAYER, 1.5f), Key("space", KeyKind.SPACE, 5f), Key("Clear", KeyKind.CLEAR, 1.5f), Key("Done", KeyKind.DONE, 2f),
        )
        /** Twelve narrower keys across the same width (the skin's row of digits). */
        private val DIGITS = (chars("1234567890") + listOf(Key("-"), Key("."))).map { it.copy(units = 10f / 12f) }

        val LETTERS: List<List<Key>> = listOf(
            DIGITS,
            chars("qwertyuiop"),
            chars("asdfghjkl").mapIndexed { i, k -> if (i == 0) k.copy(inset = 0.5f) else k },
            listOf(Key("shift", KeyKind.SHIFT, 1.5f)) + chars("zxcvbnm") + Key("delete", KeyKind.DELETE, 1.5f),
            BOTTOM_LETTERS,
        )
        val SYMBOLS: List<List<Key>> = listOf(
            DIGITS,
            chars("-/:;()$&@\""),
            chars(".,?!'#%*+").mapIndexed { i, k -> if (i == 0) k.copy(inset = 0.5f) else k },
            listOf(Key("=", KeyKind.CHAR, 1.5f)) + chars("_\\|~<>^") + Key("delete", KeyKind.DELETE, 1.5f),
            BOTTOM_SYMBOLS,
        )
    }
}
