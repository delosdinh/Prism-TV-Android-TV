package com.prismtv.tv.pictures

import android.content.res.Resources
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource

/**
 * The app's own pictures (`local:N`: the three built-in backdrops, and debug builds' test picture), each decoded the
 * first time something shows it. Only Settings' previews, the design samples and a pinned Home picture use them;
 * decoding all of them at start kept about 25 MB (1920×1080 each) for the app's life.
 */
class OwnPictures(private val resources: Resources, private val ids: List<Int>) : AbstractList<ImageBitmap>() {
    private val made = arrayOfNulls<ImageBitmap>(ids.size)

    override val size: Int get() = ids.size

    override fun get(index: Int): ImageBitmap {
        made[index]?.let { return it }
        return synchronized(made) {
            made[index] ?: ImageBitmap.imageResource(resources, ids[index]).also { made[index] = it }
        }
    }

    // the same list only by being the same object: a list's own equals would read (and decode) every picture
    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = System.identityHashCode(this)
}
