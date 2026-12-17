package com.prismtv.tv.trailer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.core.play.YoutubeEmbed.State
import com.prismtv.tv.Nav

/**
 * A YouTube trailer in YouTube's own player inside Prism TV ([YoutubeEmbed]). The remote drives the player through
 * its API: OK and Play/Pause pause or play, Left and Right go back or on 10 seconds, Back closes. YouTube draws its
 * own controls; Prism TV draws nothing over the player (YouTube's rule). At the end the page closes, as an IMDb
 * trailer's player does.
 */
class YoutubeModel(
    /** The app's id: the page's https address names it (YouTube's client identity for WebView apps). */
    private val appId: String,
    private val say: (String) -> Unit,
    /** The box's YouTube app, for a trailer whose owner lets it play only on YouTube itself. False: no app took it. */
    private val openApp: (String) -> Boolean,
    private val close: () -> Unit,
) {
    /** The video playing ([open]), null when closed. */
    var key by mutableStateOf<String?>(null)
        private set

    /** The title it is the trailer of (the page shows it while YouTube's player loads). */
    var name by mutableStateOf("")
        private set

    var state by mutableStateOf(State.UNSTARTED)
        private set

    /** YouTube's player has started (its API answered). */
    var ready by mutableStateOf(false)
        private set

    var position by mutableDoubleStateOf(0.0)
        private set
    var length by mutableDoubleStateOf(0.0)
        private set

    /** Counts opens, so the view starts a new page and the timeout belongs to one trailer. */
    var opened by mutableIntStateOf(0)
        private set

    /** Runs JavaScript in the player's page; set by the view while it is shown. */
    var run: ((String) -> Unit)? = null

    /** The player's page for the current video. */
    val page: String? get() = key?.let { YoutubeEmbed.page(it, appId) }

    val baseUrl: String get() = YoutubeEmbed.baseUrl(appId)

    /** Plays [key] (a YouTube id); false when it is not one. */
    fun open(key: String, name: String): Boolean {
        if (YoutubeEmbed.page(key, appId) == null) return false
        this.key = key
        this.name = name
        state = State.UNSTARTED
        ready = false
        position = 0.0
        length = 0.0
        opened++
        return true
    }

    fun onKey(k: Nav): Boolean {
        if (key == null) return false
        when (k) {
            Nav.OK, Nav.PLAY_PAUSE -> run?.invoke(if (state == State.PLAYING || state == State.BUFFERING) YoutubeEmbed.PAUSE else YoutubeEmbed.PLAY)
            Nav.LEFT -> seek(-SEEK_S)
            Nav.RIGHT -> seek(SEEK_S)
            Nav.BACK -> finish()
            Nav.UP, Nav.DOWN, Nav.MENU -> Unit
        }
        return true
    }

    private fun seek(by: Int) {
        if (!ready) return
        run?.invoke(YoutubeEmbed.seekBy(by))
        position = (position + by).coerceIn(0.0, if (length > 0) length else Double.MAX_VALUE)
    }

    // -- what the page says (called on the main thread by the view) --------------------------------------------------

    fun onReady() {
        if (key != null) ready = true
    }

    fun onState(code: Int) {
        if (key == null) return
        val s = State.of(code) ?: return
        state = s
        if (s == State.PLAYING) ready = true
        if (s == State.ENDED) finish()
    }

    fun onError(code: Int) {
        val k = key ?: return
        val f = YoutubeEmbed.failure(code)
        finish()
        if (f.tryApp && openApp(k)) return
        say(f.words)
    }

    fun onTime(seconds: Double, total: Double) {
        if (key == null) return
        if (seconds.isFinite() && seconds >= 0) position = seconds
        if (total.isFinite() && total > 0) length = total
    }

    /** YouTube's player did not answer in [YoutubeEmbed.READY_TIMEOUT_MS] after open number [which]. */
    fun timedOut(which: Int) {
        if (key == null || ready || which != opened) return
        finish()
        say("YouTube didn’t answer. Check the box’s internet connection, or choose IMDb in Settings › Playback › Trailers from.")
    }

    /** Closes the page (the view lets the WebView go). */
    fun finish() {
        if (key == null) return
        key = null
        ready = false
        run = null
        close()
    }

    companion object {
        const val SEEK_S = 10
    }
}
