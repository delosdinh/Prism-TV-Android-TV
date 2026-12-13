package com.prismtv.tv

import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.HubFeed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.home.HomeArea
import com.prismtv.tv.home.HomeModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelTest {
    private val store = SettingsStore(MemoryBackend())
    private val said = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private var cc = 0
    private var source: Feed = SampleFeed
    private val model = HomeModel(
        store, FocusMotion(), openSettings = {}, back = { cc++ }, capsule = { cc++ }, say = { said += it },
        feed = { source }, openTitle = { opened += it.title },
    )

    private fun keys(vararg k: Nav) = k.forEach { model.onKey(it) }

    private fun load() = runBlocking { model.load(model.shownHub) }

    @Test
    fun downGoesFromTheBarToTheSpotlightThenTheRowsOneAtATime() {
        load()
        keys(Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        val spot = model.spotTitle
        assertEquals(spot, model.focused)
        keys(Nav.DOWN)
        assertEquals(HomeArea.ROWS, model.area)
        assertEquals(0, model.rowAt)
        assertEquals(model.rows[0].titles[0], model.focused)
        // the backdrop follows the focused card
        assertEquals(model.rows[0].titles[0].fanart, model.backdrop)
        keys(Nav.DOWN, Nav.DOWN)
        assertEquals(2, model.rowAt)
        keys(Nav.UP, Nav.UP, Nav.UP)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        keys(Nav.DOWN, Nav.BACK)
        assertEquals(HomeArea.BAR, model.area)
        keys(Nav.BACK)
        assertEquals(1, cc)
    }

    @Test
    fun aRowScrollsOnlyWhenTheFocusWouldLeaveTheScreenAndRemembersItsPlace() {
        load()
        keys(Nav.DOWN, Nav.DOWN)
        // Watch Now's rows are wide cards: five on the screen
        repeat(6) { keys(Nav.RIGHT) }
        assertEquals(6, model.cardAt(0))
        assertEquals(2, model.firstAt(0))
        repeat(3) { keys(Nav.LEFT) }
        assertEquals(3, model.cardAt(0))
        assertEquals(2, model.firstAt(0))
        keys(Nav.LEFT, Nav.LEFT)
        assertEquals(1, model.firstAt(0))
        keys(Nav.DOWN, Nav.UP)
        assertEquals(1, model.cardAt(0))
        keys(Nav.OK)
        assertEquals(listOf(model.rows[0].titles[1].title), opened)
    }

    @Test
    fun leftOnPlayAndRightOnMoreInfoTurnTheSpotlightRoundItsEnds() {
        load()
        keys(Nav.DOWN)
        val n = model.spotlight.size
        keys(Nav.LEFT)
        assertEquals(n - 1, model.spotAt)
        assertEquals(-1, model.turnWay)
        keys(Nav.RIGHT, Nav.RIGHT)
        assertEquals(0, model.spotAt)
        assertEquals(1, model.turnWay)
        keys(Nav.OK)
        assertEquals(listOf(model.spotlight[0].title), opened)
    }

    @Test
    fun eachTabShowsItsHubAndSearchKeepsTheOneBefore() {
        keys(Nav.RIGHT)
        assertEquals("movies", model.shownHub)
        assertNull(model.loaded)
        load()
        assertEquals(SampleFeed.title(3).title, model.spotTitle?.title)
        repeat(model.hubs.size - 1) { keys(Nav.RIGHT) }
        assertEquals(HomeArea.CAPSULE, model.area)
        // the bar is a rail: Right on the capsule goes round to the first tab, Left there back to the capsule
        keys(Nav.RIGHT)
        assertEquals(HomeArea.BAR, model.area)
        assertEquals(0, model.barAt)
        keys(Nav.LEFT)
        assertEquals(HomeArea.CAPSULE, model.area)
        keys(Nav.LEFT)
        assertEquals(HomeModel.SEARCH, model.hubs[model.barAt].id)
        assertTrue(model.shownHub != HomeModel.SEARCH)
    }

    @Test
    fun withoutAKeyTheSpotlightShowsTheMadeUpTitlesAndTheRowsStayEmpty() {
        source = object : Feed {
            override suspend fun hub(id: String) = HubFeed(emptyList(), emptyList())
            override val trouble = TmdbTrouble.NO_KEY
        }
        load()
        assertEquals(SampleFeed.spotlight, model.spotlight)
        assertTrue(model.rows.isEmpty())
        keys(Nav.DOWN, Nav.DOWN)
        assertEquals(HomeArea.SPOTLIGHT, model.area)
        // a refused key: nothing made up, Home says why
        source = object : Feed {
            override suspend fun hub(id: String) = HubFeed(emptyList(), emptyList())
            override val trouble = TmdbTrouble.KEY_REFUSED
        }
        model.reload()
        load()
        assertTrue(model.spotlight.isEmpty())
        assertNull(model.focused)
        assertEquals(TmdbTrouble.KEY_REFUSED, model.trouble)
    }

    @Test
    fun watchedFilmsAreFadedOrLeftOutOfTheRowsAndCardTitlesFollowTheSetting() {
        var seen = emptySet<Int>()
        val m = HomeModel(
            store, FocusMotion(), openSettings = {}, back = {}, capsule = {}, say = {}, feed = { source }, openTitle = {},
            watchedFilms = { seen },
        )
        runBlocking { m.load(m.shownHub) }
        val films = m.rows.flatMap { it.titles }.filter { it.kind == Kind.MOVIE && it.tmdb != 0 }
        assertTrue(films.isNotEmpty())
        val film = films.first()
        seen = setOf(film.tmdb)
        // Normal: as they are
        assertFalse(m.rows.flatMap { it.titles }.any { it.seen })
        store["watched_display"] = "faded"
        m.reload(); runBlocking { m.load(m.shownHub) }
        val faded = m.rows.flatMap { it.titles }.filter { it.tmdb == film.tmdb && it.kind == Kind.MOVIE }
        assertTrue(faded.isNotEmpty() && faded.all { it.seen })
        assertTrue(m.rows.flatMap { it.titles }.filter { it.seen }.all { it.tmdb == film.tmdb })
        store["watched_display"] = "hidden"
        m.reload(); runBlocking { m.load(m.shownHub) }
        assertFalse(m.rows.flatMap { it.titles }.any { it.tmdb == film.tmdb && it.kind == Kind.MOVIE })
        // card titles and the banner's plot
        assertEquals("below", m.cardTitles)
        store["card_titles"] = "none"; store["hide_plot"] = "true"
        m.settingsChanged()
        assertEquals("none", m.cardTitles)
        assertTrue(m.hidePlot)
    }
}
