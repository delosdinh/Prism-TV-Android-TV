package com.prismtv.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.theme.LocalLook
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The glass of the player's panels over the video (Trung, 16 Dec 2026: "Can the android still use the context menu
 * type background when video is playing for the panels? Like all the panels that is opened in the player controls?",
 * then "including the episode/chapter panels"). Kodi cannot read the video back, so its panels over a film are filled
 * flat (filmfill.py); here a small copy of the picture is taken [EVERY_MS] (on Amlogic boxes once, while paused:
 * [Env.videoCopyOnce]) while the controls or a panel are up
 * ([Env.videoCopy]), drawn where the picture stands, black round it, and recorded as a backdrop that is never shown
 * itself: the panels' glass shows it blurred, as the long-press menu's glass shows a page ([rememberMenuGlass]).
 *
 * Where the box gives no copy (tunnelled playback, some hardware video paths, a protected film), [shows] stays false
 * and the panels keep Kodi's flat fill.
 */
@Stable
class VideoGlass(val backdrop: Backdrop) {
    /** The copy now under the glass. */
    internal var copy by mutableStateOf<VideoCopy?>(null)

    /** A copy is there: the panels stand on the menu's glass over it. */
    val shows: Boolean get() = copy != null
}

@Composable
fun rememberVideoGlass(): VideoGlass {
    val backdrop = rememberBackdrop(LocalLook.current.blurLevel)
    return remember(backdrop) { VideoGlass(backdrop) }
}

/**
 * Takes the copies while [active] (the copy before stays under a panel that is closing), and records them for
 * [glass]'s backdrop; draws nothing on the screen. [sample]: the debug builds' made-up player, whose "video" is this
 * picture over the whole screen. A new [item] starts without a copy. [still]: the film is paused; with
 * [Env.videoCopyOnce] the one copy is taken only then, once the paused screen is in (a stutter of a still picture can't
 * be seen), the panels being filled flat while it moves.
 */
@Composable
fun VideoGlassSource(glass: VideoGlass, active: Boolean, sample: ImageBitmap?, item: Any?, still: Boolean = false) {
    val env = LocalEnv.current
    val once = env.videoCopyOnce
    LaunchedEffect(item) { if (sample == null) glass.copy = null }
    LaunchedEffect(active, sample, item, if (once) still else false) {
        if (sample != null) {
            glass.copy = VideoCopy(sample, null)
            return@LaunchedEffect
        }
        if (!active) return@LaunchedEffect
        if (once && !still) {
            // Amlogic boxes, the film moving: Kodi's flat fill (each copy made the AM9 Pro's picture stutter while
            // the controls were up: Trung, 24 Dec 2026, "when the glass hides it's fine again")
            glass.copy = null
            return@LaunchedEffect
        }
        if (once) {
            // Amlogic boxes, paused: the paused screen comes in first and the glass fills in after it, since a copy
            // can hold the box's graphics for up to half a second (the AM9 Pro, 24 Dec 2026: the paused screen came
            // up 0.7 to 1.2 s after the key, its panels flat all the same); a box that gave none once gets no more
            // asks this run
            if (noCopies) {
                glass.copy = null
                return@LaunchedEffect
            }
            delay(ONCE_AFTER_MS)
            val c = env.videoCopy(COPY_W)
            if (c == null) noCopies = true
            glass.copy = c
            return@LaunchedEffect
        }
        var misses = 0
        while (true) {
            val c = env.videoCopy(COPY_W)
            if (c != null) {
                glass.copy = c
                misses = 0
            } else if (++misses >= MISSES) {
                // a box that gives no copy (or stopped giving them): the panels' flat fill
                glass.copy = null
            }
            delay(EVERY_MS)
        }
    }
    val copy = glass.copy
    SideEffect {
        glass.backdrop.hasPicture = copy != null
        glass.backdrop.overVideo = copy == null
    }
    if (copy == null) return
    Canvas(Modifier.fillMaxSize().backdropSource(glass.backdrop, show = false)) {
        drawRect(Color.Black)
        val o = glass.backdrop.origin
        val at = copy.at
        val left = (at?.left?.minus(o.x) ?: 0f).roundToInt()
        val top = (at?.top?.minus(o.y) ?: 0f).roundToInt()
        val w = (at?.width ?: size.width).roundToInt()
        val h = (at?.height ?: size.height).roundToInt()
        val p = copy.picture
        if (at == null) {
            // the made-up player's picture fills the screen, cut to its shape (ContentScale.Crop)
            val scale = maxOf(size.width / p.width, size.height / p.height)
            val sw = (size.width / scale).roundToInt().coerceIn(1, p.width)
            val sh = (size.height / scale).roundToInt().coerceIn(1, p.height)
            drawImage(
                p, srcOffset = IntOffset((p.width - sw) / 2, (p.height - sh) / 2), srcSize = IntSize(sw, sh),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            )
        } else {
            drawImage(p, srcOffset = IntOffset.Zero, srcSize = IntSize(p.width, p.height), dstOffset = IntOffset(left, top), dstSize = IntSize(w, h))
        }
    }
}

/** How wide the copy is: blurred, it needs no more (a 1080p screen's Frosted blur spreads over 50 px and more). */
private const val COPY_W = 192

/** How often the copy is taken (ten a second: the blur follows the film without a stutter worth seeing). */
private const val EVERY_MS = 100L

/** Copies missed in a row before the panels go back to the flat fill. */
private const val MISSES = 3

/**
 * With one copy a pause ([Env.videoCopyOnce]): the wait after the pause before it is asked for, once the paused
 * screen (a 240 ms fade) is in.
 */
private const val ONCE_AFTER_MS = 600L

/** With one copy a pause: the box gave none once (on the AM9 Pro, a Dolby Vision film): flat fill for the rest of the run. */
private var noCopies = false
