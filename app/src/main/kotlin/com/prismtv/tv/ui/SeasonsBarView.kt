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
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.title.SeasonsBar
import kotlinx.coroutines.delay

private val CubicOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val CubicIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
// the pop-up panel's corners (design.part_panel: 64 px), as the side bar's mask in Kodi (popglass.bar_pictures)
private val BarShape = RoundedCornerShape(32.dp)
private val BarRow = RoundedCornerShape(14.dp)
private val INK = Color(0xFF1C1C1E)

// prismtv-seasons.xml (gen_dialogs.seasons_bar, 0.99.118), 1080p px / 2: the panel 592 x 492 dp at 344, 24; both
// lists from 81 dp, 397 dp tall. The seasons' column 188 dp wide at 16 dp, its pills 180 dp wide and 42 dp high (two
// lines) or 56 (three: a season of the show has a name of its own), 49 or 63 dp apart; the episodes' column 362 dp wide
// at 214 dp, rows 354 x 60 dp, 67 dp apart, each with its picture (92.5 x 52 dp, 4 dp corners) at its left. A row lies
// 4 dp in and 2.5 dp down in its place (design.ROW_PAD: room for the focused shadow).
private val SEASON_STEP = 49.dp
private val SEASON_STEP3 = 63.dp
private val EPISODE_STEP = 67.dp
private val LIST_H = 397.dp
private val SEASONS_X = 16.dp
private val SEASONS_W = 188.dp
private val EPISODES_X = 214.dp
private val EPISODES_W = 362.dp
private val PILL_W = 180.dp
private val ROW_W = 354.dp
private val ROW_IN = 4.dp
private val ROW_DOWN = 2.5.dp
private val PIC = RoundedCornerShape(4.dp)

/**
 * The seasons side bar (the add-on's prismtv-seasons.xml): the screen dims, the panel slides in 48 dp from the right
 * (260 ms); the show's name and its count of seasons and episodes, then SEASONS and the focused season's episodes side
 * by side. The row in focus is the focus colour and a little larger; while the episodes have the focus, their season
 * stays bright at 70 % with dark words (0.99.117, his "Focus season should be bolder").
 *
 * [onPage]: over a show's page the panel is frosted glass that sees the page under it blurred, words and all, as the
 * long-press menu does (0.99.119, his "With the information page version, possible to follow the context menu blurring of what's
 * behind it?"); over the video (the player's Episodes button) it is the flat panel, as Kodi has it, filled [fill] (Kodi's
 * film fill: 95 %, 98 % over HDR and Dolby Vision video).
 */
@Composable
fun SeasonsBarView(bar: SeasonsBar, onPage: Boolean = false, fill: Float = FILM_FILL) {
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
            Panel(bar, onPage, fill)
        }
    }
}

