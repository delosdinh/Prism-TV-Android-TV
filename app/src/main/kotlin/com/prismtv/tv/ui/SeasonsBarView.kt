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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.title.SeasonsBar
import kotlinx.coroutines.delay

private val CubicOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val CubicIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
private val BarShape = RoundedCornerShape(28.dp)
private val BarRow = RoundedCornerShape(14.dp)
private val INK = Color(0xFF1C1C1E)

// prismtv-seasons.xml (gen_dialogs.seasons_bar, 0.99.117), 1080p px / 2: the panel 592 x 492 dp at 344, 24; the
// seasons column 268 dp wide in rows 49 dp apart, the episodes column 282 dp wide in rows 55 dp apart, both from 81 dp
private val SEASON_STEP = 49.dp
private val EPISODE_STEP = 55.dp
private val LIST_H = 397.dp

/**
 * The seasons side bar (the add-on's prismtv-seasons.xml): the screen dims, the panel slides in 48 dp from the right
 * (260 ms) in the pop-ups' glass; the show's name and its count of seasons and episodes, then SEASONS and the focused
 * season's episodes side by side. The row in focus is the focus colour and a little larger; while the episodes have
 * the focus, their season stays bright at 70 % with dark words (0.99.117, his "Focus season should be bolder").
 */
@Composable
fun SeasonsBarView(bar: SeasonsBar) {
    val p = LocalPalette.current
    // the episodes of the season the focus rests on, fetched after a moment (not every season passed)
    LaunchedEffect(bar.open, bar.wanted) {
        val n = bar.wanted ?: return@LaunchedEffect
        if (!bar.open) return@LaunchedEffect
        if (bar.shown != null) delay(SeasonsBar.WAIT)
        bar.load(n)
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(bar.open, enter = fadeIn(tween(260, easing = CubicOut)), exit = fadeOut(tween(180, easing = CubicIn))) {
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = p.dim)) }
        }
        AnimatedVisibility(
            bar.open,
            enter = slideInHorizontally(tween(260, easing = CubicOut)) { (48 * it / 592f).toInt().coerceAtLeast(1) } + fadeIn(tween(173, easing = CubicOut)),
            exit = slideOutHorizontally(tween(180, easing = CubicIn)) { (48 * it / 592f).toInt().coerceAtLeast(1) } + fadeOut(tween(180, easing = CubicIn)),
            modifier = Modifier.offset(344.dp, 24.dp),
        ) {
            Panel(bar)
        }
    }
}

@Composable
private fun Panel(bar: SeasonsBar) {
    val p = LocalPalette.current
    val show = bar.show ?: return
    Box(
        Modifier
            .size(592.dp, 492.dp)
            .glass(BarShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
            .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)), BarShape, alpha = p.panelAlpha.coerceAtLeast(0.86f)),
    ) {
        PText(show.title, 15.5.sp, FontWeight.SemiBold, p.text, Modifier.offset(24.dp, 12.dp).width(544.dp), maxLines = 1)
        PText(bar.sub, 12.sp, FontWeight.Medium, p.textSecondary, Modifier.offset(24.dp, 38.dp).width(544.dp), maxLines = 1)
        PText("SEASONS", 10.5.sp, FontWeight.SemiBold, p.textSecondary, Modifier.offset(30.dp, 63.dp).width(260.dp), letterSpacing = 0.6.sp)
        PText(bar.episodesTitle, 10.5.sp, FontWeight.SemiBold, p.textSecondary, Modifier.offset(308.dp, 63.dp).width(274.dp), maxLines = 1, letterSpacing = 0.6.sp)
        // the seasons
        Column(bar.seasons.size, bar.seasonAt, SEASON_STEP, Modifier.offset(16.dp, 81.dp).size(268.dp, LIST_H)) { i ->
            val s = bar.seasons[i]
            val chosen = i == bar.seasonAt
            SeasonRow(bar.seasonName(s), bar.seasonLine(s), focused = chosen && !bar.onEpisodes, marked = chosen && bar.onEpisodes)
        }
        // the episodes of the season shown
        if (bar.episodes.isNotEmpty()) {
            Column(bar.episodes.size, bar.episodeAt, EPISODE_STEP, Modifier.offset(294.dp, 81.dp).size(282.dp, LIST_H)) { i ->
                val e = bar.episodes[i]
                EpisodeRow(bar.episodeName(e), bar.episodeLine(e), focused = bar.onEpisodes && i == bar.episodeAt, playing = bar.isPlaying(e), watched = bar.isWatched(e))
            }
        } else if (bar.note.isNotEmpty()) {
            Box(Modifier.offset(294.dp, 81.dp).size(282.dp, EPISODE_STEP), contentAlignment = androidx.compose.ui.Alignment.Center) {
                PText(bar.note, 13.5.sp, FontWeight.Medium, p.textSecondary, align = TextAlign.Center)
            }
        }
    }
}

