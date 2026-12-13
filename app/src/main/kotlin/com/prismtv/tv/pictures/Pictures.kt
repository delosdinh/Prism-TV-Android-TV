package com.prismtv.tv.pictures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.tv.ui.LocalEnv

/**
 * Where pictures come from, by address: `local:N` (the app's own pictures), `sample:SHAPE/N` (drawn by the app for
 * the made-up titles) or a web address (TMDb's). The box's loader keeps them in memory and on disk.
 */
interface PictureSource {
    /** Already in memory, at this width or larger: shown at once. */
    fun cached(url: String, maxWidth: Int): ImageBitmap?

    /** The picture, at most about [maxWidth] pixels wide; null when it cannot be had. */
    suspend fun load(url: String, maxWidth: Int): ImageBitmap?
}

/** The app's own pictures (`local:N`), then [other] for the rest. */
class AppPictures(private val backdrops: List<ImageBitmap>, private val other: PictureSource? = null) : PictureSource {
    private fun local(url: String): ImageBitmap? =
        if (url.startsWith(LOCAL)) backdrops.getOrNull(url.removePrefix(LOCAL).toIntOrNull() ?: -1) else null

    override fun cached(url: String, maxWidth: Int): ImageBitmap? = local(url) ?: other?.cached(url, maxWidth)

    override suspend fun load(url: String, maxWidth: Int): ImageBitmap? = local(url) ?: other?.load(url, maxWidth)

    private companion object {
        const val LOCAL = "local:"
    }
}

/** The picture at [url] (null while it loads, or when there is none). */
@Composable
fun rememberPicture(url: String?, maxWidth: Int): ImageBitmap? {
    val source = LocalEnv.current.pictures
    val picture by produceState(url?.takeIf { it.isNotEmpty() }?.let { source.cached(it, maxWidth) }, url, maxWidth, source) {
        value = if (url.isNullOrEmpty()) null else source.cached(url, maxWidth) ?: source.load(url, maxWidth)
    }
    return picture
}

/**
 * The picture at [url], from memory in the very frame [url] changes when it is there (the card stage's neighbours:
 * the card that slides to the middle shows its picture at once, not the one before for a frame).
 */
@Composable
fun rememberPictureNow(url: String?, maxWidth: Int): ImageBitmap? {
    val source = LocalEnv.current.pictures
    val now = remember(url, maxWidth, source) { url?.takeIf { it.isNotEmpty() }?.let { source.cached(it, maxWidth) } }
    val later = rememberPicture(url, maxWidth)
    return now ?: later
}
