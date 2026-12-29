package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.glassLook
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.keyboard.KeyboardModel

// The Kodi skin's compact ABC card (tools/gen_keyboard.py CARD, tools/sidekb.py kodi_card; 1080p px / 2 = dp): the card
// 324 x 304 from 318, 230 (the keys' 300 and 12 of padding each side), the text's pill 324 x 44 over it from y 176, what
// it is for 48 above the pill; in the card the chips at 330, 242 and the side keyboard's six rows of keys under them.
private val CARD_X = 318.dp
private val CARD_Y = 230.dp
private val CARD_W = 324.dp
private val CARD_H = 304.dp
private val FIELD_Y = 176.dp
private val FIELD_H = 44.dp
private val PAD = 12.dp
/** The side keyboard's keys moved onto the card: its first column from 330 (the side page's 52), its rows from 281. */
private val KEYS_SHIFT_X = CARD_X + PAD - SideMeasures.x0
private val KEYS_TOP = CARD_Y + PAD + 39.dp

/**
 * Settings › Keyboard › Compact keyboard outside Search (kb_card, with ABC): the side keyboard's keys, chips and text on
 * the launcher's compact ABC card at the bottom centre, over the page under a scrim, rising from below as the skin's
 * (250 ms). A password shows as dots.
 */
@Composable
fun CompactKeyboard(kb: KeyboardModel) {
    val ask = kb.ask ?: return
    val side = kb.side
    val look = LocalLook.current
    val c = keyColours(look.keyboard?.let { look.keyboardGlass } ?: if (look.glassLook == GlassLook.CLEAR) look.appearance.glassLook() else look.glassLook)
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(250, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f))) }
    Box(Modifier.fillMaxSize()) {
        // the page's scrim: black, a little more at the bottom
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        Box(
            Modifier.fillMaxSize().graphicsLayer { translationY = (1f - rise.value) * (CARD_H + 120.dp).toPx() },
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.4f))))
            // the card and the text's pill
            Box(Modifier.offset(CARD_X, CARD_Y).size(CARD_W, CARD_H).glass(RoundedCornerShape(25.dp), material = MaterialDesign.FROSTED, shadow = true, tint = c.panel))
            Box(Modifier.offset(CARD_X, FIELD_Y).size(CARD_W, FIELD_H).glass(RoundedCornerShape(50), material = MaterialDesign.FROSTED, tint = c.field))
            // what it is for (pt_small, 90 % white, shadowed), centred over the pill
            PText(ask.title, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.offset(180.dp, FIELD_Y - 24.dp).width(600.dp), maxLines = 1, align = TextAlign.Center, shadow = true)
            FieldText(if (ask.secret) "•".repeat(side.text.length) else side.text, side.back, ask.hint, c.fieldInk)
            Chips(side, c, lit = true, x = CARD_X + PAD, y = CARD_Y + PAD, width = CARD_W - PAD * 2)
            Box(Modifier.offset(x = KEYS_SHIFT_X)) {
                Keys(side, c, lit = true, top = KEYS_TOP, done = Icons.Rounded.Check)
            }
        }
    }
}

/**
 * The text on one line in the pill, the blue caret where the cursor is ([back] characters from the end), the caret in
 * view (a long text slides along: its end, or the cursor with a little of what follows it); "Type here".
 */
@Composable
private fun FieldText(text: String, back: Int, hint: String, ink: Color) {
    val caret = rememberInfiniteTransition(label = "cardCaret")
    val blink by caret.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "cardBlink")
    val scroll = rememberScrollState()
    var caretEnd by remember { mutableFloatStateOf(0f) }
    var room by remember { mutableIntStateOf(0) }
    val ahead = with(LocalDensity.current) { 40.dp.toPx() }
    // follows the row's width as it is measured, and the caret as it moves
    LaunchedEffect(scroll) {
        snapshotFlow { Triple(scroll.maxValue, caretEnd, room) }.collect { (max, end, w) ->
            scroll.scrollTo(if (w <= 0) max else (end + ahead - w).toInt().coerceIn(0, max))
        }
    }
    val cut = text.length - back.coerceIn(0, text.length)
    Box(
        Modifier.offset(CARD_X + 14.dp, FIELD_Y).size(CARD_W - 28.dp, FIELD_H).onSizeChanged { room = it.width },
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.horizontalScroll(scroll, enabled = false), verticalAlignment = Alignment.CenterVertically) {
            if (cut > 0) PText(text.substring(0, cut), 15.5.sp, FontWeight.SemiBold, ink, Modifier.padding(start = 1.dp), maxLines = 1, raw = true)
            Box(
                Modifier.onGloballyPositioned { caretEnd = it.positionInParent().x + it.size.width }
                    .size(2.dp, 20.dp).background(SideMeasures.blue.copy(alpha = if (blink > 0.5f) 1f else 0f)),
            )
            if (cut < text.length) PText(text.substring(cut), 15.5.sp, FontWeight.SemiBold, ink, Modifier.padding(start = 1.dp), maxLines = 1, raw = true)
            if (text.isEmpty()) {
                Spacer(Modifier.width(5.dp))
                PText(hint.ifBlank { "Type here" }, 15.5.sp, FontWeight.SemiBold, ink.copy(alpha = 0.5f), maxLines = 1)
            }
        }
    }
}
