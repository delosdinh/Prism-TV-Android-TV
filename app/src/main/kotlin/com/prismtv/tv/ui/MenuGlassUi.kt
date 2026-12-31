package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
 * read (menus.readable_under_white, from the picture's brightness under the glass). (Kodi 0.99.148) Under white words
 * a dark picture is brightened first, a very dark one towards neutral grey (MenuGlass.lift), so the menu looks like its
 * Settings preview: all of it drawn through [lift] and [picture]; (Kodi 0.99.151, his pick "smoky grey") on Clear Glass
 * the picture keeps 60 % of its colour and a dark one is raised evenly instead (MenuGlass.clearLiftMatrix). Over a
 * film, or with no picture,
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
     * The glass over a picture: the picture drawn through it in place of [veil] and [tint]. (Kodi 0.99.146) Light's
     * (MenuGlass.lightMatrix); (Kodi 0.99.148) white words' (MenuGlass.whiteMatrix, after [lift]). Null with no picture.
     */
    val picture: ColorFilter? = null,
    /**
     * (Kodi 0.99.148) White words' glass: a dark picture brightened first (MenuGlass.gainMatrix); (0.99.151) Clear
     * Glass's: greyer and raised evenly (MenuGlass.clearLiftMatrix); null: not needed.
     */
    val lift: ColorFilter? = null,
    /** Light's glass over a picture (the picture lifted and washed white under dark words). */
    val light: Boolean = false,
    /** The green and red rows' colours on this glass (darker ones on Light's pale glass, pastel ones on Clear Glass). */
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
    // the picture's brightness under the glass, once read (null until then)
    var under by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(blurred, backdrop) {
        if (!blurred || backdrop == null) {
            under = null
            return@LaunchedEffect
        }
        // once the panel has stopped moving (it slides in 260 ms)
        delay(300)
        while (true) {
            bounds[0]?.let { b -> backdrop.meanLuma(b.translate(-backdrop.origin))?.let { under = it } }
            if (!follow) break
            delay(FOLLOW_MS)
        }
    }
    // until it is read, a picture that needs nothing (Light: a mid one, white words: one bright enough not to be
    // lifted), so the glass shows at once; then it eases to the picture's
    val read = under
    val start = if (cell.darkInk) MenuGlass.LIGHT_MID else MenuGlass.LIFT_MID
    val mean = animateFloatAsState(read ?: start, tween(if (follow) 400 else 300), label = "menuGlassMean").value
    // (Kodi 0.99.151, his pick "smoky grey") Clear Glass with white words: the picture greyer, raised evenly
    val smoky = blurred && !cell.darkInk && cell.clear
    val lifted = if (blurred && !cell.darkInk && !smoky) MenuGlass.lift(mean) else null
    val after = when {
        smoky -> minOf(255f, mean + MenuGlass.clearAdd(mean))
        lifted != null -> lifted.of(mean)
        else -> mean
    }
    val k = if (blurred && read != null) cell.readableDim(after) else 0f
    val keep = 1f - k
    val base = tint(cell.glass.rgb, cell.glass.alpha)
    val tinted = Color(base.red * keep, base.green * keep, base.blue * keep, base.alpha)
    val veil = Color.Black.copy(alpha = 1f - (1f - MenuGlass.DIM) * keep)
    val words = Palettes.of(cell.row)
    val place = Modifier.onGloballyPositioned { bounds[0] = it.boundsInRoot() }
    // (Kodi 0.99.146) Light's glass over a picture: the picture itself, lifted and washed white, not dimmed;
    // (Kodi 0.99.148) white words' glass: a dark picture brightened, then dimmed and tinted as before
    val light = blurred && cell.darkInk
    val picture = when {
        light -> ColorFilter.colorMatrix(ColorMatrix(MenuGlass.lightMatrix(cell.glass.rgb, cell.tableAlpha, mean)))
        smoky -> ColorFilter.colorMatrix(ColorMatrix(MenuGlass.whiteMatrix(cell.glass.rgb, cell.glass.alpha, 0f, keep)))
        lifted != null -> ColorFilter.colorMatrix(ColorMatrix(MenuGlass.whiteMatrix(cell.glass.rgb, cell.glass.alpha, lifted.grey, keep)))
        else -> null
    }
    val lift = when {
        smoky -> ColorFilter.colorMatrix(ColorMatrix(MenuGlass.clearLiftMatrix(mean)))
        lifted != null && lifted.gain > 1.001f -> ColorFilter.colorMatrix(ColorMatrix(MenuGlass.gainMatrix(lifted.gain)))
        else -> null
    }
    return MenuGlassLook(
        cell, tinted, veil, tint(cell.ink, 1f), words.text, words.textSecondary,
        Color(cell.focus), Color(cell.focusInk), place, picture, lift, light,
        // (Kodi 0.99.152, his picks) Light's darker ones, Clear Glass's pastel ones, Dark's and Balanced's clear ones
        green = Color(when { cell.darkInk -> MenuGlass.GREEN_ON_LIGHT; cell.clear -> MenuGlass.GREEN_ON_CLEAR; else -> MenuGlass.GREEN_ON_GLASS }),
        red = Color(when { cell.darkInk -> MenuGlass.RED_ON_LIGHT; cell.clear -> MenuGlass.RED_ON_CLEAR; else -> MenuGlass.RED_ON_GLASS }),
    )
}
