package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.glassLook
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.Palettes
import com.prismtv.tv.keyboard.KeyboardModel

// The Kodi skin's keyboard with ABC (tools/sidekb.py kodi_side, the include PTKbSide; 1080p px / 2 = dp), its keys
// where the app's Search has them: what the text is for over the keys (the skin's heading, 65 high, wrapping, in its
// medium type), the keys down the left, and the right half of the screen for the text itself, large and wrapping onto
// as many lines as it needs (x 400, 508 wide, from y 71), with the blue caret where it ends, and the word chips under
// it level with the keys' last row. The Settings background behind it all, as Search's.
private val HEAD_Y = 27.dp
private val HEAD_H = 65.dp
private val TEXT_X = 400.dp
private val TEXT_Y = 71.dp
private val TEXT_W = 508.dp

/**
 * Every ask for text on the side keyboard (Settings › Keyboard: ABC; Trung, 15 Dec 2026: "I also prefer the side
 * keyboard for music search ... Also sever and other pages"). A password shows as dots.
 */
@Composable
fun SideKeyboardScreen(kb: KeyboardModel, home: Backdrop?) {
    val ask = kb.ask ?: return
    val side = kb.side
    val look = LocalLook.current
    val p = look.keyboard?.let { Palettes.of(it) } ?: LocalPalette.current
    val c = keyColours(look.keyboard?.let { look.keyboardGlass } ?: if (look.glassLook == GlassLook.CLEAR) look.appearance.glassLook() else look.glassLook)
    val m = SideMeasures
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(250, easing = androidx.compose.animation.core.CubicBezierEasing(0.33f, 1f, 0.68f, 1f))) }
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = (1f - slide.value) * (-40).dp.toPx() }) {
            Box(Modifier.offset(m.x0 + 2.dp, HEAD_Y).size(m.gridW, HEAD_H), contentAlignment = Alignment.CenterStart) {
                PText(ask.title, 15.5.sp, FontWeight.SemiBold, p.text, maxLines = 3)
            }
            TypedText(if (ask.secret) "•".repeat(side.text.length) else side.text, ask.hint, p.text)
            val lastRow = m.keysY + m.pitchY * 5
            Chips(side, c, lit = true, x = TEXT_X, y = lastRow + (m.keyH - m.chipH) / 2, width = TEXT_W)
            Keys(side, c, lit = true, done = if (ask.words == com.prismtv.tv.keyboard.Words.SEARCH) Icons.Rounded.Search else Icons.Rounded.Check)
        }
    }
}

/** The text, large, wrapping, ending in the blue caret (blinking, as the skin's); "Type here" (or the ask's hint) when empty. */
@Composable
private fun TypedText(text: String, hint: String, ink: Color) {
    val caret = rememberInfiniteTransition(label = "caret")
    val blink by caret.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "blink")
    val k = LocalLook.current.textSize.scale
    val blue = SideMeasures.blue
    val bottom = SideMeasures.keysY + SideMeasures.pitchY * 5 - 8.dp
    Box(Modifier.offset(TEXT_X, TEXT_Y).width(TEXT_W).height(bottom - TEXT_Y)) {
        if (text.isEmpty()) {
            Box(Modifier.offset(x = 12.dp).height(34.dp), contentAlignment = Alignment.CenterStart) {
                PText(hint.ifBlank { "Type here" }, 21.sp, FontWeight.Normal, ink.copy(alpha = 0.4f), maxLines = 2)
            }
        }
        BasicText(
            buildAnnotatedString {
                append(text)
                withStyle(SpanStyle(color = blue.copy(alpha = if (blink > 0.5f) 1f else 0f), fontWeight = FontWeight.Normal)) { append("|") }
            },
            style = TextStyle(fontFamily = Inter, fontSize = 26.sp * k, fontWeight = FontWeight.SemiBold, color = ink, lineHeight = 34.sp * k),
        )
    }
}
