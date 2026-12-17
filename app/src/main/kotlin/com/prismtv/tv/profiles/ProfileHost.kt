package com.prismtv.tv.profiles

import com.prismtv.core.profiles.MemoryShelf
import com.prismtv.core.profiles.ProfileBook

/**
 * Prism TV's profiles on this box: the list and the one in use ([book]), and what only the box can do with them. As
 * Kodi loads a profile (its own folder for the add-on), a switch opens Prism TV again with that profile's own
 * settings, sign-ins, history and kept answers.
 */
interface ProfileHost {
    val book: ProfileBook

    /** Prism TV opens again as profile [id] (the film and the music in this one stop). */
    fun switchTo(id: String)

    /** A new profile's first settings (the box's look and playback from the profile in use). */
    fun seed(id: String, values: Map<String, String>)

    /** A removed profile's settings and kept answers go from the box. */
    fun forget(id: String)
}

/** Profiles in memory (tests, and the design samples): a switch is noted, nothing opens again. */
class MemoryProfiles(override val book: ProfileBook = ProfileBook(MemoryShelf())) : ProfileHost {
    val seeded = mutableMapOf<String, Map<String, String>>()
    val forgotten = mutableListOf<String>()
    var switched: String? = null
        private set

    override fun switchTo(id: String) {
        book.use(id)
        switched = id
    }

    override fun seed(id: String, values: Map<String, String>) {
        seeded[id] = values
    }

    override fun forget(id: String) {
        forgotten += id
    }
}
