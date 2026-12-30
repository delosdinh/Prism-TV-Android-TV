package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.MaterialColour
import com.prismtv.core.looks.MenuColour
import com.prismtv.core.looks.TextSize
import com.prismtv.core.looks.colourName
import com.prismtv.design.components.NamedSlider
import com.prismtv.design.components.PText
import com.prismtv.design.components.ownWords
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.settings.StepsKind

// Prism TV Launcher's slider pages (its LookSliderPage, main 38e983c): Trung's pick, 9 Dec 2026 (item 13 A). From
// 30 dp down, centred: the title, the page's line, the preview 600 x 232, the slider with every step named under it.
private val PREVIEW_W = 600.dp
private val PREVIEW_H = 232.dp

/** The slider's length for a page of six steps (Menu colour): its names 112 dp wide. */
private val WIDE_TRACK = 600.dp
val PreviewShape = RoundedCornerShape(24.dp)

/**
 * A slider page: a heading and a line, a live preview of the step the knob is on, and the slider with every step's
 * name under its dot. Each step applies as the knob moves, so the preview is the look itself.
 */
@Composable
fun StepsPage(kind: StepsKind, step: Int, home: Backdrop?) {
    val p = LocalPalette.current
    val items = kind.items
    val at = step.coerceIn(0, items.size - 1)
    Column(Modifier.fillMaxSize().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PText(kind.title, 30.sp, FontWeight.Bold, p.text)
        Spacer(Modifier.height(6.dp))
        // three lines at most; a longer line (the Home layout's, in German, or at a larger text size) scrolls up by itself
        ScrollingWords(kind.blurb, 14.sp, 19.sp, lines = 3, p.textSecondary, Modifier.width(600.dp))
        Spacer(Modifier.height(16.dp))
        Box(Modifier.size(PREVIEW_W, PREVIEW_H).clip(PreviewShape)) {
            when (kind) {
                StepsKind.MATERIAL, StepsKind.MATCOLOUR -> MiniHome(inside = null)
                StepsKind.COLOUR -> ColourPreview(auto = items[at].stored == "auto")
                StepsKind.BACKDROP -> BackdropPreview()
                StepsKind.MENUCOLOUR -> MenuPreview()
                StepsKind.TEXTSIZE -> TextSizePreview(TextSize.entries[at.coerceIn(0, TextSize.entries.size - 1)])
                StepsKind.HOMEVIEW -> HomeLayoutPreview(items[at].stored)
            }
        }
        Spacer(Modifier.height(14.dp))
        val now = colourNow(kind)
        if (now == null) NamedSlider(at, items.map { it.title })
        // Menu colour's six steps: a longer slider, each name no wider than its share, so the two long first names
        // don't run into each other (seen on CI, 30 Dec 2026)
        else NamedSlider(
            at, items.map { item -> now[item.stored]?.let { "${ownWords(item.title)}\n(${ownWords(it)})" } ?: ownWords(item.title) },
            track = if (items.size > 5) WIDE_TRACK else 520.dp, lines = 4, raw = true, nameW = if (items.size > 5) WIDE_TRACK / (items.size - 1) - 8.dp else 120.dp,
        )
    }
}

/**
 * (Kodi 0.99.148, his "just clarify that in the settings") Material colour's and Menu colour's first steps say the colour
 * they give now, on a line of their own: "Same as Material Colour (Clear Glass)", "Same as System Colour (Dark)". By
 * stored step; null on the other pages.
 */
@Composable
private fun colourNow(kind: StepsKind): Map<String, String>? {
    val look = LocalLook.current
    val system = look.appearance.colourName()
    return when (kind) {
        StepsKind.MATCOLOUR -> mapOf(MaterialColour.SYSTEM.stored to system)
        StepsKind.MENUCOLOUR -> mapOf(MenuColour.MATERIAL.stored to look.materialColour.now(look.appearance), MenuColour.SYSTEM.stored to system)
        else -> null
    }
}

/** Text size's preview: a line of a made-up title at the size chosen, on a dark card (as tvOS's Text Size). */
@Composable
private fun TextSizePreview(size: TextSize) {
    Box(Modifier.fillMaxSize().background(Color(0xFF1B1D24).copy(alpha = 0.88f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PText("Northern Lights  ·  Season 1, Episode 3", 17.sp * size.scale, FontWeight.SemiBold, Color.White, scaled = false)
            Spacer(Modifier.height(6.dp))
            PText("Documentary  ·  2026  ·  52 min", 15.sp * size.scale, FontWeight.Normal, Color.White.copy(alpha = 0.7f), scaled = false)
        }
    }
}
