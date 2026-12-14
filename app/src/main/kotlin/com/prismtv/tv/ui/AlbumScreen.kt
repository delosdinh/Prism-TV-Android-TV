package com.prismtv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.music.CoverTint
import com.prismtv.core.music.MusicWords
import com.prismtv.design.components.PIcon
import com.prismtv.design.motion.focusLean
import com.prismtv.design.components.PText
import com.prismtv.design.components.glyphIcon
import com.prismtv.tv.music.AlbumModel
import com.prismtv.tv.pictures.rememberPicture

// The skin's prismtv-album.xml (tools/gen_music.py), 1080p px halved into dp.
private val COVER_X = 55.dp
private val COVER_Y = 75.dp
private val COVER = 280.dp
private val TEXT_X = 370.dp
private val LIST_X = 360.dp
private val LIST_Y = 210.dp
private val LIST_W = 550.dp
private val ROW = 40.dp
private val INK = Color(0xFF111111)

/** An album or a playlist, on its cover's colour. */
@Composable
fun AlbumScreen(model: AlbumModel) {
    val m = model.item ?: return
    val cover = rememberPicture(m.art.takeIf { it.isNotEmpty() }, 640)
    Box(Modifier.fillMaxSize()) {
        CoverColour(cover)
        CoverPicture(cover, COVER_X, COVER_Y, COVER)
        PText(model.info, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.8f), Modifier.offset(COVER_X, 368.dp).width(COVER))
        if (model.extra.isNotEmpty()) PText(model.extra, 11.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.6f), Modifier.offset(COVER_X, 387.dp).width(COVER), maxLines = 3)

        PText(m.title, 23.sp, FontWeight.Bold, Color.White, Modifier.offset(TEXT_X, 73.dp).width(530.dp))
        PText(model.artistLine, 15.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(TEXT_X, 106.dp).width(530.dp))
        Tags(model.meta, model.tags, Modifier.offset(TEXT_X, 129.dp))

        PlayPill(model.focus == AlbumModel.Focus.PLAY, Modifier.offset(TEXT_X, 159.dp))
        MusicRound(Icons.Rounded.Shuffle, model.focus == AlbumModel.Focus.SHUFFLE, 36.dp, Modifier.offset(497.dp, 159.dp))
        MusicRound(Icons.Rounded.MoreHoriz, model.focus == AlbumModel.Focus.MORE, 36.dp, Modifier.offset(864.dp, 159.dp))

        Tracks(model)
        if (model.loading) MusicSpinner(Modifier.offset(462.dp, 252.dp))
    }
}

@Composable
private fun Tracks(model: AlbumModel) {
    val lit = model.focus == AlbumModel.Focus.TRACKS
    val scroll by animateDpAsState(-ROW * model.first, tween(200, easing = FastOutSlowInEasing), label = "albumTracks")
    Box(Modifier.offset(LIST_X, LIST_Y).size(LIST_W, 325.dp).clip(RoundedCornerShape(0.dp))) {
        Box(Modifier.offset(y = scroll)) {
            model.tracks.forEachIndexed { i, t ->
                if (i < model.first - 1 || i > model.first + AlbumModel.SHOWN) return@forEachIndexed
                val on = lit && model.at == i
                Box(Modifier.offset(y = ROW * i).size(LIST_W, 38.dp).then(if (on) Modifier.clip(RoundedCornerShape(50)).background(Color.White) else Modifier)) {
                    val dim = if (on) Color(0xFF55585F) else Color.White.copy(alpha = 0.6f)
                    val ink = if (on) INK else Color.White.copy(alpha = 0.95f)
                    PText(model.number(i), 13.5.sp, FontWeight.Normal, dim, Modifier.offset(12.dp, 10.dp).width(30.dp))
                    PText(model.label(t), 13.5.sp, FontWeight.Medium, ink, Modifier.offset(48.dp, 10.dp).width(390.dp))
                    PText(MusicWords.length(t.duration), 13.5.sp, FontWeight.Normal, dim, Modifier.offset(440.dp, 10.dp).width(85.dp), align = TextAlign.End)
                }
            }
        }
    }
}

