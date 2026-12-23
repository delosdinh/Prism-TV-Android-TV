package com.prismtv.core.sources

/**
 * Settings › Sources › Quality's filters that Check this TV and box can suggest (24 Dec 2026): Hide Dolby Vision
 * sources (all of them, or only those with no HDR10 picture underneath) and Highest quality.
 */
object SourceFilters {
    const val HIDE_DV = "hide_dv"

    /** Hide Dolby Vision sources › Without HDR10 ("true" hides all, "false" none). */
    const val DV_ALONE = "nohdr10"

    const val MAX_QUALITY = "max_quality"

    /** Highest quality's choices (stored, title). */
    val MOST = listOf("any" to "Any", "1080p" to "1080p", "720p" to "720p")

    /** The highest resolution kept (lines), or 0 for any. */
    fun most(stored: String): Int = when (stored) {
        "1080p" -> 1080
        "720p" -> 720
        else -> 0
    }

    /** Whether [s] stays in the list under Hide Dolby Vision sources ([hideDv] as stored) and Highest quality ([most]). */
    fun keeps(s: Source, hideDv: String, most: Int): Boolean {
        val dvOut = when (hideDv) {
            "true" -> s.dv
            DV_ALONE -> s.dvAlone
            else -> false
        }
        // a source whose resolution isn't known stays
        return !dvOut && (most == 0 || s.resolution == 0 || s.resolution <= most)
    }
}
