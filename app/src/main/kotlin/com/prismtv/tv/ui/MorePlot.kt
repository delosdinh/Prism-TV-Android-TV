package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.prismtv.design.components.ownWords
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook

/** Where the frosted plate stands, from the text's top left: x and y, then how much wider than the text, and its height (dp). */
data class DpRect(val x: Int, val y: Int, val wider: Int, val height: Int)

/**
 * A synopsis cut to [lines] whole lines (the add-on's textfit.with_more): one that doesn't fit ends in "… MORE" (bold,
 * as tvOS) and can take the focus, a frosted plate behind it (the skin's epi_glass: white 26 %, a 12 dp corner, a
 * light rim); [onCut] says whether it was cut. Home's Spotlight (three lines) and the title page (four).
 */
@Composable
fun MorePlot(
    text: String,
    top: Dp,
    width: Dp,
    lines: Int,
    size: TextUnit,
    lineHeight: TextUnit,
    color: Color,
    focused: Boolean,
    onCut: (Boolean) -> Unit,
    plate: DpRect,
) {
    val scale = LocalLook.current.textSize.scale
    val style = TextStyle(
        fontFamily = Inter, fontSize = size * scale, fontWeight = FontWeight.Normal, color = color,
        lineHeight = lineHeight * scale, shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1.5f), 10f),
    )
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { width.roundToPx() }
    val more = ownWords("MORE")
    val (shown, cut) = remember(text, scale, px, lines, more) {
        fun fits(s: AnnotatedString) = !measurer.measure(s, style, maxLines = lines, constraints = Constraints(maxWidth = px)).hasVisualOverflow
        val whole = AnnotatedString(text)
        if (fits(whole)) whole to false else {
            val words = text.split(' ').filter { it.isNotEmpty() }
            var lo = 0
            var hi = words.size
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (fits(withMore(words.take(mid), more))) lo = mid else hi = mid - 1
            }
            withMore(words.take(lo), more) to true
        }
    }
    LaunchedEffect(cut) { onCut(cut) }
    val lit by animateFloatAsState(if (focused) 1f else 0f, tween(180), label = "plotLit")
    if (lit > 0.01f) {
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier.offset(x = plate.x.dp, y = top + plate.y.dp).size(width + plate.wider.dp, plate.height.dp).graphicsLayer { alpha = lit }
                .clip(shape).background(Color.White.copy(alpha = 0.26f))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f))), shape),
        )
    }
    BasicText(shown, Modifier.offset(y = top).width(width), style = style, maxLines = lines)
}

/** The words that fit, then "… MORE" in bold. */
private fun withMore(words: List<String>, more: String) = buildAnnotatedString {
    append(words.joinToString(" ").trimEnd(',', ';', ':', '.', ' ', '-'))
    append("… ")
    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
    append(more)
    pop()
}
