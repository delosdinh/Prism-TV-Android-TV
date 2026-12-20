package com.prismtv.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.theme.LocalLook
import kotlinx.coroutines.delay

/**
 * Glass over a page (the keyboard, pop-ups, menus, the Control Centre) sees the page that is really behind it,
 * blurred live: everything [page] draws (its picture, rows, words and glass), not only the page's picture.
 *
 * While [open], the page's picture is taken again every frame for the first [LIVE_MS] (the glass and what is under
 * it are still moving), then 10 times a second, so the blur follows whatever moves under the glass (a page's parts
 * can redraw on their own without the page's picture being taken again). Every frame for as long as it stayed open
 * kept a pop-up left up (Software update's offer on a quiet Home) redrawing the whole page 60 times a second.
 */
@Composable
fun GlassOver(
    open: Boolean,
    modifier: Modifier = Modifier.fillMaxSize(),
    /** A film plays under the page: nothing can be read back from it, so the glass over it is tinted only. */
    overVideo: Boolean = false,
    page: @Composable () -> Unit,
    over: @Composable () -> Unit,
) {
    val behind = rememberBackdrop(LocalLook.current.blurLevel)
    // once per backdrop (returning it: remember is for values, lint RememberReturnType)
    remember(behind) { behind.apply { hasPicture = true } }
    SideEffect { behind.overVideo = overVideo }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            frame.longValue = now
            if (now - start > LIVE_MS) delay(STEADY_MS)
        }
    }
    Box(modifier) {
        Box(Modifier.fillMaxSize().drawBehind { frame.longValue }.backdropSource(behind)) { page() }
        CompositionLocalProvider(LocalBackdrop provides behind) { over() }
    }
}

/** How long after opening the glass follows the page every frame. */
private const val LIVE_MS = 1_000L

/** Then how often it takes the page again. */
private const val STEADY_MS = 100L
