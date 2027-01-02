package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.keyboard.Chip
import com.prismtv.core.keyboard.SideGrid
import com.prismtv.core.keyboard.SideKey
import com.prismtv.core.keyboard.SideKind
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.glassLook
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.Palettes
import com.prismtv.tv.keyboard.SideKeyboardModel
import com.prismtv.tv.search.SearchModel
import kotlinx.coroutines.delay

// The Kodi skin's Search with the side keyboard (tools/sidekb.py, the launcher's own measures; 1080p px / 2 = dp): a
// column 300 wide from x 52, six keys across (46 x 36, 50.8 apart, 41 from row to row), the text 44 high from y 48,
// the chips 28 high at y 103, the keys from y 142. The results to the right: cards 150 wide from x 385, three across
// (172 apart), 140 from row to row from y 51, their names under them.
private val X0 = 52.dp
private val GRID_W = 300.dp
private val KEY_W = 46.dp
private val KEY_H = 36.dp
private const val PITCH_X = 50.8f
private val PITCH_Y = 41.dp
private val FIELD_Y = 48.dp
private val FIELD_H = 44.dp
private val CHIPS_Y = 103.dp
private val CHIP_H = 28.dp
private val KEYS_Y = 142.dp
private val RESULTS_X = 385.dp
private val RESULTS_Y = 51.dp
private val RESULT_STEP_X = 172.dp
private val RESULT_STEP_Y = 140.dp

/** Apple's blue of the caret and the Search key (the launcher's), the microphone's red while it listens. */
private val BLUE = Color(0xFF0A84FF)
private val MIC_RED = Color(0xFFFF375F)

private val CUBIC_OUT = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/** The side keyboard's measures for its other page (the keyboard over a page, [SideKeyboardScreen]). */
internal object SideMeasures {
    val x0: Dp get() = X0
    val gridW: Dp get() = GRID_W
    val keyH: Dp get() = KEY_H
    val pitchY: Dp get() = PITCH_Y
    val chipH: Dp get() = CHIP_H
    val keysY: Dp get() = KEYS_Y
    val blue: Color get() = BLUE
}

private fun colX(col: Int): Dp = X0 + (PITCH_X * col).dp

@Composable
fun SideSearchScreen(model: SearchModel, home: Backdrop?) {
    val look = LocalLook.current
    // Keyboard colour: the whole search page takes the keyboard's look, its background and words too (the skin's
    // looks.keyboard_choice); dark ink on a dark page was unreadable
    val p = look.keyboard?.let { Palettes.of(it) } ?: LocalPalette.current
    val kb = model.side
    LaunchedEffect(kb.text) {
        delay(450)
        model.search(kb.text)
    }
    // Clear glass has no keyboard colour of its own: the keys take the System colour's (Trung, 13 Dec 2026: the
    // focused key was the Dark keyboard's grey on Balanced, "not following the theme colour"; the launcher's backdrop
    // shade made Balanced grey)
    val c = keyColours(look.keyboard?.let { look.keyboardGlass } ?: if (look.glassLook == GlassLook.CLEAR) look.appearance.glassLook() else look.glassLook)
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(250, easing = CUBIC_OUT)) }
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = (1f - slide.value) * (-40).dp.toPx() }) {
            Field(kb, p.text)
            Chips(kb, c, lit = !model.inResults && !model.recent.lit)
            Keys(kb, c, lit = !model.inResults && !model.recent.lit)
        }
        Results(model, p.text, p.textSecondary)
        // nothing typed: the recent searches down the right half where the results go (the Kodi skin's 0.99.140)
        if (kb.text.isEmpty() && model.results.isEmpty()) RecentSearchesList(model.recent, c, p.text, p.textSecondary, RESULTS_X - 14.dp, 48.dp, 22.dp)
    }
}

/**
 * At most [most] characters of [text] that keep the cursor ([back] characters from the end) in view, with up to [ahead]
 * of the characters after it, "…" where the text goes on when [dots]; and how many of those shown stand after the
 * cursor. With the cursor at the end: the end of the text, as before the cursor keys.
 */
internal fun cursorWindow(text: String, back: Int, most: Int, ahead: Int, dots: Boolean): Pair<String, Int> {
    if (text.length <= most) return text to back.coerceIn(0, text.length)
    val cut = text.length - back.coerceIn(0, text.length)
    val start = (cut + minOf(text.length - cut, ahead) - most).coerceIn(0, text.length - most)
    val end = start + most
    val more = dots && end < text.length
    val shown = (if (dots && start > 0) "…" else "") + text.substring(start, end) + (if (more) "…" else "")
    return shown to (end - cut + if (more) 1 else 0)
}

