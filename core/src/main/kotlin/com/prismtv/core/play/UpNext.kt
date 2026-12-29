package com.prismtv.core.play

/**
 * When the next-episode card comes up (the add-on's service_main.upnext_due; Settings › Playback › Next episode).
 * [whenSetting]: "credits" = when the credits start, if known (TheIntroDB's time, else [CreditsGuess]'s), else once
 * [percent] of the episode is watched;
 * "percent" = once that share is watched; "seconds" = a set time before the end (the countdown plus ten seconds, or
 * 4 % of the episode if that is longer). Times in seconds.
 */
object UpNext {
    data class Due(val now: Boolean, val atCredits: Boolean)

    /** Seconds: credits said to start this near the file's end (or past it) are not in this file. */
    const val CREDITS_TAIL = 5.0

    /** Seconds: (0.99.122) the card's countdown when it comes up after the episode has already ended. */
    const val AFTER_END = 10

    /** Per cent: a video stopped short of this share of its length was broken off, not run out (ENDED_NEAR). */
    const val ENDED_NEAR = 85.0

    fun due(whenSetting: String, pos: Double, total: Double, creditsAt: Double?, percent: Int = 99, countdown: Int = 20): Due {
        if (total <= 0) return Due(false, false)
        if (whenSetting == "credits" && creditsAt != null) {
            // (0.99.122, Trung 20 Dec 2026: "some sources ends at the credit") the credits' start is the broadcast's; a
            // source cut without its credits ends there or before, and the card waited for a moment the file never
            // reached: credits at or past CREDITS_TAIL s before this file's end bring the card so its countdown ends
            // with the file
            if (creditsAt >= total - CREDITS_TAIL) return Due(total - pos <= countdown, false)
            return Due(pos >= creditsAt, pos >= creditsAt)
        }
        if (whenSetting == "seconds") return Due(total - pos <= maxOf(countdown + 10.0, total * 0.04), false)
        return Due(100.0 * pos / total >= percent, false)
    }

    /**
     * How long the card counts down: the setting, but never past the end of the episode (at least 5 s), unless it
     * came up at the credits (then the setting).
     */
    fun seconds(countdown: Int, pos: Double, total: Double, atCredits: Boolean): Int =
        if (atCredits) countdown else minOf(countdown, maxOf(5, (total - pos).toInt()))
}
