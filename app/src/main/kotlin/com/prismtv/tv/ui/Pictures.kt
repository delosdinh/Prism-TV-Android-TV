package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.theme.LocalLook
import kotlinx.coroutines.delay

/** The Spotlight's turn (gen_skin SWEEP_MS) and how far the old picture drifts under the new (200 of 1920 px). */
internal const val SWEEP_MS = 650
internal const val SWEEP_DRIFT = 200f / 1920f
internal val EaseOutCubic = androidx.compose.animation.core.CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/** Where a picture covering [box] (its 16:9 frame cropped, as Kodi's "scale" does) and zoomed by [scale] is drawn. */
fun coverRect(picture: IntSize, box: Size, scale: Float = 1f): Rect {
    val k = maxOf(box.width / picture.width, box.height / picture.height) * scale
    val w = picture.width * k
    val h = picture.height * k
    return Rect(Offset((box.width - w) / 2f, (box.height - h) / 2f), Size(w, h))
}

/** [this] (a picture's cover rectangle in a [box]) moved [dx] across, never so far that the box's edge shows. */
fun Rect.panned(dx: Float, box: Size): Rect {
    if (dx == 0f) return this
    val spare = ((width - box.width) / 2f).coerceAtLeast(0f)
    return translate(dx.coerceIn(-spare, spare), 0f)
}

/**
 * [picture] drawn into [rect] to a fraction of a pixel. It was drawn at whole pixels: while the slow movement zooms the
 * picture a few pixels a second, its edge and its size each snapped to the next pixel in different frames, so the
 * whole picture jumped a pixel back and forth (Trung, 14 Dec 2026: "The backdrop is kinda shaking"). Kodi moves its
 * pictures smoothly; so does the graphics chip when the picture is placed by a transform.
 */
fun DrawScope.drawPicture(picture: ImageBitmap, rect: Rect, alpha: Float = 1f) {
    if (rect.width <= 0f || rect.height <= 0f || picture.width <= 0 || picture.height <= 0) return
    val own = IntSize(picture.width, picture.height)
    withTransform({
        translate(rect.left, rect.top)
        scale(rect.width / picture.width, rect.height / picture.height, pivot = Offset.Zero)
    }) {
        drawImage(picture, IntOffset.Zero, own, IntOffset.Zero, own, alpha = alpha, filterQuality = FilterQuality.Medium)
    }
}

/**
 * Home's shades over its picture, so words and glass read on any picture: a soft dark band under the bar, a
 * darker side under the Spotlight's words and a darker foot. (Build step 1: an approximation of the skin's, to be
 * matched with the real Home.)
 */
