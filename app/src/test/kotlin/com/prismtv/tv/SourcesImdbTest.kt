package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.sources.Sources
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SourcesModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Play pressed before a title's page had its details (seen on his boxes, 21 Dec 2026): the list said "no IMDb ID"
 * although TMDb knew it. The id is now asked first.
 */
class SourcesImdbTest {
    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }

    private val asked = mutableListOf<PlayItem>()

    private fun model(imdb: String) = SourcesModel(
        FocusMotion(),
        worker,
        links = { listOf("https://addon.example/manifest.json") },
        find = { _, p -> asked += p; listOf(Sources.Found("Add-on", emptyList(), answered = true)) },
        play = { _, _, _ -> },
        close = {},
        imdbOf = { imdb },
    )

    private val card = Title(Kind.MOVIE, tmdb = 693134, title = "Dune: Part Two")

    @Test
    fun aCardWithoutItsImdbIdHasItLookedUpAndTheAddOnsAsked() {
        val m = model("tt15239678")
        m.open(PlayItem(card))
        assertEquals(1, asked.size)
        assertEquals("tt15239678", asked.single().title.imdb)
        assertEquals("tt15239678", m.item?.title?.imdb)
        assertFalse(m.searching)
        assertEquals("No sources found for this.", m.empty)
    }

    @Test
    fun noIdFromTheDetailsEitherSaysSo() {
        val m = model("")
        m.open(PlayItem(card))
        assertEquals(0, asked.size)
        assertFalse(m.searching)
        assertEquals(SourcesModel.NO_IMDB, m.empty)
    }

    @Test
    fun aTitleWithNoTmdbIdIsNotLookedUp() {
        val m = model("tt0000001")
        m.open(PlayItem(card.copy(tmdb = 0)))
        assertEquals(0, asked.size)
        assertEquals(SourcesModel.NO_IMDB, m.empty)
    }
}
