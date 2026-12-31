package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.glassLook
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.Palettes
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.PreviewCard
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

// The Kodi skin's keyboard with ABC (tools/sidekb.py kodi_side, the include PTKbSide; 1080p px / 2 = dp), its keys
// where the app's Search has them: what the text is for over the keys (the skin's heading, 65 high, wrapping, in its
// medium type), the keys down the left, and the right half of the screen for the text itself, large and wrapping onto
// as many lines as it needs (x 400, 508 wide, from y 71), with the blue caret where it ends, and the word chips under
// it level with the keys' last row. The Settings background behind it all, as Search's.
private val HEAD_Y = 27.dp
private val HEAD_H = 65.dp
private val TEXT_X = 400.dp
private val TEXT_Y = 71.dp
private val TEXT_W = 508.dp

// A search's results beside the keys (Music's, Live TV's): a row of square cards 100 wide, 127 apart (four in the
// text's width), from y 166 under "Top Results" at 142; the text keeps to two lines over them.
private val PREVIEW_HEAD_Y = 142.dp
private val PREVIEW_Y = 166.dp
private val PREVIEW_SIZE = 100.dp
private val PREVIEW_STEP = 127.dp
private const val PREVIEW_ZOOM = 1.12f

/** Room left of the results row for the first card's grow and glow; the keys end 48 dp left of the row. */
private val PREVIEW_ROOM = 26.dp
private const val PREVIEW_REST_MS = 450L
private const val TWO_LINES = 48

/**
 * Every ask for text on the side keyboard (Settings › Keyboard: ABC; Trung, 15 Dec 2026: "I also prefer the side
 * keyboard for music search ... Also sever and other pages"). A password shows as dots.
 */
@Composable
fun SideKeyboardScreen(kb: KeyboardModel, home: Backdrop?) {
    val ask = kb.ask ?: return
    val side = kb.side
    val look = LocalLook.current
    val p = look.keyboard?.let { Palettes.of(it) } ?: LocalPalette.current
    val c = keyColours(look.keyboard?.let { look.keyboardGlass } ?: if (look.glassLook == GlassLook.CLEAR) look.appearance.glassLook() else look.glassLook)
    val m = SideMeasures
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(250, easing = androidx.compose.animation.core.CubicBezierEasing(0.33f, 1f, 0.68f, 1f))) }
    // a search's results as typed (as Search's), asked a moment after the typing rests
    val previewing = ask.preview != null
    if (previewing) LaunchedEffect(ask, side.text) {
        delay(PREVIEW_REST_MS)
        kb.lookAhead(side.text)
    }
    val cards = kb.previewCards.takeIf { previewing && side.text.isNotBlank() && kb.previewFor.isNotEmpty() }.orEmpty()
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = (1f - slide.value) * (-40).dp.toPx() }) {
            Box(Modifier.offset(m.x0 + 2.dp, HEAD_Y).size(m.gridW, HEAD_H), contentAlignment = Alignment.CenterStart) {
                PText(ask.title, 15.5.sp, FontWeight.SemiBold, p.text, maxLines = 3)
            }
            val typed = if (ask.secret) "•".repeat(side.text.length) else side.text
            // with results to show, the text keeps to two lines over them (its end, or the cursor, in view)
            val (shown, after) = if (cards.isNotEmpty()) cursorWindow(typed, side.back, TWO_LINES, 12, dots = true) else typed to side.back
            TypedText(shown, after, ask.hint, p.text)
            if (cards.isNotEmpty()) Preview(kb, cards, p.text, p.textSecondary)
            else if (previewing && kb.previewFor.isNotEmpty() && kb.previewFor == side.text.trim()) {
                PText("No results", 15.sp, FontWeight.Medium, p.text.copy(alpha = 0.8f), Modifier.offset(TEXT_X + 12.dp, PREVIEW_Y))
            } else if (side.text.isEmpty()) {
                // nothing typed: the search's recent searches where its results go (the Kodi skin's 0.99.140)
                RecentSearchesList(kb.recent, c, p.text, p.textSecondary, TEXT_X + 2.dp - 12.dp, PREVIEW_Y - 6.dp, PREVIEW_HEAD_Y)
            }
            val lastRow = m.keysY + m.pitchY * 5
            val keysLit = !kb.inPreview && !kb.recent.lit
            Chips(side, c, lit = keysLit, x = TEXT_X, y = lastRow + (m.keyH - m.chipH) / 2, width = TEXT_W)
            Keys(side, c, lit = keysLit, done = if (ask.words == com.prismtv.tv.keyboard.Words.SEARCH) Icons.Rounded.Search else Icons.Rounded.Check)
        }
    }
}

