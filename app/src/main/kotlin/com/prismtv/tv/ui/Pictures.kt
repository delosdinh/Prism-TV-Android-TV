package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.prismtv.core.looks.BlurLevel
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.liquidSaturation
import com.prismtv.design.glass.LIQUID_SIGMA_DP
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.theme.LocalLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Where a picture covering [box] (its 16:9 frame cropped, as Kodi's "scale" does) and zoomed by [scale] is drawn. */
fun coverRect(picture: IntSize, box: Size, scale: Float = 1f): Rect {
    val k = maxOf(box.width / picture.width, box.height / picture.height) * scale
    val w = picture.width * k
    val h = picture.height * k
    return Rect(Offset((box.width - w) / 2f, (box.height - h) / 2f), Size(w, h))
}

fun DrawScope.drawPicture(picture: ImageBitmap, rect: Rect, alpha: Float = 1f) {
    drawImage(
        picture,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(picture.width, picture.height),
        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
        dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

/**
 * Home's shades over its picture, so words and glass read on any picture: a soft dark band under the bar, a
 * darker side under the Spotlight's words and a darker foot. (Build step 1: an approximation of the skin's, to be
 * matched with the real Home.)
 */
fun DrawScope.homeShades(page: Size) {
    val top = page.height * 0.30f
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent), startY = 0f, endY = top), size = Size(page.width, top))
    val side = page.width * 0.66f
    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), startX = 0f, endX = side), size = Size(side, page.height))
    val foot = page.height * 0.45f
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), startY = page.height - foot, endY = page.height),
        topLeft = Offset(0f, page.height - foot),
        size = Size(page.width, foot),
    )
}

/**
 * Android 11 (no live blur): blurs each picture beforehand, as the Kodi skin does, once for Liquid Glass and once
 * at the blur level for the Frosted steps, and hands the stills of the picture on show to [backdrop].
 */
@Composable
fun StillsFor(backdrop: Backdrop, picture: ImageBitmap?, level: BlurLevel) {
    val env = LocalEnv.current
    val blur = env.still ?: return
    val made = remember { mutableStateMapOf<Pair<ImageBitmap, String>, ImageBitmap>() }
    val saturation = liquidSaturation(LocalLook.current)
    LaunchedEffect(picture, level, saturation) {
        if (picture == null) {
            backdrop.stillLiquid = null
            backdrop.stillFrosted = null
            return@LaunchedEffect
        }
        // Liquid Glass's blur: 10 dp = 20 px at 1080p = 5 px at 480; the Frosted steps' at the blur level
        val liquid = made[picture to "liquid$saturation"] ?: withContext(Dispatchers.Default) {
            blur(picture, LIQUID_SIGMA_DP * 2f / 4f, saturation)
        }.also { made[picture to "liquid$saturation"] = it }
        val frosted = made[picture to level.stored] ?: withContext(Dispatchers.Default) {
            blur(picture, level.sigmaAt480, level.saturation)
        }.also { made[picture to level.stored] = it }
        backdrop.stillLiquid = liquid
        backdrop.stillFrosted = frosted
    }
}

/**
 * A page's picture (and the one before it, fading out) covering the page with [shades] over it, recorded as
 * [backdrop]'s picture for the glass on the page. [moving]: the skin's slow movement (a slow zoom).
 */
@Composable
fun PicturePage(
    backdrop: Backdrop,
    picture: ImageBitmap?,
    moving: Boolean,
    modifier: Modifier = Modifier,
    shades: (DrawScope.(Size) -> Unit)? = { homeShades(it) },
    empty: DrawScope.() -> Unit = { drawRect(Color(0xFF14161C)) },
    /** Drawn over the picture and its shades as part of the page (glass sees it live; a still has only the picture). */
    over: (DrawScope.(Size) -> Unit)? = null,
) {
    val look = LocalLook.current
    var shown by remember { mutableStateOf(picture) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(picture) {
        if (picture == shown) return@LaunchedEffect
        before = shown
        shown = picture
        fade.snapTo(0f)
        fade.animateTo(1f, tween(650))
        before = null
    }
    StillsFor(backdrop, shown, look.blurLevel)
    val has = shown != null
    SideEffect {
        backdrop.hasPicture = has
        backdrop.shades = shades
    }
    val scale = if (moving) {
        val t = rememberInfiniteTransition(label = "slow movement")
        t.animateFloat(1.08f, 1.0f, infiniteRepeatable(tween(30_000, easing = LinearEasing), RepeatMode.Reverse), label = "zoom").value
    } else {
        1.04f
    }
    Canvas(modifier.fillMaxSize().backdropSource(backdrop)) {
        val now = shown
        if (now == null) {
            empty()
        } else {
            before?.let { drawPicture(it, coverRect(IntSize(it.width, it.height), size, scale)) }
            val rect = coverRect(IntSize(now.width, now.height), size, scale)
            drawPicture(now, rect, alpha = if (before != null) fade.value else 1f)
            backdrop.stillRect = rect
        }
        shades?.invoke(this, size)
        over?.invoke(this, size)
    }
}
