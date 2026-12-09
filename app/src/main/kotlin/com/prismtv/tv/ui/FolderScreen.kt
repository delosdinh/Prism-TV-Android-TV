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

/** A genre's, a service's or a collection's page: its name, its tabs, one row of posters; the focused title's picture and words. */
@Composable
fun FolderScreen(model: FolderModel) {
    val tile = model.tile ?: return
    val look = LocalLook.current
    LaunchedEffect(model.wanted) { model.more() }
    val backdrop = rememberBackdrop(look.blurLevel)
    val wanted = rememberPicture(model.focused?.fanart, 1920)
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (wanted != null) picture = wanted
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1015))) {
        PicturePage(backdrop, picture, moving = look.backdropMotion && !look.lite)
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            PText(tile.title, 26.sp, FontWeight.Bold, Color.White, Modifier.padding(start = HERO_X, top = 34.dp).widthIn(max = 600.dp), shadow = true)
            model.focused?.let { Hero(it, Modifier, turning = false) }
            val f = glassFocus(look.glassLook)
            Row(Modifier.padding(start = HERO_X).offset(y = 318.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.tabs.forEachIndexed { i, tab ->
                    val focused = model.onTabs && i == model.tabAt
                    val active = i == model.tabAt
                    Box(
                        Modifier.height(26.dp)
                            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(50)) else if (active) Modifier.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50)) else Modifier)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(tab.name, 13.5.sp, FontWeight.SemiBold, if (focused) f.text else if (active) AppleBlue.Dark else Color.White.copy(alpha = 0.75f), shadow = !focused)
                    }
                }
            }
            if (model.shown.isNotEmpty()) {
                HomeRow(FilledRow(RowSpec("folder", Shape.POSTER), model.shown), model.at, model.first, lit = !model.onTabs, Modifier.offset(y = 344.dp), name = "")
            }
        }
    }
}
