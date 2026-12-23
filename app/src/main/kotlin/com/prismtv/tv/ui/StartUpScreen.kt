package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.prismtv.core.browse.StartUp

/** Kodi's "sine" tween, in and out. */
private val SineInOut = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/** Kodi's cubic ease in (the mark growing as the screen goes). */
private val CubicIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)

/**
 * The start-up screen (the Kodi skin's Home overlay, 0.31.0 to 0.99.87): his background with the travelling light
 * drifting slowly (100 to 108 per cent over 9 s and back), his mark standing still over it with the turning ribbon on
 * its play symbol, three dots breathing under it. Home loads underneath; [StartUp] says when it lifts, and it fades
 * away over 600 ms while the mark grows to 118 per cent. The pictures and the moving layers are the box's
 * ([Env.startUpLoop], [Env.startUpLogo], [Env.startUpRibbon]); on the desktop check there is only the dark ground.
 *
 * Places are the skin's, halved (1080p px / 2 = dp): the mark 640, 320, 690 x 370; the ribbon 659, 339, 324 square;
 * the dots 16 px at 924, 952 and 980 across, 760 down.
 */
@Composable
fun StartUpScreen(shown: Boolean) {
    val env = LocalEnv.current
    AnimatedVisibility(shown, enter = EnterTransition.None, exit = fadeOut(tween(StartUp.FADE_MS, easing = SineInOut))) {
        val grow by transition.animateFloat({ tween(StartUp.FADE_MS, easing = CubicIn) }, label = "startUpMark") {
            if (it == EnterExitState.PostExit) StartUp.MARK_GROW else 1f
        }
        val loop = rememberInfiniteTransition(label = "startUp")
        val drift by loop.animateFloat(1f, StartUp.DRIFT, infiniteRepeatable(tween(StartUp.DRIFT_MS, easing = SineInOut), RepeatMode.Reverse), label = "drift")
        Box(Modifier.fillMaxSize().background(Color(0xFF020315))) {
            // the background and the travelling light, drifting about the middle
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = drift; scaleY = drift }) {
                env.startUpLoop(Modifier.fillMaxSize())
            }
            // the mark and its ribbon, growing about the skin's 822, 500 as the screen goes
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    transformOrigin = TransformOrigin(411f / 960f, 250f / 540f)
                },
            ) {
                env.startUpLogo(Modifier.offset(320.dp, 160.dp).size(345.dp, 185.dp))
                env.startUpRibbon(Modifier.offset(329.5.dp, 169.5.dp).size(162.dp))
            }
            // three dots, each breathing from a quarter to whole over 600 ms and back, 200 ms after the one before
            listOf(Color(0xFFBFE6FF), Color(0xFFC9B4FF), Color(0xFFFF9DE9)).forEachIndexed { i, c ->
                val breath by loop.animateFloat(
                    0.25f, 1f,
                    infiniteRepeatable(tween(600, easing = SineInOut), RepeatMode.Reverse, initialStartOffset = StartOffset(200 * i)),
                    label = "dot$i",
                )
                Box(Modifier.offset((462 + 14 * i).dp, 380.dp).size(8.dp).graphicsLayer { alpha = breath }.clip(CircleShape).background(c))
            }
        }
    }
}
