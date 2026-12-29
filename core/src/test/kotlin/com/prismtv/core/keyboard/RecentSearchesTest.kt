package com.prismtv.core.keyboard

import com.prismtv.core.accounts.Keep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recent searches (the Kodi skin's 0.99.140 recent.py; Trung, 29 Dec 2026: "Search history ... everywhere search is"). */
class RecentSearchesTest {
    private val kept = HashMap<String, String>()
    private var now = 1000L
    private val recent = RecentSearches(Keep({ kept[it].orEmpty() }, { id, v -> kept[id] = v }), clock = { now++ })

    @Test fun newestFirstEachSearchItsOwnAndTheSameTextMovesUp() {
        recent.add(RecentSearches.SEARCH, "dune")
        recent.add(RecentSearches.SEARCH, "  The   Bear ")
        recent.add(RecentSearches.MUSIC, "daft punk")
        assertEquals(listOf("The Bear", "dune"), recent.get(RecentSearches.SEARCH))
        assertEquals(listOf("daft punk"), recent.get(RecentSearches.MUSIC))
        // the same text again, case and spaces not counting: to the top, once
        recent.add(RecentSearches.SEARCH, "DUNE")
        assertEquals(listOf("DUNE", "The Bear"), recent.get(RecentSearches.SEARCH))
        assertEquals(listOf("DUNE"), recent.get(RecentSearches.SEARCH, most = 1))
        // nothing blank, no unknown search
        recent.add(RecentSearches.SEARCH, "   ")
        recent.add("games", "zelda")
        assertEquals(2, recent.get(RecentSearches.SEARCH).size)
        assertEquals(emptyList<String>(), recent.get("games"))
    }

    @Test fun twentyKeptLongOnesCutAndRemoveAndClear() {
        (1..25).forEach { recent.add(RecentSearches.LIVE_CHANNELS, "channel $it") }
        val list = recent.get(RecentSearches.LIVE_CHANNELS)
        assertEquals(RecentSearches.KEEP, list.size)
        assertEquals("channel 25", list.first())
        recent.add(RecentSearches.PERSON, "x".repeat(300))
        assertEquals(RecentSearches.LONGEST, recent.get(RecentSearches.PERSON).single().length)
        assertTrue(recent.remove(RecentSearches.LIVE_CHANNELS, "Channel 25"))
        assertFalse(recent.remove(RecentSearches.LIVE_CHANNELS, "channel 25"))
        assertEquals("channel 24", recent.get(RecentSearches.LIVE_CHANNELS).first())
        assertTrue(recent.clear(RecentSearches.LIVE_CHANNELS))
        assertEquals(emptyList<String>(), recent.get(RecentSearches.LIVE_CHANNELS))
        assertEquals(1, recent.get(RecentSearches.PERSON).size)
        assertTrue(recent.clear())
        assertFalse(recent.clear())
        assertEquals("", kept[RecentSearches.STORE])
    }

    @Test fun offHidesThemAndKeepsNothingNew() {
        recent.add(RecentSearches.STUDIO, "A24")
        kept[RecentSearches.SETTING] = "false"
        assertEquals(emptyList<String>(), recent.get(RecentSearches.STUDIO))
        recent.add(RecentSearches.STUDIO, "Pixar")
        kept[RecentSearches.SETTING] = "true"
        assertEquals(listOf("A24"), recent.get(RecentSearches.STUDIO))
        // a broken copy is no searches, never an error
        kept[RecentSearches.STORE] = "{not json"
        assertEquals(emptyList<String>(), recent.get(RecentSearches.STUDIO))
    }
}
