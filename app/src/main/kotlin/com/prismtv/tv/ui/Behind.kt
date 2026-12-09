package com.prismtv.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.GlassPlatform
import com.prismtv.design.glass.LIQUID_SIGMA_DP
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.glass.liquidSaturation
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.theme.LocalLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Glass over a page (the keyboard, pop-ups, menus, the Control Centre) sees the page that is really behind it,
 * blurred: everything [page] draws (its picture, rows, words and glass), not only the page's picture.
 *
 * Android 12 and later blur that live. Android 11 and older (the Shield) cannot: while [open], a small picture of
 * the page is taken the launcher's way ([GlassPlatform.pagePicture], its PR 37) and blurred as Home's stills are
 * ([StillsFor]: the same blurs and colour lift); until the first is ready the glass over it is tinted only.
 */
@Composable
fun GlassOver(
    open: Boolean,
    modifier: Modifier = Modifier.fillMaxSize(),
    page: @Composable () -> Unit,
    over: @Composable () -> Unit,
) {
    val behind = rememberBackdrop(LocalLook.current.blurLevel)
    remember(behind) { behind.hasPicture = GlassPlatform.liveBlur }
    Box(modifier) {
        Box(Modifier.fillMaxSize().backdropSource(behind)) { page() }
        if (!GlassPlatform.liveBlur) PagePictures(behind, open)
        CompositionLocalProvider(LocalBackdrop provides behind) { over() }
    }
}

/** How often the page is looked at again while glass is over it, and how soon a changed page is blurred again. */
private const val LOOK_MS = 500L
private const val SETTLED_MS = 1_200L
private const val BLUR_EVERY_MS = 1_500L

/**
 * Android 11: pictures of the page behind [behind]'s glass while [open]. The page is looked at every half second
 * (cheap: drawn small on the GPU and read back off the main thread); it is blurred again only when it changed, at
 * once while the page settles after opening (its own fades), then at most every 1.5 s.
 */
@Composable
private fun PagePictures(behind: Backdrop, open: Boolean) {
    val blur = LocalEnv.current.still ?: return
    val density = LocalDensity.current
    val look = LocalLook.current
    val level = look.blurLevel
    val saturation = liquidSaturation(look)
    LaunchedEffect(open, level, saturation) {
        // Closed: the last stills stay for the glass fading out.
        if (!open) return@LaunchedEffect
        behind.hasPicture = false
        val opened = now()
        var lastSum: Long? = null
        var lastBlur = 0L
        while (true) {
            val shot = GlassPlatform.pagePicture(behind.sharp, 480, density)
            if (shot != null) {
                val t = now()
                val sum = withContext(Dispatchers.Default) { sumOf(shot) }
                val settling = t - opened < SETTLED_MS
                if (sum != lastSum && (settling || lastSum == null || t - lastBlur >= BLUR_EVERY_MS)) {
                    val (liquid, frosted) = withContext(Dispatchers.Default) {
                        // Liquid Glass's blur: 10 dp = 20 px at 1080p = 5 px at 480; the Frosted steps' at the level
                        blur(shot, LIQUID_SIGMA_DP * 2f / 4f, saturation) to blur(shot, level.sigmaAt480, level.saturation)
                    }
                    behind.stillLiquid = liquid
                    behind.stillFrosted = frosted
                    behind.stillRect = Rect(0f, 0f, behind.size.width.toFloat(), behind.size.height.toFloat())
                    behind.hasPicture = true
                    lastSum = sum
                    lastBlur = t
                }
            }
            delay(LOOK_MS)
        }
    }
}

private fun now(): Long = System.nanoTime() / 1_000_000

/** A quick fingerprint of a small picture, to tell whether the page changed since the last one. */
private fun sumOf(picture: ImageBitmap): Long {
    val px = IntArray(picture.width * picture.height)
    picture.readPixels(px)
    var h = 1125899906842597L
    for (p in px) h = 31 * h + p
    return h
}
