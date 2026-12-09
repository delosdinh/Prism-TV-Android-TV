package com.prismtv.core.play

/**
 * What plays a video (Media3's ExoPlayer on the box; a stand-in in tests). Calls come from the main thread; the
 * listener is called there too. A link and its headers can hold a key: neither is ever logged.
 */
interface Engine {
    /** The Playback settings for the videos opened after it (some make the player again before the next one). */
    fun setup(s: PlayerSetup) = Unit

    fun open(url: String, headers: Map<String, String>, startMs: Long)
    fun play()
    fun pause()
    fun seekTo(ms: Long)

    /** Stops and lets go of the video (the engine can open another one after). */
    fun stop()

    val positionMs: Long
    val durationMs: Long
    val bufferedMs: Long

    /** What is playing, in words: "3840×2160 · HEVC · Dolby Vision · E-AC-3 5.1" (empty until known). */
    val about: String get() = ""

    /** The video's sound tracks and subtitles, as the player's Audio and Subtitles buttons list them. */
    val audioTracks: List<Track> get() = emptyList()
    val subtitleTracks: List<Track> get() = emptyList()

    fun chooseAudio(id: String) = Unit

    /** One of [subtitleTracks], or null for none. */
    fun chooseSubtitles(id: String?) = Unit

    /** Stream info: what plays and how, line by line (name, value). */
    val details: List<Pair<String, String>> get() = emptyList()

    /** A sound track or subtitles: [name] in words ("English · Dolby Digital Plus 5.1"), [chosen] when playing. */
    data class Track(val id: String, val name: String, val chosen: Boolean)

    var listener: Listener?

    interface Listener {
        fun state(playing: Boolean, buffering: Boolean, ended: Boolean)

        /** The video could not be played: what went wrong, in words; [unreachable]: its server didn't answer. */
        fun failed(why: String, unreachable: Boolean = false)

        /** The video's own frame rate, once known (Match frame rate). */
        fun frameRate(fps: Float) = Unit
    }
}
