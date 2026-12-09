package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.title.TitlePart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun aShowsPageHasItsSeasonsEpisodesCastMoreAndFacts() {
        graph.openTitle(SampleFeed.title(1))
        assertEquals(Screen.TITLE, graph.screen)
        runBlocking { model.load() }
        assertEquals(Kind.TV, model.title?.kind)
        assertEquals(listOf(TitlePart.BUTTONS, TitlePart.SEASONS, TitlePart.EPISODES, TitlePart.CAST, TitlePart.MORE, TitlePart.FACTS), model.parts)
        assertEquals(8, model.episodes.size)
        assertEquals("Play S1 E1", model.playLabel)
        keys(Nav.DOWN, Nav.RIGHT)
        assertEquals(2, model.wantedSeason)
        runBlocking { model.loadSeason(2) }
        assertEquals(2, model.episodes.first().season)
        keys(Nav.DOWN, Nav.DOWN, Nav.DOWN)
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
    fun aFilmHasNoSeasonsAndItsButtonsSayWhatComesLater() {
        graph.openTitle(SampleFeed.title(0))
        runBlocking { model.load() }
        assertTrue(TitlePart.SEASONS !in model.parts)
        keys(Nav.OK)
        assertEquals("Playing comes in a later step.", graph.notice)
    }
}
