package com.prismtv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.prismtv.core.play.Engine
import com.prismtv.core.play.TwoEngines

/**
 * The player the app uses: Media3 ([ExoEngine]) with mpv ([MpvEngine]) behind it, as Settings › Playback › Video player
 * says ([TwoEngines]). The screen's views hold whichever player is playing: when the other one takes over, its picture
 * view replaces the first one's in each of them. mpv is only made when a video first needs it.
 */
class PlayerPair private constructor(
    private val exo: ExoEngine,
    private val mpv: Lazy<MpvEngine?>,
    private val two: TwoEngines,
) : Engine by two, VideoEngine {

    /** A view [videoView] made: the holder the screen shows, and what it was made for. */
    private class Shown(val holder: FrameLayout, val behind: Boolean)

    /** The views still on the screen, oldest first (the newest is the one the picture goes to). */
    private val shown = mutableListOf<Shown>()
    private var showing: VideoEngine = exo

    init {
        two.onSwitch = { e -> show(if (e === exo) exo else mpv.value ?: exo) }
    }

    private fun show(next: VideoEngine) {
        if (next === showing) return
        val before = showing
        showing = next
        // oldest first, so the newest view is made last and has the picture
        for (s in shown) {
            val old = s.holder.getChildAt(0)
            before.detachVideo(old)
            s.holder.removeAllViews()
            s.holder.addView(next.videoView(s.holder.context, s.behind), fill())
        }
    }

    private fun fill() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    override fun videoView(context: Context, behind: Boolean): View {
        val holder = FrameLayout(context)
        holder.addView(showing.videoView(context, behind), fill())
        shown += Shown(holder, behind)
        return holder
    }

    override fun detachVideo(view: View?) {
        val s = shown.firstOrNull { it.holder === view }
        if (view != null && s == null) return
        showing.detachVideo(s?.holder?.getChildAt(0))
        if (s != null) shown.remove(s) else shown.clear()
    }

    override fun copyPicture(width: Int, done: (Bitmap?, Rect?) -> Unit) = showing.copyPicture(width, done)

    /** mpv is the one playing now (Stream info says which player plays). */
    val onSecond: Boolean get() = two.onSecond

    override fun release() {
        exo.release()
        if (mpv.isInitialized()) mpv.value?.release()
    }

    companion object {
        /** [first]: the Playback settings the first Media3 player is made with (ExoEngine). */
        fun make(context: Context, first: com.prismtv.core.play.PlayerSetup? = null): PlayerPair {
            val exo = ExoEngine(context, first)
            val mpv = lazy { MpvEngine.make(context) }
            return PlayerPair(exo, mpv, TwoEngines(exo) { mpv.value })
        }
    }
}
