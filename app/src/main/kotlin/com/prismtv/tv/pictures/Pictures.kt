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

    /** Any copy of it already in memory, the largest first (shown until the size asked for comes). */
    fun cachedAny(url: String): ImageBitmap? = null

    /** The picture, at most about [maxWidth] pixels wide; null when it cannot be had. */
    suspend fun load(url: String, maxWidth: Int): ImageBitmap?
}

/** The app's own pictures (`local:N`), then [other] for the rest. */
class AppPictures(private val backdrops: List<ImageBitmap>, private val other: PictureSource? = null) : PictureSource {
    private fun local(url: String): ImageBitmap? =
        if (url.startsWith(LOCAL)) backdrops.getOrNull(url.removePrefix(LOCAL).toIntOrNull() ?: -1) else null

    override fun cached(url: String, maxWidth: Int): ImageBitmap? = local(url) ?: other?.cached(url, maxWidth)

    override fun cachedAny(url: String): ImageBitmap? = local(url) ?: other?.cachedAny(url)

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
 * the card that slides to the middle shows its picture at once, not the one before for a frame). Until the size
 * asked for is in memory, any smaller copy already there stands in (the card stage grows out of Home's copy).
 */
@Composable
fun rememberPictureNow(url: String?, maxWidth: Int): ImageBitmap? {
    val source = LocalEnv.current.pictures
    val u = url?.takeIf { it.isNotEmpty() }
    val exact = remember(u, maxWidth, source) { u?.let { source.cached(it, maxWidth) } }
    val near = remember(u, source) { if (exact != null) null else u?.let { source.cachedAny(it) } }
    // (kept with the address it is for: a state from the address before is never shown for the new one)
    val loaded by produceState<Pair<String?, ImageBitmap?>>(null to null, u, maxWidth, source) {
        if (u != null && exact == null) value = u to source.load(u, maxWidth)
    }
    return exact ?: loaded.second.takeIf { loaded.first == u } ?: near
}
