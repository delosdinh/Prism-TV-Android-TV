package com.prismtv.design.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.LookState
import com.prismtv.design.theme.LocalLook

/**
 * What glass stands on: the page's picture with its shades, as the page draws it ([backdropSource]), and two
 * blurred copies of it, one for Liquid Glass and one for the Frosted steps.
 *
 * Android 12 and later blur the recorded picture live (RenderEffect). Android 11 and older (the Shield) cannot, so
 * the page gives a still made beforehand the Kodi way ([com.prismtv.core.looks.StillBlur]): glass then draws the
 * still where the page's picture stands ([stillRect]) and the page's [shades] over it.
 */
@Stable
class Backdrop internal constructor(
    val sharp: GraphicsLayer,
    val liquidBlur: GraphicsLayer,
    val frostedBlur: GraphicsLayer,
) {
    /** Where the page's picture is drawn, in the screen's pixels (most pages: the whole screen; a preview: its box). */
    var origin by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize(1920, 1080))

    /** Android 11 and older: the page's picture blurred beforehand, for Liquid Glass and for the Frosted steps. */
    var stillLiquid by mutableStateOf<ImageBitmap?>(null)
    var stillFrosted by mutableStateOf<ImageBitmap?>(null)

    /**
     * Where the page draws its picture's whole 16:9 frame, in the page's own pixels (Home: 8 % larger than the
     * screen and zooming slowly; a preview: cropped to its box). Glass draws a still there.
     */
    var stillRect by mutableStateOf(Rect.Zero)

    /** The page's shades over its picture (drawn over the page's size), which glass redraws over a still. */
    var shades: (DrawScope.(page: Size) -> Unit)? by mutableStateOf(null)

    /** A film plays behind the page: glass is tinted only (nothing can be read back from the video layer). */
    var overVideo by mutableStateOf(false)

    /** Whether the page has a picture (glass over no picture is tinted only). */
    var hasPicture by mutableStateOf(false)
}

/** The page's backdrop for the glass on it; null where a page has none (glass is then tinted only). */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Liquid Glass blurs what is inside it this much: 20 px at 1080p in the Kodi skin (prismtv/lens.py BLUR). */
const val LIQUID_SIGMA_DP = 10f

/** And lifts its colour this much (lens.py SATURATE). */
const val LIQUID_SATURATION = 1.22f

/** Prism TV Launcher's Liquid Glass lifts colour more (its glass/Glass.kt LiquidSaturation): the A side of the lens. */
const val LAUNCHER_LIQUID_SATURATION = 1.45f
val LauncherLiquidSaturation: ColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(LAUNCHER_LIQUID_SATURATION) })

/** The colour lift of Liquid Glass's blurred copy, as the look's lens choice says ([DesignChoice.LIQUID_LENS]). */
fun liquidSaturation(look: LookState): Float =
    if (look.choices.launcher(DesignChoice.LIQUID_LENS)) LAUNCHER_LIQUID_SATURATION else LIQUID_SATURATION

/**
 * Android's blur takes a radius and turns it into a Gaussian's sigma as `0.57735 r + 0.5` (Skia's
 * ConvertRadiusToSigma): the radius that gives [sigmaPx].
 */
fun blurRadiusFor(sigmaPx: Float): Float = ((sigmaPx - 0.5f) / 0.57735f).coerceAtLeast(0f)

/**
 * Colour lifted as Pillow's `ImageEnhance.Color` does it (the Kodi add-on's stills): blended away from Pillow's grey
 * (ITU-R 601-2 luma) by [s].
 */
fun pillowSaturation(s: Float): ColorFilter {
    val lr = 0.299f
    val lg = 0.587f
    val lb = 0.114f
    val k = 1f - s
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                k * lr + s, k * lg, k * lb, 0f, 0f,
                k * lr, k * lg + s, k * lb, 0f, 0f,
                k * lr, k * lg, k * lb + s, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )
}

/** The backdrop of a page, its blurs set for the blur level (Settings › Appearance › Settings background). */
@Composable
fun rememberBackdrop(level: BlurLevel): Backdrop {
    val sharp = rememberGraphicsLayer()
    val liquid = rememberGraphicsLayer()
    val frosted = rememberGraphicsLayer()
    val backdrop = remember(sharp, liquid, frosted) { Backdrop(sharp, liquid, frosted) }
    val density = LocalDensity.current.density
    val deepLens = LocalLook.current.choices.launcher(DesignChoice.LIQUID_LENS)
    SideEffect {
        if (GlassPlatform.liveBlur) {
            val rl = blurRadiusFor(LIQUID_SIGMA_DP * density)
            liquid.renderEffect = BlurEffect(rl, rl, TileMode.Clamp)
            liquid.colorFilter = if (deepLens) LauncherLiquidSaturation else pillowSaturation(LIQUID_SATURATION)
            val rf = blurRadiusFor(level.sigmaDp * density)
            frosted.renderEffect = BlurEffect(rf, rf, TileMode.Clamp)
            frosted.colorFilter = if (level.saturation != 1f) pillowSaturation(level.saturation) else null
        }
    }
    return backdrop
}

/**
 * Records what this node draws (the page's picture and shades, drawn over the whole screen) as [backdrop]'s picture
 * and draws it. The blurred copies are re-rendered only in frames where some glass draws them.
 */
fun Modifier.backdropSource(backdrop: Backdrop): Modifier = this
    .onGloballyPositioned {
        backdrop.origin = it.positionInRoot()
        backdrop.size = it.size
    }
    .drawWithContent {
        val layer = backdrop.sharp
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        if (GlassPlatform.liveBlur) {
            backdrop.liquidBlur.record { drawLayer(layer) }
            backdrop.frostedBlur.record { drawLayer(layer) }
        }
    }
