package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.Title
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.edit.AddKind
import com.prismtv.tv.edit.AddLine
import com.prismtv.tv.edit.AddRowModel
import com.prismtv.tv.pictures.rememberPicture

/**
 * Add a Row (gen_addrow.py's tvOS Settings layout, 1080p px / 2): the heading at the top, the four tabs under it (the
 * open one a glass pill, a white pill while the tabs have the focus), a preview of the focused row's first titles on
 * the left (two rows of three posters, 98 x 147 dp) with its name, where it comes from and a note, and the rows as
 * pills on the right (440 x 45 dp, 50 dp apart; white and a little larger in focus; "✓ Added" on the right).
 */
@Composable
fun AddRowScreen(model: AddRowModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        PText(model.heading, 19.sp, FontWeight.SemiBold, p.text.copy(alpha = 0.9f), Modifier.fillMaxWidth().padding(top = 20.dp), align = TextAlign.Center)
        // the tabs
        Row(Modifier.offset(TABS_X, 56.dp)) {
            model.tabs.forEachIndexed { i, words ->
                val open = i == model.tabAt
                val focused = open && model.onTabs
                val grow by animateFloatAsState(if (focused) 1.05f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "addTab")
                Box(Modifier.width(TAB_W), contentAlignment = Alignment.CenterStart) {
                    Box(
                        Modifier
                            .size(PILL_W, 28.dp)
                            .graphicsLayer {
                                scaleX = grow
                                scaleY = grow
                            }
                            .then(
                                when {
                                    focused -> Modifier.shadow(10.dp, PillShape).background(Color.White, PillShape)
                                    open -> Modifier.glass(PillShape, GlassRole.BAR)
                                    else -> Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(words, 13.5.sp, FontWeight.Medium, if (focused) DARK else p.text.copy(alpha = if (open) 1f else 0.8f))
                    }
                }
            }
        }
        Preview(model)
        Lines(model)
    }
}

/** The left side: the focused row's first titles, else a list's tile; its name, where it comes from, a note. */
@Composable
private fun Preview(model: AddRowModel) {
    val p = LocalPalette.current
    val titles = model.preview
    if (titles.isNotEmpty()) {
        Column(Modifier.offset(71.dp, 107.dp), verticalArrangement = Arrangement.spacedBy(GAP)) {
            titles.chunked(3).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) { line.forEach { PreviewPoster(it) } }
            }
        }
    } else {
        Box(Modifier.offset(135.dp, 145.dp).size(190.dp).glass(RoundedCornerShape(36.dp), GlassRole.BAR), contentAlignment = Alignment.Center) {
            PIcon(Icons.AutoMirrored.Rounded.ViewList, p.text, 84.dp)
        }
    }
    PText(model.previewName, 15.5.sp, FontWeight.SemiBold, p.text, Modifier.offset(55.dp, 423.dp).width(350.dp), align = TextAlign.Center)
    PText(model.previewFrom, 13.5.sp, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(55.dp, 451.dp).width(350.dp), align = TextAlign.Center)
    PText(model.previewNote, 13.5.sp, FontWeight.Normal, p.text.copy(alpha = 0.55f), Modifier.offset(75.dp, 475.dp).width(310.dp), align = TextAlign.Center, maxLines = 3)
}

@Composable
private fun PreviewPoster(t: Title) {
    val pic = rememberPicture(t.poster.ifEmpty { t.landscape.ifEmpty { t.fanart } }, 300)
    Box(Modifier.size(POSTER_W, POSTER_H).clip(PosterShape).background(Color.White.copy(alpha = 0.1f))) {
        if (pic != null) Image(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** The right side: the rows, or Make Your Own's fields, scrolled so the focused one stays among those shown. */
@Composable
private fun Lines(model: AddRowModel) {
    val lines = model.lines
    val first = (model.at - SHOWN + 2).coerceIn(0, (lines.size - SHOWN).coerceAtLeast(0))
    Column(Modifier.offset(460.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(STEP - LINE_H)) {
        lines.drop(first).take(SHOWN).forEachIndexed { n, l ->
            Line(l, focused = !model.onTabs && model.at == first + n)
        }
    }
}

@Composable
private fun Line(l: AddLine, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "addLine")
    val ink = if (focused) DARK else p.text.copy(alpha = 0.95f)
    val soft = if (focused) GREY_ON_WHITE else p.text.copy(alpha = 0.6f)
    Box(
        Modifier
            .size(LINE_W, LINE_H)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
            }
            .then(
                if (focused) Modifier.shadow(14.dp, LineShape).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), LineShape)
                else Modifier.background(p.rowIdle, LineShape),
            ),
    ) {
        if (l.kind == AddKind.ACTION) {
            PText(l.label, 14.5.sp, FontWeight.SemiBold, ink, Modifier.align(Alignment.Center))
            return@Box
        }
        if (l.sub.isNotEmpty()) {
            PText(l.label, 14.5.sp, FontWeight.Medium, ink, Modifier.offset(22.dp, 4.dp).width(280.dp))
            PText(l.sub, 12.sp, FontWeight.Normal, soft, Modifier.offset(22.dp, 24.dp).width(370.dp))
        } else {
            PText(l.label, 14.5.sp, FontWeight.Medium, ink, Modifier.align(Alignment.CenterStart).padding(start = 22.dp).width(280.dp))
        }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val right = if (l.added) "✓  Added" else l.value
            if (right.isNotEmpty()) PText(right, 13.5.sp, FontWeight.Normal, if (l.added && !focused) p.text.copy(alpha = 0.7f) else soft, align = TextAlign.End)
            if (l.kind != AddKind.NONE) PIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, soft, 18.dp, Modifier.padding(start = 4.dp))
        }
    }
}

private val TAB_W = 145.dp
private val PILL_W = 138.dp
private val TABS_X = 190.dp
private val LINE_W = 440.dp
private val LINE_H = 45.dp
private val STEP = 50.dp
private const val SHOWN = 8
private val POSTER_W = 98.dp
private val POSTER_H = 147.dp
private val GAP = 8.dp
private val PillShape = RoundedCornerShape(50)
private val LineShape = RoundedCornerShape(14.dp)
private val PosterShape = RoundedCornerShape(10.dp)
private val DARK = Color(0xFF1C1C1E)
private val GREY_ON_WHITE = Color(0xFF6E6E73)
