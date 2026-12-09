package com.prismtv.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.tv.pictures.AppPictures
import com.prismtv.tv.pictures.PictureSource

/**
 * What the screens take from the box: the app's own pictures and the clock's words.
 */
class Env(
    val backdrops: List<ImageBitmap> = emptyList(),
    /** The time as the box shows it (12 or 24 hours, its own setting). */
    val clock: () -> String = { "" },
    /** This build's version, for the samples page and Software update. */
    val version: String = "",
    /** Every picture by its address: the app's own, the made-up titles' and TMDb's. */
    val pictures: PictureSource = AppPictures(backdrops),
    /** The video's surface (the box's player draws on it); nothing in tests and on the desktop. */
    val video: @Composable (Modifier) -> Unit = {},
)

val LocalEnv = staticCompositionLocalOf { Env() }
