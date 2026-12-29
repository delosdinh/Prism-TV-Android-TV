package com.prismtv.core.play

/**
 * The player the app talks to: [first] (Media3) plays, and when it can't play a video [second] (mpv) tries the same
 * video from the same place, as Settings › Playback › Video player says ([EngineMode], read from [Engine.setup]).
 *
 * A video whose server didn't answer ([Engine.Listener.failed]'s unreachable) is not tried again: mpv would only wait
 * on the same dead link, and the source list moves on to the next source as before. A video mpv can't play either is
 * told as failed as it always was. [second] is made when it is first needed, and is null where the app has no mpv
 * for the box's processor (everything then plays with [first], as before).
 *
 * Calls come from the main thread, and the listener is called there, as [Engine] asks. [onSwitch] is told when the
 * other engine takes over, so the screen can show that engine's picture.
 */
class TwoEngines(private val first: Engine, private val second: () -> Engine?) : Engine {
    private var setup = PlayerSetup()
    private var subtitles: List<Engine.OutsideSubtitle> = emptyList()

    /** The video [open] was last given, for the second player to start again from. */
    private var opened: Opened? = null
    private var triedSecond = false

    /** The engine playing now. */
    var current: Engine = first
        private set

    /** The engine the screen should show changed: [Engine] is the one playing now. */
    var onSwitch: ((Engine) -> Unit)? = null

    override var listener: Engine.Listener? = null

    private class Opened(val url: String, val headers: Map<String, String>, val startMs: Long)

    init {
        first.listener = relay(first)
    }

    /** Each engine's news goes on only while that engine is the one playing (a stopped one may still say something). */
    private fun relay(from: Engine) = object : Engine.Listener {
        override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) {
            if (current === from) listener?.state(playing, buffering, ended)
        }

        override fun failed(why: String, unreachable: Boolean) {
            if (current !== from) return
            if (from === first && takeOver(unreachable)) return
            listener?.failed(why, unreachable)
        }

        override fun videoShape(shape: Engine.Shape) {
            if (current === from) listener?.videoShape(shape)
        }
    }

    /** [first] failed: the second player starts the same video where the first one stopped. False: it can't. */
    private fun takeOver(unreachable: Boolean): Boolean {
        val o = opened ?: return false
        if (unreachable || triedSecond || setup.engine != EngineMode.AUTO) return false
        val s = second() ?: return false
        triedSecond = true
        val at = first.positionMs.takeIf { it > 0 } ?: o.startMs
        start(s, o.url, o.headers, at)
        return true
    }

    private fun start(e: Engine, url: String, headers: Map<String, String>, startMs: Long) {
        if (e !== current) {
            current.stop()
            if (e.listener == null) e.listener = relay(e)
            current = e
            onSwitch?.invoke(e)
        }
        e.setup(setup)
        e.addSubtitles(subtitles)
        e.open(url, headers, startMs)
    }

    override fun setup(s: PlayerSetup) {
        setup = s
        current.setup(s)
    }

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
        opened = Opened(url, headers, startMs)
        triedSecond = false
        val want = if (setup.engine == EngineMode.MPV) second() ?: first else first
        start(want, url, headers, startMs)
    }

    override fun play() = current.play()
    override fun pause() = current.pause()
    override fun seekTo(ms: Long) = current.seekTo(ms)
    override fun stop() = current.stop()
    override fun sleep(): Boolean = current.sleep()
    override fun wake() = current.wake()
    override fun probeShape(url: String, headers: Map<String, String>): Engine.Shape? = first.probeShape(url, headers)
    override fun probedLengthMs(url: String): Long = first.probedLengthMs(url)
    override fun fileName(url: String): String = first.fileName(url)

    override val positionMs: Long get() = current.positionMs
    override val durationMs: Long get() = current.durationMs
    override val bufferedMs: Long get() = current.bufferedMs
    override val about: String get() = current.about
    override val audioTracks: List<Engine.Track> get() = current.audioTracks
    override val subtitleTracks: List<Engine.Track> get() = current.subtitleTracks
    override fun chooseAudio(id: String) = current.chooseAudio(id)
    override fun chooseSubtitles(id: String?) = current.chooseSubtitles(id)
    override fun lendSubtitles(id: String): Boolean = current.lendSubtitles(id)
    override fun takeBackSubtitles() = current.takeBackSubtitles()
    override val chapters: List<Long> get() = current.chapters
    override val chapterNames: List<String> get() = current.chapterNames
    override val details: List<Pair<String, String>> get() = current.details

    override fun addSubtitles(list: List<Engine.OutsideSubtitle>) {
        subtitles = list
    }

    override fun addSubtitleNow(sub: Engine.OutsideSubtitle): Boolean = current.addSubtitleNow(sub)

    /** The second player is playing now (Stream info says so). */
    val onSecond: Boolean get() = current !== first
}
