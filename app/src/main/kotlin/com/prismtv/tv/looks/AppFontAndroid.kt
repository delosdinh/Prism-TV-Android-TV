package com.prismtv.tv.looks

import android.graphics.Typeface
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.prismtv.core.looks.OwnFonts
import com.prismtv.design.theme.useFont
import java.io.File

/**
 * Settings › Appearance › Font, drawn: Inter (the design's own), the box's own sans (Kodi's Arial choice: alphabets
 * Inter does not have), or your own set from the files the phone app sent (OwnFonts). A file Android can't read is
 * left out; with none that reads, Inter.
 */
object AppFont {
    fun use(drawWith: String, dir: File) {
        val family = when (drawWith) {
            OwnFonts.SYSTEM -> FontFamily.SansSerif
            OwnFonts.OWN -> runCatching { own(OwnFonts(dir)) }.getOrNull()
            else -> null
        }
        useFont(family)
    }

    /** One family: the text fonts for regular, medium and semibold, the display font for bold (each falls back). */
    @OptIn(ExperimentalTextApi::class)
    private fun own(fonts: OwnFonts): FontFamily? {
        val have = fonts.present().filterValues(::reads)
        fun pick(vararg slots: String) = slots.firstNotNullOfOrNull { have[it] }
        val list = listOfNotNull(
            pick("text_regular", "display_regular")?.let { Font(it, FontWeight.Normal) },
            pick("text_medium", "display_medium", "text_regular")?.let { Font(it, FontWeight.Medium) },
            pick("text_semibold", "display_semibold", "text_medium")?.let { Font(it, FontWeight.SemiBold) },
            pick("display_bold", "text_semibold", "display_semibold")?.let { Font(it, FontWeight.Bold) },
        )
        return if (list.isEmpty()) null else FontFamily(list)
    }

    /** Android can make a typeface of it (a damaged file would stop the text that uses it). */
    private fun reads(f: File): Boolean = runCatching { Typeface.Builder(f).build() != null }.getOrDefault(false)
}
