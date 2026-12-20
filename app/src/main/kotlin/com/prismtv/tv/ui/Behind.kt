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

/**
 * Glass over a page (the keyboard, pop-ups, menus, the Control Centre) sees the page that is really behind it,
 * blurred live: everything [page] draws (its picture, rows, words and glass), not only the page's picture.
 *
 * While [open], the page's picture is taken again every frame, so the blur follows whatever moves under the glass
 * (a page's parts can redraw on their own without the page's picture being taken again).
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
        while (open) withFrameMillis { frame.longValue = it }
    }
    Box(modifier) {
        Box(Modifier.fillMaxSize().drawBehind { frame.longValue }.backdropSource(behind)) { page() }
        CompositionLocalProvider(LocalBackdrop provides behind) { over() }
    }
}
