package com.prismtv.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.prismtv.design.theme.Inter

/** How filled in a Top 10 numeral is at its top and at its foot, and how much the change leans (gen_topnum.py). */
private const val SOLID = 1f
private const val FAINT = 0.42f
private const val LEAN = 0.18f

/** A digit's height in Inter, as a share of the font's size. */
private const val DIGIT_EM = 0.727f

/**
 * A Top 10 rank as the Kodi skin draws it (gen_topnum.py, from his photos of the Apple TV app): a heavy white numeral
 * whose digits are [digit] high, solid at its top-left and letting the artwork show through more and more towards
 * its foot. Drawn from the top of the digits, at the box's left or right ([end]).
 */
@Composable
fun RankNumber(rank: Int, digit: Dp, end: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val h = digit.toPx()
        val style = TextStyle(fontFamily = Inter, fontSize = (h / DIGIT_EM).toSp(), fontWeight = FontWeight.Bold, letterSpacing = (-h * 0.02f).toSp())
        val text = measurer.measure("$rank", style)
        val above = text.firstBaseline - h          // the room over the digits inside the line
        val w = text.size.width.toFloat()
        val x = if (end) size.width - w else 0f
        // the fade runs along (LEAN, 1): its top-left the most solid, its foot the faintest
        val span = h + LEAN * w
        val t = span / (1f + LEAN * LEAN)
        val brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = SOLID),
            1f to Color.White.copy(alpha = FAINT),
            start = Offset(0f, above),
            end = Offset(LEAN * t, above + t),
        )
        drawText(text, brush, topLeft = Offset(x, -above))
    }
}
