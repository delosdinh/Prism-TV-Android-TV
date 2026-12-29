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

    /**
     * The video's subtitles as YouTube's player told them (its captions module): the tracks and the one on show. The
     * remote can't reach the player's own CC button, so the Up Next panel beside it has one ([nextCaptions]).
     */
    var captions by mutableStateOf(YoutubeEmbed.Captions.NONE)
        private set

    /** The player has been asked for its tracks and has not answered yet. */
    var captionsAsked by mutableStateOf(false)
        private set

    /** The player has told its tracks at least once (none told: the video has no subtitles). */
    private var captionsTold by mutableStateOf(false)

    /** The subtitles button's words. */
    val captionsWords: String get() = when {
        captionsAsked -> "Subtitles…"
        captions.tracks.isNotEmpty() -> "Subtitles · " + captions.words
        captionsTold -> "No subtitles"
        else -> "Subtitles"
    }

    /** Counts opens, so the view starts a new page and the timeout belongs to one trailer. */
    var opened by mutableIntStateOf(0)
        private set

    /** Runs JavaScript in the player's page; set by the view while it is shown. */
    var run: ((String) -> Unit)? = null

    /** The player's page for the current video. */
    val page: String? get() = key?.let { YoutubeEmbed.page(it, appId) }

    val baseUrl: String get() = YoutubeEmbed.baseUrl(appId)

    /**
     * Told once when the page closes (a song played for the music: [YoutubeEnd]); a trailer has none. A song never goes
     * to the box's YouTube app: Up Next goes on instead.
     */
    private var over: ((YoutubeEnd) -> Unit)? = null

    /** Plays [key] (a YouTube id); false when it is not one. [over]: a song of the music's, told how it ended. */
    fun open(key: String, name: String, over: ((YoutubeEnd) -> Unit)? = null): Boolean {
        if (YoutubeEmbed.page(key, appId) == null) return false
        this.over?.invoke(YoutubeEnd.CLOSED)
        this.over = over
        this.key = key
        this.name = name
        state = State.UNSTARTED
        ready = false
        position = 0.0
        length = 0.0
        captions = YoutubeEmbed.Captions.NONE
        captionsAsked = false
        captionsTold = false
        opened++
        return true
    }

    /**
     * The subtitles button: the next choice (Off, then each of the video's tracks in turn, then Off). Before the player
     * has said which tracks the video has, it is asked first and the first track is shown once it answers.
     */
    fun nextCaptions() {
        if (key == null || !ready) return
        if (captions.tracks.isEmpty()) {
            captionsAsked = true
            run?.invoke(YoutubeEmbed.CAPTIONS_ASK)
            return
        }
        YoutubeEmbed.captions(captions.next())?.let { run?.invoke(it) }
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

    /** Play or pause from outside the page (the box's media session: the remote's Play/Pause, the launcher). */
    fun setPlaying(on: Boolean) {
        if (key == null) return
        run?.invoke(if (on) YoutubeEmbed.PLAY else YoutubeEmbed.PAUSE)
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
        if (s == State.ENDED) finish(YoutubeEnd.ENDED)
    }

    fun onError(code: Int) {
        val k = key ?: return
        val f = YoutubeEmbed.failure(code)
        val song = over != null
        finish(YoutubeEnd.REFUSED)
        if (song) return say("YouTube won’t play “$name” here: skipped.")
        if (f.tryApp && openApp(k)) return
        say(f.words)
    }

    /** The page told its tracks ([YoutubeEmbed.Captions.parse]); a list asked for by the button shows its first track. */
    fun onTracks(json: String) {
        if (key == null) return
        val told = YoutubeEmbed.Captions.parse(json)
        captionsTold = true
        // a track turned off can leave the module with nothing to list: the tracks known stay
        captions = if (told.tracks.isEmpty() && captions.tracks.isNotEmpty()) captions.copy(on = told.on) else told
        if (captionsAsked) {
            captionsAsked = false
            if (told.on.isEmpty()) told.tracks.firstOrNull()?.let { t -> YoutubeEmbed.captions(t.code)?.let { run?.invoke(it) } }
        }
    }

    fun onTime(seconds: Double, total: Double) {
        if (key == null) return
        if (seconds.isFinite() && seconds >= 0) position = seconds
        if (total.isFinite() && total > 0) length = total
    }

    /** YouTube's player did not answer in [YoutubeEmbed.READY_TIMEOUT_MS] after open number [which]. */
    fun timedOut(which: Int) {
        if (key == null || ready || which != opened) return
        val song = over != null
        finish(YoutubeEnd.REFUSED)
        if (song) return say("YouTube didn’t answer: “$name” skipped.")
        say("YouTube didn’t answer. Check the box’s internet connection, or choose IMDb in Settings › Playback › Trailers from.")
    }

    /** Closes the page (the view lets the WebView go); a song of the music's is told how it ended. */
    fun finish(how: YoutubeEnd = YoutubeEnd.CLOSED) {
        if (key == null) return
        key = null
        ready = false
        run = null
        val told = over
        over = null
        close()
        told?.invoke(how)
    }

    companion object {
        const val SEEK_S = 10
    }
}

/** How YouTube's player ended a song it played for the music: to its end, closed with Back, or refused. */
enum class YoutubeEnd { ENDED, CLOSED, REFUSED }
