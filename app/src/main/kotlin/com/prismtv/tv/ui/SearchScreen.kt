package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.search.SearchModel
import kotlinx.coroutines.delay

/** Search: the results as wide cards over the keyboard, filled a moment after the typing stops. */
@Composable
fun SearchScreen(model: SearchModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    LaunchedEffect(model.keys.text) {
        delay(450)
        model.search(model.keys.text)
    }
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)))
        val typed = model.keys.text.isNotBlank()
        when {
            model.results.isNotEmpty() -> HomeRow(
                FilledRow(RowSpec("search", Shape.LANDSCAPE), model.results),
                model.at, model.first, lit = model.inResults,
                Modifier.offset(y = 46.dp),
                name = "Results for “${model.searched}”",
            )
            typed && model.trouble == TmdbTrouble.NO_KEY ->
                PText("Add your own TMDb key in Settings › Accounts to search.", 15.sp, FontWeight.Medium, p.text, Modifier.padding(start = HERO_X, top = 60.dp))
            typed && model.searched == model.keys.text ->
                PText("Nothing found for “${model.searched}”.", 15.sp, FontWeight.Medium, p.text, Modifier.padding(start = HERO_X, top = 60.dp))
        }
        KeyboardOverlay(model.keys, dim = false, lit = !model.inResults)
    }
}
