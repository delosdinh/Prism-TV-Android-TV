package com.prismtv.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.play.Engine
import com.prismtv.core.play.PlayerSetup
import com.prismtv.core.play.Progress
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.tv.Nav
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.sources.PlayItem

/**
 * The player: a source playing full screen, and over it (the Kodi skin's floating layout) the title, a thin bar with
 * the times, shown for a few seconds after a key. OK and Play/Pause pause and play; Left and Right go back and on
 * ten seconds; Back hides the controls, and with them hidden stops. Where it stopped is kept (Play starts there next
 * time), and the accounts the Sync page sends to are told as it starts, pauses and stops.
 */
class PlayerModel(
    private val worker: Worker,
    /** The box's player (none in tests without one: then nothing plays). */
    private val engine: () -> Engine?,
    private val progress: () -> Progress,
    private val say: (String) -> Unit,
    /** A source did not play and no other is tried: back to the source list on the next one. */
    private val failed: (PlayItem, List<Source>, Source) -> Unit,
    private val close: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A source started playing (kept, so the next episode prefers the same kind). */
    private val played: (PlayItem, Source) -> Unit = { _, _ -> },
    /** The debrid service's "downloading" clip played instead of the title. */
    private val notReady: (Source) -> Unit = {},
    /** The source's server didn't answer. */
    private val silent: (Source) -> Unit = {},
    /** The Playback settings for [PlayItem] as they are now (read again for every video). */
    private val setup: (PlayItem) -> PlayerSetup = { PlayerSetup() },
    /** Match frame rate: the video's rate once known; null as the video stops (the TV's rate goes back if set so). */
    private val frameRate: (Float?) -> Unit = {},
) {
    var item by mutableStateOf<PlayItem?>(null)
        private set
    var source by mutableStateOf<Source?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set
    var about by mutableStateOf("")
        private set

    /** The loading page's words while nothing plays yet: "Finding sources…", "Starting…"; "" once the video shows. */
    var status by mutableStateOf("")
        private set

    /** The controls are up until this time (ms); 0: hidden. */
    var controlsUntil by mutableLongStateOf(0L)
        private set

    /** Changes with every key that shows the controls (the screen counts their few seconds from it). */
    var poke by mutableIntStateOf(0)
        private set

    /** The sources to fall back on (Play the first source: the next is tried when one fails). */
    private var list: List<Source> = emptyList()
    private var index = 0
    private var tryNext = false
    private var tried = 0
    private var started = false
    private var lastKept = 0L

    val controls: Boolean get() = controlsUntil > clock() || !playing

    /** The loading page while the add-ons are asked for [p] (Play the first source); Back leaves. */
    fun finding(p: PlayItem) {
        engine()?.let {
            it.listener = null
            it.stop()
        }
        item = p
        source = null
        started = false
        playing = false
        buffering = false
        positionMs = 0
        durationMs = 0
        about = ""
        status = "Finding sources…"
    }

    /** Plays [list] from [at]; [fallBack]: on failure the next source is tried (Play the first source). */
    fun start(p: PlayItem, list: List<Source>, at: Int, fallBack: Boolean) {
        item = p
        this.list = list
        index = at
        tryNext = fallBack
        tried = 0
        val here = progress().resumeAt(p.playing)
        // this box's own place first; else where the account says it was stopped (a Continue Watching card)
        resumePercent = if (here == 0L && p.resumePercent >= 2 && p.resumePercent < 92) p.resumePercent else 0.0
        openCurrent(here)
    }

    /** Where to go once the length is known (an account's place, in per cent); 0 for none. */
    private var resumePercent = 0.0

    private fun openCurrent(startMs: Long) {
        val s = list.getOrNull(index) ?: return
        val e = engine()
        source = s
        started = false
        playing = false
        buffering = true
        positionMs = startMs
        durationMs = 0
        about = ""
        status = "Starting…"
        show()
        if (e == null) {
            say("This box has no player.")
            return
        }
        e.listener = object : Engine.Listener {
            override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) = changed(playing, buffering, ended)
            override fun failed(why: String, unreachable: Boolean) {
                if (unreachable) source?.let(silent)
                didNotPlay(why)
            }
            override fun frameRate(fps: Float) = this@PlayerModel.frameRate(fps)
        }
        item?.let { e.setup(setup(it)) }
        e.open(s.stream.url, s.stream.headers, startMs)
        if (startMs > 0 && source === s) say("Resuming at ${time(startMs)}.")
    }

    private fun changed(isPlaying: Boolean, isBuffering: Boolean, ended: Boolean) {
        val e = engine() ?: return
        val was = playing
        playing = isPlaying
        buffering = isBuffering
        read(e)
        if (isPlaying && !started) {
            val p = item
            val s = source
            // far too short to be the title: the debrid service's "not cached yet, downloading" clip (0.51.0)
            if (p != null && s != null && Sources.isPlaceholder(durationMs / 1000.0, p.title.runtime)) {
                notReady(s)
                didNotPlay("Not cached on your debrid service yet: it’s downloading. Choose another source.")
                return
            }
            if (resumePercent > 0 && durationMs > 0 && positionMs < 5_000) {
                val to = (durationMs * resumePercent / 100).toLong()
                e.seekTo(to)
                positionMs = to
                say("Resuming at ${time(to)}.")
            }
            resumePercent = 0.0
            started = true
            status = ""
            if (p != null && s != null) played(p, s)
            tell("start")
        } else if (was && !isPlaying && !ended && !isBuffering) {
            tell("pause")
            keep(force = true)
        }
        if (ended) {
            tell("stop", 100.0)
            item?.let { progress().keepPlace(it.playing, durationMs, durationMs) }
            stopAndClose(keepPlace = false)
        }
    }

    private fun didNotPlay(why: String) {
        val p = item ?: return
        val s = source ?: return
        if (!started && tryNext && tried < 2 && index + 1 < list.size) {
            tried++
            index++
            say("That source didn’t play. Trying the next one…")
            openCurrent(positionMs)
            return
        }
        say(why)
        engine()?.stop()
        frameRate(null)
        item = null
        source = null
        status = ""
        failed(p, list, s)
    }

    /** Every half second while playing: the bar's times, and the place kept every ten seconds. */
    fun tick() {
        val e = engine() ?: return
        if (item == null || source == null) return
        read(e)
        keep(force = false)
    }

    private fun read(e: Engine) {
        positionMs = e.positionMs
        durationMs = e.durationMs
        bufferedMs = e.bufferedMs
        if (about.isEmpty()) about = e.about
    }

    private fun keep(force: Boolean) {
        val p = item ?: return
        if (!started || durationMs <= 0) return
        val now = clock()
        if (!force && now - lastKept < KEEP_EVERY_MS) return
        lastKept = now
        progress().keepPlace(p.playing, positionMs, durationMs)
    }

    private val percent: Double get() = if (durationMs > 0) positionMs * 100.0 / durationMs else 0.0

    private fun tell(what: String, pct: Double = percent) {
        val p = item?.playing ?: return
        val pr = progress()
        // the place and the length in seconds (Nuvio keeps real times)
        val times = if (durationMs > 0) (if (what == "stop" && pct >= 100.0) durationMs else positionMs) / 1000.0 to durationMs / 1000.0 else null
        worker.launch { io { pr.scrobble(p, what, pct, times) } }
    }

    private fun show() {
        controlsUntil = clock() + CONTROLS_MS
        poke++
    }

    fun onKey(k: Nav): Boolean {
        val e = engine()
        if (source == null || status.isNotEmpty()) {
            // the loading page: Back leaves (and stops a source that is starting), the rest waits
            if (k == Nav.BACK) stopAndClose(keepPlace = false)
            return true
        }
        when (k) {
            Nav.OK, Nav.PLAY_PAUSE -> {
                if (e != null) if (playing) e.pause() else e.play()
                show()
            }
            Nav.LEFT, Nav.RIGHT -> {
                if (e != null && durationMs > 0) {
                    val to = (e.positionMs + if (k == Nav.LEFT) -SEEK_MS else SEEK_MS).coerceIn(0, durationMs)
                    e.seekTo(to)
                    positionMs = to
                }
                show()
            }
            Nav.UP, Nav.DOWN, Nav.MENU -> show()
            Nav.BACK -> if (controls && playing) controlsUntil = 0 else stopAndClose(keepPlace = true)
        }
        return true
    }

    /** Stops (Back, the end, or the app leaving the screen) and goes back to the page it came from. */
    fun stopAndClose(keepPlace: Boolean = true) {
        val e = engine()
        if (item != null && keepPlace) {
            e?.let { read(it) }
            if (started) {
                tell("stop")
                keep(force = true)
            }
        }
        e?.listener = null
        e?.stop()
        frameRate(null)
        item = null
        source = null
        playing = false
        status = ""
        close()
    }

    /** The app went to the background: pause, and keep the place. */
    fun paused() {
        val e = engine() ?: return
        if (item == null) return
        if (playing) e.pause()
        read(e)
        keep(force = true)
    }

    companion object {
        const val SEEK_MS = 10_000L
        const val CONTROLS_MS = 4_000L
        const val KEEP_EVERY_MS = 10_000L

        /** 1:02:05, or 2:05 under an hour. */
        fun time(ms: Long): String {
            val s = (ms.coerceAtLeast(0) / 1000).toInt()
            val h = s / 3600
            val m = s / 60 % 60
            val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }
    }
}
