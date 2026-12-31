package com.prismtv.design.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.GlassRecipes
import com.prismtv.core.looks.LookState
import com.prismtv.core.looks.ShrinkBlur
import com.prismtv.design.theme.LocalLook
import kotlin.math.roundToInt

/**
 * What glass stands on: the page's picture with its shades, as the page draws it ([backdropSource]), and two
 * blurred copies of it, one for Liquid Glass and one for the Frosted steps, both live.
 *
 * Android 12 and later blur the recorded picture with their own live blur (RenderEffect). Android 11 and older (the
 * Shield) have none, so the graphics chip blurs it live another way: the page drawn smaller and smaller, then larger
 * again ([ShrinkBlur]: steps chosen to spread as far as the Kodi skin's Gaussian).
 */
@Stable
class Backdrop internal constructor(
    val sharp: GraphicsLayer,
    val liquidBlur: GraphicsLayer,
    val frostedBlur: GraphicsLayer,
    private val context: GraphicsContext,
) {
    /** Where the page's picture is drawn, in the screen's pixels (most pages: the whole screen; a preview: its box). */
    var origin by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize(1920, 1080))

    /** A film plays behind the page: glass is tinted only (nothing can be read back from the video layer). */
    var overVideo by mutableStateOf(false)

    /** Whether the page has a picture (glass over no picture is tinted only). */
    var hasPicture by mutableStateOf(false)

    // Android 11 and older: each blur's sigma in pixels and its colour lift (rememberBackdrop sets them)
    internal var liquidSigma = 20f
    internal var frostedSigma = 48f
    internal var liquidLift: ColorFilter? = null
    internal var frostedLift: ColorFilter? = null
    private val liquidSteps = Shrunk()
    private val frostedSteps = Shrunk()

    /** Android 11 and older: both blurred copies recorded from [sharp], [full] pixels in size. */
    internal fun DrawScope.recordShrunk(full: IntSize) {
        with(liquidSteps) { record(context, sharp, full, liquidSigma, liquidLift, liquidBlur) }
        with(frostedSteps) { record(context, sharp, full, frostedSigma, frostedLift, frostedBlur) }
    }

    internal fun release() {
        liquidSteps.release(context)
        frostedSteps.release(context)
    }

    /**
     * The mean brightness (0..255, Rec. 601 luma, as Pillow's "L") of the page's picture inside [box] (pixels, in the
     * page's picture from its [origin]), read from a copy [MEASURE] px wide; null over a film, with no picture, or when
     * it cannot be read. For the long-press menu's Clear glass under white words (MenuCell.readableDim).
     */
    suspend fun meanLuma(box: Rect): Float? {
        if (overVideo || !hasPicture || box.width < 1f || box.height < 1f) return null
        val w = MEASURE
        val h = (MEASURE * box.height / box.width).roundToInt().coerceIn(1, MEASURE * 4)
        val layer = context.createGraphicsLayer()
        return try {
            layer.record(Density(1f), LayoutDirection.Ltr, IntSize(w, h)) {
                scale(w / box.width, h / box.height, pivot = Offset.Zero) {
                    translate(-box.left, -box.top) { drawLayer(sharp) }
                }
            }
            val px = GlassPlatform.pixels(layer.toImageBitmap()) ?: return null
            if (px.isEmpty()) return null
            var sum = 0.0
            for (c in px) {
                val a = (c ushr 24 and 0xFF) / 255.0
                sum += a * ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000.0
            }
            (sum / px.size).toFloat()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            context.releaseGraphicsLayer(layer)
        }
    }

    /** (Kodi 0.99.147 / 0.99.155) The page's picture on a coarse grid, for [lightest]; null until read or with no picture. */
    private var light by mutableStateOf<LightMap?>(null)
    private var lightAt = Long.MIN_VALUE / 2
    private val lightLock = kotlinx.coroutines.sync.Mutex()

    private class LightMap(val w: Int, val h: Int, val px: IntArray, val of: IntSize)

    /**
     * Reads the page's picture again ([LIGHT_W] px across) when the last reading is older than [LIGHT_MS] ([nowMs]); the
     * glass that asks for it ([GlassRecipes.brightDim]) shares one reading. Nothing over a film or with no picture.
     */
    suspend fun readLight(nowMs: Long) {
        if (overVideo || !hasPicture) {
            light = null
            return
        }
        if (nowMs - lightAt < LIGHT_MS) return
        lightLock.lock()
        try {
            if (nowMs - lightAt < LIGHT_MS) return
            lightAt = nowMs
            val of = size
            if (of.width < 1 || of.height < 1) return
            val w = LIGHT_W
            val h = (LIGHT_W * of.height / of.width.toFloat()).roundToInt().coerceIn(1, LIGHT_W)
            val layer = context.createGraphicsLayer()
            try {
                layer.record(Density(1f), LayoutDirection.Ltr, IntSize(w, h)) {
                    scale(w / of.width.toFloat(), h / of.height.toFloat(), pivot = Offset.Zero) { drawLayer(sharp) }
                }
                val px = GlassPlatform.pixels(layer.toImageBitmap())
                if (px != null && px.size >= w * h) light = LightMap(w, h, px, of)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // no reading: the glass stays undimmed
            } finally {
                context.releaseGraphicsLayer(layer)
            }
        } finally {
            lightLock.unlock()
        }
    }

    /**
     * The relative luminance (0..1) of the lightest part of [box] (the page's pixels, from its [origin]), its parts a
     * 4 x 2 grid as the add-on's blur.brightness; null before a reading. A state read: glass redraws when it changes.
     */
    fun lightest(box: Rect): Float? {
        val m = light ?: return null
        if (box.width < 1f || box.height < 1f) return null
        val sx = m.w / m.of.width.toFloat()
        val sy = m.h / m.of.height.toFloat()
        var most = 0f
        for (gy in 0 until 2) for (gx in 0 until 4) {
            val x0 = ((box.left + box.width * gx / 4f) * sx).toInt().coerceIn(0, m.w - 1)
            val x1 = ((box.left + box.width * (gx + 1) / 4f) * sx).toInt().coerceIn(x0 + 1, m.w)
            val y0 = ((box.top + box.height * gy / 2f) * sy).toInt().coerceIn(0, m.h - 1)
            val y1 = ((box.top + box.height * (gy + 1) / 2f) * sy).toInt().coerceIn(y0 + 1, m.h)
            var r = 0f
            var g = 0f
            var b = 0f
            var n = 0
            for (y in y0 until y1) for (x in x0 until x1) {
                val c = m.px[y * m.w + x]
                val a = (c ushr 24 and 0xFF) / 255f
                r += (c shr 16 and 0xFF) * a
                g += (c shr 8 and 0xFF) * a
                b += (c and 0xFF) * a
                n++
            }
            if (n > 0) most = maxOf(most, GlassRecipes.relativeLuminance(r / n, g / n, b / n))
        }
        return most
    }

    companion object {
        /** How many pixels across [meanLuma] reads. */
        const val MEASURE = 48

        /** How many pixels across [readLight] reads the page, and how often (ms) at most. */
        const val LIGHT_W = 96
        const val LIGHT_MS = 1_500L
    }
}

