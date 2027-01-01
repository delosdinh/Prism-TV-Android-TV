package com.prismtv.core.keyboard

/**
 * The keyboard's languages (Trung's pick A7 of 1 Jan 2027: the Prism TV Launcher's five). Each has its own word list
 * and phrases (resources/keyboard/<tag>_words.txt and _next.txt, the launcher's, see CREDITS.txt there) and the letter
 * rows of that country's keyboards, as iOS has them: Spanish ñ, Portuguese ç, French AZERTY, German QWERTZ. The ABC
 * grid keeps a to z in every language (accents are a hold away, and a word typed without them is corrected).
 */
enum class KeyboardLanguage(
    val tag: String,
    /** In its own language, as in Settings. */
    val label: String,
    /** The QWERTY keyboard's letter rows, top to bottom. */
    val rows: List<String>,
    /** Held letters offer these accents first (é before è in Spanish, à first in French). */
    val accentsFirst: String,
) {
    English("en", "English", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), ""),
    Spanish("es", "Español", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "áéíóúüñ"),
    French("fr", "Français", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), "àâæçéèêëîïôœùûüÿ"),
    German("de", "Deutsch", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), "äöüß"),
    Portuguese("pt", "Português", listOf("qwertyuiop", "asdfghjklç", "zxcvbnm"), "ãáàâçéêíóôõú");

    companion object {
        /** Settings › Keyboard › Keyboard language: "auto" follows the menus' language. */
        const val SETTING = "kb_language"
        const val AUTO = "auto"

        fun of(tag: String?): KeyboardLanguage? = entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) }

        /**
         * The language the keyboard types in: the one chosen, or with "auto" (or nothing) the menus' language
         * ([menus]: Settings › Appearance › Language, as its code: "de", "pt-BR") where the keyboard has it, else English.
         */
        fun chosen(setting: String, menus: String): KeyboardLanguage =
            of(setting) ?: of(menus.substringBefore('-').substringBefore('_')) ?: English
    }
}
