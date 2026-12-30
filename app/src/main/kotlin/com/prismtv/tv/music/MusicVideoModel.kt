package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicVideos
import com.prismtv.tv.Nav
import com.prismtv.tv.trailer.YoutubeEnd

/**
 * Music videos one after another, full screen (Trung, 28 Dec 2026: "When watching music video through the music page,
 * remember the chapters and episode button, that could be the upcoming playlist of music videos? Also using the
 * YouTube algorithm. Currently it's going to normal music non video when video is finished.").
 *
 * A video (the Music Videos tab, a search, Now Playing's Music Video button, a song's menu) plays, then YouTube's picks
 * after it ([MusicVideos], YouTube Music's radio of the newest video, official videos only), [MusicVideos.MORE] at a
 * time, looked for again whenever fewer than [LOW] are left (from the first video again when the newest gives none), so
 * the videos go on until Back: the add-on's music videos of 0.99.139. The music pauses while they play, and is left
 * paused when they end.
 *
 * Up Next is the list of the videos to come ([upNext]). A YouTube video plays in YouTube's own player, over which
 * nothing may be drawn (YouTube's rule): Down opens the list beside the player, which steps aside into a window. A
 * server's video plays in Prism TV's player: its Episodes button (the list button) opens the list over the video.
 */
class MusicVideoModel(
    /** YouTube's picks after a video (off the main thread). */
    private val picks: suspend (MusicItem) -> List<MusicItem>,
    /** A server's video's link (off the main thread). */
    private val stream: suspend (MusicItem) -> MusicStream,
    /** A YouTube video in YouTube's own player, told how it ended; false when it could not open. */
    private val youtube: (MusicItem, (YoutubeEnd) -> Unit) -> Boolean,
    /** A server's video in Prism TV's player. */
    private val server: (MusicItem, MusicStream) -> Unit,
    /** The music pauses while videos play. */
    private val pauseMusic: () -> Unit,
    /** The videos ended with nothing more to play: back to the page they were started from. */
    private val done: () -> Unit,
    private val say: (String) -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    /**
     * YouTube's subtitles (its player's own CC button can't be reached with a remote): the button's words, and the next
     * choice (Off, each track in turn). Only beside YouTube's player.
     */
    private val subtitleWords: () -> String = { "" },
    private val nextSubtitles: () -> Unit = {},
    /** (Kodi 0.99.144) A video that starts (each of Up Next's too): the Music Videos tab's Recently Watched. */
    private val watched: (MusicItem) -> Unit = {},
) {
    /** Videos are playing (one of them, or the next being opened). */
    var active by mutableStateOf(false)
        private set

    /** The video playing. */
    var now by mutableStateOf<MusicItem?>(null)
        private set

    /** The videos to come, in order. */
    var upNext by mutableStateOf<List<MusicItem>>(emptyList())
        private set

    /** The videos played since the first, the one playing last (YouTube's picks leave them out). */
    private var played = emptyList<MusicItem>()

    /** YouTube's picks are being looked for. */
    var finding by mutableStateOf(false)
        private set

    /** Up Next is open (beside YouTube's player, or over Prism TV's). */
    var listOpen by mutableStateOf(false)
        private set
    var listAt by mutableIntStateOf(0)
        private set
    var listFirst by mutableIntStateOf(0)
        private set

    /** Counts the videos started: an ending told late, for a video already left, is not heard. */
    private var seq = 0

    /** Plays [videos] from [at], the rest after it, then YouTube's picks. */
    fun play(videos: List<MusicItem>, at: Int) {
        val v = videos.getOrNull(at) ?: return
        pauseMusic()
        active = true
        played = emptyList()
        upNext = videos.drop(at + 1).take(MusicVideos.MORE)
        start(v)
    }

    private fun start(v: MusicItem) {
        val mine = ++seq
        now = v
        played = (played + v).takeLast(KEEP)
        listOpen = false
        fill()
        if (v.src == MusicVideos.YOUTUBE) {
            if (!youtube(v) { how -> ended(mine, how) }) {
                say("YouTube won’t play “${v.title}” here: skipped.")
                next()
            } else {
                watched(v)
            }
            return
        }
        background {
            val s = runCatching { stream(v) }.getOrDefault(MusicStream.NONE)
            if (mine != seq || !active) return@background
            if (s.url.isEmpty()) {
                say("“${v.title}” couldn’t be played: skipped.")
                next()
            } else {
                server(v, s)
                watched(v)
            }
        }
    }

    /** Up Next kept filled: YouTube's picks after the newest video once fewer than [LOW] are left. */
    private fun fill() {
        if (upNext.size >= LOW || finding) return
        val after = upNext.lastOrNull() ?: now ?: return
        finding = true
        val first = played.firstOrNull()
        background {
            var more = MusicVideos.upNext(runCatching { picks(after) }.getOrDefault(emptyList()), played, upNext)
            // the chain ran dry: from the first video again (music.more_videos)
            if (more.isEmpty() && first != null && first.key != after.key) {
                more = MusicVideos.upNext(runCatching { picks(first) }.getOrDefault(emptyList()), played, upNext)
            }
            finding = false
            if (!active) return@background
            upNext = upNext + more
        }
    }

    /** YouTube's player ended video [mine]: to its end, or refused it, the next plays; closed (Back), the videos stop. */
    private fun ended(mine: Int, how: YoutubeEnd) {
        if (mine != seq || !active) return
        when (how) {
            YoutubeEnd.ENDED, YoutubeEnd.REFUSED -> next()
            YoutubeEnd.CLOSED -> leave()
        }
    }

    /** Prism TV's player came to the end of a server's video: the next plays. True when one does. */
    fun serverEnded(): Boolean = active && next()

    /** Prism TV's player was closed with a server's video in it (Back, Stop): the videos stop there. */
    fun closed() {
        if (!active) return
        seq++
        active = false
        listOpen = false
        now = null
    }

    /** The next video; none left: the videos stop. */
    fun next(): Boolean {
        val v = upNext.firstOrNull()
        if (v == null) {
            if (finding) {
                // YouTube's picks are on their way: the next plays when they come
                background {
                    var waited = 0
                    while (finding && waited < WAIT_STEPS) { kotlinx.coroutines.delay(250); waited++ }
                    if (active) next()
                }
                return true
            }
            stop()
            return false
        }
        upNext = upNext.drop(1)
        start(v)
        return true
    }

    /** A video of Up Next played now (those before it are passed over, as a song picked in Up Next). */
    fun pick(i: Int) {
        val v = upNext.getOrNull(i) ?: return
        upNext = upNext.drop(i + 1)
        start(v)
    }

    /** The videos stop: back to where they were started. */
    fun stop() {
        closed()
        done()
    }

    /** Back on YouTube's player (the list closed): the videos stop, YouTube's page closes and tells [ended]. */
    private fun leave() {
        closed()
    }

    /** The subtitles button heads Up Next (a YouTube video: Prism TV's own player has its own subtitles button). */
    val subtitlesShown: Boolean get() = now?.src == MusicVideos.YOUTUBE

    /** Its words ("Subtitles · English", "Subtitles · Off", "No subtitles"). */
    val subtitlesWords: String get() = subtitleWords()

    /** The subtitles button has the focus (above the first video). */
    val onSubtitles: Boolean get() = listAt == SUBTITLES

    fun openList() {
        if (!active) return
        listOpen = true
        listAt = if (upNext.isEmpty() && subtitlesShown) SUBTITLES else 0
        listFirst = 0
    }

    fun closeList() {
        listOpen = false
    }

    /**
     * Keys while a music video plays in YouTube's player: Down (or Menu) opens Up Next beside it; with it open, Up and
     * Down move, OK plays the video in focus, Back, Left or Right close it. False: YouTube's player takes the key.
     */
    fun onYoutubeKey(k: Nav): Boolean {
        if (!active) return false
        if (!listOpen) {
            if (k == Nav.DOWN || k == Nav.MENU) {
                openList()
                return true
            }
            return false
        }
        listKey(k)
        return true
    }

    /** Keys on Up Next (over either player). */
    fun listKey(k: Nav) {
        val n = upNext.size
        when (k) {
            Nav.UP -> if (listAt > 0) move(listAt - 1) else if (listAt == 0 && subtitlesShown) listAt = SUBTITLES
            Nav.DOWN -> if (listAt + 1 < n) move(listAt + 1)
            Nav.OK -> if (listAt == SUBTITLES) nextSubtitles() else if (listAt in 0 until n) pick(listAt)
            Nav.BACK, Nav.LEFT, Nav.RIGHT, Nav.MENU -> closeList()
            Nav.PLAY_PAUSE -> Unit
        }
    }

    private fun move(to: Int) {
        listAt = to
        listFirst = when {
            to < listFirst -> to
            to > listFirst + SHOWN - 1 -> to - SHOWN + 1
            else -> listFirst
        }
    }

    /** Debug builds (CI's pictures): Up Next open on made-up videos, none of them played. */
    fun showSample(playing: MusicItem, next: List<MusicItem>) {
        seq++
        active = true
        now = playing
        upNext = next
        openList()
    }

    /** "Up Next", or what the list says while it is empty. */
    val listWords: String get() = when {
        upNext.isNotEmpty() -> ""
        finding -> "Finding more music videos…"
        else -> "Nothing up next."
    }

    companion object {
        /** [listAt] on the subtitles button. */
        const val SUBTITLES = -1

        /** YouTube's picks are looked for again when fewer than this are left. */
        const val LOW = 3

        /** Videos kept as played (YouTube's picks leave them out). */
        const val KEEP = 60

        /** Rows of Up Next in view. */
        const val SHOWN = 5

        /** How long the next video waits for YouTube's picks, in quarter seconds. */
        const val WAIT_STEPS = 40
    }
}
