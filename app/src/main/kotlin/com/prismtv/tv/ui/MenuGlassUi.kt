package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.prismtv.core.looks.MenuCell
import com.prismtv.core.looks.MenuGlass
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.Palettes
import com.prismtv.design.theme.tint
import kotlinx.coroutines.delay

/**
 * The long-press menu's glass (the skin's DialogContextMenu.xml and the add-on's menus.glaze), which the seasons side
 * bar over a show's page stands on too (0.99.121, Trung: "are you sure it's doing the same blur or background effects
 * as the context menu?"). Over a picture: the picture blurred, dimmed as the screen round it is ([veil], 38 %), the
 * Menu colour's tint over it ([tint]); white words on Clear glass over a bright picture dim it all evenly until they
 * read (menus.readable_under_white, from the picture's brightness under the glass). Over a film, or with no picture,
 * the tint alone, lifted (looks.py MENU_LIFT). The words: the cell's own, and for the side bar the text colours of the
 * cell's appearance (looks.py bar_variables).
 */
@Stable
class MenuGlassLook(
    val cell: MenuCell,
    val tint: Color,
    val veil: Color,
    /** The menu's words (white, or dark on pale glass). */
    val ink: Color,
    /** The side bar's words and its second ones: the cell's appearance's text colours. */
    val text: Color,
    val text2: Color,
    val focus: Color,
    val focusInk: Color,
    /** Where the glass is (put it on the panel): its brightness under it is read from there. */
    val place: Modifier,
    /**
     * (Kodi 0.99.146) Light's glass over a picture: the picture drawn through it in place of [veil] and [tint]
     * (MenuGlass.lightMatrix); null otherwise.
     */
    val picture: ColorFilter? = null,
    /** The green and red rows' colours on this glass (darker ones on Light's pale glass). */
    val green: Color = Color(0xFF30D158),
    val red: Color = Color(0xFFFF453A),
)

/** How often the glass over a playing video reads the picture's brightness under it again. */
private const val FOLLOW_MS = 1_000L

/** The screen round the menu (and the side bar on its glass) dims this much (DialogContextMenu.xml: 61000000). */
val MENU_SCREEN_DIM: Float get() = MenuGlass.DIM

/**
 * [follow]: the picture under the glass keeps changing (a playing video's copy, [VideoGlass]): its brightness is read
 * again every [FOLLOW_MS] and the dimming eases to it.
 */
@Composable
fun rememberMenuGlass(follow: Boolean = false): MenuGlassLook {
    val look = LocalLook.current
    val backdrop = LocalBackdrop.current
    val blurred = backdrop != null && backdrop.hasPicture && !backdrop.overVideo
    val cell = look.menuCell(blurredUnder = blurred)
    // where the panel is, kept without redrawing it each frame while it slides in
    val bounds = remember { arrayOfNulls<Rect>(1) }
    // (Light: a mid picture until it is read, so the glass shows at once)
    var under by remember { mutableFloatStateOf(if (cell.darkInk) MenuGlass.LIGHT_MID else 0f) }
    val measure = blurred && (cell.darkInk || cell.clear)
    LaunchedEffect(measure, backdrop) {
        if (!measure || backdrop == null) {
            under = if (cell.darkInk) MenuGlass.LIGHT_MID else 0f
            return@LaunchedEffect
        }
        // once the panel has stopped moving (it slides in 260 ms)
        delay(300)
        while (true) {
            bounds[0]?.let { b -> under = backdrop.meanLuma(b.translate(-backdrop.origin)) ?: 0f }
            if (!follow) break
            delay(FOLLOW_MS)
        }
    }
    val dim = if (blurred) cell.readableDim(under) else 0f
    val k = if (follow) animateFloatAsState(dim, tween(400), label = "menuGlassDim").value else dim
    val keep = 1f - k
    val base = tint(cell.glass.rgb, cell.glass.alpha)
    val tinted = Color(base.red * keep, base.green * keep, base.blue * keep, base.alpha)
    val veil = Color.Black.copy(alpha = 1f - (1f - MenuGlass.DIM) * keep)
    val words = Palettes.of(cell.row)
    val place = Modifier.onGloballyPositioned { bounds[0] = it.boundsInRoot() }
    // (Kodi 0.99.146) Light's glass over a picture: the picture itself, lifted and washed white, not dimmed
    val light = blurred && cell.darkInk
    val mean = animateFloatAsState(under, tween(300), label = "menuGlassLight").value
    val picture = if (light) ColorFilter.colorMatrix(ColorMatrix(MenuGlass.lightMatrix(cell.glass.rgb, cell.tableAlpha, mean))) else null
    return MenuGlassLook(
        cell, tinted, veil, tint(cell.ink, 1f), words.text, words.textSecondary,
        Color(cell.focus), Color(cell.focusInk), place, picture,
        green = if (cell.darkInk) Color(MenuGlass.GREEN_ON_LIGHT) else Color(0xFF30D158),
        red = if (cell.darkInk) Color(MenuGlass.RED_ON_LIGHT) else Color(0xFFFF453A),
    )
}
