package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.motion.LocalFocusMotion
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.PrismTheme
import com.prismtv.tv.AppGraph
import com.prismtv.tv.Screen
import com.prismtv.tv.UpdateOffer
import kotlinx.coroutines.delay

/**
 * Prism TV's screen: Home underneath, Settings or the samples over it. Home stays put under Settings, so the
 * Settings background can be Home's picture blurred and Back finds Home as it was.
 */
@Composable
fun PrismRoot(graph: AppGraph) {
    val look = graph.looks.look
    PrismTheme(look) {
        CompositionLocalProvider(LocalFocusMotion provides graph.motion) {
            val home = rememberBackdrop(look.blurLevel)
            Box(Modifier.fillMaxSize()) {
                HomeScreen(graph.home, active = graph.screen == Screen.HOME, backdrop = home, ccOpen = graph.screen == Screen.CONTROL_CENTRE)
                AnimatedVisibility(graph.screen == Screen.CONTROL_CENTRE, enter = fadeIn(tween(240)), exit = fadeOut(tween(180))) {
                    ControlCentreScreen(graph.cc, home, LocalEnv.current.clock)
                }
                AnimatedVisibility(graph.screen == Screen.SETTINGS, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                    SettingsScreen(graph.settings, home)
                }
                AnimatedVisibility(graph.screen == Screen.SAMPLES, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                    SamplesScreen(graph.samples)
                }
                AnimatedVisibility(graph.screen == Screen.SEARCH, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                    SearchScreen(graph.search, home)
                }
                AnimatedVisibility(graph.screen == Screen.FOLDER, enter = fadeIn(tween(260)), exit = fadeOut(tween(220))) {
                    FolderScreen(graph.folder)
                }
                AnimatedVisibility(graph.screen == Screen.TITLE, enter = fadeIn(tween(260)), exit = fadeOut(tween(220))) {
                    TitleScreen(graph.title)
                }
                AnimatedVisibility(graph.screen == Screen.ACCOUNTS, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                    AccountsScreen(graph.accounts, home)
                }
                // The notice and the pop-up see Home's picture only where it is behind them: at Home, or under a
                // blurred Settings background; over a Plain one or the samples they are tinted only.
                val behind = when (graph.screen) {
                    Screen.HOME, Screen.CONTROL_CENTRE -> home
                    Screen.SETTINGS, Screen.ACCOUNTS, Screen.SEARCH -> home.takeIf { look.settingsBackground != SettingsBackground.PLAIN }
                    else -> null
                }
                CompositionLocalProvider(LocalBackdrop provides behind) {
                    AnimatedVisibility(graph.keyboard.isOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                        KeyboardOverlay(graph.keyboard)
                    }
                    Notice(graph.notice, graph.noticeTick)
                    graph.offer?.let { UpdatePopup(it) }
                }
            }
        }
    }
}

/** A short line at the foot of the screen, gone after four seconds. */
@Composable
private fun Notice(text: String?, tick: Int) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        if (text == null) return@LaunchedEffect
        shown = true
        delay(4_000)
        shown = false
    }
    Box(Modifier.fillMaxSize().padding(bottom = 34.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(shown && text != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
            Box(
                Modifier
                    .widthIn(max = 640.dp)
                    .glass(RoundedCornerShape(50), role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                PText(text.orEmpty(), 14.sp, FontWeight.Medium, glassText(GlassRole.BAR), maxLines = 2, align = TextAlign.Center)
            }
        }
    }
}

/** Software update found a newer Prism TV: OK installs it, Back leaves it for now. */
@Composable
private fun UpdatePopup(offer: UpdateOffer) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(318.dp)
                .glass(RoundedCornerShape(22.dp), material = MaterialDesign.FROSTED, shadow = true)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText("Prism TV ${offer.versionName} is ready", 19.sp, FontWeight.Bold, p.text, align = TextAlign.Center, maxLines = 2)
            if (offer.notes.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                PText(offer.notes, 13.sp, FontWeight.Normal, p.textSecondary, align = TextAlign.Center, maxLines = 6, lineHeight = 18.sp)
            }
            Spacer(Modifier.height(14.dp))
            PText("OK to install  ·  Back for not now", 13.sp, FontWeight.Medium, p.text, align = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            // Android closes an app that updates itself: the launcher shows until Prism TV is opened again
            PText("Prism TV closes while it installs. Open it again from Home.", 12.sp, FontWeight.Normal, p.textSecondary, align = TextAlign.Center, maxLines = 2)
        }
    }
}
