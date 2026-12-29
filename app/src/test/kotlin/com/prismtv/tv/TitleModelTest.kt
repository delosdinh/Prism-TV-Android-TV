package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.title.TitlePart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleModelTest {
    private class Box : Platform {
        override val play = false
        override val versionName = "0.1.0"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
    }

    private val graph = AppGraph(SettingsStore(MemoryBackend()), Box()).also { it.sampleTitles = true }
    private val model = graph.title

    private fun keys(vararg k: Nav) = k.forEach { graph.onKey(it) }

    @Test
    fun aShowsPageHasItsSeasonsEpisodesFactsCastAndMore() {
        graph.openTitle(SampleFeed.title(1))
        assertEquals(Screen.TITLE, graph.screen)
        runBlocking { model.load() }
        assertEquals(Kind.TV, model.title?.kind)
        assertEquals(listOf(TitlePart.BUTTONS, TitlePart.SEASONS, TitlePart.EPISODES, TitlePart.FACTS, TitlePart.CAST, TitlePart.MORE), model.parts)
        assertEquals(8, model.episodes.size)
        assertEquals("Play S1 E1", model.playLabel)
        // OK on a season: the side bar of every season; Down and OK show the next season's episodes
        keys(Nav.DOWN, Nav.OK)
        assertTrue(model.bar.open)
        keys(Nav.DOWN, Nav.OK)
        assertFalse(model.bar.open)
        assertEquals(2, model.wantedSeason)
        assertEquals(TitlePart.EPISODES, model.part)
        keys(Nav.UP, Nav.LEFT, Nav.RIGHT)
        assertEquals(2, model.wantedSeason)
        runBlocking { model.loadSeason(2) }
        assertEquals(2, model.episodes.first().season)
        keys(Nav.DOWN, Nav.DOWN, Nav.DOWN, Nav.DOWN)
        assertEquals(TitlePart.MORE, model.part)
        val next = model.title!!.recommendations[0]
        keys(Nav.OK)
        assertEquals(next.title, model.title?.title)
        // Back: the buttons, then the title before, then Home
        keys(Nav.BACK)
        assertEquals(SampleFeed.title(1).title, model.title?.title)
        keys(Nav.BACK)
        assertNull(model.title)
        assertEquals(Screen.HOME, graph.screen)
    }

    @Test
    fun trailersAndExtrasComeUnderTheFacts() {
        graph.openTitle(SampleFeed.title(0))
        // not before the details are in (IMDb's id comes with them)
        runBlocking { model.loadExtras() }
        assertTrue(model.extras.isEmpty())
        runBlocking { model.load(); model.loadExtras() }
        assertEquals(listOf(TitlePart.BUTTONS, TitlePart.FACTS, TitlePart.EXTRAS, TitlePart.CAST, TitlePart.MORE), model.parts)
        assertEquals(5, model.size(TitlePart.EXTRAS))
        keys(Nav.DOWN, Nav.DOWN, Nav.RIGHT)
        assertEquals(TitlePart.EXTRAS, model.part)
        assertEquals(1, model.at(TitlePart.EXTRAS))
        // the row goes round, four to a screen
        keys(Nav.LEFT, Nav.LEFT)
        assertEquals(4, model.at(TitlePart.EXTRAS))
        assertEquals(1, model.first(TitlePart.EXTRAS))
        // a person's page and back: the row is still there; the next title starts without it
        val kept = model.keep()
        graph.openTitle(SampleFeed.title(2))
        assertTrue(model.extras.isEmpty())
        model.restore(kept)
        assertEquals(5, model.extras.size)
    }

    @Test
    fun aFilmHasNoSeasonsAndPlayOpensItsSourceList() {
        graph.openTitle(SampleFeed.title(0))
        runBlocking { model.load() }
        assertTrue(TitlePart.SEASONS !in model.parts)
        keys(Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals(SampleFeed.title(0).title, graph.sources.item?.heading)
        keys(Nav.BACK)
        assertEquals(Screen.TITLE, graph.screen)
    }

    @Test
    fun theCastOpensAPersonsPageAndBackWalksBackAlongTheTrail() {
        graph.openTitle(SampleFeed.title(0))
        runBlocking { model.load() }
        assertEquals(listOf(TitlePart.BUTTONS, TitlePart.FACTS, TitlePart.CAST, TitlePart.MORE), model.parts)
        keys(Nav.DOWN, Nav.DOWN, Nav.RIGHT, Nav.RIGHT)
        val person = model.title!!.castAndCrew[2]
        keys(Nav.OK)
        assertEquals(Screen.FOLDER, graph.screen)
        val page = graph.folder
        assertEquals(person.name, page.tile?.title)
        runBlocking { page.fill() }
        assertEquals(listOf("Movies", "TV Shows"), page.tabs.map { it.name })
        assertEquals("Acting  ·  Born 1984", page.line)
        // one of their films, then Back to their page as it was, then Back to the first film at its cast
        keys(Nav.DOWN, Nav.RIGHT, Nav.OK)
        assertEquals(Screen.TITLE, graph.screen)
        val film = page.shown[1].title
        assertEquals(film, model.title?.title)
        keys(Nav.BACK)
        assertEquals(Screen.FOLDER, graph.screen)
        assertEquals(1, page.at)
        assertEquals(person.name, page.tile?.title)
        keys(Nav.BACK, Nav.BACK)
        assertEquals(Screen.TITLE, graph.screen)
        assertEquals(SampleFeed.title(0).title, model.title?.title)
        assertEquals(TitlePart.CAST, model.part)
        assertEquals(2, model.at(TitlePart.CAST))
        assertTrue(model.full)
        keys(Nav.BACK, Nav.BACK)
        assertEquals(Screen.HOME, graph.screen)
    }

    @Test
    fun aCardInHomesRowsOpensAsTheCardStageWithItsNeighbours() {
        runBlocking { graph.home.load(graph.home.shownHub) }
        keys(Nav.DOWN, Nav.DOWN, Nav.RIGHT)
        val row = graph.home.rows[graph.home.rowAt].titles
        assertEquals(1, graph.home.cardAt(graph.home.rowAt))
        keys(Nav.OK)
        assertEquals(Screen.TITLE, graph.screen)
        assertTrue(model.staged && model.canStage)
        assertFalse(model.textIn)
        assertEquals(row[0].showTitle.ifEmpty { row[0].title }, model.sides.first?.title)
        // Right: the row moves under it and the next title slides in
        keys(Nav.RIGHT)
        assertEquals(2, graph.home.cardAt(graph.home.rowAt))
        assertEquals(1, model.slideFrom)
        assertTrue(model.staged)
        // OK before the words: the full page; Up at its top: the card again; Down: the full page
        runBlocking { model.load() }
        keys(Nav.OK)
        assertFalse(model.staged)
        keys(Nav.UP)
        assertTrue(model.staged)
        keys(Nav.DOWN, Nav.DOWN)
        assertFalse(model.staged)
        assertTrue(model.part != TitlePart.BUTTONS)
        // Back: the top of the page, then the card, then back into its row
        keys(Nav.BACK)
        assertEquals(TitlePart.BUTTONS, model.part)
        keys(Nav.BACK)
        assertTrue(model.staged)
        val onStage = model.title
        val shrinks = model.shrinkTick
        keys(Nav.BACK)
        assertEquals(Screen.HOME, graph.screen)
        // its picture goes back into its card
        assertEquals(onStage, model.shrinkFrom)
        assertEquals(shrinks + 1, model.shrinkTick)
        // the Spotlight opens the whole page at once
        keys(Nav.UP, Nav.UP)
        graph.openTitle(graph.home.spotTitle!!)
        assertFalse(model.staged || model.canStage)
    }

    @Test
    fun aConfirmedSearchsResultOpensAsTheCardStageAsACollectionsDoes() {
        // the Kodi skin's 0.99.139: the confirmed search's results page is a browse page, its cards a carousel
        graph.store["kb_layout"] = "qwerty"     // Keyboard in Search: Android's (the bottom keys here)
        graph.openSearch()
        val search = graph.search
        search.keys.type("or")
        runBlocking { search.search("or") }
        while (search.keys.row < 4) keys(Nav.DOWN)
        while (search.keys.focused.label != "Done") keys(Nav.RIGHT)
        keys(Nav.OK)
        assertEquals(Screen.FOLDER, graph.screen)
        assertTrue(graph.folder.results)
        runBlocking { graph.folder.fill() }
        val shown = graph.folder.shown
        assertTrue(shown.size >= 2)
        keys(Nav.OK)
        assertEquals(Screen.TITLE, graph.screen)
        assertTrue(model.staged && model.canStage)
        assertEquals(shown[1].title, model.sides.second?.title)
        keys(Nav.RIGHT)
        assertEquals(1, graph.folder.at)
        assertEquals(shown[1].title, model.title?.title)
        keys(Nav.BACK)
        assertEquals(Screen.FOLDER, graph.screen)
        assertEquals(1, graph.folder.at)
    }

    @Test
    fun aCutSynopsisAboveTheButtonsOpensInFullOverThePage() {
        graph.openTitle(SampleFeed.title(1))
        runBlocking { model.load() }
        model.cut(true)
        keys(Nav.UP)                            // the synopsis above the buttons
        assertTrue(model.plotFocused)
        keys(Nav.OK)                            // all of it over the page; OK closes it
        assertEquals(model.title?.title, graph.fullText?.title)
        keys(Nav.OK)
        assertNull(graph.fullText)
        assertTrue(model.plotFocused)
        keys(Nav.DOWN)
        assertFalse(model.plotFocused)
        assertEquals(TitlePart.BUTTONS, model.part)
        model.cut(false)                        // not cut: Up stays on the buttons
        keys(Nav.UP)
        assertFalse(model.plotFocused)
        assertEquals(Screen.TITLE, graph.screen)
    }
}
