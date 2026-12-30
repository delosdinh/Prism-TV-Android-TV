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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicWords
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.music.MusicModel
import com.prismtv.tv.music.MusicModel.Side
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

private val SideOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val SideIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
private val SideShape = RoundedCornerShape(28.dp)

// gen_music.side_bar (0.99.115), 1080p px / 2: the panel 220 x 445 dp at 720, 75 (40 px from the screen's right edge
// and foot), its words 20 dp in, the cover 170 dp at 25, 36; the song, the bar, the transport and Up Next under it
internal val SIDE_X = 720.dp
private val SIDE_Y = 75.dp
private val SIDE_W = 220.dp
private val SIDE_H = 445.dp
private val IN_X = 20.dp
private val IN_W = 180.dp
private val COVER = 170.dp
private val COVER_X = 25.dp
private val COVER_Y = 36.dp

/** Where the rows and the grid end beside the side bar (gen_music: its left edge less 24 px). */
internal val SIDE_EDGE = SIDE_X - 12.dp

/**
 * Now Playing as a side bar on the Music page (the skin's prismtv-music.xml group 450, gen_music.side_bar): the
 * seasons bar's panel and motion (floats 48 dp in from the right in 260 ms, out in 180 ms), NOW PLAYING, the cover (in
 * focus it grows with the cards' shadow, sheen and ring, and an expand mark on its corner: OK opens Now Playing on the
 * whole screen), the song and its artist, the bar with the time gone and left, Previous / Play-Pause / Next (bare
 * symbols, a white circle in focus), and the next two songs.
 */
@Composable
fun MusicSideView(model: MusicModel) {
    val player = model.player ?: return
    AnimatedVisibility(
        model.side,
        enter = slideInHorizontally(tween(260, easing = SideOut)) { (48 * it / 220f).toInt().coerceAtLeast(1) } + fadeIn(tween(173, easing = SideOut)),
        exit = slideOutHorizontally(tween(180, easing = SideIn)) { (48 * it / 220f).toInt().coerceAtLeast(1) } + fadeOut(tween(180, easing = SideIn)),
        modifier = Modifier.offset(SIDE_X, SIDE_Y),
    ) {
        val p = LocalPalette.current
        val t = player.now
        var pos by remember { mutableLongStateOf(0L) }
        LaunchedEffect(t?.key) {
            while (true) {
                pos = player.positionMs
                delay(500)
            }
        }
        val lit = model.area == MusicModel.Area.SIDE
        val ahead = remember(player.changes, t?.key) { player.queue.upNext }
        // (Kodi 0.99.143) one list that scrolls, two songs in view; it glides a song at a time as the focus moves past
        val scroll by animateDpAsState(UP_PITCH * model.sideUpTop, tween(220, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "sideUpScroll")
        Box(
            Modifier
                .size(SIDE_W, SIDE_H)
                .glass(SideShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)), SideShape, alpha = p.panelAlpha.coerceAtLeast(0.86f)),
        ) {
            PText("NOW PLAYING", 10.5.sp, FontWeight.SemiBold, p.textSecondary, Modifier.offset(IN_X, 14.dp), letterSpacing = 0.6.sp)
            // (Kodi 0.99.139) hide: a round button at the top right, its chevron pointing the way the panel goes; OK folds
            // the panel into the pill right of Search (gen_music MS_HIDE: 56 px at 356, 13 px in the panel)
            SideButton(Icons.Rounded.ChevronRight, lit && model.sideAt == Side.HIDE, 28.dp, 178.dp, 6.5.dp)
            SideCover(t, lit && model.sideAt == Side.COVER)
            PText(
                t?.title.orEmpty(), 15.5.sp, FontWeight.SemiBold, p.text,
                Modifier.offset(IN_X, 216.dp).width(IN_W).basicMarquee(iterations = Int.MAX_VALUE), maxLines = 1,
            )
            PText(t?.let { it.artist.ifEmpty { it.album } }.orEmpty(), 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(IN_X, 239.dp).width(IN_W), maxLines = 1, raw = true)
            SideBar(pos, player.durationMs, player.loading)
            SideButton(Icons.Rounded.SkipPrevious, lit && model.sideAt == Side.PREV, 40.dp, 30.dp, 301.dp)
            SideButton(if (player.playing || player.loading) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, lit && model.sideAt == Side.PLAY, 48.dp, 86.dp, 293.dp)
            SideButton(Icons.Rounded.SkipNext, lit && model.sideAt == Side.NEXT, 40.dp, 150.dp, 301.dp)
            if (ahead.isNotEmpty()) {
                PText("UP NEXT", 10.5.sp, FontWeight.SemiBold, p.textSecondary, Modifier.offset(IN_X, 350.dp), letterSpacing = 0.6.sp)
                // the window the list scrolls in: two songs, with room for the focus box round them
                val shown = MusicModel.SIDE_UP_SHOWN
                Box(
                    Modifier.offset(IN_X - UP_INSET, 368.dp - UP_INSET)
                        .size(IN_W + UP_INSET * 2, UP_PITCH * (shown - 1) + 28.dp + UP_INSET * 2).clipToBounds(),
                ) {
                    // only the songs in or next to the window are drawn (their covers load as they come)
                    val first = (scroll / UP_PITCH).toInt().coerceAtLeast(0)
                    for (i in first until minOf(ahead.size, first + shown + 1)) {
                        val on = lit && model.sideAt == Side.UP && model.sideUp == i
                        UpNextLine(ahead[i], on, Modifier.offset(UP_INSET, UP_INSET + UP_PITCH * i - scroll))
                    }
                }
            }
        }
    }
}

