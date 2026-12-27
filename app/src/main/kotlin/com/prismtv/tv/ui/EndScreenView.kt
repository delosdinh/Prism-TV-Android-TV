package com.prismtv.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.Title
import com.prismtv.core.play.EndScreens
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PText
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.player.EndArea
import com.prismtv.tv.player.EndCard
import kotlinx.coroutines.delay

/**
 * The end screen's corner (the add-on's prismtv-endscreen.xml: the videowindow 640 x 360 px at 1200, 640, 1080p px / 2
 * = dp): where the video goes on while the screen is up.
 */
internal const val END_CORNER_X = 600
internal const val END_CORNER_Y = 320
internal const val END_CORNER_W = 320
internal const val END_CORNER_H = 180

/** Where the words start, and More Like This (as the sample picture he picked, 27 Dec 2026). */
private const val WORDS_X = 55
private const val ROW_Y = 392
private const val CARD_W = 160
private const val CARD_H = 90
private const val CARD_GAP = 10

/**
 * Under the video: the picture of the title in focus (More Like This) or of the next episode (blurred for Spoilers),
 * shaded from the left, from the foot and behind the corner, and the corner's shadow. Drawn before the video's
 * surface, which then shows in the corner.
 */
@Composable
fun EndBackdrop(card: EndCard) {
    val next = card.next
    val url = if (next != null) next.still.ifEmpty { next.title.fanart } else card.chosen?.let { it.fanart.ifEmpty { it.landscape } } ?: card.watched.title.fanart
    val blur = next != null && card.spoilers != "show"
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(url, animationSpec = tween(400), label = "endBack") { u ->
            val picture = rememberPicture(u.takeIf { it.isNotEmpty() }, if (blur) 480 else 1920)
            val shown = remember(picture, blur) { if (blur) picture?.let { blurredSmall(it) } else picture }
            if (shown != null) Canvas(Modifier.fillMaxSize()) { drawCover(shown, size) }
        }
        // the sample's shades: from the left (78 % black at the edge, 45 % at 42 %, none at 70 %) and from the foot
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.78f), 0.42f to Color.Black.copy(alpha = 0.45f), 0.7f to Color.Transparent, endX = size.width))
                drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f), endY = size.height))
            }
        )
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width, size.height), radius = 420.dp.toPx()))
            }
        )
        Box(
            Modifier
                .offset(x = END_CORNER_X.dp, y = END_CORNER_Y.dp)
                .size(END_CORNER_W.dp, END_CORNER_H.dp)
                .shadow(17.dp, RoundedCornerShape(2.dp), clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))
                .background(Color.Black)
        )
    }
}

/**
 * Over the video: the words of the title in focus or of the next episode, the buttons close under the synopsis, More
 * Like This at the bottom left, and above the corner, centred on it and never wider: "Continue Watching" over Watch
 * Credits, "Scenes" over the scene buttons. Once the video has run out the corner shows the watched title's picture.
 */
@Composable
fun EndScreenView(card: EndCard) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(card.endsAt) {
        while (card.endsAt > 0) {
            delay(250)
            tick++
        }
    }
    val now = remember(tick, card) { System.currentTimeMillis() }
    Box(Modifier.fillMaxSize()) {
        Words(card, now)
        if (card.more.isNotEmpty()) MoreRow(card)
        if (card.ended) Watched(card)
        // a thin light rim, so the picture's edge holds against a dark backdrop
        Box(
            Modifier
                .offset(x = (END_CORNER_X - 1).dp, y = (END_CORNER_Y - 1).dp)
                .size((END_CORNER_W + 2).dp, (END_CORNER_H + 2).dp)
                .border(1.dp, Color.White.copy(alpha = 0.35f))
        )
        if (card.corner) CornerButtons(card)
    }
}

@Composable
private fun Words(card: EndCard, now: Long) {
    val next = card.next
    val chosen = card.chosen
    val title: Title = next?.title ?: chosen ?: card.watched.title
    Column(Modifier.offset(x = WORDS_X.dp, y = 100.dp).width(440.dp)) {
        if (next != null) {
            PText("NEXT EPISODE", 11.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.72f), Modifier.padding(bottom = 6.dp), letterSpacing = 1.4.sp, shadow = true)
        }
        val logo = rememberPicture(title.logo.takeIf { it.isNotEmpty() }, 600)
        Box(Modifier.size(300.dp, 76.dp), contentAlignment = Alignment.BottomStart) {
            if (logo != null) {
                Canvas(Modifier.fillMaxSize()) { drawLogo(logo, size) }
            } else {
                PText(title.title, 32.sp, FontWeight.Bold, Color.White, maxLines = 2, lineHeight = 36.sp, shadow = true)
            }
        }
        if (next != null) {
            val (line, plot) = EndScreens.nextEpisodeText(next.season ?: 0, next.episode ?: 0, next.episodeName, next.episodePlot, card.spoilers)
            PText(line, 16.sp, FontWeight.SemiBold, Color.White, Modifier.padding(top = 8.dp), shadow = true)
            val facts = if (card.spoilers == "hide") "" else EndScreens.episodeFacts(next.episodeRuntime, next.airDate)
            if (facts.isNotEmpty()) PText(facts, 12.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.78f), Modifier.padding(top = 6.dp), shadow = true)
            if (plot.isNotEmpty()) {
                PText(plot, 13.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.9f), Modifier.padding(top = 8.dp).width(420.dp), maxLines = 3, lineHeight = 19.sp, shadow = true)
            }
            Spacer(Modifier.height(14.dp))
            GlassButton(card.nextLabel(now), Icons.Rounded.SkipNext, card.area == EndArea.TOP, Modifier.widthIn(min = 85.dp), height = 30.dp, textSize = 13.5.sp)
        } else if (chosen != null) {
            PText(chosen.meta, 12.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.78f), Modifier.padding(top = 8.dp), shadow = true)
            // three lines' room always, so the buttons under it stay put as the row is browsed
            Box(Modifier.padding(top = 8.dp).width(420.dp).height(58.dp)) {
                PText(chosen.plot, 13.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.9f), maxLines = 3, lineHeight = 19.sp, shadow = true)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("Play", Icons.Rounded.PlayArrow, card.area == EndArea.TOP && card.topAt == 0, Modifier.widthIn(min = 85.dp), height = 30.dp, textSize = 13.5.sp)
                GlassButton("More Info", Icons.Rounded.Info, card.area == EndArea.TOP && card.topAt == 1, Modifier.widthIn(min = 93.dp), height = 30.dp, textSize = 13.5.sp)
            }
        } else {
            // no title like it, only scenes: the watched title's own details
            PText(card.watched.line, 12.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.78f), Modifier.padding(top = 8.dp), shadow = true)
        }
    }
}

