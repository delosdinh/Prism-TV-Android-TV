package com.prismtv.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismtv.core.settings.Glyph
import com.prismtv.design.theme.tint

/** A soft coloured glow under a big tile, fading to nothing (the launcher's Settings art). */
fun Modifier.tileGlow(color: Color): Modifier = drawBehind {
    val r = size.maxDimension * 0.78f
    val c = Offset(size.width / 2f, size.height / 2f + size.height * 0.08f)
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = 0.32f),
            0.55f to color.copy(alpha = 0.12f),
            1f to Color.Transparent,
            center = c,
            radius = r,
        ),
        radius = r,
        center = c,
    )
}

/**
 * A setting's symbol: white, on its own coloured, gently lit tile (the same pair in every look). Small beside a row
 * (26 dp), large on the left of Settings (228 dp, with a glow).
 */
@Composable
fun GlyphTile(glyph: Glyph, modifier: Modifier, corner: Dp, iconSize: Dp) {
    val shape = RoundedCornerShape(corner)
    val big = iconSize > 40.dp
    val top = tint(glyph.top, 1f)
    val bottom = tint(glyph.bottom, 1f)
    Box(
        modifier
            .then(if (big) Modifier.tileGlow(bottom) else Modifier)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .drawBehind {
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f), 0.5f to Color.Transparent))
            }
            .border(
                if (big) 1.dp else 0.5.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f))),
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(glyphIcon(glyph.icon), Color.White, iconSize)
    }
}
