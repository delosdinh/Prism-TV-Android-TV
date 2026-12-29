package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicVideos
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.PlayerGlyphs
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.music.MusicVideoModel
import com.prismtv.tv.pictures.rememberPicture

private val CubicOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val CubicIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
private val PanelShape = RoundedCornerShape(32.dp)
private val RowShape = RoundedCornerShape(14.dp)
private val PIC = RoundedCornerShape(4.dp)
private val INK = Color(0xFF1C1C1E)

// the side bar's (prismtv-seasons.xml) measures: its episodes' column, rows 354 x 60 dp 67 dp apart from 81 dp, 397
// dp tall, a 16:9 picture at each row's left; the panel one column wide at the screen's right, 16 dp in
private const val PANEL_W_DP = 378
private val PANEL_W = PANEL_W_DP.dp
private val PANEL_H = 492.dp
private val PANEL_X = (960 - 16 - PANEL_W_DP).dp
private val LIST_X = 8.dp
private val LIST_W = 362.dp
private val LIST_H = 397.dp
private val STEP = 67.dp
private val ROW_W = 354.dp

/** Beside the panel, YouTube's player in a window of its own (16:9, the rest of the screen's width, centred). */
val YOUTUBE_WINDOW_X = 16.dp
val YOUTUBE_WINDOW_W = (960 - 16 - 16 - 16 - PANEL_W_DP).dp
val YOUTUBE_WINDOW_H = YOUTUBE_WINDOW_W * 9f / 16f
val YOUTUBE_WINDOW_Y = (540.dp - YOUTUBE_WINDOW_H) / 2

/**
 * Up Next of music videos (Trung, 28 Dec 2026: "remember the chapters and episode button, that could be the upcoming
 * playlist of music videos?"): the player's side bar, one column wide, at the screen's right: "Up Next", the video
 * playing, then the videos to come, each with its picture, its title and its artist; YouTube's picks once a row's
 * own run out. Over Prism TV's player (a Jellyfin or Emby video) it slides in over the dimmed video, as the side bar;
 * beside YouTube's player ([beside]) the player has stepped aside into a window at the left, as nothing may be drawn
 * over it.
 */
@Composable
fun MusicVideoListView(m: MusicVideoModel, beside: Boolean = false) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        if (!beside) {
            AnimatedVisibility(m.listOpen, enter = fadeIn(tween(260, easing = CubicOut)), exit = fadeOut(tween(180, easing = CubicIn))) {
                Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = p.dim)) }
            }
        }
        AnimatedVisibility(
            m.listOpen,
            enter = slideInHorizontally(tween(260, easing = CubicOut)) { (48 * it / PANEL_W_DP.toFloat()).toInt().coerceAtLeast(1) } + fadeIn(tween(173, easing = CubicOut)),
            exit = slideOutHorizontally(tween(180, easing = CubicIn)) { (48 * it / PANEL_W_DP.toFloat()).toInt().coerceAtLeast(1) } + fadeOut(tween(180, easing = CubicIn)),
            modifier = Modifier.offset(PANEL_X, 24.dp),
        ) {
            Panel(m)
        }
    }
}

@Composable
private fun Panel(m: MusicVideoModel) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(PANEL_W, PANEL_H)
            .glass(PanelShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
            .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)), PanelShape, alpha = FILM_FILL),
    ) {
        val cc = m.subtitlesShown
        Line("Up Next", 24.dp, 30.dp, if (cc) 160.dp else 330.dp, 15.5.sp, p.text, weight = FontWeight.SemiBold)
        val now = m.now
        Line(now?.let { "Playing: " + words(it) }.orEmpty(), 24.dp, 51.dp, 330.dp, 12.sp, p.textSecondary)
        if (cc) SubtitlesButton(m.subtitlesWords, m.onSubtitles)
        Line("MUSIC VIDEOS", 30.dp, 69.5.dp, 320.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
        val list = m.upNext
        if (list.isEmpty()) {
            Box(Modifier.offset(LIST_X, 81.dp).size(LIST_W, STEP), contentAlignment = Alignment.Center) {
                PText(m.listWords, 13.5.sp, FontWeight.Medium, p.textSecondary, align = TextAlign.Center)
            }
            return@Box
        }
        Rows(list.size, m.listAt, Modifier.offset(LIST_X, 81.dp).size(LIST_W, LIST_H)) { i ->
            VideoRow(list[i], first = i == 0, focused = i == m.listAt)
        }
        if (m.finding) Line("Finding more…", 24.dp, 478.dp, 330.dp, 11.sp, p.textSecondary)
    }
}