/** Play: a white pill with its symbol and dark word (brighter in focus, a little larger). */
@Composable
private fun PlayPill(focused: Boolean, modifier: Modifier) {
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "albumPlay")
    Box(
        modifier.size(115.dp, 36.dp)
            .focusLean(focused)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(if (focused) Modifier.shadow(10.dp, RoundedCornerShape(50), clip = false) else Modifier)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = if (focused) 1f else 0.9f)),
    ) {
        PIcon(Icons.Rounded.PlayArrow, INK, 16.dp, Modifier.offset(26.dp, 10.dp))
        PText("Play", 13.5.sp, FontWeight.SemiBold, INK, Modifier.offset(48.dp, 9.dp))
    }
}

/**
 * A round button of the music pages (gen_music._round_button): a faint white disc with a white symbol; focused,
 * white with a dark symbol. [on]: a mode that is on (Lyrics, Up Next) rests on a brighter disc.
 */
@Composable
internal fun MusicRound(icon: ImageVector, focused: Boolean, size: Dp, modifier: Modifier = Modifier, on: Boolean = false, glyph: Dp = size * 40 / 76) {
    val grow by animateFloatAsState(if (focused) 1.08f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "musicRound")
    val back by animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = if (on) 0.25f else 0.18f), tween(120), label = "musicRoundBack",
    )
    Box(
        modifier.size(size).focusLean(focused).graphicsLayer { scaleX = grow; scaleY = grow }
            .then(if (focused) Modifier.shadow(8.dp, CircleShape, clip = false) else Modifier)
            .clip(CircleShape).background(back),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(icon, if (focused) INK else Color.White, glyph)
    }
}

/** Genre · year · source, then Dolby Atmos / Lossless with their marks, as Apple Music words them. */
@Composable
internal fun Tags(lead: String, tags: List<String>, modifier: Modifier, center: Boolean = false, width: Dp = 530.dp) {
    val ink = Color.White.copy(alpha = 0.7f)
    Row(modifier.width(width), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (center) androidx.compose.foundation.layout.Arrangement.Center else androidx.compose.foundation.layout.Arrangement.Start) {
        var any = false
        if (lead.isNotEmpty()) {
            PText(lead, 11.sp, FontWeight.Medium, ink)
            any = true
        }
        for (t in tags) {
            if (any) PText("  ·  ", 11.sp, FontWeight.Medium, ink)
            PIcon(glyphIcon(if (t == MusicWords.DOLBY_ATMOS) "surround_sound" else "graphic_eq"), ink, 13.dp)
            Spacer(Modifier.width(4.dp))
            PText(t, 11.sp, FontWeight.Medium, ink)
            any = true
        }
    }
}

/**
 * The cover's colour over the whole page, darker towards the foot and the right (the skin's _tint_layers: Kodi
 * cannot blur, so it is the colour, not the picture).
 */
@Composable
internal fun CoverColour(cover: ImageBitmap?) {
    val (main, dark) = remember(cover) { if (cover == null) CoverTint.MAIN to CoverTint.DARK else CoverTint.of(sample(cover)) }
    val top by animateColorAsState(Color(main), tween(400), label = "tintMain")
    val foot by animateColorAsState(Color(dark), tween(400), label = "tintDark")
    Box(Modifier.fillMaxSize().background(top))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, foot))))
    Box(Modifier.fillMaxHeight().fillMaxWidth().padding(start = 480.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.25f)))))
}

/** 24 x 24 pixels taken evenly from the picture (the add-on's resize before it averages). */
private fun sample(picture: ImageBitmap): IntArray {
    val w = picture.width
    val h = picture.height
    if (w <= 0 || h <= 0) return IntArray(0)
    val all = IntArray(w * h)
    runCatching { picture.readPixels(all) }.onFailure { return IntArray(0) }
    val n = 24
    return IntArray(n * n) { k ->
        val x = ((k % n) * w + w / 2) / n
        val y = ((k / n) * h + h / 2) / n
        all[y.coerceAtMost(h - 1) * w + x.coerceAtMost(w - 1)]
    }
}

/** The cover with its soft shadow; no picture: the faint music symbol on grey. */
@Composable
internal fun CoverPicture(cover: ImageBitmap?, x: Dp, y: Dp, size: Dp) {
    val shape = RoundedCornerShape(size * 0.03f)
    Box(
        Modifier.offset(x, y).size(size).shadow(24.dp, shape, clip = false).clip(shape).background(Color(0xFF262A35)),
        contentAlignment = Alignment.Center,
    ) {
        if (cover != null) Canvas(Modifier.fillMaxSize()) { drawCover(cover, this.size) }
        else PIcon(glyphIcon("music_note"), Color.White.copy(alpha = 0.4f), size / 3)
    }
}
