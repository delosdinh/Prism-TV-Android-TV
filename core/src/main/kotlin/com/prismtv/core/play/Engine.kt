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

    /**
     * The app went to the background with the video paused: let go of the decoders and the buffer, keeping the video,
     * its place and the tracks chosen, until [wake]. False where the engine keeps everything instead.
     */
    fun sleep(): Boolean = false

    /** Back from [sleep]: the video is read again where it was, still paused. */
    fun wake() = Unit

    /**
     * The video's frame rate and size from its first bytes, read before it is opened (a blocking network read; null
     * when they don't say, or the engine can't tell), so the TV can take the video's mode before any decoder or sound
     * output is made, as Nuvio and Kodi switch first.
     */
    fun probeShape(url: String, headers: Map<String, String>): Shape? = null

    /** The length (ms) the header read by [probeShape] gave for the video at [url]; 0 when it didn't say. */
    fun probedLengthMs(url: String): Long = 0

    /**
     * The name of the file the link at [url] led to, as its server gave it once it answered; "" when not known. It can
     * be another file than the add-on's row said (a season pack's wrong episode: [com.prismtv.core.sources.EpisodeNames]).
     * Never logged.
     */
    fun fileName(url: String): String = ""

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

    /**
     * One of [subtitleTracks] shown for a while ([AutoSubs]), until [takeBackSubtitles] or a choice made with
     * [chooseSubtitles]. False when it can't be shown.
     */
    fun lendSubtitles(id: String): Boolean = false

    /** The subtitles as they were before [lendSubtitles]; nothing when others were chosen meanwhile. */
    fun takeBackSubtitles() = Unit

    /** The video's chapters: their starts in ms, in order (empty: none, or not read yet). See [Chapters]. */
    val chapters: List<Long> get() = emptyList()

    /** The chapters' own names, beside [chapters] ("" where a chapter has none). */
    val chapterNames: List<String> get() = emptyList()

    /** Stream info: what plays and how, line by line (name, value). */
    val details: List<Pair<String, String>> get() = emptyList()

    /**
     * A sound track or subtitles: [name] in words ("English · Dolby Digital Plus 5.1"), [chosen] when playing;
     * its [language] as the file has it ("en", "eng"; "" when it doesn't say), and for subtitles whether they are only
     * the parts in another language ([forced]) or for the hard of hearing ([described]).
     */
    data class Track(
        val id: String, val name: String, val chosen: Boolean, val language: String = "", val forced: Boolean = false, val described: Boolean = false,
    )

    var listener: Listener?

    interface Listener {
        fun state(playing: Boolean, buffering: Boolean, ended: Boolean)

        /** The video could not be played: what went wrong, in words; [unreachable]: its server didn't answer. */
        fun failed(why: String, unreachable: Boolean = false)

        /** The video's frame rate and size, once known (Match frame rate, Match resolution); once a video. */
        fun videoShape(shape: Shape) = Unit
    }

    /** A video's frame rate (null: not said) and its largest picture size in pixels (0: not known). */
    data class Shape(val fps: Float?, val width: Int, val height: Int)

    /**
     * Subtitles from outside the video (an add-on's): where they came from, their language (ISO 639-1), their name,
     * and their [text] once downloaded ([kind]: "srt", "vtt" or "ass").
     */
    data class OutsideSubtitle(val url: String, val language: String, val label: String, val text: String? = null, val kind: String = "srt")

    /** Subtitles from add-ons for the next video [open]ed (they join its own in the Subtitles list). */
    fun addSubtitles(list: List<OutsideSubtitle>) = Unit

    /**
     * A subtitle from an add-on added while the video plays ([OutsideSubtitle.text] downloaded): the video opens again
     * where it was with it chosen. False when it cannot be added.
     */
    fun addSubtitleNow(sub: OutsideSubtitle): Boolean = false
}