/**
 * YouTube's subtitles, at the panel's top right (Trung, 29 Dec 2026: "I can't seem to navigate to the cc and other
 * options here"): the player's own CC button can't be reached with a remote and nothing may be drawn over it, so the
 * panel beside it has one. Up from the first video; OK turns them on, through each track, and off. A pill as the side
 * bar's rows: the bright surface in focus.
 */
@Composable
private fun SubtitlesButton(words: String, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.05f else 1f, tween(180, easing = CubicOut), label = "subtitlesButton")
    val ink = if (focused) INK else p.text
    Box(
        Modifier.offset(PANEL_W - 16.dp - SUB_W, 16.dp).size(SUB_W, 28.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                RoundedCornerShape(50),
            ),
    ) {
        PIcon(PlayerGlyphs.Subtitles, ink, 15.dp, Modifier.offset(10.dp, 6.5.dp))
        Box(Modifier.offset(31.dp, 0.dp).size(SUB_W - 40.dp, 28.dp), contentAlignment = Alignment.CenterStart) {
            PText(words, 11.5.sp, FontWeight.Medium, ink, if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier, maxLines = 1)
        }
    }
}

private val SUB_W = 176.dp

private fun words(v: MusicItem): String = if (v.artist.isEmpty()) v.title else "${v.title} · ${v.artist}"

/** The rows [STEP] apart, scrolled (200 ms) so the one at [at] stays in view with one after it (the side bar's). */
@Composable
private fun Rows(n: Int, at: Int, modifier: Modifier, row: @Composable (Int) -> Unit) {
    val shown = (LIST_H / STEP).toInt()
    val first = (at - shown + 2).coerceAtLeast(0).coerceAtMost((n - shown).coerceAtLeast(0))
    val scroll by animateDpAsState(-(STEP * first), tween(200, easing = CubicOut), label = "videoListScroll")
    Box(
        modifier.drawWithContent {
            clipRect(left = -size.width, top = 0f, right = size.width * 2, bottom = size.height) { this@drawWithContent.drawContent() }
        },
    ) {
        for (i in (first - 1).coerceAtLeast(0)..minOf(n - 1, first + shown)) key(i) {
            Box(Modifier.offset { IntOffset(0, (STEP * i + scroll).roundToPx()) }) { row(i) }
        }
    }
}

/**
 * A video's row, the side bar's episode row: its picture (16:9) at the left, beside it its artist over its title (which
 * scrolls while in focus), under that "Up next" for the first and where it comes from, and how long it is when known.
 */
@Composable
private fun VideoRow(v: MusicItem, first: Boolean, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "videoRow")
    val second = if (focused) Color(0xFF6E6E73) else p.textSecondary
    val picture = rememberPicture(v.art.ifEmpty { null }, 300)
    Box(Modifier.size(LIST_W, STEP).graphicsLayer { scaleX = grow; scaleY = grow }) {
        Box(
            Modifier.offset(4.dp, 2.5.dp).size(ROW_W, 60.dp).background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                RowShape,
            ),
        )
        Box(Modifier.offset(8.dp, 6.5.dp).size(92.5.dp, 52.dp).clip(PIC).background(Color(0x1F808080))) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
        }
        Line(v.artist, 110.5.dp, 17.5.dp, 235.dp, 12.sp, second)
        Line(v.title, 110.5.dp, 32.5.dp, 235.dp, 14.5.sp, if (focused) INK else p.text, scroll = focused, weight = FontWeight.Normal)
        val from = if (v.src == MusicVideos.YOUTUBE) "YouTube" else v.src.replaceFirstChar { it.uppercase() }
        val length = if (v.duration > 0) " · %d:%02d".format(v.duration / 60, v.duration % 60) else ""
        Line((if (first) "Up next · " else "") + from + length, 110.5.dp, 47.5.dp, 235.dp, 12.sp, second)
    }
}

/** A line of words centred on [middle], [x] in, [width] wide; scrolling sideways while [scroll] (the side bar's). */
@Composable
private fun Line(
    text: String, x: Dp, middle: Dp, width: Dp, size: TextUnit, colour: Color, scroll: Boolean = false,
    weight: FontWeight = FontWeight.Medium, spacing: TextUnit = TextUnit.Unspecified,
) {
    if (text.isEmpty()) return
    val tall = 24.dp
    Box(Modifier.offset(x, middle - tall / 2).size(width, tall), contentAlignment = Alignment.CenterStart) {
        PText(
            text, size, weight, colour, if (scroll) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier, maxLines = 1,
            letterSpacing = spacing,
        )
    }
}