/**
 * One live blur on Android 11 and older ([ShrinkBlur]): the page halved [ShrinkBlur.Steps.count] times and once more,
 * each copy a layer of its own (the chip blends pixels as it shrinks them); at the smallest size the last two are
 * blended ([ShrinkBlur.Steps.mix]); then enlarged step by step, the last step drawn at the page's size wherever
 * glass draws the blurred copy.
 */
private class Shrunk {
    private val layers = ArrayList<GraphicsLayer>()

    fun DrawScope.record(context: GraphicsContext, source: GraphicsLayer, full: IntSize, sigmaPx: Float, lift: ColorFilter?, out: GraphicsLayer) {
        if (full.width <= 0 || full.height <= 0) return
        val steps = ShrinkBlur.stepsFor(sigmaPx, full.width)
        val n = steps.count
        // n + 1 copies down, the blend, n - 1 copies up
        while (layers.size < 2 * n + 1) {
            layers += context.createGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
        }
        fun at(k: Int) = IntSize(steps.size(full.width, k), steps.size(full.height, k))
        var from = source
        var fromSize = full
        for (k in 1..n + 1) {
            drawInto(layers[k - 1], at(k), from, fromSize)
            from = layers[k - 1]
            fromSize = at(k)
        }
        val base = layers[n - 1]
        val deeper = layers[n].apply { alpha = 1f - steps.mix }
        var up = layers[n + 1].apply {
            colorFilter = null
            alpha = 1f
        }
        up.record(at(n)) {
            drawLayer(base)
            scale(at(n).width / at(n + 1).width.toFloat(), at(n).height / at(n + 1).height.toFloat(), pivot = Offset.Zero) { drawLayer(deeper) }
        }
        var upSize = at(n)
        var next = n + 2
        for (k in n - 1 downTo 1) {
            val layer = layers[next++]
            drawInto(layer, at(k), up, upSize)
            up = layer
            upSize = at(k)
        }
        up.colorFilter = lift
        val last = up
        val lastSize = upSize
        out.record(full) {
            scale(full.width / lastSize.width.toFloat(), full.height / lastSize.height.toFloat(), pivot = Offset.Zero) { drawLayer(last) }
        }
    }

    /** [from] ([fromSize]) drawn into [layer] at [size]. */
    private fun DrawScope.drawInto(layer: GraphicsLayer, size: IntSize, from: GraphicsLayer, fromSize: IntSize) {
        layer.colorFilter = null
        layer.alpha = 1f
        layer.record(size) {
            scale(size.width / fromSize.width.toFloat(), size.height / fromSize.height.toFloat(), pivot = Offset.Zero) { drawLayer(from) }
        }
    }

    fun release(context: GraphicsContext) {
        layers.forEach { context.releaseGraphicsLayer(it) }
        layers.clear()
    }
}

