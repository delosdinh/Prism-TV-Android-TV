package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.components.PText
import com.prismtv.tv.music.MusicSaverModel
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos

/** Kodi's tween="sine" easing="inout". */
private val SineInOut = Easing { x -> (-(cos(PI * x) - 1) / 2).toFloat() }

/** Kodi's pulse: from [from] to [to] in [ms], then back, for ever. */
@Composable
private fun InfiniteTransition.pulse(from: Float, to: Float, ms: Int, label: String): State<Float> =
    animateFloat(from, to, infiniteRepeatable(tween(ms, easing = SineInOut), RepeatMode.Reverse), label = label)

/**
 * The screensaver while music plays (the skin's prismtv-musicsaver.xml, 1080p px halved into dp). Pure black
 * (#000000) for an OLED; the cover, the song, the artist and the time move together slowly across the whole screen,
 * so nothing stands still. With photos: one at a time, cross-faded over 1.2 s, each drifting and slowly growing, the
 * song in a corner that wanders along the foot of the screen.
 */
@Composable
fun MusicSaverScreen(model: MusicSaverModel) {
    val t = model.player.now
    val clock = LocalEnv.current.clock
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(1_000)
        }
    }
    val moves = rememberInfiniteTransition(label = "musicSaver")
    val cover = rememberPicture(t?.art?.takeIf { it.isNotEmpty() }, 540)
    val title = t?.title.orEmpty()
    val artist = t?.let { it.artist.ifEmpty { it.album } }.orEmpty()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // the album that plays: until photos are found, or for good
        AnimatedVisibility(model.photo == null, enter = fadeIn(tween(260)), exit = fadeOut(tween(500))) {
            val x by moves.pulse(-300f, 300f, 67_000, "saverX")
            val y by moves.pulse(-70f, 70f, 67_000, "saverY")
            val bob by moves.pulse(25f, -25f, 41_000, "saverBob")
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = x.dp.toPx(); translationY = (y + bob).dp.toPx() }) {
                SaverCover(cover, 345.dp, 95.dp, 270.dp)
                PText(title, 15.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.9f), Modifier.offset(230.dp, 382.dp).width(500.dp), align = TextAlign.Center, raw = true)
                PText(artist, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.6f), Modifier.offset(230.dp, 409.dp).width(500.dp), align = TextAlign.Center, raw = true)
                PText(time, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.4f), Modifier.offset(230.dp, 433.dp).width(500.dp), align = TextAlign.Center)
            }
        }
        // the photos, the song in a corner
        AnimatedVisibility(model.photo != null, enter = fadeIn(tween(700)), exit = fadeOut(tween(200))) {
            val grow by moves.pulse(1f, 1.09f, 29_000, "photoGrow")
            val drift by moves.pulse(-12f, 12f, 37_000, "photoDrift")
            Crossfade(model.photo, animationSpec = tween(1_200), label = "saverPhoto") { link ->
                if (link != null) SamplePicture(link, Modifier.fillMaxSize()) {
                    val picture = rememberPicture(link, 1920)
                    if (picture != null) Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = grow; scaleY = grow; translationX = drift.dp.toPx() }) {
                        // kept whole (Kodi's aspectratio keep)
                        val k = minOf(size.width / picture.width, size.height / picture.height)
                        val w = picture.width * k
                        val h = picture.height * k
                        drawPicture(picture, Rect(Offset((size.width - w) / 2f, (size.height - h) / 2f), Size(w, h)))
                    }
                }
            }
            val along by moves.pulse(0f, 540f, 71_000, "cornerX")
            val rise by moves.pulse(0f, -18f, 43_000, "cornerY")
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = along.dp.toPx(); translationY = rise.dp.toPx() }) {
                SaverCover(cover, 35.dp, 470.dp, 42.dp)
                PText(title, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.94f), Modifier.offset(87.dp, 474.dp).width(310.dp), shadow = true, raw = true)
                PText(listOf(artist, time).filter { it.isNotEmpty() }.joinToString("  ·  "), 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.offset(87.dp, 494.dp).width(310.dp), shadow = true)
            }
        }
    }
}

/** The cover with the skin's rounded mask; nothing while it loads (true black stays black). */
@Composable
private fun SaverCover(cover: androidx.compose.ui.graphics.ImageBitmap?, x: Dp, y: Dp, size: Dp) {
    if (cover == null) return
    Box(Modifier.offset(x, y).size(size).clip(RoundedCornerShape(size * 0.03f))) {
        Canvas(Modifier.fillMaxSize()) { drawCover(cover, this.size) }
    }
}
