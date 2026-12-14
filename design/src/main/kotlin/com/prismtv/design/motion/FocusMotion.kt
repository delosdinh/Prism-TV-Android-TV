package com.prismtv.design.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The last remote press, for tvOS-style focus motion (the launcher's ui/FocusMotion.kt). The newly focused thing
 * leans toward the move and settles with a little sway; a press that goes nowhere nudges it.
 */
@Stable
class FocusMotion {
    var tick by mutableIntStateOf(0)
        private set
    var dx by mutableFloatStateOf(0f)
        private set
    var dy by mutableFloatStateOf(0f)
        private set

    /** True when the press didn't move focus (the end of a row or a column). */
    var edge by mutableStateOf(false)
        private set

    /** When the press came (ms), so something focused some other way doesn't lean. */
    var at = 0L
        private set

    fun moved(dx: Float, dy: Float) = set(dx, dy, false)
    fun bumped(dx: Float, dy: Float) = set(dx, dy, true)

    private fun set(x: Float, y: Float, e: Boolean) {
        dx = x
        dy = y
        edge = e
        at = now()
        tick++
    }

    companion object {
        fun now(): Long = System.nanoTime() / 1_000_000L
    }
}

val LocalFocusMotion = staticCompositionLocalOf { FocusMotion() }

/** Lean (arrival) and nudge (edge) offsets for one focused thing. */
@Stable
class WobbleState {
    val lean = Animatable(0f)
    val nudge = Animatable(0f)
    var dx by mutableFloatStateOf(0f)
    var dy by mutableFloatStateOf(0f)
}

/**
 * Drives [WobbleState] while [focused]. Arrival: a push toward the move that sways back (spring 0.42 / 230,
 * starting at 9 /s). Edge: a quicker, stiffer bump in the pressed direction (0.34 / 420, at 15 /s).
 */
@Composable
fun rememberWobble(focused: Boolean, enabled: Boolean): WobbleState {
    val state = remember { WobbleState() }
    val motion = LocalFocusMotion.current
    LaunchedEffect(focused, enabled) {
        if (!focused || !enabled) {
            state.lean.snapTo(0f)
            state.nudge.snapTo(0f)
            return@LaunchedEffect
        }
        var first = true
        snapshotFlow { motion.tick }.collect {
            val arrival = first
            first = false
            if (motion.edge && !arrival) {
                state.dx = motion.dx
                state.dy = motion.dy
                launch { state.nudge.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 420f), initialVelocity = 15f) }
            } else if (arrival && !motion.edge && FocusMotion.now() - motion.at < 300) {
                state.dx = motion.dx
                state.dy = motion.dy
                launch { state.lean.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 230f), initialVelocity = 9f) }
            }
        }
    }
    return state
}

/** Applies a wobble: a small shift and tilt toward the move. */
fun Modifier.wobble(w: WobbleState, shift: Float = 9f, tilt: Float = 9f, bump: Float = 11f): Modifier = graphicsLayer {
    val l = w.lean.value
    val n = w.nudge.value
    translationX = (w.dx * (l * shift + n * bump)).dp.toPx()
    translationY = (w.dy * (l * shift * 0.7f + n * bump)).dp.toPx()
    rotationY = w.dx * l * tilt
    rotationX = -w.dy * l * tilt * 0.7f
    cameraDistance = 14f * density
}

/**
 * The launcher's Grow & Shrink (its GridTile, Trung's ask of 9 Dec 2026: "focus animations and motion like the
 * launcher grow and shrink"): a quick grow that settles with a little give, more with Focus Wobble on, and a fully
 * damped shrink back as the focus moves on.
 */
fun growSpec(focused: Boolean, wobble: Boolean): SpringSpec<Float> = when {
    focused && wobble -> spring(dampingRatio = 0.6f, stiffness = 380f)
    focused -> spring(dampingRatio = 0.82f, stiffness = 520f)
    else -> spring(dampingRatio = 1f, stiffness = 620f)
}

/**
 * The launcher's lean for a button-sized thing (a pill, a round button, a tab): toward the move as it takes the focus,
 * a bump at an edge; off with Focus tilt off or in Lite. Put it before the grow's graphicsLayer.
 */
@Composable
fun Modifier.focusLean(focused: Boolean, shift: Float = 4f, tilt: Float = 6f, bump: Float = 5f): Modifier {
    val look = com.prismtv.design.theme.LocalLook.current
    val w = rememberWobble(focused, look.focusSway && !look.lite)
    return this.wobble(w, shift, tilt, bump)
}