/** The page's backdrop for the glass on it; null where a page has none (glass is then tinted only). */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * The whole Home screen (its picture, rows and bar) as Settings-type pages see it behind them, blurred as Prism TV
 * Launcher's Settings ([com.prismtv.core.looks.DesignChoice.SETTINGS_BACKDROP]); null where nothing records it.
 */
val LocalHomeScene = staticCompositionLocalOf<Backdrop?> { null }

/**
 * How far Prism TV Launcher blurs what is behind its Settings on Android 11 and older (the Shield), as a Gaussian's
 * spread in dp: a picture of Home 192 px wide box-blurred 3 px three times (its glass/Glass.kt SnapWidth, SnapRadius;
 * data Blur.blur), sigma sqrt(3 x 48 / 12) = 3.46 px there, 34.6 px at 1920 px. Android 12 and later blur live at the
 * step's radius ([com.prismtv.core.looks.BlurLevel.launcherRadiusDp]).
 */
const val LAUNCHER_SNAP_SIGMA_DP = 17.3f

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

/**
 * The backdrop of a page, its blurs set for the blur level (Settings › Appearance › Settings background). [launcher]:
 * the Frosted copy blurred as Prism TV Launcher blurs what is behind its Settings (its uiBlurRadius and uiSaturation:
 * the radius handed to Android's blur as it is, the colour lifted with Android's own saturation matrix).
 */
@Composable
fun rememberBackdrop(level: BlurLevel, launcher: Boolean = false): Backdrop {
    val sharp = rememberGraphicsLayer()
    val liquid = rememberGraphicsLayer()
    val frosted = rememberGraphicsLayer()
    val context = LocalGraphicsContext.current
    val backdrop = remember(sharp, liquid, frosted, context) { Backdrop(sharp, liquid, frosted, context) }
    DisposableEffect(backdrop) { onDispose { backdrop.release() } }
    val density = LocalDensity.current.density
    val look = LocalLook.current
    val deepLens = look.choices.launcher(DesignChoice.LIQUID_LENS)
    // (Trung, 31 Dec 2026: the launcher's frost) the look's Frosted glass on a page blurs as the launcher's Home glass:
    // 34 dp, colours as they are. Pop-ups on the page share that copy. Settings' own backdrop ([launcher]) keeps its step.
    val homeFrost = !launcher && GlassRecipes.launcherFrost(look.material, look.choices)
    SideEffect {
        val liquidLift = if (deepLens) LauncherLiquidSaturation else pillowSaturation(LIQUID_SATURATION)
        val frostedLift = when {
            homeFrost -> null
            launcher -> if (level.saturation > 1.01f) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(level.saturation) }) else null
            level.saturation != 1f -> pillowSaturation(level.saturation)
            else -> null
        }
        val radiusDp = if (homeFrost) GlassRecipes.LAUNCHER_FROST_RADIUS_DP else level.launcherRadiusDp
        val frostedSigmaDp = if (launcher || homeFrost) (0.57735f * radiusDp * density + 0.5f) / density else level.sigmaDp
        if (GlassPlatform.liveBlur) {
            val rl = blurRadiusFor(LIQUID_SIGMA_DP * density)
            liquid.renderEffect = BlurEffect(rl, rl, TileMode.Clamp)
            liquid.colorFilter = liquidLift
            val rf = if (launcher || homeFrost) radiusDp * density else blurRadiusFor(level.sigmaDp * density)
            frosted.renderEffect = BlurEffect(rf, rf, TileMode.Clamp)
            frosted.colorFilter = frostedLift
        } else {
            backdrop.liquidSigma = LIQUID_SIGMA_DP * density
            // (Trung, 31 Dec 2026: "the blur of settings background is better in the launcher") Android 11 and older
            // can't blur live, and there the launcher's Settings stand on one picture of Home blurred the same at every
            // step, its colours as they are ([LAUNCHER_SNAP_SIGMA_DP]); only the veil follows the step
            backdrop.frostedSigma = (if (launcher) LAUNCHER_SNAP_SIGMA_DP else frostedSigmaDp) * density
            backdrop.liquidLift = liquidLift
            backdrop.frostedLift = if (launcher) null else frostedLift
        }
    }
    return backdrop
}

/**
 * Records what this node draws (the page's picture and shades, drawn over the whole screen) as [backdrop]'s picture
 * and draws it, and both blurred copies from it. They are rendered only in frames where some glass draws them.
 * [show] false: recorded only, never shown itself (the player's small copy of the video, which only the glass over the
 * video shows, blurred).
 */
fun Modifier.backdropSource(backdrop: Backdrop, show: Boolean = true): Modifier = this
    .onGloballyPositioned {
        backdrop.origin = it.positionInRoot()
        backdrop.size = it.size
    }
    .drawWithContent {
        val layer = backdrop.sharp
        layer.record { this@drawWithContent.drawContent() }
        if (show) drawLayer(layer)
        if (GlassPlatform.liveBlur) {
            backdrop.liquidBlur.record { drawLayer(layer) }
            backdrop.frostedBlur.record { drawLayer(layer) }
        } else {
            val full = IntSize(size.width.roundToInt(), size.height.roundToInt())
            with(backdrop) { recordShrunk(full) }
        }
    }
