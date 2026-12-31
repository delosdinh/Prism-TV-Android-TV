package com.prismtv.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.Appearance
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.settings.Glyph
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette

/** One row of a Settings-type page, as the page shows it. */
@Immutable
data class RowLook(
    val key: String,
    val title: String,
    /** The value on the right (a choice's name, a number); null for none. */
    val value: String? = null,
    /** A switch on the right: on or off; null for none. */
    val toggle: Boolean? = null,
    /** Opens a page of its own (a chevron on the right). */
    val chevron: Boolean = false,
    /** A choice in a list: the one chosen has a tick. */
    val checked: Boolean = false,
    val glyph: Glyph? = null,
    /** A slider on the right, at this place (0..1), with [value] beside it; null for none. */
    val slider: Float? = null,
)

/** A Settings row's size: 80 px high at 1080p, 12 px apart, rounded 24 px (the skin and the launcher agree). */
const val ROW_HEIGHT_DP = 40f
const val ROW_GAP_DP = 6f
val RowShape = RoundedCornerShape(12.dp)

/**
 * How a row at rest looks: the Kodi skin's tokens (Light FFFFFF 50 %, Balanced 8A90BC 42 %, Dark 48484A 50 % with
 * a faint rim; Kodi 0.99.153's neutral greys, they were F5F6FA and 454951) or the launcher's (its buttonUnfocused at 62 % in Light, 46 % in Balanced and Dark, with a white
 * rim). Open with Trung (9 Dec 2026): the sample sheet shows both; the skin's is used until he picks.
 */
enum class RowStyle { SKIN, LAUNCHER }

private fun launcherIdle(a: Appearance): Color = when (a) {
    Appearance.LIGHT -> Color(0xFFB9C0D1).copy(alpha = 0.62f)
    Appearance.BALANCED -> Color(0xFF666D94).copy(alpha = 0.46f)
    Appearance.DARK -> Color(0xFF454951).copy(alpha = 0.46f)
}

/**
 * A Settings row: flat at rest; focused, a bright neutral surface with dark words, a little larger (1.035) and
 * lifted by a deep soft shadow. Never a blue focus, never a white border.
 */
@Composable
fun SettingsRowView(
    row: RowLook,
    focused: Boolean,
    modifier: Modifier = Modifier,
    /** Null: as the look's design choices say ([DesignChoice.ROW_IDLE], [DesignChoice.SWITCH]). */
    rowStyle: RowStyle? = null,
    switchStyle: SwitchStyle? = null,
) {
    val p = LocalPalette.current
    val choices = LocalLook.current.choices
    val style = rowStyle ?: if (choices.launcher(DesignChoice.ROW_IDLE)) RowStyle.LAUNCHER else RowStyle.SKIN
    val switchNow = switchStyle ?: if (choices.launcher(DesignChoice.SWITCH)) SwitchStyle.LAUNCHER else SwitchStyle.SKIN
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "row")
    val fg = if (focused) p.focusText else p.text
    val surface = when {
        focused -> Modifier
            .shadow(16.dp, RowShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.32f))
            .background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), RowShape)
        style == RowStyle.LAUNCHER -> Modifier
            .background(launcherIdle(p.appearance), RowShape)
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f))), RowShape)
        p.appearance == Appearance.DARK -> Modifier
            .background(p.rowIdle, RowShape)
            .border(0.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.10f))), RowShape)
        else -> Modifier.background(p.rowIdle, RowShape)
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT_DP.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(surface)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val g = row.glyph
        if (g != null) {
            GlyphTile(g, Modifier.size(26.dp), corner = 7.dp, iconSize = 17.dp)
            Box(Modifier.size(12.dp, 1.dp))
        }
        PText(row.title, 15.sp, if (focused) FontWeight.SemiBold else FontWeight.Medium, fg, Modifier.weight(1f))
        val toggle = row.toggle
        val value = row.value
        if (toggle != null) {
            PrismSwitch(toggle, focused, style = switchNow)
        } else if (value != null) {
            PText(value, 14.sp, FontWeight.Normal, if (focused) p.focusText.copy(alpha = 0.55f) else p.textSecondary)
        }
        val slider = row.slider
        if (slider != null) {
            Box(Modifier.size(12.dp, 1.dp))
            RowSlider(slider, focused)
        }
        if (row.checked) {
            Box(Modifier.size(8.dp, 1.dp))
            PIcon(Icons.Rounded.Check, fg, 18.dp)
        }
        if (row.chevron) {
            Box(Modifier.size(6.dp, 1.dp))
            PIcon(Icons.Rounded.ChevronRight, if (focused) p.focusText.copy(alpha = 0.5f) else p.textSecondary, 18.dp)
        }
    }
}

/** A group's heading over its rows. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.BottomStart) {
        PText(title, 12.sp, FontWeight.SemiBold, p.textSecondary, Modifier.padding(start = 14.dp, bottom = 7.dp))
    }
}

/**
 * A number's slider on its row: the launcher's track (filled up to a round knob), 110 dp; in focus the row's dark
 * words colour it and small arrows say Left and Right move it.
 */
@Composable
private fun RowSlider(at: Float, focused: Boolean) {
    val p = LocalPalette.current
    val place by animateFloatAsState(at.coerceIn(0f, 1f), spring(dampingRatio = 1f, stiffness = 700f), label = "rowSlider")
    val ink = if (focused) p.focusText else p.text
    if (focused) PIcon(Icons.Rounded.ChevronLeft, ink.copy(alpha = 0.45f), 16.dp)
    Canvas(Modifier.size(110.dp, 16.dp)) {
        val h = 4.dp.toPx()
        val y = (size.height - h) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        val knob = 7.dp.toPx()
        val x = knob + (size.width - 2 * knob) * place
        drawRoundRect(ink.copy(alpha = 0.18f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(size.width, h), r)
        drawRoundRect(ink.copy(alpha = if (focused) 0.85f else 0.7f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(x, h), r)
        drawCircle(Color.Black.copy(alpha = 0.18f), knob + 1.dp.toPx(), androidx.compose.ui.geometry.Offset(x, size.height / 2 + 1.dp.toPx()))
        drawCircle(if (focused) Color.White else ink, knob, androidx.compose.ui.geometry.Offset(x, size.height / 2))
        if (focused) drawCircle(ink.copy(alpha = 0.25f), knob, androidx.compose.ui.geometry.Offset(x, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
    if (focused) PIcon(Icons.Rounded.ChevronRight, ink.copy(alpha = 0.45f), 16.dp)
}
