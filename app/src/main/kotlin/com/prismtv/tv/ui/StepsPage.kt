package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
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
import com.prismtv.design.components.PText
import com.prismtv.design.components.StepSlider
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.settings.StepsKind

// The skin's slider pages at 1080p, halved (gen_pages.steps_page): the title 74 px down, the line under it at 146,
// the preview 1200 x 380 at (360, 226), the step's name 26 px under it and its note 92 px under it, the slider's
// band 798 px down (the track 800 wide from x 560), the hint 118 px under the band.
private val PREVIEW_X = 180.dp
private val PREVIEW_Y = 113.dp
private val PREVIEW_W = 600.dp
private val PREVIEW_H = 190.dp
val PreviewShape = RoundedCornerShape(14.dp)

/**
 * A slider page: a heading and a line, a live preview of the step the knob is on, the step's name and a line
 * about it, the slider, the hint. Each step applies as the knob moves, so the preview is the look itself.
 */
@Composable
fun StepsPage(kind: StepsKind, step: Int, home: Backdrop?) {
    if (kind == StepsKind.TEXTSIZE) {
        TextSizePage(step)
        return
    }
    val p = LocalPalette.current
    val items = kind.items
    val item = items[step.coerceIn(0, items.size - 1)]
    Box(Modifier.fillMaxSize()) {
        PText(kind.title, 19.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 37.dp), align = TextAlign.Center)
        PText(kind.blurb, 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 73.dp), align = TextAlign.Center)
        Box(Modifier.offset(PREVIEW_X, PREVIEW_Y).size(PREVIEW_W, PREVIEW_H).clip(PreviewShape)) {
            when (kind) {
                StepsKind.MATERIAL, StepsKind.MATCOLOUR -> MiniHome()
                StepsKind.COLOUR -> ColourPreview(auto = item.stored == "auto")
                StepsKind.BACKDROP -> BackdropPreview()
                StepsKind.MENUCOLOUR -> MenuPreview()
                StepsKind.TEXTSIZE -> Unit
            }
        }
        PText(item.title, 23.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 316.dp), align = TextAlign.Center)
        PText(item.note, 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 351.dp, start = 130.dp, end = 130.dp), align = TextAlign.Center)
        Box(Modifier.fillMaxWidth().padding(top = 399.dp), contentAlignment = Alignment.TopCenter) {
            StepSlider(step, items.size, kind.first, kind.last)
        }
        Hint(458.dp)
    }
}

@Composable
private fun Hint(top: androidx.compose.ui.unit.Dp) {
    val p = LocalPalette.current
    PText("Left and right to change, OK to keep", 12.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = top), align = TextAlign.Center)
}

/**
 * Text size, like tvOS Settings › Accessibility › Text Size (gen_pages.textsize): a small A, the track with a dot
 * per step, a large A, and a line of a made-up title at the size chosen.
 */
@Composable
private fun TextSizePage(step: Int) {
    val p = LocalPalette.current
    val sizes = TextSize.entries
    val size = sizes[step.coerceIn(0, sizes.size - 1)]
    Box(Modifier.fillMaxSize()) {
        PText("Text size", 19.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 150.dp), align = TextAlign.Center)
        PText(
            StepsKind.TEXTSIZE.blurb, 13.5.sp, FontWeight.Normal, p.textSecondary,
            Modifier.offset(x = 230.dp, y = 190.dp).width(500.dp), maxLines = 2, align = TextAlign.Center,
        )
        // the As keep their size: they show the range, not the choice
        Box(Modifier.offset(150.dp, 260.dp).size(40.dp), contentAlignment = Alignment.Center) {
            PText("A", 13.5.sp, FontWeight.Medium, p.text, scaled = false)
        }
        Box(Modifier.offset(770.dp, 260.dp).size(40.dp), contentAlignment = Alignment.Center) {
            PText("A", 23.sp, FontWeight.Bold, p.text, scaled = false)
        }
        Box(Modifier.fillMaxWidth().padding(top = 260.dp), contentAlignment = Alignment.TopCenter) {
            StepSlider(step, sizes.size, "", "", track = 540.dp)
        }
        Box(
            Modifier.offset(230.dp, 340.dp).size(500.dp, 85.dp).background(Color(0xFF1B1D24).copy(alpha = 0.88f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PText("Northern Lights  ·  Season 1, Episode 3", 15.sp * (size.scale / 1f), FontWeight.SemiBold, Color.White, scaled = false)
                PText("Documentary  ·  2026  ·  52 min", 15.sp * (size.scale / 1f), FontWeight.Normal, Color.White.copy(alpha = 0.7f), scaled = false)
            }
        }
        Hint(450.dp)
    }
}