/** The text in large type: the magnifier, the end of a long search in view, a blinking blue caret where the cursor is. */
@Composable
private fun Field(kb: SideKeyboardModel, ink: Color) {
    val caret = rememberInfiniteTransition(label = "caret")
    val blink by caret.animateFloat(1f, 0f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "blink")
    val (shown, after) = cursorWindow(kb.text, kb.back, 18, 6, dots = false)
    Row(Modifier.offset(X0, FIELD_Y).width(GRID_W).height(FIELD_H), verticalAlignment = Alignment.CenterVertically) {
        PIcon(Icons.Rounded.Search, ink.copy(alpha = 0.85f), 28.dp)
        Box(Modifier.width(10.dp))
        if (kb.text.isEmpty()) {
            PText("Search", 21.sp, FontWeight.Normal, ink.copy(alpha = 0.4f), Modifier.weight(1f, fill = false))
        } else if (after < shown.length) {
            PText(shown.dropLast(after), 26.sp, FontWeight.SemiBold, ink, Modifier.weight(1f, fill = false), scaled = false, maxLines = 1, raw = true)
        }
        Box(
            Modifier.padding(start = 2.dp, end = if (after > 0) 2.dp else 0.dp).size(2.dp, 26.dp)
                .graphicsLayer { alpha = if (blink > 0.5f) 1f else 0f }
                .background(BLUE, RoundedCornerShape(1.dp)),
        )
        if (after > 0) PText(shown.takeLast(after), 26.sp, FontWeight.SemiBold, ink, scaled = false, maxLines = 1, raw = true)
    }
}

/**
 * The chips over the keys (Up from the switches reaches them): each as wide as its word, the row sliding to keep the
 * one in focus in sight; or what voice typing hears, or a short notice; or a held key's accents.
 */
@Composable
internal fun Chips(kb: SideKeyboardModel, c: KeyColours, lit: Boolean, x: Dp = X0, y: Dp = CHIPS_Y, width: Dp = GRID_W) {
    val accents = kb.accents
    if (accents != null) {
        AccentStrip(accents, kb.accentAt, c, x, y)
        return
    }
    val scroll = rememberScrollState()
    val slot = if (lit && kb.row == -1) kb.col else -1
    LaunchedEffect(slot, kb.chips) {
        scroll.animateScrollTo(
            when {
                slot <= 0 -> 0
                slot >= kb.chips.size - 1 -> scroll.maxValue
                else -> scroll.maxValue / 2
            },
            tween(160, easing = CUBIC_OUT),
        )
    }
    Box(Modifier.offset(x, y).width(width).height(CHIP_H)) {
        val notice = kb.notice
        when {
            kb.listening -> Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                PIcon(Icons.Rounded.Mic, MIC_RED, 18.dp)
                Box(Modifier.width(6.dp))
                PText(kb.partial.ifBlank { "Listening… speak into your remote" }, 14.sp, FontWeight.Medium, c.ink, maxLines = 1)
            }
            notice != null -> PText(notice, 13.sp, FontWeight.Medium, c.ink.copy(alpha = 0.8f), Modifier.align(Alignment.CenterStart))
            else -> Row(Modifier.fillMaxSize().horizontalScroll(scroll, enabled = false), verticalAlignment = Alignment.CenterVertically) {
                kb.chips.take(3).forEachIndexed { i, s ->
                    val focused = i == slot
                    val fix = s.kind == Chip.Kind.CORRECTION
                    val grow by animateFloatAsState(if (focused) 1.08f else 1f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "chip")
                    Box(
                        Modifier.padding(end = 8.dp).height(CHIP_H - 2.dp)
                            // three to a row: each its third of the row (was 130 dp, about 12 letters)
                            .then(if (focused) Modifier.widthIn(max = width) else Modifier.widthIn(max = maxOf(130.dp, (width - 24.dp) / 3)))
                            .graphicsLayer { scaleX = grow; scaleY = grow }
                            .background(if (focused) c.focus else if (fix) c.key else c.function.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(kb.shown(s), 14.sp, if (fix) FontWeight.SemiBold else FontWeight.Medium, if (focused) c.focusInk else c.ink, maxLines = 1, scaled = false)
                    }
                }
            }
        }
    }
}