fun DrawScope.homeShades(page: Size, strength: Float = 1f) {
    if (strength <= 0.001f) return
    val top = page.height * 0.30f
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.34f * strength), Color.Transparent), startY = 0f, endY = top), size = Size(page.width, top))
    val side = page.width * 0.66f
    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f * strength), Color.Transparent), startX = 0f, endX = side), size = Size(side, page.height))
    val foot = page.height * 0.45f
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f * strength)), startY = page.height - foot, endY = page.height),
        topLeft = Offset(0f, page.height - foot),
        size = Size(page.width, foot),
    )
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
    /** Drawn over the picture and its shades as part of the page (glass sees it). */
    over: (DrawScope.(Size) -> Unit)? = null,
    /**
     * How a new picture comes in: 0 a cross-fade; 1 or -1 the Spotlight's turn (the skin's SWEEP_MS): it pushes in
     * from that side over 650 ms, easing out, while the one before drifts a little the other way under it.
     */
    way: Int = 0,
    /** The picture's own strength (Home's trailer fades it away once its film plays under it). */
    pictureAlpha: Float = 1f,
    /** The shades' strength (gone with Home's page while its trailer is full screen). */
    shadesAlpha: Float = 1f,
    /** A new picture takes the place of the one before at once, with no fade (the card stage sliding along). */
    instant: Boolean = false,
    /** How far the picture is moved across inside the page, in pixels (the card stage's parallax), at most its spare. */
    pan: (() -> Float)? = null,
    /** The picture alone (not its shades) grown about a point and moved up (the title page going down to its rows). */
    grow: (() -> PictureGrow)? = null,
) {
    val look = LocalLook.current
    var shown by remember { mutableStateOf(picture) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    var sweep by remember { mutableStateOf(0) }
    LaunchedEffect(picture) {
        if (picture == shown) return@LaunchedEffect
        if (instant && picture != null) {
            before = null
            shown = picture
            sweep = 0
            fade.snapTo(1f)
            return@LaunchedEffect
        }
        before = shown
        shown = picture
        sweep = if (before != null && picture != null && !look.lite) way else 0
        fade.snapTo(0f)
        fade.animateTo(1f, if (sweep != 0) tween(SWEEP_MS, easing = EaseOutCubic) else tween(650))
        before = null
        sweep = 0
    }
    val has = shown != null
    SideEffect { backdrop.hasPicture = has }
    val zoom = if (moving) rememberSlowMovement() else remember { mutableFloatStateOf(STILL_ZOOM) }
    Canvas(modifier.fillMaxSize().backdropSource(backdrop)) {
        val scale = zoom.floatValue
        // (a picture taking the place of another at once is drawn from the frame it comes, not the next)
        val swapNow = instant && picture != null && picture != shown
        val now = if (swapNow) picture else shown
        val was = if (swapNow || instant) null else before
        val dx = pan?.invoke() ?: 0f
        val g = grow?.invoke()?.takeIf { it.scale != 1f || it.dy != 0f }
        if (g != null) withTransform({ translate(0f, g.dy); scale(g.scale, g.scale, g.pivot) }) {
            drawPictureNow(now, swapNow, was, pictureAlpha, empty, fade.value, scale, sweep, dx)
        } else {
            drawPictureNow(now, swapNow, was, pictureAlpha, empty, fade.value, scale, sweep, dx)
        }
        shades?.let { f -> faded(shadesAlpha) { f(this, size) } }
        over?.invoke(this, size)
    }
}

/** The picture's size when Backdrop motion is off or the page stands still. */
private const val STILL_ZOOM = 1.04f

/** Backdrop motion: from 1.08 to 1.0 times and back, 30 s each way at an even pace. */
private const val SLOW_FROM = 1.08f
private const val SLOW_TO = 1.0f
private const val SLOW_MS = 30_000L

/**
 * How often Backdrop motion moves the picture: 5 times a second. It moves about 5 px a second on a 1080p screen, so
 * each step is about a pixel, smoothed by the picture's filtering. Every frame (as before, an infinite transition)
 * kept the whole page and every glass over it redrawing 60 times a second while Home stood still: about 90 % of a
 * core on his AM9 Pro and 68 % on the Shield (21 Dec 2026). At 10 a second that fell to about 18 % and 10 %, but the
 * AM9 Pro took 31 ms to draw each of those frames, so the steps are halved again.
 */
private const val SLOW_STEP_MS = 200L

/**
 * The picture's zoom while Backdrop motion is on, stepped every [SLOW_STEP_MS]. Read only when drawing, so a step
 * redraws the page without composing it again. Frame times keep it still while the app is in the background, and with
 * Android's animations off (CI's emulators) it stands at the end, as the infinite transition did.
 */
@Composable
private fun rememberSlowMovement(): MutableFloatState {
    val zoom = remember { mutableFloatStateOf(SLOW_FROM) }
    LaunchedEffect(Unit) {
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
            zoom.floatValue = SLOW_TO
            return@LaunchedEffect
        }
        val start = withFrameMillis { it }
        while (true) {
            val t = ((withFrameMillis { it } - start) % (2 * SLOW_MS)).toFloat() / SLOW_MS
            val k = if (t <= 1f) t else 2f - t
            zoom.floatValue = SLOW_FROM + (SLOW_TO - SLOW_FROM) * k
            delay(SLOW_STEP_MS)
        }
    }
    return zoom
}

