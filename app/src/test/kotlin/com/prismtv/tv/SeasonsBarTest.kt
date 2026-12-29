package com.prismtv.tv

import com.prismtv.core.browse.Credit
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.SeasonInfo
import com.prismtv.core.browse.Title
import com.prismtv.core.play.ChapterRow
import com.prismtv.core.sync.EpisodeMarks
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.title.BarTab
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

    private fun person(n: Int, role: String = "Role $n") = Credit(n, "Person $n", role, "")
    private val row = ChapterRow(start = 0, progress = null, playing = true, label = "One", label2 = "Chapter 1", info = "")

    /** His 29 Dec 2026 ask: "Continue Watching and Cast in the player's side panel". */
    @Test
    fun anEpisodeHasFourPillsAndEachShowsItsList() = runTest {
        val b = SeasonsBar(FocusMotion()) { SampleFeed }
        val people = mutableListOf<Credit>()
        val titles = mutableListOf<Title>()
        fun open() = b.openFor(
            show, 4, playing = 4 to 1, known = 4 to episodes, chapters = listOf(row), more = true,
            pickPerson = { people += it }, pickGoing = { titles += it },
        ) { _, _ -> }
        open()
        assertEquals(listOf(BarTab.EPISODES, BarTab.CHAPTERS, BarTab.CAST, BarTab.CONTINUE), b.tabList)
        // on the episode that plays; Up from the first is the pills
        assertTrue(b.onEpisodes)
        b.onKey(Nav.UP)
        assertTrue(b.onTabs)
        repeat(2) { b.onKey(Nav.RIGHT) }
        assertEquals(BarTab.CAST, b.tab)
        // still being fetched: nothing to go down into
        assertEquals("Loading…", b.castNote)
        b.onKey(Nav.DOWN)
        assertTrue(b.onTabs)
        b.givePeople(show, listOf(person(1), person(2, ""), person(3)), guests = setOf(3))
        assertEquals("S4 E1  ·  3 PEOPLE  ·  1 GUEST STAR", b.castTitle)
        assertEquals(listOf("Role 1", "", "Role 3  ·  Guest star"), (0..2).map { b.personLine(it) })
        b.onKey(Nav.DOWN)
        assertFalse(b.onTabs)
        b.onKey(Nav.DOWN)
        b.onKey(Nav.OK)
        assertEquals(listOf(2), people.map { it.id })
        assertFalse(b.open)

        open()
        // a new look: the lists are asked for again
        assertNull(b.people)
        val film = SampleFeed.title(5, Kind.MOVIE).copy(progress = 40, runtime = 100, year = 2021)
        val other = episode(5, "The Long Way").copy(showTitle = "Another Show", progress = 50, runtime = 40)
        b.giveGoing(show, listOf(film, other))
        b.onKey(Nav.UP)
        repeat(4) { b.onKey(Nav.RIGHT) }
        assertEquals(BarTab.CONTINUE, b.tab)
        assertEquals("2 TITLES", b.goingTitle)
        assertEquals("2021", b.goingTop(film))
        assertEquals("S4 E5  ·  The Long Way", b.goingTop(other))
        assertEquals("Another Show", b.goingName(other))
        assertTrue(b.goingLine(film).contains("left"))
        b.onKey(Nav.DOWN)
        b.onKey(Nav.DOWN)
        b.onKey(Nav.OK)
        assertEquals(listOf(other), titles)
    }

    @Test
    fun aFilmWithoutChaptersOpensOnItsCast() = runTest {
        val b = SeasonsBar(FocusMotion()) { SampleFeed }
        val film = SampleFeed.title(5, Kind.MOVIE)
        b.openFilm(film, "2021", emptyList(), "", more = true) {}
        assertEquals(listOf(BarTab.CAST, BarTab.CONTINUE), b.tabList)
        assertEquals(BarTab.CAST, b.tab)
        // no list for another title is taken
        b.givePeople(show, listOf(person(9)))
        assertNull(b.people)
        b.givePeople(film, listOf(person(1), person(2)))
        assertFalse(b.onTabs)
        assertEquals("2 PEOPLE", b.castTitle)
        // nothing listed at all: the focus is on the pill, and the list says so
        b.openFilm(film, "2021", emptyList(), "", more = true) {}
        b.givePeople(film, emptyList())
        assertTrue(b.onTabs)
        assertEquals("No cast listed", b.castNote)
        // a video of no title of Prism TV's: its chapters alone, no pills
        b.openFilm(film, "", listOf(row), "") {}
        assertFalse(b.tabs)
        assertTrue(b.chapterMode)
    }
}