/** A held key's variants where the chips are (the skin's place): each a key unit wide, the one in focus 1.12. */
@Composable
private fun AccentStrip(list: List<String>, at: Int, c: KeyColours, x: Dp = X0, y: Dp = CHIPS_Y) {
    val unit = 25.5.dp
    val pad = 6.dp
    val gap = 4.dp
    val appear = remember(list) { Animatable(0f) }
    LaunchedEffect(list) { appear.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = 520f)) }
    val w = unit * list.size + gap * (list.size - 1) + pad * 2
    val h = KEY_H + pad * 2
    Box(
        Modifier.offset(x, y + CHIP_H / 2 - h / 2).size(w, h).zIndex(2f)
            .graphicsLayer {
                val a = appear.value
                alpha = a.coerceIn(0f, 1f)
                scaleX = 0.88f + 0.12f * a
                scaleY = 0.88f + 0.12f * a
                shadowElevation = 18.dp.toPx()
                shape = RoundedCornerShape(14.dp)
                clip = true
            }
            .background(if (c.clear) Color(0xFF26262B).copy(alpha = 0.94f) else c.key, RoundedCornerShape(14.dp)),
    ) {
        list.forEachIndexed { i, v ->
            val focused = i == at
            val grow by animateFloatAsState(if (focused) 1.12f else 1f, spring(dampingRatio = 0.7f, stiffness = 520f), label = "accent")
            Box(
                Modifier.offset(pad + (unit + gap) * i, pad).size(unit, KEY_H)
                    .graphicsLayer { scaleX = grow; scaleY = grow }
                    .then(if (focused) Modifier.background(c.focus, RoundedCornerShape(10.dp)) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                PText(v, 21.sp, FontWeight.Normal, if (focused) c.focusInk else if (c.clear) Color.White else c.ink, align = TextAlign.Center, scaled = false, raw = true)
            }
        }
    }
}

/** The grid: letters with no key caps (Apple TV's); only the key in focus is a cap, and the lit layer's switch. */
@Composable
internal fun Keys(kb: SideKeyboardModel, c: KeyColours, lit: Boolean, top: Dp = KEYS_Y, done: ImageVector = Icons.Rounded.Search) {
    val dim = if (kb.listening) 0.45f else 1f
    Box(Modifier.offset(0.dp, top).graphicsLayer { alpha = dim }) {
        kb.rows.forEach { row ->
            row.forEachIndexed { i, k ->
                key(k.row, k.col) {
                    val focused = lit && kb.row == k.row && kb.col == i && kb.accents == null
                    val on = when (k.kind) {
                        SideKind.ABC -> kb.layer == SideGrid.LETTERS
                        SideKind.NUMBERS -> kb.layer != SideGrid.LETTERS
                        else -> false
                    }
                    SideCap(k, focused, on, kb, c, done)
                }
            }
        }
    }
}

@Composable
private fun SideCap(k: SideKey, focused: Boolean, on: Boolean, kb: SideKeyboardModel, c: KeyColours, done: ImageVector) {
    val grow by animateFloatAsState(if (focused) 1.14f else 1f, spring(dampingRatio = 0.85f, stiffness = 1100f), label = "sideKey")
    val shape = RoundedCornerShape(10.dp)
    val w = colX(k.col + k.span - 1) + KEY_W - colX(k.col)
    val mic = k.kind == SideKind.MIC && kb.listening
    val blue = k.kind == SideKind.SEARCH
    val fill = when {
        focused -> if (c.clear) c.focus else c.key
        mic -> MIC_RED
        blue -> BLUE
        on -> c.function
        else -> Color.Transparent
    }
    val ink = when {
        focused && !c.clear -> if (c.key.luminance() > 0.6f) Color(0xFF0B0C0F) else c.ink
        focused -> c.focusInk
        mic || blue -> Color.White
        else -> c.ink
    }
    Box(
        Modifier.offset(colX(k.col), PITCH_Y * k.row).size(w, KEY_H)
            .zIndex(if (focused || grow > 1.001f) 1f else 0f)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
                val lift = if (focused) ((grow - 1f) / 0.14f).coerceIn(0f, 1f) else 0f
                shadowElevation = (14f * lift).dp.toPx()
                this.shape = shape
                clip = true
            }
            .background(fill, shape),
        contentAlignment = Alignment.Center,
    ) {
        when (k.kind) {
            SideKind.CHAR -> PText(if (kb.shift || kb.capsLock) k.label.uppercase() else k.label, 21.sp, FontWeight.Normal, ink, scaled = false)
            // abc shows the case it types: abc, ABC, or a bold ABC for caps lock (the launcher's)
            SideKind.ABC -> PText(
                if (kb.layer == SideGrid.LETTERS && (kb.shift || kb.capsLock)) "ABC" else "abc", 16.sp,
                if (kb.capsLock) FontWeight.Bold else FontWeight.Medium, ink, scaled = false,
            )
            SideKind.NUMBERS -> PText(k.label, 16.sp, FontWeight.Medium, ink, scaled = false, raw = true)
            // the cursor keys (the Kodi skin's ‹ and ›, in the letters' size)
            SideKind.LEFT, SideKind.RIGHT -> PText(k.label, 24.sp, FontWeight.Normal, ink, scaled = false, raw = true)
            SideKind.MIC -> PIcon(Icons.Rounded.Mic, ink, 22.dp)
            SideKind.SEARCH -> PIcon(done, ink, if (done == Icons.Rounded.Search) 20.dp else 23.dp)
            SideKind.SPACE -> PText("space", 13.sp, FontWeight.Medium, ink.copy(alpha = 0.75f), scaled = false)
            SideKind.DELETE -> PIcon(Icons.AutoMirrored.Rounded.Backspace, ink, 21.dp)
            SideKind.CLEAR -> PText("clear", 13.sp, FontWeight.Medium, ink, scaled = false)
        }
    }
}

