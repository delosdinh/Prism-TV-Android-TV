package com.prismtv.tv.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.settings.SettingsStore

/** The box's small player for Home's trailers (behind the page, on its own surface). */
interface TrailerVideo {
    /** Starts [url] at [volume] (0..1). */
    fun start(url: String, volume: Float)

    /** Starts [url] at [volume] with the request [headers] its server wants (a live channel's). */
    fun start(url: String, volume: Float, headers: Map<String, String>) = start(url, volume)

    /** It plays sound and its tracks have no picture (a radio channel). */
    val noPicture: Boolean get() = false

    fun volume(v: Float)

    fun stop()

    /** Where it is, in ms; below 0 before its first picture is drawn. */
    val positionMs: Long

    /** It has ended, or it could not play. */
    val over: Boolean
}

/** No player (tests, the desktop): nothing ever starts. */
object NoTrailerVideo : TrailerVideo {
    override fun start(url: String, volume: Float) = Unit
    override fun volume(v: Float) = Unit
    override fun stop() = Unit
    override val positionMs: Long get() = -1
    override val over: Boolean get() = true
}

/**
 * Trailers on Home (the add-on's service_main.Trailers and the skin's PTTrailer expressions): rest on a card in the
 * rows or on the Spotlight for Settings › Playback › Trailers › Start after, and its trailer plays behind the page;
 * once its picture is there the backdrop fades into it. "In the background" keeps the rows over it and goes full
 * screen after the chosen time (Go full screen); "Full screen" goes at once. Going full screen fades the page away
 * first (1.2 s). Another card, a page, a film or music stops it (the picture fades back over it, 0.7 s); Back stops
 * it, and so does any key while it is full screen. A title's trailer plays once until you move to another title.
 *
 * Trailers here come from IMDb whatever Trailers from says: YouTube's player may not be drawn under other things.
 */
