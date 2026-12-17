package com.prismtv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View

/** What the screen asks of a player for its picture: Media3 ([ExoEngine]), mpv ([MpvEngine]) and the two together. */
interface VideoEngine {
    /**
     * A view for the picture. [behind]: behind the pages while browsing (filled to the screen, no subtitles). The view
     * made last is the one the picture goes to; the one before lets go when it goes ([detachVideo]).
     */
    fun videoView(context: Context, behind: Boolean = false): View

    /** [view] (one [videoView] made) went: the picture lets go of it, unless a newer view has it already. */
    fun detachVideo(view: View? = null)

    /**
     * A small copy of the picture on the screen now, [width] px wide, and where it stands in the window (px), for the
     * player panels' glass; null where the box gives none.
     */
    fun copyPicture(width: Int, done: (Bitmap?, Rect?) -> Unit)

    /** The player ends; it is not used again. */
    fun release()
}
