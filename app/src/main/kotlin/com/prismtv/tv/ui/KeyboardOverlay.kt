package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.keyboard.Key
import com.prismtv.tv.keyboard.KeyKind
import com.prismtv.tv.keyboard.KeyboardModel

/** Key and panel colours per look: the launcher's keyboard (its KeyColours), which the Kodi skin's follows. */
internal data class KeyColours(
    val panel: Color, val key: Color, val function: Color, val ink: Color, val focus: Color, val focusInk: Color,
    val field: Color, val fieldInk: Color, val clear: Boolean = false,
)

internal fun keyColours(look: GlassLook): KeyColours = when (look) {
    GlassLook.LIGHT -> KeyColours(
        Color(0xFFD3D6DE).copy(alpha = 0.88f), Color.White, Color(0xFFF3F4F7), Color(0xFF0B0C0F), Color(0xFF1C1D22), Color.White,
        Color.White.copy(alpha = 0.86f), Color(0xFF0B0C0F),
    )
    GlassLook.BALANCED -> KeyColours(
        Color(0xFF3E4370).copy(alpha = 0.90f), Color(0xFF6C71A3), Color(0xFF585D8E), Color.White, Color(0xFFE6E7FF), Color(0xFF181B30),
        Color(0xFF555A88).copy(alpha = 0.90f), Color.White,
    )
    GlassLook.DARK -> KeyColours(
        Color(0xFF1E1E21).copy(alpha = 0.90f), Color(0xFF4A4A4F), Color(0xFF3A3A3E), Color.White, Color(0xFFE4E5E9), Color(0xFF111318),
        Color(0xFF3A3A3E).copy(alpha = 0.92f), Color.White,
    )
    GlassLook.CLEAR -> KeyColours(
        Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.17f), Color.White.copy(alpha = 0.10f), Color.White,
        Color.White.copy(alpha = 0.95f), Color(0xFF111318), Color.White.copy(alpha = 0.10f), Color.White, clear = true,
    )
}

// The skin's keyboard halved into dp (gen_keyboard.py): a panel 900 wide, centred, 16 over the foot, 14 padding;
// digits 36 high, letter keys 44, 8 apart, corners 10; the field above it as wide, 50 high, round, 16 over it.
private val PANEL_W = 900.dp
private val PAD = 14.dp
private val GAP = 8.dp
private val DIGIT_H = 36.dp
private val KEY_H = 44.dp
private val UNIT = (PANEL_W - PAD * 2 - GAP * 9) / 10

/** The keys' panel: the digits and four rows of keys. */
private val PANEL_H = PAD * 2 + DIGIT_H + KEY_H * 4 + GAP * 4

/**
 * The keyboard over the page: its title, the text in a round field, and the keys. [dim]: the page under it is
 * darkened (not on the search page, whose results show above it). [lit]: the keys have the focus.
 */
