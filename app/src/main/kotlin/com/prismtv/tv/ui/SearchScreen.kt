package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.glyphIcon
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.search.SearchModel
import kotlinx.coroutines.delay

/**
 * Search: the results as wide cards over the keyboard, filled a moment after the typing stops, and the suggestions in
 * a light glass capsule over the text (the skin's prismtv-search.xml). While the suggestions show and the results do
 * not have the focus, the results stand aside to the right of them (760 px, 260 ms, cubic out).
 */
@Composable
fun SearchScreen(model: SearchModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    LaunchedEffect(model.keys.text) {
        delay(450)
        model.search(model.keys.text)
    }
    // the keyboard and the suggestions see the page behind them
    GlassOver(
        open = true,
        page = {
            SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)))
            val typed = model.keys.text.isNotBlank()
            when {
                model.results.isNotEmpty() -> {
                    val aside by animateDpAsState(
                        if (model.suggestions.isNotEmpty() && !model.inResults) 380.dp else 0.dp,
                        tween(260, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "aside",
                    )
                    HomeRow(
                        FilledRow(RowSpec("search", Shape.LANDSCAPE), model.results),
                        model.at, model.first, lit = model.inResults,
                        Modifier.offset { IntOffset(aside.roundToPx(), 46.dp.roundToPx()) },
                        name = if (aside > 0.dp) "" else "Top Results",
                    )
                }
                typed && model.trouble == TmdbTrouble.NO_KEY ->
                    PText("Add your own TMDb key in Settings › Accounts to search.", 15.sp, FontWeight.Medium, p.text, Modifier.padding(start = HERO_X, top = 60.dp))
                typed && model.searched == model.keys.text ->
                    PText("No results", 15.sp, FontWeight.Medium, p.text, Modifier.padding(start = HERO_X, top = 60.dp))
            }
        },
        over = {
            KeyboardOverlay(model.keys, dim = false, lit = !model.inResults && model.suggestAt < 0)
            AnimatedVisibility(model.suggestions.isNotEmpty() && !model.inResults, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                Suggestions(model)
            }
        },
    )
}

/**
 * Up to four lines in a light glass capsule whose foot sits 15 dp over the text (the skin's), the focused line blue.
 * More (eight recent searches and Clear) scroll through those four lines with the focus ([SearchModel.suggestFirst]).
 */
@Composable
private fun Suggestions(model: SearchModel) {
    val all = model.suggestions
    val from = model.suggestFirst.coerceIn(0, (all.size - SearchModel.SUGGEST_LINES).coerceAtLeast(0))
    val list = all.drop(from).take(SearchModel.SUGGEST_LINES)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 35.dp, bottom = 369.dp).width(360.dp)
                .glass(RoundedCornerShape(19.dp), material = MaterialDesign.FROSTED, tint = Color.White.copy(alpha = 0.78f))
                .padding(horizontal = 2.5.dp, vertical = 2.5.dp),
        ) {
            list.forEachIndexed { n, s ->
                val focused = from + n == model.suggestAt
                Row(
                    Modifier.fillMaxWidth().height(33.dp)
                        .then(if (focused) Modifier.padding(1.5.dp).background(AppleBlue.Dark, RoundedCornerShape(15.dp)) else Modifier)
                        .padding(start = if (focused) 6.5.dp else 8.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // a recent search has a clock; Clear Recent Searches its words alone, soft (the Kodi skin's 0.99.140)
                    if (!s.clear) {
                        PIcon(if (s.recent) Icons.Rounded.Schedule else glyphIcon("search"), if (focused) Color.White else Color(0xCC3A3A3C), 16.dp)
                        Spacer(Modifier.width(9.dp))
                    }
                    PText(
                        s.label, 15.sp, FontWeight.Medium, if (focused) Color.White else if (s.clear) Color(0xFF6E6E73) else Color(0xFF1C1C1E),
                        Modifier.weight(1f), maxLines = 1, raw = !s.clear,
                    )
                    PText(s.extra, 13.5.sp, FontWeight.Medium, if (focused) Color.White.copy(alpha = 0.85f) else Color(0xFF6E6E73), maxLines = 1)
                }
            }
        }
    }
}
