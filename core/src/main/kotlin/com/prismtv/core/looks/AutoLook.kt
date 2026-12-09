package com.prismtv.core.looks

/**
 * System colour › Automatic (Kodi: prismtv/autolook.py, 0.99.99). Trung, 8 Dec 2026: "Automatic switches Prism to
 * Light at sunrise and to Dark at sunset, so the Home Screen follows the time of day without you touching it."
 *
 * Sunrise and sunset come from the weather service; without them, 7 am and 7 pm ("I think the launcher gets sunrise
 * and sunset through their weather report or by 7am and 7pm if not available"). A change the clock asks for waits for
 * a quiet moment ([quiet]), so it never takes a page, a pop-up, a film or a keyboard away.
 */
object AutoLook {
    /** Minutes after midnight, where the weather tells neither. */
    const val RISE = 7 * 60
    const val SET = 19 * 60

    /** The remote at rest this long before the look changes for the clock. */
    const val IDLE_SECONDS = 5

    private val CLOCK = Regex("""(\d{1,2})[:.](\d{2})\s*([ap])?""", RegexOption.IGNORE_CASE)

    /** "4:45am", "6:34 PM", "18:34" -> minutes after midnight; null for anything else. */
    fun minutes(text: String?): Int? {
        val found = CLOCK.find(text ?: return null) ?: return null
        var hour = found.groupValues[1].toInt()
        val minute = found.groupValues[2].toInt()
        val half = found.groupValues[3].lowercase()
        if (minute > 59 || hour > 23 || (half.isNotEmpty() && hour !in 1..12)) return null
        if (half.isNotEmpty()) hour = hour % 12 + (if (half == "p") 12 else 0)
        return hour * 60 + minute
    }

    /** (sunrise, sunset) in minutes after midnight; RISE and SET where the weather tells neither, or a day that makes no sense. */
    fun sun(rise: Int?, set: Int?): Pair<Int, Int> =
        if (rise == null || set == null || rise >= set) RISE to SET else rise to set

    /** Light between sunrise and sunset, Dark outside. [now]: minutes after midnight, local time. */
    fun look(now: Int, rise: Int? = null, set: Int? = null): Appearance {
        val (r, s) = sun(rise, set)
        return if (now in r until s) Appearance.LIGHT else Appearance.DARK
    }

    /** The appearance to show for a System colour: Automatic is Light or Dark by the sun, any other is itself. */
    fun resolve(system: SystemColour, now: Int, rise: Int? = null, set: Int? = null): Appearance =
        system.fixed() ?: look(now, rise, set)

    /**
     * May the look change now for a change nobody asked for by hand? Home in front with nothing over it, nothing
     * playing, the remote at rest for [IDLE_SECONDS], and no screensaver up.
     */
    fun quiet(homeInFront: Boolean, overlayShown: Boolean, playing: Boolean, idleSeconds: Long, screensaver: Boolean): Boolean =
        homeInFront && !overlayShown && !playing && idleSeconds >= IDLE_SECONDS && !screensaver
}