/** More Like This: wide cards in a row at the bottom left, beside the corner; the row moves to keep the focus in view. */
@Composable
private fun MoreRow(card: EndCard) {
    PText(card.heading, 15.sp, FontWeight.SemiBold, Color.White, Modifier.offset(x = WORDS_X.dp, y = ROW_Y.dp), shadow = true)
    val first = (card.rowAt - 2).coerceAtLeast(0)
    val slide by animateDpAsState(((CARD_W + CARD_GAP) * first).dp, tween(260), label = "endRow")
    // the row's room: from the words' edge to just short of the corner (the focused card's growth kept inside it)
    Box(Modifier.offset(x = (WORDS_X - 14).dp, y = (ROW_Y + 12).dp).size((END_CORNER_X - WORDS_X).dp, (CARD_H + 40).dp).clip(RoundedCornerShape(0.dp))) {
        card.more.forEachIndexed { i, t ->
            val x = 14.dp + ((CARD_W + CARD_GAP) * i).dp - slide
            if (x > (-CARD_W - 20).dp && x < (END_CORNER_X - WORDS_X + 20).dp) {
                MoreCard(t, card.area == EndArea.ROW && card.rowAt == i, Modifier.offset(x = x, y = 14.dp))
            }
        }
    }
}

@Composable
private fun MoreCard(t: Title, focused: Boolean, modifier: Modifier) {
    val grow by animateFloatAsState(if (focused) 1.1f else 1f, tween(220), label = "endCard")
    val shape = RoundedCornerShape(9.dp)
    val picture = rememberPicture(t.landscape.ifEmpty { t.fanart }.takeIf { it.isNotEmpty() }, 360)
    val logo = rememberPicture(t.logo.takeIf { it.isNotEmpty() }, 260)
    Box(
        modifier
            .size(CARD_W.dp, CARD_H.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .shadow(if (focused) 14.dp else 4.dp, shape, clip = false)
            .clip(shape)
            .background(Color(0xFF1A2233))
    ) {
        if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
        if (logo != null) {
            Canvas(Modifier.padding(start = 9.dp, bottom = 8.dp).size(95.dp, 32.dp).align(Alignment.BottomStart)) { drawLogo(logo, size) }
        } else {
            PText(t.title, 12.sp, FontWeight.Bold, Color.White, Modifier.align(Alignment.BottomStart).padding(start = 9.dp, end = 9.dp, bottom = 7.dp), shadow = true)
        }
        if (focused) Box(Modifier.fillMaxSize().border(1.5.dp, Color.White.copy(alpha = 0.85f), shape))
    }
}

/** After the video has run out: the watched title's picture in the corner and "You watched …". */
@Composable
private fun Watched(card: EndCard) {
    val w = card.watched
    val picture = rememberPicture((if (w.isEpisode) w.still.ifEmpty { w.title.landscape } else w.title.landscape.ifEmpty { w.title.fanart }).takeIf { it.isNotEmpty() }, 640)
    Box(Modifier.offset(x = END_CORNER_X.dp, y = END_CORNER_Y.dp).size(END_CORNER_W.dp, END_CORNER_H.dp).background(Color(0xFF101318))) {
        if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
        PText("You watched ${w.title.title}", 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 10.dp), shadow = true)
    }
}

/**
 * Above the corner, centred on it and never wider (his sketch of 27 Dec 2026): "Continue Watching", Watch Credits on a
 * row of its own, then "Scenes" and the scene buttons in [EndCard.rows], the last row just over the corner.
 */
@Composable
private fun CornerButtons(card: EndCard) {
    Box(Modifier.offset(x = END_CORNER_X.dp).size(END_CORNER_W.dp, (END_CORNER_Y - 10).dp), contentAlignment = Alignment.BottomCenter) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SubHeading("Continue Watching")
            Pill(card, 0, 0)
            if (card.rows.size > 1) {
                Spacer(Modifier.height(12.dp))
                SubHeading("Scenes")
                card.rows.drop(1).forEachIndexed { r, row ->
                    if (r > 0) Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.indices.forEach { c -> Pill(card, r + 1, c) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubHeading(words: String) {
    PText(words, 11.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.75f), Modifier.padding(bottom = 6.dp), letterSpacing = 0.2.sp, shadow = true)
}

@Composable
private fun Pill(card: EndCard, row: Int, col: Int) {
    val index = card.rows.getOrNull(row)?.getOrNull(col) ?: return
    val focused = card.area == EndArea.CORNER && card.cornerRow == row && card.cornerCol == col
    GlassButton(card.labels[index], null, focused, Modifier.widthIn(min = 85.dp, max = END_CORNER_W.dp), height = 30.dp, textSize = 13.5.sp)
}
