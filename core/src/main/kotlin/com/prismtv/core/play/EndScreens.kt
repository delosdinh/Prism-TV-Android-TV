package com.prismtv.core.play

import com.prismtv.core.browse.Titles

/**
 * The end screen of a film or an episode (the add-on's 0.99.128 to 0.99.132, windows.EndScreen): what Kodi works out
 * for it, kept here so it can be tested. His words, 25 Dec 2026: "I want it more like Netflix or Nuvio where the
 * playing title shrinks down to a corner and has the backdrop of the recommended title and the synopsis. ... Above
 * the playing title that has been shrunk down to the corner, the buttons above it allows users to continue watching
 * the playing title expanded and if there is any end credit scene, there should be a button to jump to end credit
 * scene". His sketch of 27 Dec 2026: "Continue watching" over Watch Credits on its own, the scenes under it.
 */
object EndScreens {
    /** At most this many scene buttons (the add-on's MOST_SCENES). */
    const val MOST_SCENES = 3

    /** Above the corner: at most this many buttons side by side, and this many rows in all (Watch Credits' included). */
    const val PER_ROW = 3
    const val MOST_ROWS = 4

    /**
     * (the add-on's corner_rows, 0.99.131/132) The buttons above the corner in rows, in reading order: indices into
     * [labels], the first (Watch Credits) on a row of its own (his "watch credit being always on top"), the scenes in
     * rows under it, each row no wider than the corner ([width]; his "in line to it's dimensions"): a button that would
     * run past it starts the next row. [widthOf]: a button's width for its words, as the screen draws it.
     */
    fun cornerRows(labels: List<String>, widthOf: (String) -> Float, width: Float, gap: Float): List<List<Int>> {
        if (labels.isEmpty()) return emptyList()
        val rows = mutableListOf(mutableListOf(0))
        var used = 0f
        for (i in 1 until labels.size) {
            val pill = widthOf(labels[i])
            if (rows.size > 1 && rows.last().size < PER_ROW && used + gap + pill <= width) {
                rows.last() += i
                used += gap + pill
            } else if (rows.size < MOST_ROWS) {
                rows += mutableListOf(i)
                used = pill
            }
        }
        return rows
    }

    /**
     * The next episode's line under the show's name and its synopsis (the add-on's next_episode_text). [spoilers]
     * (Settings › Spoilers, for an episode not yet watched): "show" and "blur" give "S2 E5 · Its Name" and the synopsis
     * (Blur blurs only the picture, as everywhere); "hide" only "Season 2 · Episode 5" and no synopsis (his words, 25
     * Dec 2026: "If spoilers are [hidden], it would just be a blurred backdrop with no synopsis. Just the season number
     * and episode number I think").
     */
    fun nextEpisodeText(season: Int, episode: Int, name: String, plot: String, spoilers: String): Pair<String, String> {
        if (spoilers == "hide") return (if (season > 0) "Season $season  ·  Episode $episode" else "Special $episode") to ""
        val line = if (season > 0) "S$season E$episode" else "Special $episode"
        return (line + if (name.isNotEmpty()) "  ·  $name" else "") to plot
    }

    /** The next episode's facts under that line: its length and the day it aired ("48 min  ·  14 Mar 2025"). */
    fun episodeFacts(runtime: Int, airDate: String): String =
        listOf(Titles.runtimeText(runtime), Titles.shortDate(airDate)).filter { it.isNotEmpty() }.joinToString("  ·  ")

    /**
     * Settings › Spoilers as the end screen uses it for the next episode: "show", "blur" or "hide"; an episode already
     * watched (or half way through) is shown as it is, as on the show's page.
     */
    fun spoilers(setting: String, fresh: Boolean): String = if (!fresh || setting !in setOf("blur", "hide")) "show" else setting
}
