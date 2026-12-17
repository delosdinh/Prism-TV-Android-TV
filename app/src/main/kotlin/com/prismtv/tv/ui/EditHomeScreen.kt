package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.BarOrder
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Shape
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.edit.EditArea
import com.prismtv.tv.edit.EditHomeModel

// The skin's prismtv-edithome.xml (tools/gen_edithome.py), 1080p px halved into dp.
private val ROW_W = 440.dp
private val ROW_H = 45.dp
private val ROW_STEP = 51.dp
private val LIST_X = 460.dp
private val LIST_TOP = 100.dp
private const val ROWS_SHOWN = 8
private val PillShape = RoundedCornerShape(50)
private val RowShape = RoundedCornerShape(14.dp)

/** Edit Home: the hubs as tabs, the open hub's tile and what it shows on the left, its rows as pills on the right. */
@Composable
fun EditHomeScreen(model: EditHomeModel, home: Backdrop?) {
    // Add a Row's page (and Edit… on a made row) over it
    if (model.adding.isOpen) return AddRowScreen(model.adding, home)
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        PText(if (model.bar) "Edit the Bar" else "Edit Home", 24.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 18.dp), align = TextAlign.Center)
        // the hubs' tabs (Edit Home only)
        if (!model.bar) Row(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalArrangement = Arrangement.Center) {
            model.hubs.forEachIndexed { i, id ->
                val open = i == model.hubAt
                val focused = open && model.area == EditArea.TABS && model.moving == null
                val on = model.hubOn(id)
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .size(100.dp, 28.dp)
                        .then(
                            when {
                                focused -> Modifier.shadow(10.dp, PillShape).background(Color.White, PillShape)
                                open -> Modifier.glass(PillShape, GlassRole.BAR)
                                else -> Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    PText(
                        HomeLayout.HUB_NAMES[id].orEmpty(), 14.sp, FontWeight.Medium,
                        if (focused) Color(0xFF1C1C1E) else p.text.copy(alpha = if (on) 0.85f else 0.35f),
                    )
                }
            }
        }
        // the open hub: its tile, name, how many rows show, the hint and the buttons
        Box(Modifier.offset(135.dp, 120.dp).size(190.dp).glass(RoundedCornerShape(36.dp), GlassRole.BAR), contentAlignment = Alignment.Center) {
            PIcon(if (model.bar) Icons.Rounded.ViewWeek else hubIcon(model.hub), p.text, 84.dp)
        }
        PText(if (model.bar) "The bar and the ${model.menuName} menu" else HomeLayout.HUB_NAMES[model.hub].orEmpty(), 18.sp, FontWeight.SemiBold, p.text, Modifier.offset(65.dp, 330.dp).width(330.dp), align = TextAlign.Center)
        PText(model.info, 13.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(65.dp, 358.dp).width(330.dp), align = TextAlign.Center)
        PText(model.hint, 13.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(75.dp, 395.dp).width(310.dp), maxLines = 4, align = TextAlign.Center)
        Row(Modifier.offset(65.dp, 486.dp).width(330.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            model.buttons.forEachIndexed { i, words ->
                val focused = model.area == EditArea.BUTTONS && model.buttonAt == i
                Box(
                    Modifier.size(104.dp, 30.dp).then(
                        if (focused) Modifier.shadow(10.dp, PillShape).background(Color.White, PillShape) else Modifier.glass(PillShape, GlassRole.BAR),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    PText(words, 13.sp, FontWeight.Medium, if (focused) Color(0xFF1C1C1E) else p.text)
                }
            }
        }
        if (model.bar) {
            val first = (model.rowAt - ROWS_SHOWN + 2).coerceIn(0, (model.pages.size - ROWS_SHOWN).coerceAtLeast(0))
            Column(Modifier.offset(LIST_X, LIST_TOP), verticalArrangement = Arrangement.spacedBy(ROW_STEP - ROW_H)) {
                model.pages.drop(first).take(ROWS_SHOWN).forEachIndexed { n, page ->
                    val i = first + n
                    val off = page.place == BarOrder.Place.OFF
                    // the skin's row: its name, where it sits ("Tab 2 after Watch Now"), its place's word on the right
                    EditRow(
                        BarOrder.NAMES[page.id].orEmpty(), BarOrder.where(model.pages, i, model.menuName),
                        BarOrder.placeWord(page.place, model.menuName), wide = page.place == BarOrder.Place.BAR, dim = off,
                        focused = model.area == EditArea.ROWS && model.rowAt == i, moving = model.moving == i,
                    )
                }
            }
            return@Box
        }
        // the rows, scrolled so the focused one stays among the eight shown
        val rows = model.rows
        val first = (model.rowAt - ROWS_SHOWN + 2).coerceIn(0, (rows.size - ROWS_SHOWN).coerceAtLeast(0))
        Column(Modifier.offset(LIST_X, LIST_TOP), verticalArrangement = Arrangement.spacedBy(ROW_STEP - ROW_H)) {
            rows.drop(first).take(ROWS_SHOWN).forEachIndexed { n, r ->
                val i = first + n
                EditRow(
                    r.title + if (r.top10) " · Top 10" else "", if (r.hidden) "Hidden  ·  Built in" else "Built in",
                    HomeLayout.SHAPE_NAMES[r.shape].orEmpty(), wide = r.shape == Shape.LANDSCAPE, dim = r.hidden,
                    focused = model.area == EditArea.ROWS && model.rowAt == i, moving = model.moving == i,
                )
            }
        }
    }
}

@Composable
private fun EditRow(title: String, line: String, style: String, wide: Boolean, dim: Boolean, focused: Boolean, moving: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused || moving) 1.03f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "editRow")
    val fg = when {
        moving -> Color.White
        focused -> Color(0xFF1C1C1E)
        dim -> p.text.copy(alpha = 0.45f)
        else -> p.text
    }
    val sub = when {
        moving -> Color.White.copy(alpha = 0.8f)
        focused -> Color(0xFF6E6E73)
        else -> p.textSecondary
    }
    Box(
        Modifier
            .size(ROW_W, ROW_H)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
            }
            .then(
                when {
                    moving -> Modifier.shadow(14.dp, RowShape).background(p.selection, RowShape)
                    focused -> Modifier.shadow(14.dp, RowShape).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), RowShape)
                    else -> Modifier.background(p.rowIdle, RowShape)
                },
            ),
    ) {
        // the card style as a small shape: a wide one for wide cards, a tall one for posters
        Box(
            Modifier.offset(if (wide) 15.dp else 21.dp, if (wide) 15.dp else 13.dp)
                .size(if (wide) 24.dp else 12.dp, if (wide) 15.dp else 19.dp)
                .background(fg.copy(alpha = 0.55f), RoundedCornerShape(3.dp)),
        )
        PText(title, 15.sp, FontWeight.Medium, fg, Modifier.offset(50.dp, 5.dp).width(260.dp))
        PText(line, 12.sp, FontWeight.Normal, sub, Modifier.offset(50.dp, 24.dp).width(260.dp))
        PText(
            style, 13.sp, FontWeight.Normal, sub,
            Modifier.align(Alignment.CenterEnd).padding(end = 14.dp), align = TextAlign.End,
        )
    }
}

private fun hubIcon(hub: String) = when (hub) {
    "movies" -> Icons.Rounded.Movie
    "tv" -> Icons.Rounded.Tv
    "discover" -> Icons.Rounded.Explore
    else -> Icons.Rounded.Home
}
