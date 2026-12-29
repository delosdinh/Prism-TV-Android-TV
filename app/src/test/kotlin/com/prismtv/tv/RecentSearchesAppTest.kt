package com.prismtv.tv

import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.keyboard.RecentSearches
import com.prismtv.core.keyboard.SideKind
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.keyboard.KeyKind
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.PreviewCard
import com.prismtv.tv.keyboard.RecentList
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.search.SearchModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recent searches while nothing is typed (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Search history somewhere for
 * everywhere search is"): Search's own page, side and bottom, and every other search on the side keyboard.
 */
class RecentSearchesAppTest {
    private val kept = HashMap<String, String>()
    private val store = RecentSearches(Keep({ kept[it].orEmpty() }, { id, v -> kept[id] = v }))
    private val opened = mutableListOf<String>()
    private val pages = mutableListOf<String>()

    private fun searchPage(side: Boolean) = SearchModel(
        FocusMotion(), { SampleFeed }, { opened += it.title }, {}, { text, _ -> pages += text }, recentSearches = { store },
    ).also { it.sideMode = side }

    @Test
    fun searchsSidePageKeepsWhatRanAndRunsItAgainFromTheList() {
        val m = searchPage(side = true)
        m.open()
        val kb = m.side
        assertTrue(m.recent.rows.isEmpty())
        // a search that ran (its results page) is kept; so is a title opened from the results
        kb.typeKeys("or")
        runBlocking { m.search("or") }
        kb.pressSearch()
        assertEquals(listOf("or"), pages)
        while (kb.col < kb.rows[kb.row].size - 1) m.onKey(Nav.RIGHT)
        m.onKey(Nav.RIGHT)
        assertTrue(m.inResults)
        m.onKey(Nav.OK)
        assertEquals(listOf("Northern Lights"), opened)
        assertEquals(listOf("Northern Lights", "or"), store.get(RecentSearches.SEARCH))
        // Search again: nothing typed, the list down the right half; Right from the keys' last column reaches it
        m.open()
        assertEquals(listOf("Northern Lights", "or", RecentSearches.CLEAR), m.recent.rows)
        while (kb.col < kb.rows[kb.row].size - 1) m.onKey(Nav.RIGHT)
        m.onKey(Nav.RIGHT)
        assertTrue(m.recent.lit)
        m.onKey(Nav.DOWN)
        assertEquals("or", m.recentHeld())
        // OK puts it in the field, the focus on the blue Search key (Kodi 0.99.141; Trung, 30 Dec 2026: "pressing on a
        // recent search it populates the current text field instead"); OK there runs it
        m.onKey(Nav.OK)
        assertEquals("or", m.text)
        assertFalse(m.recent.lit)
        assertEquals(SideKind.SEARCH, kb.rows[kb.row][kb.col].kind)
        runBlocking { m.search("or") }
        assertEquals(listOf("or"), pages)
        m.onKey(Nav.OK)
        assertEquals(listOf("or", "or"), pages)
        assertEquals(listOf("or", "Northern Lights"), store.get(RecentSearches.SEARCH))
        // a hold's Remove from Recents takes one out; Left goes back to the keys
        m.open()
        while (kb.col < kb.rows[kb.row].size - 1) m.onKey(Nav.RIGHT)
        m.onKey(Nav.RIGHT)
        assertFalse(m.hold())
        m.forget(m.recentHeld())
        assertEquals(listOf("Northern Lights", RecentSearches.CLEAR), m.recent.rows)
        m.onKey(Nav.LEFT)
        assertFalse(m.recent.lit)
        // the Clear row forgets them all and gives the focus back to the keys
        m.onKey(Nav.RIGHT)
        m.onKey(Nav.DOWN)
        assertTrue(m.onRecentClear)
        assertNull(m.recentHeld())
        m.onKey(Nav.OK)
        assertTrue(m.recent.rows.isEmpty())
        assertFalse(m.recent.lit)
        assertEquals(emptyList<String>(), store.get(RecentSearches.SEARCH))
    }

    @Test
    fun searchsBottomPageShowsThemAsTheSuggestionsOverTheText() {
        store.add(RecentSearches.SEARCH, "dune")
        store.add(RecentSearches.SEARCH, "or")
        val m = searchPage(side = false)
        m.open()
        assertEquals(listOf("or", "dune", RecentSearches.CLEAR), m.suggestions.map { it.label })
        assertTrue(m.suggestions[0].recent)
        assertTrue(m.suggestions[2].clear)
        // a blank search keeps them; typed, the titles' suggestions take their place
        runBlocking { m.search("") }
        assertEquals(3, m.suggestions.size)
        // Up from the digits: Clear first, then the searches; OK on one puts it in the field, the focus on the blue key
        while (m.keys.row > 0) m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertTrue(m.onRecentClear)
        m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertEquals("or", m.recentHeld())
        m.onKey(Nav.OK)
        assertEquals("or", m.keys.text)
        assertEquals(-1, m.suggestAt)
        assertEquals(KeyKind.DONE, m.keys.focused.kind)
        runBlocking { m.search("or") }
        assertEquals(emptyList<String>(), pages)
        assertFalse(m.suggestions.any { it.recent })
        // OK on it runs the search
        m.onKey(Nav.OK)
        assertEquals(listOf("or"), pages)
        // Clear Recent Searches forgets them
        m.open()
        while (m.keys.row > 0) m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        m.onKey(Nav.OK)
        assertTrue(m.suggestions.isEmpty())
        assertEquals(emptyList<String>(), store.get(RecentSearches.SEARCH))
    }

    @Test
    fun theBottomCapsuleHoldsEightAndClearFourLinesAtATime() {
        for (i in 1..10) store.add(RecentSearches.SEARCH, "search $i")
        val m = searchPage(side = false)
        m.open()
        assertEquals((10 downTo 3).map { "search $it" } + RecentSearches.CLEAR, m.suggestions.map { it.label })
        assertEquals(0, m.suggestFirst)
        // Up from the keys: the lowest line in view, the newest still at the top
        while (m.keys.row > 0) m.onKey(Nav.UP)
        m.onKey(Nav.UP)
        assertEquals(SearchModel.SUGGEST_LINES - 1, m.suggestAt)
        assertEquals(0, m.suggestFirst)
        // Down scrolls the capsule down to Clear Recent Searches, then the keys
        repeat(5) { m.onKey(Nav.DOWN) }
        assertTrue(m.onRecentClear)
        assertEquals(8 - SearchModel.SUGGEST_LINES + 1, m.suggestFirst)
        m.onKey(Nav.DOWN)
        assertEquals(-1, m.suggestAt)
        // Up again starts from the top of the list
        m.onKey(Nav.UP)
        assertEquals(0, m.suggestFirst)
        repeat(3) { m.onKey(Nav.UP) }
        assertEquals("search 10", m.recentHeld())
    }

    @Test
    fun theBottomKeyboardShowsThemInABarOverTheKeys() {
        for (i in 1..10) store.add(RecentSearches.MUSIC, "song $i")
        val got = mutableListOf<String>()
        val k = KeyboardModel(FocusMotion(), recentSearches = { store }).apply { sideWanted = { false } }
        k.open(TextAsk("Search Music", doneLabel = "Search", recent = RecentSearches.MUSIC) { got += it })
        assertTrue(k.recent.across)
        assertEquals((10 downTo 3).map { "song $it" } + RecentSearches.CLEAR, k.recent.rows)
        // Up from the digits: the bar, its newest first; Right along it scrolls the view; Down back to the keys
        while (k.row > 0) k.onKey(Nav.UP)
        k.onKey(Nav.UP)
        assertTrue(k.recent.lit)
        assertEquals("song 10", k.recent.held)
        repeat(8) { k.onKey(Nav.RIGHT) }
        assertEquals(8, k.recent.at)
        assertEquals(9 - RecentList.IN_BAR, k.recent.first)
        k.onKey(Nav.DOWN)
        assertFalse(k.recent.lit)
        // OK on one puts it in the field, the focus on Search; OK there runs it with the keyboard closed
        k.onKey(Nav.UP)
        k.onKey(Nav.RIGHT)
        k.onKey(Nav.OK)
        assertTrue(k.isOpen)
        assertFalse(k.recent.lit)
        assertEquals("song 9", k.text)
        assertEquals(KeyKind.DONE, k.focused.kind)
        assertTrue(got.isEmpty())
        k.onKey(Nav.OK)
        assertFalse(k.isOpen)
        assertEquals(listOf("song 9"), got)
        assertEquals("song 9", store.get(RecentSearches.MUSIC).first())
        // typed text: no bar to go to
        k.open(TextAsk("Search Music", doneLabel = "Search", recent = RecentSearches.MUSIC) { got += it })
        k.type("a")
        while (k.row > 0) k.onKey(Nav.UP)
        k.onKey(Nav.UP)
        assertFalse(k.recent.lit)
        // Clear Recent Searches at the bar's end forgets them
        k.open(TextAsk("Search Music", doneLabel = "Search", recent = RecentSearches.MUSIC) { got += it })
        while (k.row > 0) k.onKey(Nav.UP)
        k.onKey(Nav.UP)
        repeat(8) { k.onKey(Nav.RIGHT) }
        k.onKey(Nav.OK)
        assertTrue(k.recent.rows.isEmpty())
        assertFalse(k.recent.lit)
        assertEquals(emptyList<String>(), store.get(RecentSearches.MUSIC))
        // with Android's keyboard: Up that reaches the app goes to the bar, Down gives the keys back
        store.add(RecentSearches.MUSIC, "abba")
        k.system = true
        k.open(TextAsk("Search Music", doneLabel = "Search", recent = RecentSearches.MUSIC) { got += it })
        k.onKey(Nav.UP)
        assertTrue(k.recent.lit)
        k.onKey(Nav.DOWN)
        assertFalse(k.recent.lit)
        k.onKey(Nav.UP)
        val again = k.showAgain
        k.onKey(Nav.OK)
        // the text in Android's keyboard, which comes back; its own Done runs it
        assertEquals("abba", k.text)
        assertFalse(k.recent.lit)
        assertEquals(again + 1, k.showAgain)
        assertEquals("song 9", got.last())
        k.submit()
        assertEquals("abba", got.last())
    }

    @Test
    fun everyOtherSearchOnTheSideKeyboardHasItsOwnList() {
        val got = mutableListOf<String>()
        val picked = mutableListOf<String>()
        val k = KeyboardModel(FocusMotion(), recentSearches = { store }).apply { sideWanted = { true } }
        fun music() = k.open(
            TextAsk(
                "Search Music", doneLabel = "Search", recent = RecentSearches.MUSIC,
                preview = { q -> listOf(PreviewCard("Daft Punk")).filter { q.isNotBlank() } },
                pick = { card, _ -> picked += card.title },
            ) { got += it },
        )
        music()
        k.side.typeKeys("daft")
        k.submit()
        assertEquals(listOf("daft"), got)
        assertEquals(listOf("daft"), store.get(RecentSearches.MUSIC))
        // another search keeps its own: none here
        k.open(TextAsk("Search channels", doneLabel = "Search", recent = RecentSearches.LIVE_CHANNELS) {})
        assertTrue(k.recent.rows.isEmpty())
        k.close()
        // nothing typed: Right from the keys' last column to the list; OK puts it in the field, the focus on Search,
        // and OK there runs it with the keyboard closed
        music()
        assertEquals(listOf("daft", RecentSearches.CLEAR), k.recent.rows)
        repeat(6) { if (!k.recent.lit) k.onKey(Nav.RIGHT) }
        assertTrue(k.recent.lit)
        k.onKey(Nav.OK)
        assertTrue(k.isOpen)
        assertEquals("daft", k.current)
        assertEquals(SideKind.SEARCH, k.side.rows[k.side.row][k.side.col].kind)
        k.onKey(Nav.OK)
        assertFalse(k.isOpen)
        assertEquals(listOf("daft", "daft"), got)
        // a result picked from the preview keeps the text it was found for (Kodi's kbpreview: shown_for)
        music()
        k.side.typeKeys("da")
        runBlocking { k.lookAhead("da") }
        repeat(6) { if (!k.inPreview) k.onKey(Nav.RIGHT) }
        k.onKey(Nav.OK)
        assertEquals(listOf("Daft Punk"), picked)
        assertEquals(listOf("da", "daft"), store.get(RecentSearches.MUSIC))
        // an ask that is no search keeps nothing
        k.open(TextAsk("Row name") {})
        k.side.typeKeys("My row")
        k.submit()
        assertEquals(listOf("da", "daft"), store.get(RecentSearches.MUSIC))
        // Settings' Recent searches off: none shown
        kept[RecentSearches.SETTING] = "false"
        music()
        assertTrue(k.recent.rows.isEmpty())
    }
}
