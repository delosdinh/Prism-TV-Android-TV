package com.prismtv.design.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook

/**
 * Text in Inter, at the size Settings › Appearance › Text size asks for ([scaled] = false for words that must keep
 * their size, such as the Text size page's own small and large A).
 */
@Composable
fun PText(
    text: String,
    size: TextUnit,
    weight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    shadow: Boolean = false,
    scaled: Boolean = true,
) {
    val k = if (scaled) LocalLook.current.textSize.scale else 1f
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = Inter,
            fontSize = size * k,
            fontWeight = weight,
            color = color,
            textAlign = align,
            letterSpacing = letterSpacing,
            lineHeight = if (lineHeight.isSpecified) lineHeight * k else lineHeight,
            shadow = if (shadow) Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1.5f), 10f) else null,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A symbol (Google's Material Icons, Round) in one colour. */
@Composable
fun PIcon(vector: ImageVector, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Image(
        imageVector = vector,
        contentDescription = null,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}