/**
 * A search's results beside the keys: "Top Results" and a row of square cards, four in view, sliding with the focus.
 * The cards before the first one in view fade as they slide away and are cut [PREVIEW_ROOM] left of the row, so none
 * stays under the keys (Trung's photo of 28 Dec 2026: a result sat behind the letters once the row had moved on).
 */
@Composable
private fun Preview(kb: KeyboardModel, cards: List<PreviewCard>, ink: Color, soft: Color) {
    PText("Top Results", 13.5.sp, FontWeight.Medium, soft, Modifier.offset(TEXT_X + 2.dp, PREVIEW_HEAD_Y).width(TEXT_W))
    val slide by animateDpAsState(-(PREVIEW_STEP * kb.previewFirst), tween(220, easing = androidx.compose.animation.core.CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "previewSlide")
    Box(
        Modifier.fillMaxSize().drawWithContent {
            clipRect(left = (TEXT_X - PREVIEW_ROOM).toPx(), top = 0f, right = size.width, bottom = size.height) { this@drawWithContent.drawContent() }
        },
    ) {
        Box(Modifier.offset { IntOffset((TEXT_X + slide).roundToPx(), PREVIEW_Y.roundToPx()) }) {
            val from = (kb.previewFirst - 1).coerceAtLeast(0)
            val to = minOf(cards.size - 1, kb.previewFirst + KeyboardModel.PREVIEW_IN_VIEW)
            // the focused result's glow first, under the row (as Home's); not a channel's logo, kept whole on its tile
            for (i in from..to) key("glow", i, cards[i].title) {
                val c = cards[i]
                val kept by animateFloatAsState(if (i < kb.previewFirst) 0f else 1f, tween(160), label = "previewGlowKept")
                if (!c.fit) GlowUnder(
                    c.picture, previewGlow(c), 300, kb.inPreview && i == kb.previewAt, PREVIEW_SIZE, PREVIEW_SIZE, PREVIEW_ZOOM,
                    Modifier.offset(PREVIEW_STEP * i, 0.dp).graphicsLayer { alpha = kept },
                )
            }
            for (i in from..to) key(i, cards[i].title) {
                val kept by animateFloatAsState(if (i < kb.previewFirst) 0f else 1f, tween(160), label = "previewKept")
                PreviewTile(cards[i], kb.inPreview && i == kb.previewAt, ink, Modifier.offset(PREVIEW_STEP * i, 0.dp).graphicsLayer { alpha = kept })
            }
        }
    }
}

/** A result's glow: square, or round for a person. */
private fun previewGlow(card: PreviewCard) =
    glowKind(PREVIEW_SIZE, PREVIEW_SIZE, if (card.round) PREVIEW_SIZE / 2 else PREVIEW_SIZE * 0.045f, PREVIEW_ZOOM)

/** A result: its square picture (round for a person, a channel's logo kept whole), the name and a line under it; focused, it grows with Home's shadow, sheen and white ring. */
@Composable
private fun PreviewTile(card: PreviewCard, focused: Boolean, ink: Color, modifier: Modifier) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) PREVIEW_ZOOM else 1f, growSpec(focused, sway), label = "previewGrow")
    val lift = ((grow - 1f) / (PREVIEW_ZOOM - 1f)).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    val size = PREVIEW_SIZE
    val shape: Shape = if (card.round) CircleShape else RoundedCornerShape(size * 0.045f)
    val picture = rememberPicture(card.picture.takeIf { it.isNotEmpty() }, 300)
    val shade = if (card.fit) 1f else glowShade(focused, card.picture, previewGlow(card))
    Box(modifier.width(size).then(spotOf(focused, size))) {
        Box(
            Modifier
                .size(size)
                .wobble(w)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (3f + 22f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    // the launcher's lift: the focused card rises a little as it grows
                    translationY = -3.dp.toPx() * lift
                    this.shape = shape
                    clip = false
                }
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), shape) else Modifier)
                .clip(shape)
                .background(Color(0xFF262A35))
                .drawWithContent {
                    drawContent()
                    if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                },
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) {
                if (card.fit) {
                    // a logo whole, in the middle, with a little room round it
                    val room = this.size.width * 0.12f
                    val k = minOf((this.size.width - 2 * room) / picture.width, (this.size.height - 2 * room) / picture.height)
                    val pw = picture.width * k
                    val ph = picture.height * k
                    drawPicture(picture, Rect(Offset((this.size.width - pw) / 2f, (this.size.height - ph) / 2f), Size(pw, ph)))
                } else {
                    drawCover(picture, this.size)
                }
            } else {
                PText(card.title.take(2).uppercase(), 22.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.5f))
            }
        }
        val ride = size * (grow - 1f) / 2f
        PText(card.title, 11.5.sp, FontWeight.Medium, ink.copy(alpha = if (focused) 1f else 0.9f), Modifier.offset(y = size + 8.dp + ride).width(size), raw = true)
        if (card.line.isNotEmpty()) {
            PText(card.line, 11.sp, FontWeight.Normal, ink.copy(alpha = if (focused) 0.7f else 0.55f), Modifier.offset(y = size + 26.dp + ride).width(size))
        }
    }
}

