package com.prismtv.core.play

/**
 * When the next-episode card comes up (the add-on's service_main.upnext_due; Settings › Playback › Next episode).
 * [whenSetting]: "credits" = when the credits start, if known, else once [percent] of the episode is watched;
 * "percent" = once that share is watched; "seconds" = a set time before the end (the countdown plus ten seconds, or
 * 4 % of the episode if that is longer). Times in seconds.
 */
object UpNext {
    data class Due(val now: Boolean, val atCredits: Boolean)

    fun due(whenSetting: String, pos: Double, total: Double, creditsAt: Double?, percent: Int = 99, countdown: Int = 20): Due {
        if (total <= 0) return Due(false, false)
        if (whenSetting == "credits" && creditsAt != null) return Due(pos >= creditsAt, pos >= creditsAt)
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
