package com.prismtv.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.prismtv.design.theme.LocalPalette

/**
 * Which switch to draw. The Kodi skin's (0.99.69 on: Apple's green in every look, a 34 x 16 dp trough) or the
 * launcher's (the look's blue, purple in Balanced; 46 x 28 dp). Open with Trung (9 Dec 2026): the sample sheet
 * shows both; the skin's is used until he picks.
 */
enum class SwitchStyle { SKIN, LAUNCHER }

/** The launcher's "on" colours (its Theme.kt toggleOn). */
private fun launcherOn(dark: Boolean, balanced: Boolean): Color = when {
    balanced -> Color(0xFF7B6CF6)
    dark -> Color(0xFF0A84FF)
    else -> Color(0xFF007AFF)
}

/** A real switch, as on iOS: the thumb slides across, the trough fills with the "on" colour. */
@Composable
fun PrismSwitch(on: Boolean, focused: Boolean, modifier: Modifier = Modifier, style: SwitchStyle = SwitchStyle.SKIN) {
    val p = LocalPalette.current
    val pos by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f), label = "switch")
    val pill = RoundedCornerShape(50)
    when (style) {
        SwitchStyle.SKIN -> {
            // tools/design.py toggle(): trough 68 x 32 px at 1080p, thumb 26 px, 3 px in from the ends.
            val w = 34f
            val h = 16f
            val d = 13f
            val off = if (focused) p.switchOffFocused else p.switchOff
            val top = lerp(off, p.switchOnTop, pos)
            val bottom = lerp(off, p.switchOnBottom, pos)
            Box(
                modifier
                    .size(w.dp, h.dp)
                    .background(Brush.verticalGradient(listOf(top, bottom)), pill)
                    .border(0.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.04f))), pill),
            ) {
                val x = 1.5f + (w - 3f - d) * pos
                Box(
                    Modifier
                        .offset(x.dp, ((h - d) / 2f).dp)
                        .size(d.dp)
                        .shadow(1.5.dp, pill, ambientColor = Color.Black.copy(alpha = 0.30f), spotColor = Color.Black.copy(alpha = 0.30f))
                        .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6EAF4))), pill)
                        .border(0.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.2f))), pill),
                )
            }
        }
        SwitchStyle.LAUNCHER -> {
            val w = 46f
            val h = 28f
            val onColour = launcherOn(p.isDark, p.appearance == com.prismtv.core.looks.Appearance.BALANCED)
            val offColour = if (p.isDark) Color.White.copy(alpha = 0.22f) else Color(0xFF787880).copy(alpha = 0.24f)
            Box(modifier.size(w.dp, h.dp).background(lerp(offColour, onColour, pos), pill)) {
                val k = 24f
                val x = 2f + (w - 4f - k) * pos
                Box(
                    Modifier
                        .offset(x.dp, ((h - k) / 2f).dp)
                        .size(k.dp)
                        .shadow(3.dp, pill, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
                        .background(Color.White, pill),
                )
            }
        }
    }
}
