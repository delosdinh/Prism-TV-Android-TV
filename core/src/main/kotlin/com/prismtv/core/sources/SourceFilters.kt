package com.prismtv.core.sources

/**
 * Settings › Sources and media › Video quality's filters that Check this TV and box can suggest: Hide sources by format
 * (a menu of switches, the Kodi add-on's 0.99.126 `HIDE_FORMATS`; it was one Hide Dolby Vision sources list here
 * until 27 Dec 2026) and Highest quality.
 */
object SourceFilters {
    /** Hide sources by format › Dolby Vision: every Dolby Vision source. */
    const val HIDE_DV = "hide_dv"

    /** › Dolby Vision without HDR10 (profile 5): only those with no HDR10 picture underneath. */
    const val HIDE_DV5 = "hide_dv5"

    const val HIDE_HDR10P = "hide_hdr10p"

    /** › HDR10, HDR10+ and HLG. */
    const val HIDE_HDR = "hide_hdr"

    const val HIDE_AV1 = "hide_av1"

    const val HIDE_VVC = "hide_vvc"

    /** The menu of switches in the catalogue. */
    const val MENU = "formats"

    /**
     * Hide Dolby Vision sources › Without HDR10, as it was stored before the menu (24 to 27 Dec 2026): the store moves
     * it to [HIDE_DV5] ([com.prismtv.core.settings.SettingsStore.tidy]).
     */
    const val DV_ALONE = "nohdr10"

    /** Each switch and what it leaves out, in the menu's order. */
    val FORMATS: List<Pair<String, (Source) -> Boolean>> = listOf(
        HIDE_DV to { s -> s.dv },
        HIDE_DV5 to { s -> s.dvAlone },
        HIDE_HDR10P to { s -> s.hdr10plus },
        HIDE_HDR to { s -> s.hdr },
        HIDE_AV1 to { s -> s.codec == "AV1" },
        HIDE_VVC to { s -> s.codec == "VVC" },
    )

    /** The format switches that are on, read through [value] (a setting's stored value or default). */
    fun hidden(value: (String) -> String): Set<String> = FORMATS.map { it.first }.filter { value(it) == "true" }.toSet()

    const val MAX_QUALITY = "max_quality"

    /** Highest quality's choices (stored, title). */
    val MOST = listOf("any" to "Any", "1080p" to "1080p", "720p" to "720p")

    /** The highest resolution kept (lines), or 0 for any. */
    fun most(stored: String): Int = when (stored) {
        "1080p" -> 1080
        "720p" -> 720
        else -> 0
    }

    /**
     * Whether [s] stays in the list under Hide sources by format ([hidden], the switches that are on) and Highest
     * quality ([most]). A source that doesn't name its resolution or its format stays.
     */
    fun keeps(s: Source, hidden: Set<String>, most: Int): Boolean {
        val formatOut = FORMATS.any { (id, test) -> id in hidden && test(s) }
        return !formatOut && (most == 0 || s.resolution == 0 || s.resolution <= most)
    }
}