@Composable
fun KeyboardOverlay(kb: KeyboardModel, dim: Boolean = true, lit: Boolean = true) {
    val ask = kb.ask ?: return
    val look = LocalLook.current
    val c = keyColours(look.keyboardGlass)
    // the glass sees the page behind it under the same darkening
    val shade = if (dim) Color.Black.copy(alpha = 0.35f) else null
    Box(Modifier.fillMaxSize().then(if (shade != null) Modifier.background(shade) else Modifier)) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).width(PANEL_W)) {
            // a search's recent searches while nothing is typed, in a bar over the title (the Kodi skin's 0.99.140:
            // the bar over its keys); over it, so the field and the keys never move when it comes and goes
            if (kb.text.isEmpty() && kb.recent.across && kb.recent.rows.isNotEmpty()) {
                RecentSearchesBar(
                    kb.recent, c, PANEL_W,
                    Modifier.glass(RoundedCornerShape(50), material = MaterialDesign.FROSTED, tint = c.field, veil = shade),
                )
                Spacer(Modifier.height(12.dp))
            }
            // (the search page's keyboard has no title, as the skin's: its suggestions sit over the text)
            if (ask.title.isNotBlank()) {
                PText(ask.title, 17.sp, FontWeight.Bold, Color.White, Modifier.padding(start = 6.dp), shadow = true)
                Spacer(Modifier.height(8.dp))
            }
            Box(
                Modifier.width(PANEL_W).height(50.dp)
                    .glass(RoundedCornerShape(50), material = MaterialDesign.FROSTED, tint = c.field, veil = shade)
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (kb.text.isEmpty()) {
                    PText(ask.hint, 15.sp, FontWeight.Normal, c.fieldInk.copy(alpha = 0.5f))
                } else {
                    // the end of the text is what was just typed: a long key shows its last part; the caret where the
                    // cursor is (‹ and › beside space move it)
                    val (shown, after) = cursorWindow(if (ask.secret) "•".repeat(kb.text.length) else kb.text, kb.back, 80, 20, dots = false)
                    PText(shown.dropLast(after) + (if (lit) "▏" else "") + shown.takeLast(after), 16.sp, FontWeight.Medium, c.fieldInk, raw = true)
                }
            }
            Spacer(Modifier.height(16.dp))
            // Android's keyboard comes up where Prism TV's keys would be
            if (kb.system) {
                Spacer(Modifier.height(PANEL_H))
                return@Column
            }
            Column(
                Modifier.width(PANEL_W)
                    .glass(RoundedCornerShape(28.dp), material = MaterialDesign.FROSTED, shadow = true, tint = c.panel, veil = shade)
                    .padding(PAD),
                verticalArrangement = Arrangement.spacedBy(GAP),
            ) {
                kb.rows.forEachIndexed { r, keys ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        keys.forEachIndexed { i, k ->
                            if (k.inset > 0f) Spacer(Modifier.width(UNIT * k.inset - GAP / 2))
                            KeyCap(kb, k, lit && !kb.recent.lit && r == kb.row && i == kb.col, c, if (r == 0) DIGIT_H else KEY_H, ask.doneLabel)
                        }
                    }
                }
            }
        }
    }
}

/** A key: its cap in its colour (the letters', the function keys' or Done's blue); white and grown while focused. */
@Composable
private fun KeyCap(kb: KeyboardModel, k: Key, focused: Boolean, c: KeyColours, h: Dp, doneLabel: String) {
    val grow by animateFloatAsState(if (focused) 1.14f else 1f, tween(140), label = "key")
    val w = UNIT * k.units + GAP * (k.units - 1f).coerceAtLeast(0f)
    val lit = k.kind == KeyKind.SHIFT && (kb.shift || kb.capsLock)
    val fill = when {
        focused -> c.focus
        k.kind == KeyKind.DONE -> if (LocalLook.current.keyboardGlass == GlassLook.LIGHT) AppleBlue.Light else AppleBlue.Dark
        lit -> c.focus.copy(alpha = 0.7f)
        k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE -> c.key
        else -> c.function
    }
    val ink = when {
        focused -> c.focusInk
        k.kind == KeyKind.DONE -> Color.White
        lit -> c.focusInk
        else -> c.ink
    }
    Box(
        Modifier
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .size(w, h)
            .background(fill, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when (k.kind) {
            KeyKind.DELETE -> PIcon(Icons.AutoMirrored.Rounded.Backspace, ink, 20.dp)
            KeyKind.SHIFT -> PIcon(Icons.Rounded.KeyboardCapslock, ink, 21.dp)
            KeyKind.SPACE -> PText("space", 14.sp, FontWeight.Medium, ink)
            KeyKind.DONE -> PText(doneLabel, 14.sp, FontWeight.SemiBold, ink, align = TextAlign.Center, scaled = false)
            // the cursor keys in the letters' size
            KeyKind.LEFT, KeyKind.RIGHT -> PText(k.label, 22.sp, FontWeight.Medium, ink, align = TextAlign.Center, scaled = false, raw = true)
            else -> PText(kb.shown(k), if (k.kind == KeyKind.CHAR) 19.sp else 14.sp, if (k.kind == KeyKind.CHAR) FontWeight.Medium else FontWeight.SemiBold, ink, align = TextAlign.Center, scaled = false)
        }
    }
}
