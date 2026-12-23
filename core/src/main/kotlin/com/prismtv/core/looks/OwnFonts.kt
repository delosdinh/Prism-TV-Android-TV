package com.prismtv.core.looks

import java.io.File

/**
 * Your own font set (Settings › Appearance › Font › Your own font set), the app's way of the Kodi skin's "Custom" set
 * and its private font add-on (tools/font_pack.py there): the owner's own font files, sent from the phone app, kept
 * in the app's own folder on this box and nowhere else (never in the repository, the APK or a backup).
 *
 * The same eight files as the skin's set, matched by their names: `prismtv_text_regular.otf` as the add-on's tool
 * names them, or a family's own names (`...-Text-Regular.otf`, `...-Display-Bold.otf`, `...-Mono-Medium.otf`).
 * The app draws in one family: the text files for regular, medium and semibold, the display file for bold.
 */
class OwnFonts(private val dir: File) {
    /** The files there are, by slot. */
    fun present(): Map<String, File> = SLOTS.mapNotNull { slot -> fileOf(slot)?.let { slot to it } }.toMap()

    /** Enough to draw with: at least the regular text font. */
    val ready: Boolean get() = fileOf("text_regular") != null

    /** The file kept for [slot], if any. */
    fun fileOf(slot: String): File? = EXTENSIONS.map { File(dir, "$slot.$it") }.firstOrNull { it.isFile && it.length() > 0 }

    /**
     * Keeps a file sent from the phone: the slot it went to, or words saying why it was not taken (not one of the
     * eight, not a font, too large). A file already in that slot is replaced.
     */
    fun save(name: String, bytes: ByteArray): Result {
        val slot = slotOf(name) ?: return Result(null, "“${shortName(name)}” is not one of the eight: its name says neither Text, Display nor Mono with Regular, Medium, Semibold or Bold.")
        if (bytes.size > MAX_BYTES) return Result(null, "“${shortName(name)}” is larger than ${MAX_BYTES / (1024 * 1024)} MB.")
        val ext = kindOf(bytes) ?: return Result(null, if (isCollection(bytes)) "“${shortName(name)}” is a font collection (.ttc): send the single fonts." else "“${shortName(name)}” is not a font file.")
        dir.mkdirs()
        EXTENSIONS.forEach { File(dir, "$slot.$it").delete() }
        val tmp = File(dir, "$slot.part")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(File(dir, "$slot.$ext"))) {
            tmp.delete()
            return Result(null, "The box could not keep “${shortName(name)}”.")
        }
        return Result(slot, null)
    }

    /** Forgets every file. */
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** What a file sent from the phone came to: its slot, or why not. */
    data class Result(val slot: String?, val error: String?)

    companion object {
        /** The skin's eight files (gen_fonts.py OWN_FILES and OWN_MONO), in the phone's order. */
        val SLOTS = listOf(
            "text_regular", "text_medium", "text_semibold",
            "display_regular", "display_medium", "display_semibold", "display_bold",
            "mono_medium",
        )

        /** What the phone shows for each. */
        val NAMES = mapOf(
            "text_regular" to "Text Regular", "text_medium" to "Text Medium", "text_semibold" to "Text Semibold",
            "display_regular" to "Display Regular", "display_medium" to "Display Medium", "display_semibold" to "Display Semibold",
            "display_bold" to "Display Bold", "mono_medium" to "Mono Medium",
        )

        const val MAX_BYTES = 16 * 1024 * 1024
        private val EXTENSIONS = listOf("otf", "ttf")

        /** Settings › Font's choices, stored as the add-on stores them. */
        const val ID = "font_family"
        const val INTER = "Default"
        const val SYSTEM = "Arial"
        const val OWN = "Custom"

        /** What to draw in for the setting: the box's own sans for "Arial", your own set only when its files are here. */
        fun drawWith(setting: String, ownReady: Boolean): String = when {
            setting == OWN && ownReady -> OWN
            setting == SYSTEM -> SYSTEM
            else -> INTER
        }

        /** The slot a file's name stands for: family (text, display, mono) and weight; null for anything else. */
        fun slotOf(name: String): String? {
            val n = name.substringAfterLast('/').substringAfterLast('\\').lowercase().substringBeforeLast('.')
            if ("italic" in n || "oblique" in n) return null
            val family = when {
                "display" in n -> "display"
                "mono" in n -> "mono"
                "text" in n -> "text"
                else -> return null
            }
            val weight = when {
                "semibold" in n || "semi-bold" in n || "semi_bold" in n || "demibold" in n -> "semibold"
                "bold" in n -> "bold"
                "medium" in n -> "medium"
                "regular" in n || "book" in n -> "regular"
                else -> return null
            }
            return "${family}_$weight".takeIf { it in SLOTS }
        }

        /** "otf" or "ttf" by the file's first bytes (OpenType with CFF outlines, or TrueType); null when not a font. */
        fun kindOf(b: ByteArray): String? {
            if (b.size < 12) return null
            return when {
                b[0] == 'O'.code.toByte() && b[1] == 'T'.code.toByte() && b[2] == 'T'.code.toByte() && b[3] == 'O'.code.toByte() -> "otf"
                b[0].toInt() == 0 && b[1].toInt() == 1 && b[2].toInt() == 0 && b[3].toInt() == 0 -> "ttf"
                b[0] == 't'.code.toByte() && b[1] == 'r'.code.toByte() && b[2] == 'u'.code.toByte() && b[3] == 'e'.code.toByte() -> "ttf"
                else -> null
            }
        }

        private fun isCollection(b: ByteArray) = b.size >= 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "ttcf"

        /** A file's name without its folders, cut short: never more of what the phone sent than that. */
        private fun shortName(name: String) = name.substringAfterLast('/').substringAfterLast('\\').take(60)
    }
}
