package com.prismtv.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.words

/**
 * Prism TV Launcher's slider (its SettingsScreen.kt SliderTrack and LookSliderPage, main 38e983c), Trung's pick for
 * the slider pages (9 Dec 2026, item 13 A): a 6 dp track filled up to a white glass capsule knob, a dot under every
 * step, and each step's name under its dot, the one in use standing out.
 */
@Composable
fun NamedSlider(
    step: Int, names: List<String>, modifier: Modifier = Modifier, track: Dp = 520.dp,
    /** Lines a name may take (Material colour's and Menu colour's first steps take more: the colour they give now). */
    lines: Int = 2,
    /** The names are already in the language chosen (made of words looked up one by one). */
    raw: Boolean = false,
    /** How wide each name may be, centred under its dot. */
    nameW: Dp = 120.dp,
) {
    val p = LocalPalette.current
    val steps = names.size
    val span = (steps - 1).coerceAtLeast(1)
    val knob by animateFloatAsState(step.toFloat() / span, spring(dampingRatio = 0.8f, stiffness = 420f), label = "knob")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(track, 56.dp)) {
            val bar = RoundedCornerShape(3.dp)
            Box(Modifier.offset(0.dp, 25.dp).size(track, 6.dp).background(p.track.copy(alpha = 0.32f), bar))
            Box(Modifier.offset(0.dp, 25.dp).size((track * knob).coerceAtLeast(6.dp), 6.dp).background(p.text.copy(alpha = 0.85f), bar))
            for (i in 0 until steps) {
                Box(
                    Modifier.offset(track * (i.toFloat() / span) - 2.dp, 44.dp).size(4.dp)
                        .background(p.track.copy(alpha = 0.7f), RoundedCornerShape(2.dp)),
                )
            }
            val capsule = RoundedCornerShape(15.dp)
            Box(
                Modifier
                    .offset(track * knob - 24.dp, 13.dp)
                    .size(48.dp, 30.dp)
                    .shadow(10.dp, capsule)
                    .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6E8EE))), capsule)
                    .border(1.dp, Color.White.copy(alpha = 0.9f), capsule),
            )
        }
        Box(Modifier.size(track + nameW, 8.dp + 16.dp * lines)) {
            names.forEachIndexed { i, name ->
                val on = i == step
                PText(
                    name, 13.sp, if (on) FontWeight.SemiBold else FontWeight.Normal,
                    if (on) p.text else p.words(p.textSecondary, 0.8f),
                    Modifier.offset(track * (i.toFloat() / span), 0.dp).width(nameW),
                    maxLines = lines, align = TextAlign.Center, lineHeight = 16.sp, raw = raw,
                )
            }
        }
    }
}
