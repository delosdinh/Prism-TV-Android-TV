package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Awards on cards from OMDb (the add-on's omdb.py and catalogs.add_awards). */
class OmdbTest {
    private val film = Title(kind = Kind.MOVIE, tmdb = 1, imdb = "tt0111161", title = "The Shawshank Redemption")
    private val show = Title(kind = Kind.TV, tmdb = 2, title = "Severance", year = 2022)
    private val tagged = Title(kind = Kind.MOVIE, tmdb = 3, imdb = "tt3", title = "New", tag = "New Release")

    @Test
    fun `the award tag reads the biggest award won, else nominated for`() {
        assertEquals("Oscar Winner", Omdb.awardTag("Won 3 Oscars. Another 26 wins & 39 nominations."))
        assertEquals("Emmy Winner", Omdb.awardTag("Won 8 Primetime Emmys. 31 wins & 120 nominations total"))
        assertEquals("Oscar Nominee", Omdb.awardTag("Nominated for 7 Oscars. 21 wins & 43 nominations total"))
        assertEquals("BAFTA Winner", Omdb.awardTag("Won 1 BAFTA Award. 5 wins & 10 nominations total"))
        assertEquals("Golden Globe Nominee", Omdb.awardTag("Nominated for 1 Golden Globe. 2 wins total"))
        assertEquals("", Omdb.awardTag("4 wins & 12 nominations"))
        assertEquals("", Omdb.awardTag("N/A"))
    }

    @Test
    fun `cards only read what is kept, the rest is asked in the background and shows next time`() {
        val asked = ArrayList<String>()
        val web = FakeWeb { url ->
            asked += url
            when {
                "i=tt0111161" in url -> HttpAnswer(200, """{"Response":"True","Awards":"Nominated for 7 Oscars. 21 wins & 43 nominations total"}""")
                "t=Severance" in url -> HttpAnswer(200, """{"Response":"True","Awards":"Won 8 Primetime Emmys. 31 wins total"}""")
                else -> HttpAnswer(200, """{"Response":"False","Error":"Movie not found!"}""")
            }
        }
        val o = Omdb(web, MemoryCache(), { "k" }, run = { it() }, pause = {}, today = { LocalDate.of(2026, 12, 20) })
        val first = o.addAwards(listOf(film, show, tagged))
        // nothing shown the first time (never waited for), a title with a tag of its own never asked
        assertEquals(listOf("", "", "New Release"), first.map { it.tag })
        assertEquals(2, asked.size)
        assertTrue(asked.any { "type=series" in it && "y=2022" in it })
        val second = o.addAwards(listOf(film, show, tagged))
        assertEquals(listOf("Oscar Nominee", "Emmy Winner", "New Release"), second.map { it.tag })
        assertEquals(2, asked.size)
        assertEquals("", o.cached(tagged.copy(imdb = "tt9", tag = "")).orEmpty())
    }

    @Test
    fun `no key asks nothing, a refusal stops the asking for an hour`() {
        val asked = ArrayList<String>()
        val web = FakeWeb { url -> asked += url; HttpAnswer(401, """{"Response":"False","Error":"Invalid API key!"}""") }
        var key = ""
        var now = 1_000_000L
        val o = Omdb(web, MemoryCache(), { key }, clock = { now }, run = { it() }, pause = {})
        assertEquals(listOf(film), o.addAwards(listOf(film)))
        assertTrue(asked.isEmpty())
        key = "wrong"
        o.addAwards(listOf(film, show))
        assertTrue(asked.isNotEmpty())
        val before = asked.size
        assertNull(o.cached(film))
        o.addAwards(listOf(film, show))
        assertEquals(before, asked.size)
        now += Omdb.PAUSE_MS + 1
        o.addAwards(listOf(film))
        assertTrue(asked.size > before)
    }
}
