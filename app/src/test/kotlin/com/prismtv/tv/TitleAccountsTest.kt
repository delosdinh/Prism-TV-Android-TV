package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.title.TitleActions
import com.prismtv.tv.title.TitleButton
import com.prismtv.tv.title.TitleModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The title page's Add to Watchlist, Rate and Mark as watched (the add-on's watchlist.py, ratings_mine.py, actions.mark). */
class TitleAccountsTest {
    private val listed = mutableSetOf<Int>()
    private val ratings = mutableMapOf<Int, Int>()
    private val marked = mutableListOf<Boolean>()
    private var rates = true

    private val actions = object : TitleActions {
        override fun listed(t: Title) = t.tmdb in listed
        override fun list(t: Title, on: Boolean) {
            if (on) listed += t.tmdb else listed -= t.tmdb
        }
        override fun canRate() = rates
        override fun rating(t: Title) = ratings[t.tmdb] ?: 0
        override fun rate(t: Title, rating: Int) {
            if (rating > 0) ratings[t.tmdb] = rating else ratings -= t.tmdb
        }
        override fun seen(t: Title, answer: (Boolean) -> Unit) = answer(true)
        override fun markWatched(t: Title, on: Boolean) {
            marked += on
        }
    }

    private val model = TitleModel(FocusMotion(), say = {}, feed = { SampleFeed }, close = {}, actions = actions)
    private val film = SampleFeed.title(1).copy(kind = Kind.MOVIE)

    private fun press(b: TitleButton, vararg then: Nav) {
        model.onKey(Nav.UP)
        var guard = 0
        while (model.buttonAt != 0 && guard++ < 20) model.onKey(Nav.LEFT)
        repeat(model.buttons.indexOf(b)) { model.onKey(Nav.RIGHT) }
        model.onKey(Nav.OK)
        then.forEach { model.onKey(it) }
    }

    @Test
    fun okOnACardOpensTheFullPageAlsoOnceItsWordsAreOnShow() {
        // his word in the Kodi project (31 Dec 2026): "selecting confirm should expand to the full screen info page"
        val played = mutableListOf<PlayItem>()
        val m = TitleModel(FocusMotion(), say = {}, feed = { SampleFeed }, close = {}, play = { p, _ -> played += p }, actions = actions)
        for (words in listOf(false, true)) {
            m.openStaged(film, null to null)
            m.textIn = words
            m.onKey(Nav.OK)
            assertFalse(m.staged)
            assertTrue(m.textIn)
            assertEquals(TitleButton.PLAY, m.buttons[m.buttonAt])
        }
        assertTrue(played.isEmpty())
        // Play / Pause on the card still plays
        m.openStaged(film, null to null)
        m.onKey(Nav.PLAY_PAUSE)
        assertEquals(1, played.size)
    }

    @Test
    fun backToTheCardLeavesTheFocusOnPlayNotTheButtonUsedOnTheFullPage() {
        // his boxes (21 Dec 2026): Back from the full page to the card left the focus on Trailer, so OK started it
        model.openStaged(film, null to null)
        model.textIn = true
        model.onKey(Nav.DOWN)                                   // the full page
        assertFalse(model.staged)
        repeat(model.buttons.indexOf(TitleButton.WATCHLIST)) { model.onKey(Nav.RIGHT) }
        assertTrue(model.buttonAt > 0)
        model.onKey(Nav.BACK)                                   // the card again
        assertTrue(model.staged)
        assertEquals(0, model.buttonAt)
    }

    @Test
    fun theWatchlistButtonAddsAndTakesOff() {
        model.open(film)
        assertEquals("Add to Watchlist", model.labelOf(TitleButton.WATCHLIST))
        press(TitleButton.WATCHLIST)
        assertTrue(film.tmdb in listed)
        assertTrue(model.isOn(TitleButton.WATCHLIST))
        assertEquals("Remove from Watchlist", model.labelOf(TitleButton.WATCHLIST))
        press(TitleButton.WATCHLIST)
        assertFalse(film.tmdb in listed)
    }

    @Test
    fun rateListsTenAndSendsThePick() {
        model.open(film)
        press(TitleButton.RATE)
        assertTrue(model.rateMenu)
        assertEquals("10 · Masterpiece", model.rateRows.first())
        assertEquals(10, model.rateRows.size)
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)                                     // 9 · Superb
        assertEquals(9, ratings[film.tmdb])
        assertEquals("Your rating: 9 · Change", model.labelOf(TitleButton.RATE))
        press(TitleButton.RATE)
        assertEquals(1, model.rateAt)                           // opens on the rating given
        assertEquals("Remove my rating", model.rateRows.last())
        repeat(10) { model.onKey(Nav.DOWN) }
        model.onKey(Nav.OK)
        assertEquals(null, ratings[film.tmdb])
        // no account that takes ratings: no Rate button
        rates = false
        assertFalse(TitleButton.RATE in model.buttons)
    }

    @Test
    fun aWatchedFilmOffersToUnmarkIt() {
        model.open(film)
        assertTrue(model.watched)
        assertEquals("Mark as unwatched", model.labelOf(TitleButton.WATCHED))
        press(TitleButton.WATCHED)
        assertEquals(listOf(false), marked)
        assertEquals("Mark as watched", model.labelOf(TitleButton.WATCHED))
        // a show's page has no Mark as watched (its episodes do)
        model.open(SampleFeed.title(1))
        assertFalse(TitleButton.WATCHED in model.buttons)
    }
}