/**
 * The text, large, wrapping, the blue caret (blinking, as the skin's) where the cursor is: [after] characters from the
 * end; "Type here" (or the ask's hint) when empty.
 */
@Composable
private fun TypedText(text: String, after: Int, hint: String, ink: Color) {
    val caret = rememberInfiniteTransition(label = "caret")
    val blink by caret.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "blink")
    val k = LocalLook.current.textSize.scale
    val blue = SideMeasures.blue
    val bottom = SideMeasures.keysY + SideMeasures.pitchY * 5 - 8.dp
    Box(Modifier.offset(TEXT_X, TEXT_Y).width(TEXT_W).height(bottom - TEXT_Y)) {
        if (text.isEmpty()) {
            Box(Modifier.offset(x = 12.dp).height(34.dp), contentAlignment = Alignment.CenterStart) {
                // (Kodi 0.99.153) 65 % in Light, 60 % in the others (it was 40 %: 2.2 : 1 on his box in Light), still
                // lighter than typed words
                val soft = if (LocalPalette.current.appearance == com.prismtv.core.looks.Appearance.LIGHT) 0.65f else 0.6f
                PText(hint.ifBlank { "Type here" }, 21.sp, FontWeight.Normal, ink.copy(alpha = soft), maxLines = 2)
            }
        }
        BasicText(
            buildAnnotatedString {
                append(text.dropLast(after))
                withStyle(SpanStyle(color = blue.copy(alpha = if (blink > 0.5f) 1f else 0f), fontWeight = FontWeight.Normal)) { append("|") }
                append(text.takeLast(after))
            },
            style = TextStyle(fontFamily = Inter, fontSize = 26.sp * k, fontWeight = FontWeight.SemiBold, color = ink, lineHeight = 34.sp * k),
        )
    }
}
