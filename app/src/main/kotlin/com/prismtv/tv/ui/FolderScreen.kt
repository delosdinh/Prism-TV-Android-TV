package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.folder.FolderModel
import com.prismtv.tv.pictures.rememberPicture

/**
 * A browse page (the skin's prismtv-rows.xml): its name and line at the top left, the focused title's picture and words
 * (10 dp lower than Home's), the tabs, one row of posters at the page's size. A person's page is the same.
 */
@Composable
fun FolderScreen(model: FolderModel) {
    val tile = model.tile ?: return
    val look = LocalLook.current
    LaunchedEffect(model.wanted) { model.fill() }
    val backdrop = rememberBackdrop(look.blurLevel)
    val wanted = rememberPicture(model.focused?.fanart, 1920)
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (wanted != null) picture = wanted
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1015))) {
        PicturePage(backdrop, picture, moving = look.backdropMotion && !look.lite)
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            // the page's name (pt_small, 70 % white) and its line (pt_tiny, 50 %), at 112, 84 and 120 px
            PText(tile.title, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.padding(start = 56.dp, top = 42.dp).widthIn(max = 440.dp), shadow = true)
            if (model.line.isNotEmpty()) {
                PText(model.line, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.5f), Modifier.padding(start = 56.dp, top = 60.dp).widthIn(max = 440.dp), shadow = true)
            }
            model.focused?.let { Hero(it, Modifier.offset(y = 10.dp), turning = false) }
            if (model.empty.isNotEmpty()) {
                PText(model.empty, 15.sp, FontWeight.Medium, Color.White.copy(alpha = 0.8f), Modifier.padding(start = HERO_X).offset(y = 240.dp), shadow = true)
            }
            val f = glassFocus(look.glassLook)
            Row(Modifier.padding(start = HERO_X).offset(y = 325.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.tabs.forEachIndexed { i, tab ->
                    val focused = model.onTabs && i == model.tabAt
                    val active = i == model.tabAt
                    Box(
                        Modifier.height(32.dp).widthIn(min = 66.dp)
                            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(50)) else if (active) Modifier.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50)) else Modifier)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(tab.name, 13.5.sp, FontWeight.SemiBold, if (focused) f.text else if (active) AppleBlue.Dark else Color.White.copy(alpha = 0.75f), shadow = !focused)
                    }
                }
            }
            if (model.shown.isNotEmpty()) {
                // the posters' tops at 740 px (the row puts its cards 33 dp under its own top)
                HomeRow(
                    FilledRow(RowSpec("folder", Shape.POSTER), model.shown), model.at, model.first, lit = !model.onTabs,
                    Modifier.offset(y = 337.dp), name = "", size = PAGE_POSTER, captions = false,
                )
            }
        }
    }
}
