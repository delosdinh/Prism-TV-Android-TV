package com.prismtv.core.sync

import com.prismtv.core.accounts.Keep
import com.prismtv.core.net.str

/**
 * Shows being watched again (Trung's list of 27 Dec 2026: "Mark Episode as Watched" in the hold menu, for a series
 * already watched to the end, moving the show on to the next episode). A history keeps one date per episode, so a
 * second round looks like a finished show: begun here when an episode already watched is watched again (its menu's
 * Mark Episode as Watched, or played to its end), it says from when Next Episodes counts that show's episodes.
 * Kept per profile in the settings, as JSON: {show key: when it began (ISO time)}; a year on, it is forgotten.
 */
class Rewatches(private val keep: Keep, private val clock: () -> Long = System::currentTimeMillis) {
    /** {show key: since} as kept now, without those past [KEEP_MS]. */
    fun snapshot(): Map<String, String> {
        val oldest = isoOfMs(clock() - KEEP_MS)
        return keep.json(ID).mapValues { it.value.str }.filterValues { it.isNotEmpty() && it >= oldest }
    }

    /** [showKey] is watched again from now (a minute's grace for the account's own time of the same mark). */
    fun begin(showKey: String) {
        if (showKey.isEmpty()) return
        keep.putJson(ID, snapshot() + (showKey to isoOfMs(clock() - GRACE_MS)))
    }

    companion object {
        const val ID = "rewatches"
        const val KEEP_MS = 365L * 24 * 3_600_000
        const val GRACE_MS = 60_000L

        /**
         * A show's watched episodes as Next Episodes counts them: all of them, or while it is watched again ([since])
         * those watched since, if any are.
         */
        fun round(eps: Map<Pair<Int, Int>, String>, since: String?): Map<Pair<Int, Int>, String> {
            if (since == null) return eps
            return eps.filterValues { it >= since }.ifEmpty { eps }
        }
    }
}
