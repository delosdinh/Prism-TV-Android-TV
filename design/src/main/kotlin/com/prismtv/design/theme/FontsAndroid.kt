package com.prismtv.design.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.prismtv.design.R

/** Inter, the public font (SIL Open Font License 1.1, licences/Inter-OFL.txt). His own fonts never ship here. */
val InterFonts: FontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private var chosen by mutableStateOf<FontFamily>(InterFonts)

/**
 * The font Prism TV draws in: Inter, unless Settings › Font chose the box's own or your own set ([useFont]). Text
 * drawn with it follows a change at once.
 */
val Inter: FontFamily get() = chosen

/** Draw in [family] from now on (null: Inter). */
fun useFont(family: FontFamily?) {
    chosen = family ?: InterFonts
}
