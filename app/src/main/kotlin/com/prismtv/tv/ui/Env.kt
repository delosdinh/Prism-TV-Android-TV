package com.prismtv.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.tv.pictures.AppPictures
import com.prismtv.tv.pictures.PictureSource
import com.prismtv.tv.trailer.YoutubeModel

/**
 * What the screens take from the box: the app's own pictures and the clock's words.
 */
class Env(
    val backdrops: List<ImageBitmap> = emptyList(),
    /** The time as the box shows it (12 or 24 hours, its own setting). */
    val clock: () -> String = { "" },
    /** A time ([Long]: ms since 1970) in the box's words, as [clock] (the player's "Ends at"). */
    val timeAt: (Long) -> String = { "" },
    /** This build's version, for the samples page and Software update. */
    val version: String = "",
    /** Every picture by its address: the app's own, the made-up titles' and TMDb's. */
    val pictures: PictureSource = AppPictures(backdrops),
    /** The video's surface (the box's player draws on it); nothing in tests and on the desktop. */
    val video: @Composable (Modifier) -> Unit = {},
    /** The same film's surface behind the pages while browsing, grown to fill the screen; nothing in tests. */
    val videoBehind: @Composable (Modifier) -> Unit = {},
    /** YouTube's own player for a trailer (the box's WebView); nothing in tests and on the desktop. */
    val youtube: @Composable (YoutubeModel, Modifier) -> Unit = { _, _ -> },
    /** Home's trailer, behind the page (the box's small player); nothing in tests and on the desktop. */
    val trailer: @Composable (Modifier) -> Unit = {},
    /** The Live TV guide's small preview (its own small player); nothing in tests and on the desktop. */
    val livePreview: @Composable (Modifier) -> Unit = {},
    /** The start-up screen's background with its travelling light (the box's picture and loop); nothing on the desktop. */
    val startUpLoop: @Composable (Modifier) -> Unit = {},
    /** The start-up screen's mark (his picture). */
    val startUpLogo: @Composable (Modifier) -> Unit = {},
    /** The turning ribbon over the mark's play symbol. */
    val startUpRibbon: @Composable (Modifier) -> Unit = {},
)

val LocalEnv = staticCompositionLocalOf { Env() }
