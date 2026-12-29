package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.design.components.PText
import com.prismtv.tv.music.MusicVideoModel
import com.prismtv.tv.trailer.YoutubeModel
import kotlinx.coroutines.delay

/**
 * A YouTube trailer in YouTube's own player, full screen. Under the player (never over it: YouTube's rule) the title
 * and a line while YouTube's player loads; the player's page covers them once it draws.
 *
 * Music videos ([videos] active): Down opens their Up Next at the right, and the player steps aside into a window at the
 * left, beside it (still nothing drawn over the player); the list closed, it fills the screen again.
 */
@Composable
fun YoutubeScreen(m: YoutubeModel, videos: MusicVideoModel? = null) {
    val opened = m.opened
    LaunchedEffect(opened) {
        delay(YoutubeEmbed.READY_TIMEOUT_MS)
        m.timedOut(opened)
    }
    val aside = videos?.active == true && videos.listOpen
    // the player's place: the whole screen, or a window at the left beside Up Next
    val place = if (aside) Modifier.offset(YOUTUBE_WINDOW_X, YOUTUBE_WINDOW_Y).size(YOUTUBE_WINDOW_W, YOUTUBE_WINDOW_H) else Modifier.fillMaxSize()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            place,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText(m.name, 22.sp, FontWeight.SemiBold, Color.White, maxLines = 1, raw = true)
            val what = if (videos?.active == true) "music video" else "trailer"
            PText("Loading the $what from YouTube…", 14.sp, FontWeight.Medium, Color.White.copy(alpha = 0.6f), maxLines = 1)
        }
        // one call whatever its size, so the WebView (and the video in it) is kept as it steps aside and back
        if (m.key != null) LocalEnv.current.youtube(m, place)
        if (videos != null && videos.active) MusicVideoListView(videos, beside = true)
    }
}
