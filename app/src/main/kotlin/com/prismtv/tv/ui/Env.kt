package com.prismtv.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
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
    /**
     * A small copy of the playing video's picture, about [Int] px wide, and where the picture stands on the screen (px),
     * for the glass of the player's panels; null where the box gives none, and in tests.
     */
    val videoCopy: suspend (Int) -> VideoCopy? = { null },
    /**
     * No [videoCopy] at all: the panels over a film are filled flat, as Kodi's are. On Amlogic boxes the film is shown
     * on the box's own video layer and the copy comes back without it (the AM9 Pro, 24 Dec 2026: the panels the same
     * flat grey paused or playing, with copies made), yet each copy has the box hand over a decoded 4K picture: ten a
     * second made the picture stutter, one at a pause took 0.65 s and held the screen, and the box went down 0.45 s
     * into one with Dolby sent as it is (preview 325; not proven the cause).
     */
    val noVideoCopy: Boolean = false,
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
    /** The app's own picture (its launcher icon), for the banner; nothing on the desktop. */
    val appIcon: @Composable (Modifier) -> Unit = {},
)

val LocalEnv = staticCompositionLocalOf { Env() }

/** A copy of the video's picture ([Env.videoCopy]) and where on the screen the picture stands (px); null: all of it. */
class VideoCopy(val picture: ImageBitmap, val at: Rect?)
