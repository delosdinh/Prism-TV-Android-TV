package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.LyricsFound
import com.prismtv.core.music.LyricsTranslation
import com.prismtv.core.music.MusicItem
import com.prismtv.tv.Nav

/**
 * Now Playing (music_window.NowPlayingWindow, the skin's prismtv-nowplaying.xml), as Apple Music's: the cover, the
 * song and the artist, more (top right), the progress and the time with Dolby Atmos / Lossless and the source it
 * plays from, back / play / next; Lyrics (the line being sung bright, the rest dim) and Up Next (shuffle, repeat,
 * autoplay, then what comes next) take the middle; Stop ends the music. Back leaves Lyrics or Up Next, then the page.
 */
class NowPlayingModel(
    val player: MusicPlayer,
    /** The song's lyrics for a stream of so many seconds (0: not known yet) (blocking; null: lyrics switched off). */
    private val lyricsOf: suspend (MusicItem, Int) -> LyricsFound?,
    private val autoplay: () -> Boolean,
    private val setAutoplay: (Boolean) -> Unit,
    /** The more button's menu for the song. */
    private val more: (MusicItem) -> Unit,
    /** The menu of a song of Up Next (its place in Up Next): Play Now, Move Up / Down, Remove, Library… */
    private val queueMenu: (Int, MusicItem) -> Unit = { _, _ -> },
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    /** The music screensaver (the skin's button between Lyrics and Stop: his "add a button in the now playing to show screensaver"). */
    private val saver: () -> Unit = {},
    /** Settings › Music › Lyrics timing: every line shown this many seconds earlier (less than 0: later). */
    private val leadOf: () -> Double = { 0.0 },
    /** The wait between looks for the stream's length (tests: none). */
    private val pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    /** The song's own music video, or null (blocking: its source, then YouTube). */
    private val videoOf: suspend (MusicItem) -> MusicItem? = { null },
    /** Plays a music video (the music pauses; YouTube's picks follow it). */
    private val playVideo: (MusicItem) -> Unit = {},
    /** Settings › Music › Translate lyrics: "off" or a language. */
    private val languageOf: () -> String = { LyricsTranslation.OFF },
    /** The lines in that language ("" for a line with none; empty: nothing to show; null: no answer) (blocking). */
    private val saidOf: suspend (List<String>, String) -> List<String>? = { _, _ -> emptyList() },
) {
    enum class Focus { VIDEO, MORE, PREV, PLAY, NEXT, LYRICS, SAVER, STOP, QUEUE, SHUFFLE, REPEAT, AUTO, LIST, SCROLL }

    /**
     * The song's own music video, once found (the add-on's NP_VIDEO, 0.97.0: the Music Video button left of more shows
     * only when the song has a real one); null while there is none.
     */
    var video by mutableStateOf<MusicItem?>(null)
        private set
    private var videoFor = ""

    /** "", "lyrics" or "queue". */
    var mode by mutableStateOf("")
        private set
    var focus by mutableStateOf(Focus.PLAY)
        private set

    var lyrics by mutableStateOf<LyricsFound?>(null)
        private set
    private var lyricsFor = ""

    /** Up Next's focused song and the first shown. */
    var listAt by mutableIntStateOf(0)
        private set
    var listFirst by mutableIntStateOf(0)
        private set

    /** Plain lyrics scrolled by this many lines. */
    var scroll by mutableIntStateOf(0)
        private set

    var autoOn by mutableStateOf(true)
        private set

    /** The lyrics' lead in seconds ([leadOf], read as the page opens and when it is changed). */
    var lead by mutableStateOf(0.0)
        private set

    fun leadChanged() {
        lead = leadOf()
    }

    /** The translation of each line showing ("" for a line with none): the timed lines', or the text's; empty for none. */
    var said by mutableStateOf<List<String>>(emptyList())
        private set
    private var language = ""
    private var saidAsk = 0

    /** Translate lyrics was changed, or may have been ([noAnswer]: told when the translator does not answer). */
    fun languageChanged(noAnswer: () -> Unit = {}) {
        if (languageOf() == language) return
        language = languageOf()
        said = emptyList()
        background { translate(noAnswer) }
    }

    /** The lyrics [showing] now, their translation following when it comes. */
    private suspend fun show(showing: LyricsFound) {
        val same = linesOf(showing) == linesOf(lyrics)
        lyrics = showing
        if (same) return
        said = emptyList()
        translate()
    }

    private suspend fun translate(noAnswer: () -> Unit = {}) {
        val ask = ++saidAsk
        val lines = linesOf(lyrics)
        if (language.isEmpty() || language == LyricsTranslation.OFF || lines.isEmpty()) return
        val out = runCatching { saidOf(lines, language) }.getOrNull()
        if (ask != saidAsk) return
        if (out == null) noAnswer() else said = out.takeIf { it.size == lines.size }.orEmpty()
    }

    private fun linesOf(l: LyricsFound?): List<String> = when {
        l == null || l.instrumental -> emptyList()
        l.lines.isNotEmpty() -> l.lines.map { it.words }
        else -> l.plain.lines().takeIf { l.plain.isNotBlank() }.orEmpty()
    }

    /** Lyrics with no times, as they are shown: each line, and its translation under it (true). */
    val plainLines: List<Pair<String, Boolean>> get() {
        val lines = plainWords.lines()
        val under = said.takeIf { lyrics?.lines.isNullOrEmpty() && it.size == lines.size } ?: return lines.map { it to false }
        return lines.zip(under).flatMap { (line, t) -> if (t.isEmpty()) listOf(line to false) else listOf(line to false, t to true) }
    }

    /** What stands in the lyrics' place is the song's own words, not a line of the app's ("Looking for lyrics…"). */
    val ownWords: Boolean get() = lyrics?.let { !it.instrumental && it.plain.isNotEmpty() } == true

    fun open(start: String = "") {
        mode = start
        focus = if (start == "queue") Focus.SHUFFLE else Focus.PLAY
        autoOn = autoplay()
        lead = leadOf()
        listAt = 0
        listFirst = 0
        languageChanged()
        follow()
    }

    /** The song changed (or the page opened): its lyrics looked up while Lyrics shows or may show. */
    fun follow() {
        val t = player.now ?: return
        findVideo(t)
        if (t.key == lyricsFor) return
        lyricsFor = t.key
        lyrics = null
        said = emptyList()
        saidAsk++
        scroll = 0
        background {
            val found = runCatching { lyricsOf(t, 0) }.getOrNull()
            if (player.now?.key == t.key) show(found ?: LyricsFound())
            // the next song's looked up now too (kept), so its lyrics are there as it starts
            player.queue.peekNext()?.takeIf { it.key != t.key }?.let { n ->
                runCatching {
                    val lines = linesOf(lyricsOf(n, 0))
                    if (lines.isNotEmpty() && language.isNotEmpty() && language != LyricsTranslation.OFF) saidOf(lines, language)
                }
            }
            // once the player knows the stream's own length: LRCLIB's copy timed for that length, where it is not the
            // length the song was listed with (another release's copy runs early or late all through)
            var waited = 0L
            while (found != null && player.now?.key == t.key && waited < LENGTH_WAIT_MS) {
                val s = player.streamSeconds
                if (s > 0) {
                    if (kotlin.math.abs(s - t.duration) > 2) {
                        val better = runCatching { lyricsOf(t, s) }.getOrNull()
                        if (better != null && player.now?.key == t.key) show(better)
                    }
                    break
                }
                pause(500)
                waited += 500
            }
        }
    }

    /** The song's music video looked for once as the song starts (music_window._find_video). */
    private fun findVideo(t: MusicItem) {
        if (t.key == videoFor) return
        videoFor = t.key
        video = null
        if (focus == Focus.VIDEO) focus = Focus.MORE
        background {
            val found = runCatching { videoOf(t) }.getOrNull()
            if (player.now?.key == t.key) video = found
        }
    }

    /** Now Playing's Music Video button (and more's Music Video): the song's video plays. */
    fun playVideo() {
        video?.let(playVideo)
    }

    /** What the lyrics say when there are no timed lines: the text, Instrumental, or none found. */
    val plainWords: String get() {
        val l = lyrics ?: return "Looking for lyrics…"
        return when {
            l.instrumental -> "Instrumental"
            l.plain.isNotEmpty() -> l.plain
            l.lines.isEmpty() -> "No lyrics found for this song."
            else -> ""
        }
    }

    private val bottom = listOf(Focus.LYRICS, Focus.SAVER, Focus.STOP, Focus.QUEUE)
    private val transport = listOf(Focus.PREV, Focus.PLAY, Focus.NEXT)
    private val toggles = listOf(Focus.SHUFFLE, Focus.REPEAT, Focus.AUTO)

    private fun switchTo(m: String) {
        mode = m
        if (m == "queue") { listAt = 0; listFirst = 0 }
    }

    private fun above(): Focus = when (mode) {
        "queue" -> if (player.queue.upNext.isNotEmpty()) Focus.LIST else Focus.SHUFFLE
        "lyrics" -> if (lyrics?.lines.isNullOrEmpty() && plainLines.size > PLAIN_LINES) Focus.SCROLL else Focus.MORE
        else -> Focus.PLAY
    }

    fun onKey(k: Nav): Boolean {
        follow()
        if (k == Nav.PLAY_PAUSE) { player.toggle(); return true }
        if (k == Nav.BACK) {
            if (mode.isNotEmpty()) { switchTo(""); focus = Focus.PLAY } else close()
            return true
        }
        if (focus == Focus.VIDEO && video == null) focus = Focus.MORE
        when (focus) {
            // the Music Video button left of more (gen_music: Left from more to it when it shows, Down to Play)
            Focus.VIDEO -> when (k) {
                Nav.RIGHT -> focus = Focus.MORE
                Nav.DOWN -> focus = Focus.PLAY
                Nav.OK -> playVideo()
                else -> Unit
            }
            Focus.MORE -> when (k) {
                Nav.LEFT -> if (video != null) focus = Focus.VIDEO
                Nav.DOWN -> focus = when (mode) { "queue" -> Focus.SHUFFLE; "lyrics" -> if (above() == Focus.SCROLL) Focus.SCROLL else Focus.LYRICS; else -> Focus.PLAY }
                Nav.OK -> player.now?.let(more)
                else -> Unit
            }
            in transport -> when (k) {
                // each row of buttons goes round (Trung, 13 Dec 2026: "Most menus should be a rail")
                Nav.LEFT -> focus = transport[(transport.indexOf(focus) + transport.size - 1) % transport.size]
                Nav.RIGHT -> focus = transport[(transport.indexOf(focus) + 1) % transport.size]
                Nav.UP -> focus = Focus.MORE
                // Stop first (Trung, 29 Dec 2026: "Navigating down from the control should be the stop as the first focus")
                Nav.DOWN -> focus = Focus.STOP
                Nav.OK -> when (focus) {
                    Focus.PREV -> player.previous()
                    Focus.NEXT -> player.next()
                    else -> player.toggle()
                }
                else -> Unit
            }
            in bottom -> when (k) {
                Nav.LEFT -> focus = bottom[(bottom.indexOf(focus) + bottom.size - 1) % bottom.size]
                Nav.RIGHT -> focus = bottom[(bottom.indexOf(focus) + 1) % bottom.size]
                Nav.UP -> focus = above()
                Nav.OK -> when (focus) {
                    Focus.LYRICS -> switchTo(if (mode == "lyrics") "" else "lyrics")
                    Focus.QUEUE -> {
                        switchTo(if (mode == "queue") "" else "queue")
                        if (mode == "queue") focus = Focus.SHUFFLE
                    }
                    Focus.SAVER -> saver()
                    else -> { player.stop(); close() }
                }
                else -> Unit
            }
            in toggles -> when (k) {
                Nav.LEFT -> focus = toggles[(toggles.indexOf(focus) + toggles.size - 1) % toggles.size]
                Nav.RIGHT -> focus = toggles[(toggles.indexOf(focus) + 1) % toggles.size]
                Nav.UP -> focus = Focus.MORE
                Nav.DOWN -> focus = if (player.queue.upNext.isNotEmpty()) Focus.LIST else Focus.QUEUE
                Nav.OK -> when (focus) {
                    Focus.SHUFFLE -> player.setShuffle(!player.queue.shuffled)
                    Focus.REPEAT -> player.cycleRepeat()
                    else -> { autoOn = !autoOn; setAutoplay(autoOn) }
                }
                else -> Unit
            }
            Focus.LIST -> {
                val n = player.queue.upNext.size
                when (k) {
                    Nav.UP -> if (listAt == 0) focus = Focus.SHUFFLE else moveList(listAt - 1)
                    // Stop below the list's last song, as below the controls and the lyrics (the Kodi skin's 0.99.140)
                    Nav.DOWN -> if (listAt + 1 < n) moveList(listAt + 1) else focus = Focus.STOP
                    Nav.OK -> if (listAt < n) { player.jump(listAt); listAt = 0; listFirst = 0 }
                    Nav.MENU -> hold()
                    else -> Unit
                }
            }
            Focus.SCROLL -> when (k) {
                Nav.UP -> if (scroll > 0) scroll-- else focus = Focus.MORE
                Nav.DOWN -> if (scroll < plainLines.size - PLAIN_LINES) scroll++ else focus = Focus.STOP
                else -> Unit
            }
            else -> Unit
        }
        return true
    }

    /** A song of Up Next in focus has a menu (hold OK, or Menu). */
    val canHold: Boolean get() = mode == "queue" && focus == Focus.LIST && listAt < player.queue.upNext.size

    fun hold() {
        if (canHold) queueMenu(listAt, player.queue.upNext[listAt])
    }

    /** Up Next changed from the phone: the focus stays on its row, or on the last one when the list got shorter. */
    fun queueChanged() {
        val n = player.queue.upNext.size
        moved(if (n == 0) 0 else listAt.coerceAtMost(n - 1))
    }

    /** The Up Next menu moved or took out a song: the focus goes with it ([to], its new place; -1 stays). */
    fun moved(to: Int) {
        val n = player.queue.upNext.size
        if (n == 0) {
            listAt = 0
            listFirst = 0
            if (focus == Focus.LIST) focus = Focus.SHUFFLE
            return
        }
        if (to >= 0) moveList(to.coerceAtMost(n - 1))
    }

    private fun moveList(to: Int) {
        listAt = to
        listFirst = when {
            to < listFirst -> to
            to > listFirst + LIST_SHOWN - 1 -> to - LIST_SHOWN + 1
            else -> listFirst
        }
    }

    /** Opens Lyrics or Up Next from the more button's menu. */
    fun show(m: String) {
        switchTo(m)
        focus = if (m == "queue") Focus.SHUFFLE else Focus.LYRICS
    }

    companion object {
        const val LIST_SHOWN = 4
        const val PLAIN_LINES = 14

        /** How long a song's stream length is waited for (a slow add-on's stream can take that long to open). */
        const val LENGTH_WAIT_MS = 45_000L
    }
}
