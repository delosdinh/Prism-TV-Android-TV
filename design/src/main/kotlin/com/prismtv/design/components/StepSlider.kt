package com.prismtv.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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

/**
 * The slider of the Text size page and of the look pages (the Kodi skin's tools/gen_pages.py steps_page): what the
 * first step is, a track with a dot under every step, filled up to a white knob, what the last step is. Left and
 * Right move it (the page handles the keys).
 */
@Composable
fun StepSlider(step: Int, steps: Int, first: String, last: String, modifier: Modifier = Modifier, track: Dp = 400.dp, ends: Dp = 130.dp) {
    val p = LocalPalette.current
    val k = if (steps > 1) step.toFloat() / (steps - 1) else 0f
    val at by animateFloatAsState(k, spring(dampingRatio = 0.8f, stiffness = 420f), label = "knob")
    Row(modifier, verticalAlignment = Alignment.Top) {
        Box(Modifier.size(ends, 40.dp), contentAlignment = Alignment.CenterEnd) {
            PText(first, 13.5.sp, FontWeight.Medium, p.text, align = TextAlign.End, sense = "glass")
        }
        Spacer(Modifier.width(22.dp))
        Box(Modifier.size(track, 44.dp)) {
            val bar = RoundedCornerShape(2.5.dp)
            // The track (the look's dim), filled with the words' colour up to the knob.
            Box(Modifier.offset(0.dp, 17.5.dp).size(track, 5.dp).background(Color.Black.copy(alpha = p.dim), bar))
            Box(Modifier.offset(0.dp, 17.5.dp).size(track * at, 5.dp).background(p.text, bar))
            for (i in 0 until steps) {
                val x = if (steps > 1) track * (i.toFloat() / (steps - 1)) else 0.dp
                Box(Modifier.offset(x - 2.5.dp, 38.dp).size(5.dp).background(p.textSecondary, RoundedCornerShape(50)))
            }
            val pill = RoundedCornerShape(50)
            Box(
                Modifier
                    .offset(track * at - 19.dp, 8.dp)
                    .size(38.dp, 24.dp)
                    .shadow(6.dp, pill, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.35f))
                    .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFF2F3F7))), pill),
            )
        }
        Spacer(Modifier.width(22.dp))
        Box(Modifier.size(ends, 40.dp), contentAlignment = Alignment.CenterStart) {
            PText(last, 13.5.sp, FontWeight.Medium, p.text)
        }
    }
}
