package com.prismtv.design.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import com.prismtv.core.words.WordLanguage
import com.prismtv.core.words.Words
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalWords

/**
 * Text in Inter, at the size Settings › Appearance › Text size asks for ([scaled] = false for words that must keep
 * their size, such as the Text size page's own small and large A), in the language chosen there: Prism TV's own words
 * are changed here, as they are drawn. [raw]: words that are not Prism TV's own (a title, a name, a story), drawn as
 * they are: a film called Home is not the page Home. [sense]: which meaning of an English word with two (Words.of).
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
    raw: Boolean = false,
    sense: String? = null,
) {
    val k = if (scaled) LocalLook.current.textSize.scale else 1f
    BasicText(
        text = if (raw) text else ownWords(text, sense),
        modifier = modifier,
        style = TextStyle(
            fontFamily = Inter,
            fontSize = size * k,
            fontWeight = weight,
            color = color,
            textAlign = align,
            letterSpacing = letterSpacing,
            lineHeight = if (lineHeight.isSpecified) lineHeight * k else lineHeight,
            // the box's own font draws Chinese, Japanese and Korean, and needs to know which: they share signs
            localeList = LocalWords.current.language.takeIf { it in SHARED_SIGNS }?.let { LocaleList(Locale(it.code)) },
            shadow = if (shadow) Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1.5f), 10f) else null,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

private val SHARED_SIGNS = setOf(WordLanguage.CHINESE, WordLanguage.JAPANESE, WordLanguage.KOREAN)

/** [text], one of Prism TV's own lines, in the language chosen (for what is not drawn by [PText]). */
@Composable
fun ownWords(text: String, sense: String? = null): String {
    val words = LocalWords.current
    return if (words === Words.NONE) text else remember(text, sense, words) { words.of(text, sense) }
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