/** How [PicturePage] grows its picture: [scale] about [pivot], then [dy] px down (less than 0: up). */
class PictureGrow(val scale: Float, val pivot: Offset, val dy: Float)

/** The picture (and the one before it) as [PicturePage] draws it now. */
private fun DrawScope.drawPictureNow(
    now: ImageBitmap?, swapNow: Boolean, was: ImageBitmap?, pictureAlpha: Float, empty: DrawScope.() -> Unit,
    fade: Float, scale: Float, sweep: Int, dx: Float,
) {
    if (pictureAlpha < 0.999f) {
        faded(pictureAlpha) { drawPicturePart(now, empty, fade, scale, sweep, was, dx) }
    } else if (now == null) {
        empty()
    } else {
        val t = if (swapNow) 1f else fade
        val rect = coverRect(IntSize(now.width, now.height), size, scale).panned(dx, size)
        if (sweep != 0 && !swapNow) {
            // the turn: the old picture drifts under, the new one pushes in from the side, both opaque
            was?.let { drawPicture(it, coverRect(IntSize(it.width, it.height), size, scale).translate(-sweep * size.width * SWEEP_DRIFT * t, 0f)) }
            drawPicture(now, rect.translate(sweep * size.width * (1f - t), 0f))
        } else {
            was?.let { drawPicture(it, coverRect(IntSize(it.width, it.height), size, scale).panned(dx, size)) }
            drawPicture(now, rect, alpha = if (was != null) t else 1f)
        }
    }
}

/** The picture as PicturePage draws it, for the faded case (Home's trailer under it). */
private fun DrawScope.drawPicturePart(now: ImageBitmap?, empty: DrawScope.() -> Unit, t: Float, scale: Float, sweep: Int, before: ImageBitmap?, dx: Float = 0f) {
    if (now == null) {
        empty()
        return
    }
    val rect = coverRect(IntSize(now.width, now.height), size, scale).panned(dx, size)
    before?.let { drawPicture(it, coverRect(IntSize(it.width, it.height), size, scale).translate(-sweep * size.width * SWEEP_DRIFT * t, 0f).panned(dx, size)) }
    drawPicture(now, if (sweep != 0) rect.translate(sweep * size.width * (1f - t), 0f) else rect, alpha = if (before != null && sweep == 0) t else 1f)
}

/** Draws [block] at [a] strength as one layer (nothing at 0, as it is at 1). */
private inline fun DrawScope.faded(a: Float, block: DrawScope.() -> Unit) {
    if (a >= 0.999f) {
        block()
        return
    }
    if (a <= 0.001f) return
    drawIntoCanvas { c ->
        c.saveLayer(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { alpha = a })
        block()
        c.restore()
    }
}

/**
 * [picture] made small ([width] pixels across) by halving it step by step, each step averaging four pixels: drawn
 * back over a page with its filtering, it is the picture heavily blurred (Rows only's background), on every Android
 * version (Compose's blur needs Android 12; his Shield has 11) and for the cost of one small picture.
 */
fun blurredSmall(picture: ImageBitmap, width: Int = 48): ImageBitmap {
    var now = picture
    val paint = androidx.compose.ui.graphics.Paint().apply { filterQuality = FilterQuality.Low }
    while (now.width > width * 2 - 1) {
        val w = maxOf(width, now.width / 2)
        val h = maxOf(1, now.height * w / now.width)
        val next = ImageBitmap(w, h)
        androidx.compose.ui.graphics.Canvas(next).drawImageRect(now, IntOffset.Zero, IntSize(now.width, now.height), IntOffset.Zero, IntSize(w, h), paint)
        now = next
    }
    return now
}