class HomeTrailer(
    private val store: SettingsStore,
    private val video: TrailerVideo,
    /** Looks up [Title]'s trailer off the main thread and answers on it (null: none). */
    private val find: (Title, (String?) -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The trailer's surface is up behind Home. */
    var shown by mutableStateOf(false)
        private set

    /** Its picture is there: the backdrop and the focused card's glow give way to it. */
    var live by mutableStateOf(false)
        private set

    /** Going (or gone) full screen: the page fades away. */
    var going by mutableStateOf(false)
        private set

    /** A trailer is starting or playing (the Spotlight waits; Back stops it). */
    val playing: Boolean get() = playingFor.isNotEmpty() && stopAt == 0L

    private var focus = ""
    private var candidate = ""
    private var candidateSince = 0L
    private var since = 0L
    private var doneFor = ""
    private var playingFor = ""
    private var looking = ""
    private var started = 0L
    private var liveAt = 0L
    private var stopAt = 0L
    private var volume = 0f
    private var raise = false

    private val mode: String get() = store["trailer_mode"].ifEmpty { "off" }

    /** Start after, in ms; 0 with trailers on Home off. */
    private fun delayMs(): Long = if (mode == "off") 0 else store["trailer_delay"].toLongOrNull()?.coerceAtLeast(1)?.times(1000) ?: 8000

    /**
     * Twice a second or so, and after each key. [focused]: the card or Spotlight title with the focus (null on the
     * bar, the capsule or another page); [onHome]: Home is in front; [busy]: a film, music or a title starting.
     * [canStart]: nothing over Home (a menu over the card keeps a playing trailer going, but starts none).
     */
    fun tick(focused: Title?, onHome: Boolean, busy: Boolean, canStart: Boolean = true) {
        val t = now()
        if (stopAt != 0L) {
            if (t >= stopAt) {
                video.stop()
                finished()
            }
            return
        }
        if (busy) {
            if (playingFor.isNotEmpty()) {
                video.stop()
                finished()
            }
            since = t
            return
        }
        var key = if (onHome) keyOf(focused) else ""
        // going or gone full screen: Home is behind it, so "nothing focused" is no reason to stop
        if (playingFor.isNotEmpty() && going) key = focus
        if (key != focus) {
            if (key != candidate) {
                candidate = key
                candidateSince = t
            }
            // another card counts at once; a blank (the rows reloading) has to last a moment
            if (key.isNotEmpty() || t - candidateSince >= SETTLE_MS) {
                focus = key
                since = t
                if (key != doneFor) doneFor = ""
                if (playingFor.isNotEmpty() && playingFor != key) stop()
            }
        } else {
            candidate = key
        }
        if (playingFor.isNotEmpty()) {
            if (stopAt != 0L) return
            val at = video.positionMs
            if (video.over || (at < 0 && t - started > START_WAIT_MS)) {
                // it ended, or never started: not played again for this title
                if (live) stop() else {
                    video.stop()
                    finished()
                }
                return
            }
            if (!live) {
                if (at >= LIVE_AT_MS) {
                    liveAt = t
                    live = true
                }
            } else if (raise && t - liveAt > LIVE_AT_MS) {
                // the second step of the fade-in: up to the set volume once the picture is in
                video.volume(volume)
                raise = false
            }
            when {
                going -> Unit
                // the picture already fills the screen behind Home: the page fades away (the skin's 1.2 s)
                live && fullNow(t) && onHome -> going = true
                !onHome -> stop()
            }
            return
        }
        val delay = delayMs()
        if (delay == 0L || focus.isEmpty() || !onHome || !canStart || focus == doneFor || t - since < delay) return
        if (looking == focus) return
        val title = focused ?: return
        val want = focus
        looking = want
        find(title) { url ->
            if (looking == want) looking = ""
            if (url == null) {
                doneFor = want
                return@find
            }
            // you moved on while it was found
            if (focus != want || playingFor.isNotEmpty() || mode == "off") return@find
            begin(want, url)
        }
    }

    private fun begin(key: String, url: String) {
        val level = store["trailer_level"].toIntOrNull()?.coerceIn(0, 100) ?: 60
        volume = level / 100f
        raise = level > 0
        playingFor = key
        started = now()
        liveAt = 0
        live = false
        going = false
        shown = true
        // a little lower to start, up to the set volume once the picture is in
        video.start(url, volume * 0.7f)
    }

    private fun fullNow(t: Long): Boolean {
        if (mode == "fullscreen") return true
        val after = store["trailer_full"].toLongOrNull() ?: return false
        return after > 0 && t - liveAt >= after * 1000
    }

    /** Back on Home, any key while full screen, another title: the picture fades back over it, then it stops. */
    fun stop() {
        if (playingFor.isEmpty() || stopAt != 0L) return
        if (live) {
            live = false
            going = false
            video.volume(volume * 0.4f)
            stopAt = now() + FADE_OUT_MS
            return
        }
        video.stop()
        finished()
    }

    /** The trailer is in front (the page faded away): every key stops it and goes no further. */
    val takesKeys: Boolean get() = going && playingFor.isNotEmpty()

    private fun finished() {
        if (playingFor.isNotEmpty()) doneFor = playingFor
        playingFor = ""
        shown = false
        live = false
        going = false
        liveAt = 0
        stopAt = 0
        raise = false
    }

    companion object {
        const val SETTLE_MS = 600L
        const val START_WAIT_MS = 15_000L
        const val LIVE_AT_MS = 600L
        const val FADE_OUT_MS = 700L

        /** A film's or show's trailer ("movie:603", "tv:1399"; an episode's is its show's); "" for anything else. */
        fun keyOf(t: Title?): String {
            if (t == null || t.server != null) return ""
            return when (t.kind) {
                Kind.MOVIE -> if (t.tmdb != 0) "movie:${t.tmdb}" else t.imdb.takeIf { it.startsWith("tt") }.orEmpty()
                Kind.TV, Kind.EPISODE -> if (t.tmdb != 0) "tv:${t.tmdb}" else ""
                else -> ""
            }
        }
    }
}

/**
 * A title card's own trailer (the add-on's TitleWindow._card_trailer, Settings › Playback › Trailers › Trailer on a
 * title's card): two seconds after the card stage's words have come in, the trailer plays in the card behind them
 * (looked up while the words are on show, so it starts when the wait is over), zoomed by Trailer zoom to hide the
 * black bars many trailers carry. Down keeps it playing on the full page; Left / Right (another title), Back into
 * the row and Play stop it. Shares Home's player: only one of the two plays at a time.
 */
class CardTrailer(
    private val store: SettingsStore,
    private val video: TrailerVideo,
    private val find: (Title, (String?) -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The trailer's surface is up in the card. */
    var shown by mutableStateOf(false)
        private set

    /** Its first pictures are out: the card's picture gives way to it. */
    var live by mutableStateOf(false)
        private set

    /** Trailer zoom: 1 (Off) to 1.35 (Most). */
    val zoom: Float get() = (store["trailer_zoom"].toIntOrNull()?.takeIf { it in 100..145 } ?: 135) / 100f

    private var playingFor = ""
    private var doneFor = ""
    private var readyFor = ""
    private var readySince = 0L
    private var foundFor = ""
    private var found: String? = null
    private var looked = false
    private var started = 0L
    private var liveAt = 0L
    private var volume = 0f
    private var raise = false

    /**
     * [t]: the title on the page; [ready]: the card stage with its words on show; [open]: the page is in front (and
     * opened as a card).
     */
    fun tick(t: Title?, ready: Boolean, open: Boolean) {
        val key = if (open) HomeTrailer.keyOf(t).takeIf { t?.kind != Kind.EPISODE }.orEmpty() else ""
        // the card closed: its trailer plays again the next time it opens (it played only once a run before)
        if (!open && playingFor.isEmpty()) doneFor = foundFor.takeIf { found == null && looked }.orEmpty()
        if (playingFor.isNotEmpty()) {
            if (key != playingFor) {
                stop()
                return
            }
            val at = video.positionMs
            if (video.over || (at < 0 && now() - started > HomeTrailer.START_WAIT_MS)) {
                stop()
                return
            }
            if (!live && at >= HomeTrailer.LIVE_AT_MS) {
                live = true
                liveAt = now()
            } else if (live && raise && now() - liveAt > HomeTrailer.LIVE_AT_MS) {
                video.volume(volume)
                raise = false
            }
            return
        }
        if (store["trailer_card"] == "false" || key.isEmpty() || key == doneFor || t == null) return
        if (!ready) {
            if (key != readyFor) readySince = 0
            return
        }
        if (key != readyFor || readySince == 0L) {
            readyFor = key
            readySince = now()
        }
        // looked up while the words are on show
        if (foundFor != key) {
            foundFor = key
            found = null
            looked = false
            find(t) { url ->
                if (foundFor != key) return@find
                found = url
                looked = true
                if (url == null) doneFor = key
            }
        }
        if (!looked || now() - readySince < AFTER_MS) return
        val url = found ?: return
        val level = store["trailer_level"].toIntOrNull()?.coerceIn(0, 100) ?: 60
        volume = level / 100f
        raise = level > 0
        playingFor = key
        started = now()
        live = false
        shown = true
        video.start(url, volume * 0.7f)
    }

    fun stop() {
        if (playingFor.isEmpty()) return
        video.stop()
        doneFor = playingFor
        playingFor = ""
        shown = false
        live = false
        raise = false
    }

    val playing: Boolean get() = playingFor.isNotEmpty()

    private companion object {
        /** The card's words are on show this long before its trailer starts (CARD_TRAILER_AFTER). */
        const val AFTER_MS = 2_000L
    }
}
