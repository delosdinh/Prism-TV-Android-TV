package com.prismtv.tv.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.components.PText
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.sources.PlayItem

/** Kodi's "sine in-out". */
private val Sine = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/**
 * The skin's "starting playback" page (prismtv-loading.xml, 1080p px / 2 = dp), shown while the add-ons are asked
 * ("Finding sources…") and while a source starts ("Starting…"): the title's backdrop full screen, slowly breathing in
 * and out (100 to 105 % over five seconds), darkened 60 % with a fall-off at the foot; the logo (400 x 130 dp in the
 * middle) or the name, pulsing between full and 35 % (1.1 s); an episode's line under it; the status at the foot.
 */
@Composable
fun LoadingPage(item: PlayItem, status: String, modifier: Modifier = Modifier) {
    val still = LocalLook.current.lite
    val inf = rememberInfiniteTransition(label = "loading")
    val zoom by inf.animateFloat(1f, if (still) 1f else 1.05f, infiniteRepeatable(tween(5000, easing = Sine), RepeatMode.Reverse), label = "loadingZoom")
    val pulse by inf.animateFloat(1f, 0.35f, infiniteRepeatable(tween(1100, easing = Sine), RepeatMode.Reverse), label = "loadingPulse")
    val backdrop = rememberPicture(item.title.fanart.ifEmpty { item.title.landscape }.takeIf { it.isNotEmpty() }, 1920)
    val logo = rememberPicture(item.title.logo.takeIf { it.isNotEmpty() }, 800)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (backdrop != null) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom }) { drawCover(backdrop, size) }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
        // scrim_bottom.png at 0, 580 px, 1920 x 500
        Box(Modifier.offset(y = 290.dp).fillMaxWidth().height(250.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = pulse }) {
            if (logo != null) {
                Canvas(Modifier.offset(x = 280.dp, y = 195.dp).size(400.dp, 130.dp)) { drawLogoCentred(logo, size) }
            } else {
                PText(item.heading, 48.sp, FontWeight.Bold, Color.White, Modifier.offset(y = 230.dp).fillMaxWidth().padding(horizontal = 80.dp), align = TextAlign.Center, maxLines = 1, raw = true)
            }
        }
        if (item.isEpisode) {
            PText(item.line, 15.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.8f), Modifier.offset(y = 345.dp).fillMaxWidth().padding(horizontal = 80.dp), align = TextAlign.Center)
        }
        PText(status, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.5f), Modifier.offset(y = 480.dp).fillMaxWidth(), align = TextAlign.Center)
    }
}