/** The cover: OK on it opens Now Playing on the whole screen. */
@Composable
private fun SideCover(t: MusicItem?, focused: Boolean) {
    val look = LocalLook.current
    val cover = rememberPicture(t?.art?.takeIf { it.isNotEmpty() }, 400)
    // the skin's zoom 108 % (Home's cards' 112 less 4), 260 ms, back out
    val grow by animateFloatAsState(if (focused) 1.08f else 1f, tween(260, easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)), label = "sideCover")
    val lift = ((grow - 1f) / 0.08f).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(COVER * 0.045f)
    Box(
        Modifier.offset(COVER_X, COVER_Y).size(COVER)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
                shadowElevation = (2f + 20f * lift).dp.toPx()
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
        if (cover != null) Canvas(Modifier.fillMaxSize()) { drawCover(cover, size) }
        else PIcon(Icons.Rounded.MusicNote, Color.White.copy(alpha = 0.4f), COVER / 3)
        // the expand mark: a dark circle on the corner, its symbol white in every look
        AnimatedVisibility(focused, Modifier.align(Alignment.BottomEnd).offset((-7).dp, (-7).dp), enter = fadeIn(tween(180, 80)), exit = fadeOut(tween(100))) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                PIcon(Icons.Rounded.OpenInFull, Color.White, 16.dp)
            }
        }
    }
}

/** The bar (the text colour at 30 %, the part played full) and the time gone and left. */
@Composable
private fun SideBar(pos: Long, length: Long, loading: Boolean) {
    val p = LocalPalette.current
    val bar = RoundedCornerShape(50)
    val part = if (length > 0) (pos.toFloat() / length).coerceIn(0f, 1f) else 0f
    Box(Modifier.offset(IN_X, 265.dp).size(IN_W, 4.dp).clip(bar).background(p.text.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(bar).background(p.text))
    }
    val gone = if (loading) "" else MusicWords.length((pos / 1000).toInt()).ifEmpty { "0:00" }
    val left = if (loading || length <= 0) "" else "-" + MusicWords.length(((length - pos).coerceAtLeast(0) / 1000).toInt()).ifEmpty { "0:00" }
    PText(gone, 12.sp, FontWeight.Medium, p.textSecondary, Modifier.offset(IN_X, 274.dp).width(90.dp))
    PText(left, 12.sp, FontWeight.Medium, p.textSecondary, Modifier.offset(IN_X + IN_W - 90.dp, 274.dp).width(90.dp), align = TextAlign.End)
}

/** Previous, Play / Pause or Next: the bare symbol; in focus on a white circle (90 %) with a dark symbol. */
@Composable
private fun SideButton(icon: ImageVector, focused: Boolean, d: Dp, x: Dp, y: Dp) {
    val p = LocalPalette.current
    Box(
        Modifier.offset(x, y).size(d).clip(CircleShape).background(if (focused) Color.White.copy(alpha = 0.9f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(icon, if (focused) Color(0xFF111111) else p.text, d * 56 / 120)
    }
}

/**
 * One of the next two songs: its cover, its name and its artist. In focus (the Kodi skin's 0.99.140), Now Playing's
 * Up Next highlight: a white rounded box [UP_INSET] round the cover on every side, the words dark on it.
 */
@Composable
private fun UpNextLine(m: MusicItem, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val art = rememberPicture(m.art.takeIf { it.isNotEmpty() }, 120)
    Box(modifier.width(IN_W)) {
        if (focused) {
            Box(
                Modifier.offset(-UP_INSET, -UP_INSET).size(IN_W + UP_INSET * 2, 28.dp + UP_INSET * 2)
                    .clip(RoundedCornerShape(UP_CORNER)).background(Color.White),
            )
        }
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF262A35))) {
            if (art != null) Canvas(Modifier.fillMaxSize()) { drawCover(art, size) }
        }
        val w = IN_W - 36.dp - UP_INSET
        PText(m.title, 13.5.sp, FontWeight.Normal, if (focused) Color(0xFF111111) else p.text, Modifier.offset(36.dp, (-1).dp).width(w), maxLines = 1, raw = true)
        PText(m.artist, 12.sp, FontWeight.Normal, if (focused) Color(0xFF55585F) else p.textSecondary, Modifier.offset(36.dp, 15.dp).width(w), maxLines = 1, raw = true)
    }
}

/** The side bar's Up Next: from one song's top to the next's. */
private val UP_PITCH = 34.dp

/** Up Next's focus box: this far round the cover on every side (gen_music UP_INSET 6 px), its corner (tv_row_focus 13 px). */
internal val UP_INSET = 3.dp
internal val UP_CORNER = 6.5.dp
