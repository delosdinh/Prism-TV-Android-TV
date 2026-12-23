package com.prismtv.tv.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.live.Channel
import com.prismtv.tv.home.TrailerVideo

/**
 * The channel guide's small preview (the add-on's livepreview.py; Trung: "Live tv preview in a small square only plays
 * when focused to a channel for 5 secs or so", "Make sure to add proper stop so it doesn't bog the system"). A
 * channel rested on for five seconds, with the guide in front and nothing else playing, plays in the small screen
 * with its sound; it stops the moment the focus moves, leaves the list or the page closes. A channel whose picture
 * does not come within 20 s, that fails, or that has sound but no picture (a radio channel) is left alone for this
 * visit: the small screen says "No preview for this channel". On Android the player opens a stream on its own
 * thread, so the add-on's care around Kodi's main thread is not needed: stopping is always safe.
 */
class LivePreview(
    private val video: TrailerVideo,
    /** The channel's links to play, best first, with their headers (blocking; add-on channels ask the add-on). */
    private val streams: suspend (Channel) -> List<Pair<String, Map<String, String>>>,
    private val clock: () -> Long,
    private val background: (suspend () -> Unit) -> Unit,
) {
    enum class State { NONE, WAIT, LIVE, NO_PREVIEW }

    var state by mutableStateOf(State.NONE)
        private set

    /** The channel playing in the small screen (OK on it carries on full screen). */
    var playing: String? = null
        private set

    private var restKey: String? = null
    private var restSince = 0L
    private var startedAt = 0L
    private var started = false
    private var ask = 0
    private val none = HashSet<String>()

    /**
     * Four times a second while Prism TV is on the screen: [focused] the channel in focus in the guide's list (null:
     * the focus is elsewhere or the guide is not in front), [canPlay] nothing else plays and nothing covers the page.
     */
    fun tick(focused: Channel?, canPlay: Boolean) {
        val now = clock()
        if (focused == null || !canPlay) {
            stop()
            restKey = null
            state = State.NONE
            return
        }
        if (focused.id != restKey) {
            stop()
            restKey = focused.id
            restSince = now
            state = if (focused.id in none) State.NO_PREVIEW else State.NONE
            return
        }
        when (state) {
            State.NONE -> if (now - restSince >= AFTER_MS) begin(focused)
            State.WAIT -> when {
                failed() -> giveUp(focused.id)
                video.positionMs >= 0 -> state = State.LIVE
                started && now - startedAt >= OPEN_WAIT_MS -> giveUp(focused.id)
                started && video.noPicture && now - startedAt >= RADIO_MS -> giveUp(focused.id)
            }
            State.LIVE -> if (failed() || video.noPicture) giveUp(focused.id)
            State.NO_PREVIEW -> Unit
        }
    }

    private fun failed() = started && video.over

    private fun begin(ch: Channel) {
        state = State.WAIT
        started = false
        val r = ++ask
        background {
            val links = runCatching { streams(ch) }.getOrDefault(emptyList()).filter { it.first.isNotEmpty() }
            if (r != ask || restKey != ch.id || state != State.WAIT) return@background
            val first = links.firstOrNull()
            if (first == null) {
                giveUp(ch.id)
                return@background
            }
            val (url, headers) = first
            video.start(url, 1f, headers)
            playing = ch.id
            started = true
            startedAt = clock()
        }
    }

    private fun giveUp(id: String) {
        stop()
        none += id
        state = State.NO_PREVIEW
    }

    /** Ends what plays (the focus moved, a key that leaves, a film starting). */
    fun stop() {
        ask++
        if (started || playing != null) video.stop()
        started = false
        playing = null
        if (state == State.WAIT || state == State.LIVE) state = State.NONE
    }

    /** The guide closed: next visit every channel is tried again. */
    fun leave() {
        stop()
        none.clear()
        restKey = null
        state = State.NONE
    }

    companion object {
        /** s on a channel before its preview starts (livepreview.AFTER). */
        const val AFTER_MS = 5_000L

        /** For a picture, then the channel is left alone for this visit (OPEN_WAIT). */
        const val OPEN_WAIT_MS = 20_000L

        /** Sound with no picture this long: a radio channel, no preview (RADIO). */
        const val RADIO_MS = 2_500L
    }
}