/** What was found, three across to the right of the keys, with the skin's "Top Results" over them; or why there is nothing. */
@Composable
private fun Results(model: SearchModel, ink: Color, soft: Color) {
    val text = model.side.text
    val results = model.results
    when {
        results.isNotEmpty() -> {
            PText("Top Results", 13.5.sp, FontWeight.Medium, soft, Modifier.offset(RESULTS_X, 22.dp).width(450.dp))
            val scroll by animateDpAsState(-(RESULT_STEP_Y * model.first), tween(220, easing = CUBIC_OUT), label = "resultsScroll")
            Box(Modifier.offset { IntOffset(RESULTS_X.roundToPx(), (RESULTS_Y + scroll).roundToPx()) }) {
                val from = ((model.first - 1) * 3).coerceAtLeast(0)
                val to = minOf(results.size - 1, (model.first + 4) * 3 - 1)
                // the focused result's glow under the grid (the skin's page_glow)
                val size = cardSize(Shape.LANDSCAPE)
                for (i in from..to) key("glow", i) {
                    CardGlowUnder(results[i], Shape.LANDSCAPE, model.inResults && i == model.at, size, Modifier.offset(RESULT_STEP_X * (i % 3), RESULT_STEP_Y * (i / 3)))
                }
                for (i in from..to) key(i) {
                    val t = results[i]
                    val focused = model.inResults && i == model.at
                    val x = RESULT_STEP_X * (i % 3)
                    val y = RESULT_STEP_Y * (i / 3)
                    Card(t, Shape.LANDSCAPE, 0, focused, model.inResults, Modifier.offset(x, y), caption = false)
                    val drop by animateDpAsState(if (focused) 5.dp else 0.dp, tween(200), label = "resultName")
                    PText(t.title, 12.sp, FontWeight.Medium, ink.copy(alpha = if (focused) 1f else 0.85f), Modifier.offset { IntOffset(x.roundToPx(), (y + 91.dp + drop).roundToPx()) }.width(150.dp), raw = !t.ownName)
                    val kind = if (t.kind == Kind.TV) "TV Show" else "Movie"
                    PText(listOfNotNull(t.year?.toString(), kind).joinToString("  ·  "), 9.sp, FontWeight.SemiBold, soft, Modifier.offset { IntOffset(x.roundToPx(), (y + 107.dp + drop).roundToPx()) }.width(150.dp))
                }
            }
        }
        text.isNotBlank() && model.trouble == TmdbTrouble.NO_KEY ->
            PText("Add your own TMDb key in Settings › Accounts to search.", 15.sp, FontWeight.Medium, ink, Modifier.offset(RESULTS_X, RESULTS_Y).width(500.dp), maxLines = 2)
        text.isNotBlank() && model.searched == text ->
            PText("No results", 15.sp, FontWeight.Medium, ink, Modifier.offset(RESULTS_X, RESULTS_Y).width(500.dp), maxLines = 2)
    }
}