/** A column of rows [step] apart, scrolled (200 ms, cubic out) so the row at [at] stays in view with one after it. */
@Composable
private fun Column(n: Int, at: Int, step: Dp, modifier: Modifier, row: @Composable (Int) -> Unit) {
    val shown = (LIST_H / step).toInt()
    val first = (at - shown + 2).coerceAtLeast(0).coerceAtMost((n - shown).coerceAtLeast(0))
    val scroll by animateDpAsState(-(step * first), tween(200, easing = CubicOut), label = "barScroll")
    Box(modifier.clipToBounds()) {
        for (i in (first - 1).coerceAtLeast(0)..minOf(n - 1, first + shown)) key(i) {
            Box(Modifier.offset(y = step * i + scroll)) { row(i) }
        }
    }
}

/** A season's row: Season 2, and under it its own name and how many episodes. */
@Composable
private fun SeasonRow(name: String, line: String, focused: Boolean, marked: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barSeason")
    val bright = focused || marked
    Box(
        Modifier.offset(y = 2.dp).size(268.dp, SEASON_STEP - 4.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(
                when {
                    focused -> Modifier.background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), BarRow)
                    marked -> Modifier.background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), BarRow, alpha = 0.7f)
                    else -> Modifier
                },
            ),
    ) {
        PText(name, 14.5.sp, FontWeight.Medium, if (bright) INK else p.text, Modifier.offset(14.dp, 5.dp).width(232.dp), maxLines = 1)
        PText(line, 12.sp, FontWeight.Medium, if (focused) Color(0xFF6E6E73) else if (marked) Color(0xFF48484A) else p.textSecondary, Modifier.offset(14.dp, 24.dp).width(232.dp), maxLines = 1)
    }
}

/** An episode's row: E3 · its title, and under it Playing now (green) or Up next, its length, when it aired; ticked once watched. */
@Composable
private fun EpisodeRow(name: String, line: String, focused: Boolean, playing: Boolean, watched: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barEpisode")
    val green = if (focused || p.appearance == com.prismtv.core.looks.Appearance.LIGHT) Color(0xFF248A3D) else Color(0xFF30D158)
    Box(
        Modifier.offset(y = 2.dp).size(282.dp, EPISODE_STEP - 4.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                BarRow,
            ),
    ) {
        PText(name, 14.5.sp, FontWeight.Medium, if (focused) INK else p.text, Modifier.offset(14.dp, 7.dp).width(222.dp), maxLines = 1)
        PText(
            line, 12.sp, FontWeight.Medium, if (playing) green else if (focused) Color(0xFF6E6E73) else p.textSecondary,
            Modifier.offset(14.dp, 27.dp).width(222.dp), maxLines = 1,
        )
        if (watched) PIcon(Icons.Rounded.Check, if (focused) INK else p.textSecondary, 18.dp, Modifier.offset(246.dp, 16.dp).height(18.dp))
    }
}
