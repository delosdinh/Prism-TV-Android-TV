package com.prismtv.tv

import com.prismtv.core.live.Channel
import com.prismtv.core.live.LiveGrid
import com.prismtv.core.live.LiveTv
import com.prismtv.core.live.SampleLive
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.live.LiveModel
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveModelTest {
    // 10:10 on a half hour's clock
    private val now = 1_800_000_000L - 1_800_000_000L % 1800 + 600
    private val store = HashMap<String, String>()
    private val played = ArrayList<Pair<String, String>>()
    private var menu: List<PopRow> = emptyList()
    private var closed = 0

    private val opened = ArrayList<String>()
    private val episodesPlayed = ArrayList<String>()
    private var said = ""

    private val series = object : com.prismtv.tv.live.LiveSeries {
        override suspend fun categories() = com.prismtv.core.live.SampleSeries.categories()
        override suspend fun shows(cat: com.prismtv.core.live.SeriesCategory) =
            com.prismtv.core.live.SampleSeries.shows(cat).let { if (cat.cat == "new") it + com.prismtv.core.live.SeriesShow("tt0903747", "Known Show", addon = "x") else it }
        override suspend fun episodes(show: com.prismtv.core.live.SeriesShow) = com.prismtv.core.live.SampleSeries.episodes(show)
        override fun openTitle(show: com.prismtv.core.live.SeriesShow, otherwise: () -> Unit) {
            opened += show.name
        }
        override fun play(show: com.prismtv.core.live.SeriesShow, episode: com.prismtv.core.live.SeriesEpisode) {
            episodesPlayed += "${show.name} ${episode.code}"
        }
    }

    private fun model(channels: List<Channel>? = SampleLive.channels()) = LiveModel(
        FocusMotion(),
        loadChannels = { channels },
        loadGuide = { SampleLive.guide(now) },
        setting = { store[it].orEmpty() },
        put = { k, v -> store[k] = v },
        play = { ch, on -> played += ch.name to on },
        menu = { rows, _ -> menu = rows },
        type = {},
        say = {},
        addSources = {},
        close = { closed++ },
        series = series,
        background = { f -> runBlocking { f() } },
        clock = { now * 1000 },
    ).also { it.open() }

    @Test
    fun opensOnTheChannelsWithAGuide() {
        val m = model()
        assertFalse(m.loading)
        assertTrue(m.split)                                       // 10 with a guide, 4 without: two views of the rail
        assertEquals(LiveModel.GUIDED, m.scope)
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        assertTrue(m.gridOn)
        assertTrue(m.wide)                                        // the categories fold away
        // no favourites, nothing watched: the first category after All Channels
        assertEquals("All Channels", m.categories[0].name)
        assertEquals(10, m.categories[0].count)
        assertEquals(1, m.open)
        assertEquals("With guide  ·  7 categories", m.categoriesLine)
        val panel = m.panel!!
        assertTrue(panel.live)
        assertEquals(m.rows[0].name, panel.meta.substringBefore("  ·"))
        // the rail's No guide view: its own channels and categories, no grid
        m.onKey(Nav.LEFT)
        assertEquals(LiveModel.Area.CATS, m.area)
        assertFalse(m.wide)
        m.onKey(Nav.LEFT)
        assertEquals(LiveModel.Area.RAIL, m.area)
        repeat(3) { m.onKey(Nav.DOWN) }
        assertEquals(LiveModel.RailButton.NOGUIDE, m.rail[m.railAt])
        assertEquals(LiveModel.UNGUIDED, m.scope)
        m.onKey(Nav.OK)
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        assertFalse(m.gridOn)
        m.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun walkingTheTimeline() {
        val m = model()
        val ch = m.rows[m.chanAt]
        val first = m.cellsOf(ch)
        val k0 = LiveGrid.cellAt(first, m.cursorX)
        assertEquals(0, k0)
        assertNull(m.cursor)
        // Right walks the row's programmes; at the right edge the grid moves on
        var presses = 0
        while (m.gridShift == 0L && presses < 12) {
            m.onKey(Nav.RIGHT)
            presses++
        }
        assertTrue(m.gridShift > 0)
        assertTrue(presses > 1)
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        assertEquals(0L, m.gridShift % LiveGrid.HALF_HOUR)
        assertNotNull(m.cursor)
        // the panel shows the programme picked, not the one on now
        assertFalse(m.panel!!.live)
        // Back: the timeline goes back to now, the focus to the categories
        m.onKey(Nav.BACK)
        assertEquals(0L, m.gridShift)
        assertNull(m.cursor)
        assertEquals(LiveModel.Area.CATS, m.area)
        assertEquals(0, closed)
    }

    @Test
    fun favouritesRecentlyWatchedAndWhatsOn() {
        val m = model()
        m.onKey(Nav.MENU)
        assertEquals(listOf("Add to Favourites", "What’s On"), menu.map { it.words })
        val fav = m.rows[m.chanAt]
        menu[0].run()
        assertEquals(fav.id, store[LiveTv.FAVOURITES])
        assertEquals("Favourites", m.categories[1].name)
        // What's On: the one on now first, then what follows; OK plays the channel
        m.onKey(Nav.MENU)
        menu.last().run()
        assertEquals(LiveModel.Area.SCHEDULE, m.area)
        assertTrue(m.schedNow)
        assertTrue(m.schedRows.size > 3)
        m.onKey(Nav.OK)
        assertEquals(fav.name, played.single().first)
        assertEquals(m.nowNext(fav).first!!.title, played.single().second)
        // only a channel that had something to play goes into Recently Watched (AppGraph.playLive says so)
        assertTrue(fav.id !in LiveTv.ids(store[LiveTv.RECENT].orEmpty()))
        m.remember(fav)
        m.returned()
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        assertTrue(m.categories.any { it.name == "Recently Watched" })
        assertEquals(fav.id, LiveTv.ids(store[LiveTv.RECENT].orEmpty()).first())
    }

    @Test
    fun theSeriesPageListsTheAddonsSeriesAndTheirEpisodes() {
        val m = model()
        m.onKey(Nav.LEFT)
        m.onKey(Nav.LEFT)
        assertEquals(LiveModel.Area.RAIL, m.area)
        // Home, Search, With guide, No guide, Recently watched, Series: it opens as the focus reaches it
        repeat(5) { m.onKey(Nav.DOWN) }
        assertEquals(LiveModel.RailButton.SERIES, m.rail[m.railAt])
        assertEquals(LiveModel.Mode.SHOWS, m.mode)
        assertEquals(LiveModel.Area.RAIL, m.area)
        assertEquals("Series", m.heading)
        assertEquals(LiveModel.RailButton.SERIES, m.railTab)
        assertEquals(listOf("New series", "Romance", "Thrillers"), m.categories.map { it.name })
        assertEquals("New series", m.listName)
        assertEquals("7 series  ·  Drama Box", m.listInfo)
        assertEquals("Moon River", m.seriesRows[0].title)
        assertEquals("2025  ·  Drama", m.seriesRows[0].line)
        assertFalse(m.canHold)
        m.onKey(Nav.OK)
        assertEquals(LiveModel.Area.CATS, m.area)
        m.onKey(Nav.DOWN)
        assertEquals("Romance", m.listName)
        assertEquals("The Lantern House", m.seriesRows[0].title)
        m.onKey(Nav.UP)
        m.onKey(Nav.RIGHT)
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        assertEquals("Series  ·  2025  ·  Drama", m.panel!!.meta)
        // a series of its own: its episodes, in order
        m.onKey(Nav.OK)
        assertEquals(LiveModel.Mode.EPISODES, m.mode)
        assertEquals("Moon River", m.listName)
        assertEquals("12 episodes  ·  2 seasons", m.listInfo)
        assertEquals(SeriesRowCheck("Episode 1", "S1 E1  ·  2024-01-11", "1"), m.seriesRows[0].let { SeriesRowCheck(it.title, it.line, it.number) })
        m.onKey(Nav.DOWN)
        assertEquals("S1 E2  ·  Episode 2", m.panel!!.meta)
        m.onKey(Nav.OK)
        assertEquals(listOf("Moon River S1 E2"), episodesPlayed)
        // Back: the series again, on the one opened; Back again: the channels on the category open before
        m.onKey(Nav.BACK)
        assertEquals(LiveModel.Mode.SHOWS, m.mode)
        assertEquals("Moon River", m.seriesRows[m.chanAt].title)
        // a series TMDb knows opens its own title page
        m.onKey(Nav.UP)
        m.onKey(Nav.OK)
        assertEquals(listOf("Known Show"), opened)
        m.onKey(Nav.BACK)
        assertEquals(LiveModel.Mode.LIVE, m.mode)
        assertEquals("Live TV", m.heading)
        // (passing the rail's views opened them: No guide's All Channels was open when Series opened)
        assertEquals("All Channels", m.listName)
        assertEquals(LiveModel.UNGUIDED, m.scope)
        assertEquals(LiveModel.Area.CHANNELS, m.area)
        // a channel tab of the rail brings the channels back too
        m.onKey(Nav.LEFT)
        m.onKey(Nav.LEFT)
        repeat(5) { m.onKey(Nav.DOWN) }
        assertEquals(LiveModel.Mode.SHOWS, m.mode)
        m.onKey(Nav.UP)
        assertEquals(LiveModel.Mode.LIVE, m.mode)
        assertEquals(LiveModel.RailButton.RECENT, m.rail[m.railAt])
    }

    private data class SeriesRowCheck(val title: String, val line: String, val number: String)

    @Test
    fun noChannelsPointsToAddSources() {
        val m = model(emptyList())
        assertEquals(LiveModel.NO_CHANNELS, m.empty)
        assertEquals(LiveModel.Area.RAIL, m.area)
        assertEquals(LiveModel.RailButton.ADD, m.rail[m.railAt])
    }
}
