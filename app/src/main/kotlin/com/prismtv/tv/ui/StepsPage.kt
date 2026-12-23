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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.TextSize
import com.prismtv.design.components.NamedSlider
import com.prismtv.design.components.PText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.settings.StepsKind

// Prism TV Launcher's slider pages (its LookSliderPage, main 38e983c): Trung's pick, 9 Dec 2026 (item 13 A). From
// 30 dp down, centred: the title, the page's line, the preview 600 x 232, the slider with every step named under it.
private val PREVIEW_W = 600.dp
private val PREVIEW_H = 232.dp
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
        PText(kind.blurb, 14.sp, FontWeight.Normal, p.textSecondary, Modifier.width(600.dp), maxLines = 3, align = TextAlign.Center, lineHeight = 19.sp)
        Spacer(Modifier.height(16.dp))
        Box(Modifier.size(PREVIEW_W, PREVIEW_H).clip(PreviewShape)) {
            when (kind) {
                StepsKind.MATERIAL, StepsKind.MATCOLOUR -> MiniHome(inside = null)
                StepsKind.COLOUR -> ColourPreview(auto = items[at].stored == "auto")
                StepsKind.BACKDROP -> BackdropPreview()
                StepsKind.MENUCOLOUR -> MenuPreview()
                StepsKind.TEXTSIZE -> TextSizePreview(TextSize.entries[at.coerceIn(0, TextSize.entries.size - 1)])
                StepsKind.HOMEVIEW -> HomeLayoutPreview(more = items[at].stored == com.prismtv.core.settings.AndroidCatalogue.HOME_MORE_ROWS)
            }
        }
        Spacer(Modifier.height(14.dp))
        NamedSlider(at, items.map { it.title })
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
