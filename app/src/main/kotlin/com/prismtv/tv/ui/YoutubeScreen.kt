package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.design.components.PText
import com.prismtv.tv.trailer.YoutubeModel
import kotlinx.coroutines.delay

/**
 * A YouTube trailer in YouTube's own player, full screen. Under the player (never over it: YouTube's rule) the title
 * and a line while YouTube's player loads; the player's page covers them once it draws.
 */
@Composable
fun YoutubeScreen(m: YoutubeModel) {
    val opened = m.opened
    LaunchedEffect(opened) {
        delay(YoutubeEmbed.READY_TIMEOUT_MS)
        m.timedOut(opened)
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText(m.name, 22.sp, FontWeight.SemiBold, Color.White, maxLines = 1)
            PText("Loading the trailer from YouTube…", 14.sp, FontWeight.Medium, Color.White.copy(alpha = 0.6f), maxLines = 1)
        }
        if (m.key != null) LocalEnv.current.youtube(m, Modifier.fillMaxSize())
    }
}
