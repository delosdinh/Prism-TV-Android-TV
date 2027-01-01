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
            val points = PlotCut.points(text)
            var lo = 0
            var hi = points.size
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (fits(withMore(PlotCut.upTo(text, points, mid), more))) lo = mid else hi = mid - 1
            }
            withMore(PlotCut.upTo(text, points, lo), more) to true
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

/**
 * Where a synopsis may be cut: after each word, and after each letter of a script written without spaces (Japanese and
 * Chinese: a synopsis in the menus' language, Trung's pick D2, was cut to nothing but "… MORE" when only spaces counted;
 * the Kodi add-on found the same on its banner, 0.99.161).
 */
internal object PlotCut {
    private val NO_SPACES = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    )

    private fun unspaced(c: Char) = c in '\u3000'..'\u303F' || c in '\uFF00'..'\uFFEF' || runCatching { Character.UnicodeScript.of(c.code) in NO_SPACES }.getOrDefault(false)

    /** The ends of the pieces [text] may be cut after, in order. */
    fun points(text: String): List<Int> {
        val out = ArrayList<Int>()
        for (i in text.indices) {
            val c = text[i]
            if (c == ' ') {
                if (i > 0 && text[i - 1] != ' ' && out.lastOrNull() != i) out += i
            } else if (unspaced(c)) out += i + 1
        }
        if (text.isNotBlank() && out.lastOrNull() != text.length) out += text.length
        return out
    }

    /** [text]'s first [count] pieces. */
    fun upTo(text: String, points: List<Int>, count: Int): String = if (count <= 0) "" else text.substring(0, points[count - 1])
}

/** The words that fit, then "… MORE" in bold. */
private fun withMore(shown: String, more: String) = buildAnnotatedString {
    append(shown.trimEnd(',', ';', ':', '.', ' ', '-', '、', '。', '，', '：', '；'))
    append("… ")
    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
    append(more)
    pop()
}
