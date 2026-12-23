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

/** A picture asked for by address: [done] false while it is on its way; done with no picture = there is none. */
class Fetched(val picture: ImageBitmap?, val done: Boolean)

/**
 * The picture at [url] for words that change with it (a hero's logo): never the address before's while the new one
 * loads (rememberPicture keeps the old one until then, which stood the title before's logo over a new title's words).
 */
@Composable
fun rememberFetched(url: String?, maxWidth: Int): Fetched {
    val source = LocalEnv.current.pictures
    val u = url?.takeIf { it.isNotEmpty() }
    val inMemory = remember(u, maxWidth, source) { u?.let { source.cached(it, maxWidth) } }
    // (kept with the address it is for, as in rememberPictureNow)
    val loaded by produceState<Pair<String?, ImageBitmap?>>(null to null, u, maxWidth, source) {
        if (u != null && inMemory == null) value = u to source.load(u, maxWidth)
    }
    return when {
        u == null -> Fetched(null, true)
        inMemory != null -> Fetched(inMemory, true)
        loaded.first == u -> Fetched(loaded.second, true)
        else -> Fetched(null, false)
    }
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