@Composable
private fun Panel(bar: SeasonsBar, onPage: Boolean, fill: Float) {
    val p = LocalPalette.current
    val show = bar.show ?: return
    Box(
        Modifier
            .size(592.dp, 492.dp)
            .then(
                // frosted, flat: Kodi's side bar glass is the page's piece blurred, with no lens (a lens's rim, drawn
                // larger, smeared the page's season pill over the show's line on Android 11: CI, 15 Dec 2026); it sees
                // the page dimmed as the screen round it is (popglass.glass_colour: the dimming and the tint as one)
                if (onPage) {
                    Modifier.glass(
                        BarShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true,
                        veil = Color.Black.copy(alpha = p.dim),
                    )
                } else {
                    Modifier
                        .glass(BarShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                        .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)), BarShape, alpha = fill)
                },
            ),
    ) {
        // the skin's labels, each centred in its height: the show (48, 36, 48 px high), its count (86, 32 high), the
        // two lists' headings (124, 30 high)
        Line(show.title, 24.dp, 30.dp, 544.dp, 15.5.sp, p.text, weight = FontWeight.SemiBold)
        Line(bar.sub, 24.dp, 51.dp, 544.dp, 12.sp, p.textSecondary)
        Line("SEASONS", 30.dp, 69.5.dp, 180.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
        Line(bar.episodesTitle, 228.dp, 69.5.dp, 354.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
        // the seasons
        val three = bar.names
        val seasonStep = if (three) SEASON_STEP3 else SEASON_STEP
        Column(bar.seasons.size, bar.seasonAt, seasonStep, Modifier.offset(SEASONS_X, 81.dp).size(SEASONS_W, LIST_H)) { i ->
            val s = bar.seasons[i]
            val chosen = i == bar.seasonAt
            SeasonRow(bar.seasonName(s), bar.seasonOwn(s), bar.seasonCount(s), three, seasonStep, focused = chosen && !bar.onEpisodes, marked = chosen && bar.onEpisodes)
        }
        // the episodes of the season shown
        if (bar.episodes.isNotEmpty()) {
            Column(bar.episodes.size, bar.episodeAt, EPISODE_STEP, Modifier.offset(EPISODES_X, 81.dp).size(EPISODES_W, LIST_H)) { i ->
                val e = bar.episodes[i]
                EpisodeRow(
                    bar.picture(e), bar.blurred(e), bar.progress(e), bar.episodeTop(e), bar.episodeName(e), bar.episodeLine(e),
                    focused = bar.onEpisodes && i == bar.episodeAt, playing = bar.isPlaying(e), watched = bar.isWatched(e),
                )
            }
        } else if (bar.note.isNotEmpty()) {
            Box(Modifier.offset(EPISODES_X, 81.dp).size(EPISODES_W, EPISODE_STEP), contentAlignment = Alignment.Center) {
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

/**
 * A line of words centred on [middle] (dp from its row's place, as the skin's label of that height centres its words),
 * [x] in, [width] wide; scrolling sideways while [scroll] (the skin's labels of the focused row scroll).
 */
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

/** Kodi's pop-ups over a film (filmfill.py): 95 % filled, 98 % over HDR and Dolby Vision video. */
const val FILM_FILL = 0.95f
const val FILM_FILL_HDR = 0.98f

/**
 * A season's pill (0.99.118, his "Season 4 / If it has a different name "Book 4: Balance" / 12 episodes / In a
 * condensed pill"): its words one under another. In three-line pills a season without a name of its own centres its
 * two; a name longer than the pill scrolls while it has the focus.
 */
@Composable
private fun SeasonRow(name: String, own: String, count: String, three: Boolean, step: Dp, focused: Boolean, marked: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barSeason")
    val bright = focused || marked
    val second = if (focused) Color(0xFF6E6E73) else if (marked) Color(0xFF48484A) else p.textSecondary
    Box(Modifier.size(SEASONS_W, step).graphicsLayer { scaleX = grow; scaleY = grow }) {
        if (bright) {
            Box(
                Modifier.offset(ROW_IN, ROW_DOWN).size(PILL_W, step - 7.dp)
                    .background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), BarRow, alpha = if (focused) 1f else 0.7f),
            )
        }
        val ink = if (bright) INK else p.text
        when {
            three && own.isNotEmpty() -> {
                Line(name, 14.dp, 16.5.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(own, 14.dp, 32.5.dp, 152.dp, 12.sp, second, scroll = focused)
                Line(count, 14.dp, 46.5.dp, 152.dp, 12.sp, second)
            }
            three -> {
                Line(name, 14.dp, 23.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(count, 14.dp, 40.dp, 152.dp, 12.sp, second)
            }
            else -> {
                Line(name, 14.dp, 16.5.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(count, 14.dp, 33.5.dp, 152.dp, 12.sp, second)
            }
        }
    }
}

/**
 * An episode's row (0.99.118): its picture at the left (blurred by the Spoilers setting, as on the show page; a
 * part-watched one with the cards' bar at its foot), and beside it "Episode 3 · 30 Sep 1984" over the title, under that
 * Playing now (green) or Up next and how long it is or what is left of it; ticked once watched. The title scrolls
 * while the row has the focus.
 */
@Composable
private fun EpisodeRow(
    url: String, blur: Boolean, progress: Int?, top: String, name: String, line: String,
    focused: Boolean, playing: Boolean, watched: Boolean,
) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barEpisode")
    val green = if (focused || p.appearance == com.prismtv.core.looks.Appearance.LIGHT) Color(0xFF248A3D) else Color(0xFF30D158)
    val second = if (focused) Color(0xFF6E6E73) else p.textSecondary
    val picture = rememberPicture(url, if (blur) 92 else 300)
    Box(Modifier.size(EPISODES_W, EPISODE_STEP).graphicsLayer { scaleX = grow; scaleY = grow }) {
        Box(
            Modifier.offset(ROW_IN, ROW_DOWN).size(ROW_W, 60.dp).background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                BarRow,
            ),
        )
        // the picture (a grey place for it while it comes), 8 dp in from the row's edge
        Box(Modifier.offset(8.dp, 6.5.dp).size(92.5.dp, 52.dp).clip(PIC).background(Color(0x1F808080))) {
            if (picture != null) Canvas(if (blur) Modifier.fillMaxSize().blur(6.dp) else Modifier.fillMaxSize()) { drawCover(picture, size) }
        }
        if (progress != null) {
            Canvas(Modifier.offset(12.dp, 52.5.dp).size(84.5.dp, 2.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = 0x55 / 255f), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * progress / 100f, size.height), cornerRadius = r)
            }
        }
        Line(top, 110.5.dp, 17.5.dp, 209.5.dp, 12.sp, second)
        Line(name, 110.5.dp, 32.5.dp, 209.5.dp, 14.5.sp, if (focused) INK else p.text, scroll = focused, weight = FontWeight.Normal)
        Line(line, 110.5.dp, 47.5.dp, 209.5.dp, 12.sp, if (playing) green else second)
        if (watched) PIcon(Icons.Rounded.Check, if (focused) INK else p.textSecondary, 18.dp, Modifier.offset(326.dp, 23.5.dp).height(18.dp))
    }
}
