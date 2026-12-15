package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.SeasonInfo
import com.prismtv.core.browse.Title
import com.prismtv.core.sync.EpisodeMarks
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.title.SeasonsBar
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The seasons side bar's words and pictures (the add-on's 0.99.118: condensed season pills, episode pictures). */
class SeasonsBarTest {
    private val show = SampleFeed.title(1, Kind.TV).copy(
        landscape = "https://image.tmdb.org/t/p/w780/show.jpg",
        seasonList = listOf(
            SeasonInfo(0, "Specials", 3, "", ""),
            SeasonInfo(1, "Season 1", 1, "", ""),
            SeasonInfo(4, "Book 4: Balance", 12, "", ""),
        ),
    )

    private fun episode(n: Int, title: String = "Episode title $n", still: String = "") = Title(
        Kind.EPISODE, title = title, season = 4, episode = n, airDate = "1984-09-30", runtime = 42, still = still,
    )

    private val episodes = listOf(
        episode(1, still = "https://image.tmdb.org/t/p/original/one.jpg"),
        episode(2),
        episode(3),
    )

    private fun bar(spoilers: String = "show", marks: EpisodeMarks = EpisodeMarks()) = SeasonsBar(FocusMotion()) { SampleFeed }.also {
        it.openFor(show, 4, marks = marks, spoilers = spoilers, upNext = 4 to 3, known = 4 to episodes) { _, _ -> }
    }

    @Test
    fun aSeasonsPillHasItsOwnNameAndCountOneUnderAnother() {
        val b = bar()
        assertEquals("Season 4", b.seasonName(show.seasonList[2]))
        assertEquals("Book 4: Balance", b.seasonOwn(show.seasonList[2]))
        assertEquals("12 episodes", b.seasonCount(show.seasonList[2]))
        assertEquals("1 episode", b.seasonCount(show.seasonList[1]))
        // a plain "Season 1" and the Specials have no name of their own
        assertEquals("", b.seasonOwn(show.seasonList[1]))
        assertEquals("Specials", b.seasonName(show.seasonList[0]))
        assertEquals("", b.seasonOwn(show.seasonList[0]))
        // one season with a name makes every pill three lines high
        assertTrue(b.names)
    }

    @Test
    fun pillsAreTwoLinesWhenNoSeasonHasANameOfItsOwn() {
        val plain = show.copy(seasonList = listOf(SeasonInfo(1, "Season 1", 8, "", ""), SeasonInfo(0, "Specials", 2, "", "")))
        val b = SeasonsBar(FocusMotion()) { SampleFeed }
        b.openFor(plain, 1) { _, _ -> }
        assertFalse(b.names)
    }

    @Test
    fun anEpisodeShowsItsNumberAndDayOverItsTitle() = runTest {
        val b = bar(marks = EpisodeMarks(watched = setOf(4 to 1), part = mapOf((4 to 2) to 40)))
        b.load(4)
        val (one, two, three) = b.episodes
        assertEquals("Episode title 1", b.episodeName(one))
        assertEquals("Episode 1  ·  30 Sep 1984", b.episodeTop(one))
        assertEquals("42m", b.episodeLine(one))
        // part-watched: what is left of it, and the cards' bar on its picture
        assertEquals(40, b.progress(two))
        assertNull(b.progress(one))
        assertTrue(b.episodeLine(two).contains("left"))
        // the episode Play starts says so first
        assertTrue(b.episodeLine(three).startsWith("Up next  ·  "))
        // its picture: TMDb's still at the row's size, else the show's wide picture
        assertEquals("https://image.tmdb.org/t/p/w300/one.jpg", b.picture(one))
        assertEquals("https://image.tmdb.org/t/p/w300/show.jpg", b.picture(three))
    }

    @Test
    fun spoilersBlurOrHideOnlyWhatIsNeitherWatchedNorBegun() = runTest {
        val marks = EpisodeMarks(watched = setOf(4 to 1), part = mapOf((4 to 2) to 40))
        val blur = bar("blur", marks).also { it.load(4) }
        val (one, two, three) = blur.episodes
        assertFalse(blur.blurred(one))
        assertFalse(blur.blurred(two))
        assertTrue(blur.blurred(three))
        assertEquals("https://image.tmdb.org/t/p/w92/show.jpg", blur.picture(three))
        assertEquals("Episode title 3", blur.episodeName(three))

        val hide = bar("hide", marks).also { it.load(4) }
        assertEquals("Episode 3", hide.episodeName(three))
        assertEquals("30 Sep 1984", hide.episodeTop(three))
        assertEquals("Episode title 2", hide.episodeName(two))
        assertTrue(hide.blurred(three))
    }

    @Test
    fun specialsAreNumberedAsSpecials() = runTest {
        val b = SeasonsBar(FocusMotion()) { SampleFeed }
        val special = Title(Kind.EPISODE, title = "", season = 0, episode = 2)
        b.openFor(show, 0, known = 0 to listOf(special)) { _, _ -> }
        b.load(0)
        assertEquals("Special 2", b.episodeName(b.episodes[0]))
        assertEquals("", b.episodeTop(b.episodes[0]))
    }
}
