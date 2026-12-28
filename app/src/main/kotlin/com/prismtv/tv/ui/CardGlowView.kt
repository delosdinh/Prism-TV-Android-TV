package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.looks.CardGlow
import com.prismtv.design.motion.growSpec
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The glows made so far, by shape and picture: the newest [KEEP] kept. Snapshot state, so the glow shows, and the
 * card's black shadow steps back ([Card]), as soon as it is made.
 */
internal object Glows {
    private const val KEEP = 48
    private val made = mutableStateMapOf<String, ImageBitmap>()
    private val order = ArrayDeque<String>()

    fun key(url: String, kind: CardGlow.Kind): String = kind.name + "|" + url

    operator fun get(key: String): ImageBitmap? = made[key]

    fun put(key: String, glow: ImageBitmap) {
        made[key] = glow
        order.remove(key)
        order.addLast(key)
        while (order.size > KEEP) made.remove(order.removeFirst())
    }
}

internal fun glowKind(shape: Shape): CardGlow.Kind = when (shape) {
    Shape.LANDSCAPE -> CardGlow.LANDSCAPE
    Shape.BIG -> CardGlow.BIG
    else -> CardGlow.POSTER
}

/** True while [t]'s card in [shape] has its glow made (its black shadow then falls back). */
@Composable
internal fun hasGlow(t: Title, shape: Shape): Boolean = hasGlow(cardUrl(t, shape), glowKind(shape))

/** True while the picture at [url] has its glow made for a card of [kind]. */
@Composable
internal fun hasGlow(url: String, kind: CardGlow.Kind): Boolean {
    if (LocalLook.current.lite) return false
    return url.isNotEmpty() && Glows[Glows.key(url, kind)] != null
}

/**
 * How dark a focused card's black shadow is, 0..1: it falls back to [CardGlow.SHADOW_WITH_GLOW] while the card's glow
 * (of the picture at [url], a card of [kind]) shows under it, as Home's cards' do.
 */
@Composable
internal fun glowShade(focused: Boolean, url: String, kind: CardGlow.Kind): Float {
    val glowing = focused && hasGlow(url, kind)
    val shade by animateFloatAsState(
        if (glowing) CardGlow.SHADOW_WITH_GLOW else 1f, tween(if (glowing) CardGlow.RISE_MS else CardGlow.FALL_MS), label = "cardShade",
    )
    return shade
}

/** A round picture's glow ([GlowUnder]): a face or an artist, [d] across, growing to [growTo]. */
@Composable
internal fun FaceGlow(url: String, pictureWidth: Int, focused: Boolean, d: Dp, growTo: Float, modifier: Modifier = Modifier) =
    GlowUnder(url, glowKind(d, d, d / 2, growTo), pictureWidth, focused, d, d, growTo, modifier)

/** The glow's kind for a card [w] x [h] dp with [corner] corners, growing to [grow] (1080p px are 2 a dp). */
internal fun glowKind(w: Dp, h: Dp, corner: Dp, grow: Float): CardGlow.Kind =
    CardGlow.kind((w.value * 2).roundToInt(), (h.value * 2).roundToInt(), corner.value * 2, grow)

/**
 * Under a card, drawn before the cards of its row or grid so it lies behind its neighbours (the skin draws it on the
 * page under the rows: gen_skin.home_glow, cardfx.page_glow): the focused card's glow in its own picture's colours
 * ([CardGlow]). It reaches beyond the card all round by the skin's 80 px on a card of the skin's size, scaled with
 * the card's width as the skin's pages do, grows with the card (the same spring) and fades in over 220 ms, out over
 * 140. Not in Lite mode. [modifier] places it where the card is.
 */
@Composable
internal fun CardGlowUnder(t: Title, shape: Shape, focused: Boolean, size: CardSize, modifier: Modifier = Modifier) {
    if (LocalLook.current.lite) return
    GlowUnder(cardUrl(t, shape), glowKind(shape), cardPictureWidth(shape, size), focused, size.w, size.h, size.grow, modifier)
}

/**
 * The glow under any card ([CardGlowUnder]'s, for a picture at [url] asked at [pictureWidth] px): [w] x [h] dp at
 * rest, growing to [growTo] with the card. Music's square and round art, the title page's episodes and Upcoming's
 * cards have it too (Trung, 28 Dec 2026: the same focus on every page).
 */
@Composable
internal fun GlowUnder(url: String, kind: CardGlow.Kind, pictureWidth: Int, focused: Boolean, w: Dp, h: Dp, growTo: Float, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    if (look.lite) return
    val fade by animateFloatAsState(if (focused) 1f else 0f, tween(if (focused) CardGlow.RISE_MS else CardGlow.FALL_MS), label = "glowFade")
    val grow by animateFloatAsState(if (focused) growTo else 1f, growSpec(focused, look.focusSway), label = "glowGrow")
    if (!focused && fade <= 0.001f) return
    if (url.isEmpty()) return
    val glow = rememberGlow(url, kind, pictureWidth) ?: return
    // the skin's pad is in px of its own card; on a card of another size it scales with the width (cardfx.page_glow)
    val pad = 40.dp * (w.value / (kind.w / 2f))
    Canvas(modifier.size(w, h)) {
        val p = pad.toPx()
        scale(grow, pivot = center) {
            drawImage(
                glow,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(glow.width, glow.height),
                dstOffset = IntOffset((-p).roundToInt(), (-p).roundToInt()),
                dstSize = IntSize((this.size.width + 2 * p).roundToInt(), (this.size.height + 2 * p).roundToInt()),
                alpha = fade.coerceIn(0f, 1f),
            )
        }
    }
}

/** The glow of the picture at [url] for a card of [kind]: made off the main thread from the card's own picture. */
@Composable
private fun rememberGlow(url: String, kind: CardGlow.Kind, width: Int): ImageBitmap? {
    val key = Glows.key(url, kind)
    val picture = rememberPicture(url, width)
    val made = Glows[key]
    LaunchedEffect(key, picture) {
        if (Glows[key] != null || picture == null) return@LaunchedEffect
        val glow = withContext(Dispatchers.Default) { runCatching { makeGlow(picture, kind) }.getOrNull() }
        if (glow != null) Glows.put(key, glow)
    }
    return made
}

private fun makeGlow(picture: ImageBitmap, kind: CardGlow.Kind): ImageBitmap? {
    val w = picture.width
    val h = picture.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    picture.readPixels(pixels)
    val glow = CardGlow.glow(CardGlow.picture(pixels, w, h, kind), kind)
    return bitmapOf(glow, kind.maskW, kind.maskH)
}

/** An ImageBitmap of [argb] ([w] x [h], 0xAARRGGBB): a row's runs of one colour drawn as one rectangle each. */
private fun bitmapOf(argb: IntArray, w: Int, h: Int): ImageBitmap {
    val bitmap = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply {
        blendMode = BlendMode.Src
        isAntiAlias = false
    }
    for (y in 0 until h) {
        var x = 0
        while (x < w) {
            val c = argb[y * w + x]
            var end = x + 1
            while (end < w && argb[y * w + end] == c) end++
            if ((c ushr 24) != 0) {
                paint.color = Color(c)
                canvas.drawRect(x.toFloat(), y.toFloat(), end.toFloat(), y + 1f, paint)
            }
            x = end
        }
    }
    return bitmap
}
