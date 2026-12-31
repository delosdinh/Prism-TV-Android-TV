package com.prismtv.design.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.GlassRecipes
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.color
import com.prismtv.design.theme.tint
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * What Liquid Glass shows inside it. Clear and Thin Liquid Glass are always sharp, bent only at the rim (Apple's clear glass);
 * Liquid Glass is blurred (Apple's regular glass; the Kodi skin's, prismtv/lens.py) unless its design choice says
 * sharp, the launcher's ([DesignChoice.LIQUID_INSIDE]).
 */
enum class LiquidInside { BLURRED, SHARP }

/**
 * Glass in the Material design and Material colour chosen (Settings › Appearance), three layers in every step but
 * Opaque, as the Kodi skin draws them since 0.99.109:
 *
 *  1. the blurred picture of what lies behind it ([LocalBackdrop]): Liquid steps blur it a little and bend it at
 *     the rim like thick glass (Android 13 and later: the launcher's lens shader; before: a band of the backdrop
 *     drawn larger at the rim); Frosted steps blur it flat, as the launcher (34 dp, [GlassRecipes.launcherFrost])
 *     or at the blur level;
 *  2. the step's tint ([GlassRecipes.fill]);
 *  3. its rim: the launcher's (Liquid: its edge light and specular; Frosted: its 1 dp edge alone) or the
 *     skin's ring, sheen and shade ([GlassRecipes.trim]), as the look's design choices say
 *     ([GlassRecipes.launcherRim]).
 *
 * How far Liquid Glass bends, and how much it lifts colours, also follows a design choice
 * ([DesignChoice.LIQUID_LENS]): the skin's shallow lens (prismtv/lens.py) or the launcher's deep one.
 *
 * Over a playing film, or where the page has no picture, the glass is tinted only. [material] overrides the
 * look's Material design (Settings-type pages and pop-ups always use the Frosted recipes).
 */
fun Modifier.glass(
    shape: Shape,
    role: GlassRole = GlassRole.CONTROL,
    material: MaterialDesign? = null,
    shadow: Boolean = false,
    /** Null: as the look's design choice says ([DesignChoice.LIQUID_INSIDE]). */
    inside: LiquidInside? = null,
    /** A tint of its own in place of the recipe's (the long-press menu's cells, [com.prismtv.core.looks.MenuCell]). */
    tint: Color? = null,
    /**
     * A shade over the picture seen through it, under the tint: the dim a page lays over the screen, which the
     * glass on that page sees too (the Control Centre's: the skin darkens its pieces as it darkens the screen).
     */
    veil: Color? = null,
    /**
     * (Kodi 0.99.146) The picture seen through it drawn through this colour filter, in place of [veil] and [tint] (the
     * long-press menu's Light glass, [com.prismtv.core.looks.MenuGlass.lightMatrix]); where no picture shows, the tint as
     * before.
     */
    pictureFilter: ColorFilter? = null,
    /**
     * (Kodi 0.99.148) A colour filter the picture goes through first, each colour clipped at 255 before [pictureFilter]
     * (white words' menu glass: a dark picture brightened, [com.prismtv.core.looks.MenuGlass.gainMatrix]).
     */
    pictureFirst: ColorFilter? = null,
): Modifier = composed {
    val look = LocalLook.current
    val backdrop = LocalBackdrop.current
    val step = material ?: look.material
    val over = backdrop?.overVideo == true
    val glassLook = look.glassLook
    val pale = !over || role == GlassRole.BAR
    val choices = look.choices
    // a [material] given is a pop-up or panel that is always frosted: it keeps its denser frost (GlassRecipes.fill)
    val fill = tint ?: GlassRecipes.fill(glassLook, step, role, pale, choices, look.appearance, overlay = material != null).color()
    val insideNow = inside ?: GlassRecipes.liquidInside(step, choices).let { if (it) LiquidInside.SHARP else LiquidInside.BLURRED }
    val deepLens = choices.launcher(DesignChoice.LIQUID_LENS)
    val trim = GlassRecipes.trim(glassLook, step, smoky = GlassRecipes.isSmoky(glassLook, role, pale))
    val edge = tint(GlassRecipes.edge(glassLook), 1f)
    val lightGlass = glassLook == GlassLook.LIGHT && pale
    val see = step.seeThrough && !over && backdrop != null && backdrop.hasPicture
    val liquid = step.liquid
    val origin = remember { mutableStateOf(Offset.Zero) }
    val boxSize = remember { mutableStateOf(Size.Zero) }
    val lensLayer = rememberGraphicsLayer()
    // (Kodi 0.99.147 / 0.99.155) glass with no tint to keep its white words readable (Clear glass, Light's Clear Frosted
    // grey): a black layer over a bright picture under it, as the add-on's pieces (GlassRecipes.brightDim)
    val dimHere = tint == null && material == null && backdrop != null && GlassRecipes.brightDim(glassLook, step, choices)
    if (dimHere && backdrop != null) {
        LaunchedEffect(backdrop) {
            while (true) {
                backdrop.readLight(System.currentTimeMillis())
                delay(Backdrop.LIGHT_MS)
            }
        }
    }
    // only the step (1, 70 % or 52.5 %) recomposes, not each move of the glass or each reading
    val keepNow by remember(dimHere, backdrop, over) {
        derivedStateOf {
            if (dimHere && backdrop != null && !over) {
                GlassRecipes.brightKeep(backdrop.lightest(Rect(origin.value - backdrop.origin, boxSize.value)))
            } else 1f
        }
    }
    val keep by animateFloatAsState(keepNow, tween(300), label = "brightDim")

    this
        .onGloballyPositioned {
            origin.value = it.positionInRoot()
            boxSize.value = Size(it.size.width.toFloat(), it.size.height.toFloat())
        }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val clip = Path().apply { addOutline(outline) }
            fun inset(by: Float): Path {
                val o = shape.createOutline(
                    Size((size.width - by * 2).coerceAtLeast(1f), (size.height - by * 2).coerceAtLeast(1f)),
                    layoutDirection, this,
                )
                return Path().apply {
                    addOutline(o)
                    translate(Offset(by, by))
                }
            }
            val minSide = minOf(size.width, size.height)
            // The Kodi skin's lens (prismtv/lens.py): the bevel 0.19 of the height, the bend reaching 0.235 of it.
            // The launcher's (its glass/Glass.kt): bevel min(16 dp, 0.42 of the side), strength min(22 dp, half of it).
            val bevel = if (deepLens) minOf(16.dp.toPx(), minSide * 0.42f) else minSide * 0.19f
            val reach = if (deepLens) minOf(22.dp.toPx(), minSide * 0.5f) else minSide * 0.235f
            val margin = reach + 4.dp.toPx()
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            val lens = if (see && liquid) {
                GlassPlatform.lensEffect(size.width, size.height, margin, radius, bevel, reach, !lightGlass)
            } else null
            val layerSize = IntSize((size.width + margin * 2).roundToInt(), (size.height + margin * 2).roundToInt())
            val rimBand = inset(bevel * 0.62f)
            // Frosted: the blur ends a hair inside the edge, under the ring (tools/backglass.py INSET, 2 px at 1080p).
            val frostClip = inset(1.dp.toPx())

            val liquidEdge = Brush.linearGradient(
                0f to edge.copy(alpha = 0.72f),
                0.30f to edge.copy(alpha = 0.18f),
                0.62f to edge.copy(alpha = 0.06f),
                1f to edge.copy(alpha = 0.42f),
                start = Offset.Zero, end = Offset(size.width, size.height),
            )
            val specular = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (lightGlass) 0.16f else 0.08f),
                0.35f to Color.Transparent,
                startY = 0f, endY = size.height,
            )
            val rimLight = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.22f),
                0.5f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.08f),
                start = Offset.Zero, end = Offset(size.width, size.height),
            )
            val ringColour = tint(trim.edgeRgb, 1f)
            val ring = Brush.verticalGradient(
                listOf(ringColour.copy(alpha = trim.edgeTop), ringColour.copy(alpha = trim.edgeBottom)),
                startY = 0f, endY = size.height,
            )
            // The launcher's rim or the skin's (GlassRecipes.launcherRim): Liquid's edge light, Frosted's 1 dp edge
            val launcherRim = GlassRecipes.launcherRim(step, choices)
            val launcherEdge = Brush.linearGradient(
                listOf(Color.White.copy(alpha = GlassRecipes.LAUNCHER_EDGE_START), Color.White.copy(alpha = GlassRecipes.LAUNCHER_EDGE_END)),
                start = Offset.Zero, end = Offset(size.width, size.height),
            )
            val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = trim.sheen), 0.55f to Color.Transparent, startY = 0f, endY = size.height)
            val shade = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = trim.shade), startY = 0f, endY = size.height)
            val shadowRings = if (shadow) softShadow(shape, size, layoutDirection, this) else emptyList()

            onDrawBehind {
                val o = origin.value

                // Where the page's picture starts, from this glass (the picture is drawn in the page's coordinates).
                val at = o - (backdrop?.origin ?: Offset.Zero)

                // The page's picture (sharp or blurred) in the page's coordinates; the caller has moved to them.
                fun DrawScope.source(blurred: Boolean, forLiquid: Boolean) {
                    val b = backdrop ?: return
                    drawLayer(if (!blurred) b.sharp else if (forLiquid) b.liquidBlur else b.frostedBlur)
                }

                // The picture under the glass, drawn [d] px smaller each side (negative: larger), about its middle.
                fun DrawScope.under(d: Float, blurred: Boolean, forLiquid: Boolean) {
                    val sx = (1f - 2f * d / size.width).coerceAtLeast(0.2f)
                    val sy = (1f - 2f * d / size.height).coerceAtLeast(0.2f)
                    withTransform({
                        if (d != 0f) scale(sx, sy, pivot = center)
                        translate(-at.x, -at.y)
                    }) { source(blurred, forLiquid) }
                }

                if (shadow) {
                    clipPath(clip, clipOp = ClipOp.Difference) {
                        shadowRings.forEach { (path, alpha) -> drawPath(path, Color.Black.copy(alpha = alpha)) }
                    }
                }
                val filtered = see && pictureFilter != null
                val first = filtered && pictureFirst != null
                if (filtered) {
                    drawIntoCanvas { c -> c.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = pictureFilter }) }
                }
                if (first) {
                    drawIntoCanvas { c -> c.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = pictureFirst }) }
                }
                if (see) {
                    val blurredInside = !liquid || insideNow == LiquidInside.BLURRED
                    if (liquid && lens != null) {
                        lensLayer.renderEffect = lens
                        // the launcher lifts the colour of what its lens shows (LiquidSaturation, x 1.45); the
                        // blurred copy already carries the lift its lens choice gives it (rememberBackdrop)
                        lensLayer.colorFilter = if (deepLens && !blurredInside) LauncherLiquidSaturation else null
                        lensLayer.record(size = layerSize) {
                            translate(-at.x + margin, -at.y + margin) { source(blurredInside, true) }
                        }
                        clipPath(clip) { translate(-margin, -margin) { drawLayer(lensLayer) } }
                    } else if (liquid) {
                        clipPath(clip) {
                            under(-reach * 0.04f, blurredInside, true)
                            clipPath(rimBand, clipOp = ClipOp.Difference) {
                                under(reach * 0.40f, blurredInside, true)
                                drawRect(rimLight)
                            }
                        }
                    } else {
                        // the launcher's rim: the blur reaches its edge, as the launcher draws it
                        clipPath(if (launcherRim) clip else frostClip) { under(0f, blurred = true, forLiquid = false) }
                    }
                }
                if (first) drawIntoCanvas { it.restore() }
                if (filtered) {
                    drawIntoCanvas { it.restore() }
                } else {
                    if (see && keep < 0.999f) drawPath(clip, Color.Black.copy(alpha = 1f - keep))
                    if (see && veil != null) drawPath(clip, veil)
                    drawPath(clip, fill)
                }
                if (liquid && launcherRim) {
                    clipPath(clip) { drawRect(specular) }
                    drawOutline(outline, liquidEdge, style = Stroke(1.3.dp.toPx()))
                } else if (launcherRim) {
                    // the launcher's frost: its edge alone (no sheen: that is its Liquid Glass's)
                    drawOutline(outline, launcherEdge, style = Stroke(GlassRecipes.LAUNCHER_EDGE_DP.dp.toPx()))
                } else {
                    clipPath(clip) {
                        if (trim.sheen > 0f) drawRect(sheen)
                        if (trim.shade > 0f) drawRect(shade)
                    }
                    drawOutline(outline, ring, style = Stroke(trim.edgeWidthDp.dp.toPx()))
                }
            }
        }
}

/**
 * The soft shadow round Liquid Glass (prismtv/lens.py SHADOW: strength 0.34, 6 px soft, 3 px down at 1080p), as
 * rings of the shape grown outwards; drawn only outside the glass, never under it.
 */
private fun softShadow(
    shape: Shape,
    size: Size,
    direction: androidx.compose.ui.unit.LayoutDirection,
    density: androidx.compose.ui.unit.Density,
): List<Pair<Path, Float>> {
    val soft = with(density) { 3.dp.toPx() }
    val drop = with(density) { 1.5.dp.toPx() }
    val steps = 6
    return (steps downTo 1).map { i ->
        val grow = soft * 2f * i / steps
        val o = shape.createOutline(Size(size.width + grow * 2, size.height + grow * 2), direction, density)
        val path = Path().apply {
            addOutline(o)
            translate(Offset(-grow, -grow + drop))
        }
        val t = i.toFloat() / steps
        path to 0.34f * exp(-t * t * 2f) / steps * 1.6f
    }
}

