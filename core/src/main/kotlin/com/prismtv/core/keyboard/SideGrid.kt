package com.prismtv.core.keyboard

import kotlin.math.abs

/** What a key of the side keyboard does. */
enum class SideKind { CHAR, ABC, NUMBERS, LEFT, RIGHT, MIC, SEARCH, SPACE, DELETE, CLEAR }

/** A key: its row, the column it starts at and how many it spans (six to a row). */
data class SideKey(val label: String, val kind: SideKind, val row: Int, val col: Int, val span: Int = 1) {
    /** Its middle, in columns. */
    val centre: Float get() = col + span / 2f
}

/**
 * The side keyboard of Search (the launcher's ABC grid, the Kodi skin's prismtv-search-side.xml): a row of switches
 * and keys (abc, 123, the cursor keys ‹ and ›, the microphone, the blue Search key), the characters six across in
 * reading order, then the last two with space (two wide), delete and clear. One shape for every layer: 26 characters
 * each. The top row as the Kodi skin's 0.99.141 (Trung, 30 Dec 2026: "keyboard missing a move cursor right and left
 * maybe move the last rows or add a new row?"): 123 and #+= share one switch (it reads #+= among the numbers and 123
 * among the symbols), Search is one key wide. Where the skin has a key that closes Search, here it is the microphone
 * (the launcher's), and Back leaves.
 */
object SideGrid {
    const val LETTERS = 0
    const val NUMBERS = 1
    const val SYMBOLS = 2
    const val COLS = 6

    private val CHARS = listOf(
        "abcdefghijklmnopqrstuvwxyz",
        "1234567890.,?!'\"-/@#$%&*:;",
        "()[]{}<>+=_~\\|^`¿¡€£¥¢°§…•",
    )

    private val made = arrayOfNulls<List<List<SideKey>>>(3)

    /** The numbers' switch reads what it turns to: #+= among the numbers, 123 elsewhere. */
    fun numbersLabel(layer: Int): String = if (layer == NUMBERS) "#+=" else "123"

    /** The rows of [layer]: six, the switches first. */
    fun rows(layer: Int): List<List<SideKey>> {
        val l = layer.coerceIn(0, 2)
        return made[l] ?: build(CHARS[l], numbersLabel(l)).also { made[l] = it }
    }

    private fun build(chars: String, numbers: String): List<List<SideKey>> {
        val top = listOf(
            SideKey("abc", SideKind.ABC, 0, 0),
            SideKey(numbers, SideKind.NUMBERS, 0, 1),
            SideKey("‹", SideKind.LEFT, 0, 2),
            SideKey("›", SideKind.RIGHT, 0, 3),
            SideKey("mic", SideKind.MIC, 0, 4),
            SideKey("Search", SideKind.SEARCH, 0, 5),
        )
        val middle = (0 until 4).map { r ->
            (0 until COLS).map { c -> SideKey(chars[r * COLS + c].toString(), SideKind.CHAR, r + 1, c) }
        }
        val last = listOf(
            SideKey(chars[24].toString(), SideKind.CHAR, 5, 0),
            SideKey(chars[25].toString(), SideKind.CHAR, 5, 1),
            SideKey("space", SideKind.SPACE, 5, 2, 2),
            SideKey("delete", SideKind.DELETE, 5, 4),
            SideKey("clear", SideKind.CLEAR, 5, 5),
        )
        return listOf(top) + middle + listOf(last)
    }

    /** The key of [row] whose middle is nearest [x] columns (the first of two equally near, as on the launcher). */
    fun nearest(layer: Int, row: Int, x: Float): Int {
        val keys = rows(layer)[row]
        var best = 0
        var gap = Float.MAX_VALUE
        keys.forEachIndexed { i, k ->
            val d = abs(k.centre - x)
            if (d < gap - 0.0001f) {
                best = i
                gap = d
            }
        }
        return best
    }

    /** Where focus starts: a, as on Apple TV. */
    const val START_ROW = 1
    const val START_COL = 0
}

/**
 * What holding a key offers, as on iOS (the launcher's lists): accented letters and the relatives of a mark (… for .,
 * ¿ for ?, currencies for $). A letter with none types its capital.
 */
object Accents {
    private val letters = mapOf(
        'a' to "à á â ä æ ã å ā", 'c' to "ç ć č", 'e' to "è é ê ë ē ė ę", 'i' to "î ï í ī į ì",
        'l' to "ł", 'n' to "ñ ń", 'o' to "ô ö ò ó œ ø ō õ", 's' to "ß ś š", 'u' to "û ü ù ú ū",
        'y' to "ÿ", 'z' to "ž ź ż",
    ).mapValues { it.value.split(' ') }
    private val marks = mapOf(
        "." to "…", "?" to "¿", "!" to "¡", "'" to "‘ ’ `", "\"" to "“ ” „ « »", "-" to "– — •",
        "$" to "€ £ ¥ ₩ ₽ ¢", "&" to "§", "0" to "°", "%" to "‰", "/" to "\\",
    ).mapValues { it.value.split(' ') }

    /**
     * The variants of [label] (capitals when [upper], except ß), or null when it has none. [first]: the keyboard
     * language's own accents, offered first in its order (é before è in Spanish, à first in French: the launcher's).
     */
    fun of(label: String, upper: Boolean, first: String = ""): List<String>? {
        marks[label]?.let { return it }
        val c = label.singleOrNull()?.lowercaseChar() ?: return null
        val plain = letters[c] ?: return null
        val all = if (first.isEmpty()) plain else plain.sortedBy { v -> first.indexOf(v).let { if (it < 0) first.length else it } }
        return if (upper) all.map { if (it == "ß") it else it.uppercase() } else all
    }
}
