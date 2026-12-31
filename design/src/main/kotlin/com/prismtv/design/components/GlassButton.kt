package com.prismtv.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.growSpec
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalePage

/** The bright, neutral surface of a focused glass control and its words, per Material colour (tools/design.py GLASS focus). */
data class GlassFocus(val top: Color, val bottom: Color, val text: Color)

fun glassFocus(look: GlassLook): GlassFocus = when (look) {
    GlassLook.LIGHT -> GlassFocus(Color(0xFFFFFFFF), Color(0xFFEEF1FB), Color(0xFF11131A))
    GlassLook.BALANCED -> GlassFocus(Color(0xFFEEEFFF), Color(0xFFD6D8F6), Color(0xFF181B30))
    GlassLook.DARK, GlassLook.CLEAR -> GlassFocus(Color(0xFFECEDF0), Color(0xFFCFD1D8), Color(0xFF111318))
}

/** Words on glass at rest: dark on Light's pale glass, else white (the skin's ds_navtext). */
@Composable
fun glassText(role: GlassRole = GlassRole.CONTROL): Color =
    if (glassPaleNow()) Color(0xFF161923).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.85f)

/**
 * The look's glass carries dark words here: Light's, but its Clear Frosted grey (white words; Kodi 0.99.155) away from
 * a Settings-type page ([LocalPalePage]).
 */
@Composable
fun glassPaleNow(): Boolean {
    val look = LocalLook.current
    return look.glassLook == GlassLook.LIGHT && (!look.lightClearGrey || LocalPalePage.current)
}

/**
 * A glass button (Play, More Info, a capsule's round buttons): glass of the Material design at rest; focused, the
 * bright neutral surface with dark words, a little larger.
 */
@Composable
fun GlassButton(
    text: String?,
    icon: ImageVector?,
    focused: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 32.dp,
    textSize: TextUnit = 14.sp,
) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val shape = RoundedCornerShape(50)
    // the launcher's grow and shrink; no lean (Trung, 14 Dec 2026: "the wobble is only for focus from tile to tile")
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, growSpec(focused, sway), label = "button")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "lit")
    val ink = if (focused) f.text else glassText()
    Box(
        modifier
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .height(height)
            .then(
                if (lit > 0.01f) Modifier
                    .shadow(10.dp * lit, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
                else Modifier
            )
            .glass(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (lit > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .alpha(lit)
                    .background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape)
            )
        }
        Row(
            Modifier.padding(horizontal = if (text == null) 0.dp else height * 0.5f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) PIcon(icon, ink, height * 0.56f)
            if (icon != null && text != null) Spacer(Modifier.width(6.dp))
            if (text != null) PText(text, textSize, FontWeight.SemiBold, ink)
        }
    }
}
