package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.components.PText
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.player.PlayerModel
import kotlinx.coroutines.delay

/**
 * The player: the video full screen (the box's own surface, under the app's drawing), and over it the Kodi skin's
 * floating controls (gen_player.seek_floating, 1080p px / 2 = dp): a dark fall-off at the foot, the title's logo
 * (or its name), the episode's or film's line, a thin bar with what is loaded and what has played, and the times.
 * They show for four seconds after a key, and stay while paused.
 */
@Composable
fun PlayerScreen(model: PlayerModel) {
    val env = LocalEnv.current
    val item = model.item
    LaunchedEffect(item) {
        while (model.item != null) {
            model.tick()
            delay(500)
        }
    }
    var wake by remember { mutableIntStateOf(0) }
    LaunchedEffect(model.controlsUntil) {
        val wait = model.controlsUntil - System.currentTimeMillis()
        if (wait > 0) delay(wait + 30)
        wake++
    }
    val shown = remember(wake, model.controlsUntil, model.playing) { model.controls }
    // the last item shown, so the loading page can fade out over the video after the player lets go of it
    var lastItem by remember { mutableStateOf(item) }
    if (item != null) lastItem = item
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        env.video(Modifier.fillMaxSize())
        val loading = model.status.isNotEmpty()
        if (model.buffering && !loading) Spinner(Modifier.align(Alignment.Center))
        AnimatedVisibility(shown && item != null && !loading, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
            if (item != null) Controls(model)
        }
        // the skin's loading page while the sources are found and the chosen one starts; it fades as the video shows
        AnimatedVisibility(loading, enter = fadeIn(tween(300)), exit = fadeOut(tween(400))) {
            lastItem?.let { LoadingPage(it, model.status.ifEmpty { "Starting…" }) }
        }
    }
}

@Composable
private fun Controls(model: PlayerModel) {
    val item = model.item ?: return
    Box(Modifier.fillMaxSize()) {
        // the dark fall-off (scrim_bottom.png at 0, 620 px, 1920 x 460)
        Box(Modifier.offset(y = 310.dp).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.8f)))))
        val logo = rememberPicture(item.title.logo.takeIf { it.isNotEmpty() }, 600)
        if (logo != null) {
            Canvas(Modifier.offset(x = 48.dp, y = 345.dp).size(230.dp, 56.dp)) { drawLogo(logo, size) }
        } else {
            PText(item.heading, 23.sp, FontWeight.Bold, Color.White, Modifier.offset(x = 48.dp, y = 367.dp).width(550.dp), shadow = true)
        }
        PText(item.line, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(x = 48.dp, y = 426.dp).width(320.dp), shadow = true)
        if (model.about.isNotEmpty()) {
            PText(model.about, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.offset(x = 432.dp, y = 427.dp).width(480.dp), align = TextAlign.End, shadow = true)
        }
        val d = model.durationMs.coerceAtLeast(1)
        val played = (model.positionMs.toFloat() / d).coerceIn(0f, 1f)
        val loaded = (model.bufferedMs.toFloat() / d).coerceIn(0f, 1f)
        Canvas(Modifier.offset(x = 48.dp, y = 474.dp).size(864.dp, 4.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = 0.25f), cornerRadius = r)
            if (model.durationMs > 0) {
                drawRoundRect(Color.White.copy(alpha = 0.25f), size = Size(size.width * loaded, size.height), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * played, size.height), cornerRadius = r)
            }
        }
        PText(PlayerModel.time(model.positionMs), 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.offset(x = 48.dp, y = 483.dp).width(250.dp), shadow = true)
        if (model.durationMs > 0) {
            PText(
                "-" + PlayerModel.time(model.durationMs - model.positionMs), 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f),
                Modifier.offset(x = 662.dp, y = 483.dp).width(250.dp), align = TextAlign.End, shadow = true,
            )
        }
    }
}

/** Loading: a ring turning once a second. */
@Composable
private fun Spinner(modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "spinTurn")
    Canvas(modifier.size(36.dp)) {
        val w = 3.dp.toPx()
        drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
        drawArc(Color.White, turn, 90f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}
