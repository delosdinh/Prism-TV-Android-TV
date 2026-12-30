package com.prismtv.core.play

import com.prismtv.core.sources.Languages

/**
 * Subtitles that come on by themselves, as on Apple TV (Trung, 29 Dec 2026: "tvOS turns subtitles on while you're
 * muted, and for the stretch you just skipped back over"). The rules are the Kodi add-on's (autosubs.py, 0.99.141), so
 * both behave the same:
 *
 * - While muted: the box's own mute, or its volume at nothing. A TV or amplifier muted with its own remote is not
 *   something the box hears.
 * - After skipping back up to [SKIP_MAX_MS]: until the video is past the place it jumped from. A longer jump back goes
 *   somewhere else, and a jump forward past that place ends the stretch.
 *
 * Which: full subtitles, never the forced ones, in the audio's language when it is one of yours, else your language,
 * then the second one, else the audio's language; a lone track with no language too. Subtitles already on are left
 * alone, and what you choose meanwhile stays: the engine puts back what was there only while the ones lent still show
 * ([Engine.lendSubtitles]).
 */
class AutoSubs {
    /** Settings › Playback › Subtitles by themselves: "both", "muted", "skipback" or "off". */
    var mode: String = "both"

    /** The skip back's stretch ends here (ms into the video); 0: none. */
    var until = 0L
        private set

    private enum class State { NOTHING, OURS, THEIRS, NO_TRACK }
    private var state = State.NOTHING

    /** A new video. */
    fun reset(mode: String) {
        this.mode = mode.ifEmpty { "both" }
        until = 0
        state = State.NOTHING
    }

    /** The viewer (or the phone) moved from [from] to [to]; the app's own jumps (a chapter, Watch Party) don't count. */
    fun moved(from: Long, to: Long) {
        val back = from - to
        if (back <= 0) {
            if (to >= until) until = 0
        } else if (mode in BACK && back in SKIP_MIN_MS..SKIP_MAX_MS) {
            until = maxOf(until, from)
        } else if (back > SKIP_MAX_MS) {
            until = 0
        }
    }

    /** The viewer chose subtitles, or none: theirs from here on. */
    fun chosen() {
        if (state == State.OURS) state = State.THEIRS
    }

    /**
     * Looked at with every tick: turns subtitles on in [e] when a reason has come up, and puts back what was there once
     * none is left. [muted] is asked only when it counts; [mine]: your languages, the first one first.
     */
    fun tick(e: Engine, positionMs: Long, muted: () -> Boolean, mine: List<String>) {
        if (mode == "off" || (until == 0L && mode !in MUTED && state == State.NOTHING)) return
        if (until > 0 && positionMs >= until + PAST_MS) until = 0
        val wanted = until > 0 || (mode in MUTED && muted())
        if (!wanted) {
            if (state == State.OURS) e.takeBackSubtitles()
            state = State.NOTHING
            return
        }
        if (state != State.NOTHING) return
        val tracks = e.subtitleTracks
        // nothing known of the video yet: looked at again
        if (tracks.isEmpty() && e.audioTracks.isEmpty()) return
        // (only forced subtitles, the parts in another language, are as good as none here)
        if (tracks.any { it.chosen && !it.forced }) {
            state = State.THEIRS
            return
        }
        val t = pick(tracks, e.audioTracks.firstOrNull { it.chosen }?.language.orEmpty(), mine)
        state = if (t != null && e.lendSubtitles(t.id)) State.OURS else State.NO_TRACK
    }

    companion object {
        const val ID = "subs_auto"

        /**
         * A jump back further than this goes somewhere else; a smaller one than the least is a nudge. (Kodi 0.99.146: 30 s,
         * was 60; three presses or a scrub of 60 s back had left full subtitles on.)
         */
        const val SKIP_MAX_MS = 30_000L
        const val SKIP_MIN_MS = 2_500L

        /** This far past the place it jumped from, the stretch is over. */
        const val PAST_MS = 500L

        private val MUTED = setOf("both", "muted")
        private val BACK = setOf("both", "skipback")

        private fun code(tag: String) = Languages.code(tag).takeIf { it != "und" }.orEmpty()

        /** The full subtitles to show, or null: [playing] is the audio's language, [mine] yours, the first one first. */
        fun pick(tracks: List<Engine.Track>, playing: String, mine: List<String>): Engine.Track? {
            val full = tracks.filter { !it.forced }
            val audio = code(playing)
            val order = (listOf(audio).filter { it in mine } + mine + audio).filter { it.isNotEmpty() }.distinct()
            for (lang in order) {
                val here = full.filter { code(it.language) == lang }
                // plain ones before those for the hard of hearing, whichever way round the file has them
                (here.firstOrNull { !it.described } ?: here.firstOrNull())?.let { return it }
            }
            return full.singleOrNull()?.takeIf { code(it.language).isEmpty() }
        }
    }
}
