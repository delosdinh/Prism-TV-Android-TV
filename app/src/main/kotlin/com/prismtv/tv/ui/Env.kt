package com.prismtv.tv.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.tv.pictures.AppPictures
import com.prismtv.tv.pictures.PictureSource

/**
 * What the screens take from the box: the app's own pictures, the clock's words, and on Android 11
 * (no live blur) a way to blur a picture beforehand the Kodi skin's way ([com.prismtv.core.looks.StillBlur]).
 */
class Env(
    val backdrops: List<ImageBitmap> = emptyList(),
    /** The time as the box shows it (12 or 24 hours, its own setting). */
    val clock: () -> String = { "" },
    /** Blurs [picture] at 480 x 270 with [sigma] (pixels at 480) and [saturation]; null where blur is live. */
    val still: ((picture: ImageBitmap, sigma: Float, saturation: Float) -> ImageBitmap)? = null,
    /** This build's version, for the samples page and Software update. */
    val version: String = "",
    /** Every picture by its address: the app's own, the made-up titles' and TMDb's. */
    val pictures: PictureSource = AppPictures(backdrops),
)

val LocalEnv = staticCompositionLocalOf { Env() }
