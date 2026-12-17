package com.prismtv.core.browse

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The countdown in a title's tag (the add-on's items.soon_tag, 0.99.116). */
class SoonTagTest {
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun aShowsNextEpisodeCountsDownThenShowsItsDay() {
        val show = Title(Kind.TV, 1, "Show", premiered = "2020-01-01", nextAir = "2026-12-17", tag = "Netflix Original")
        assertEquals("Airs in 3 days", Titles.shownTag(show, today))
        assertEquals("Airs tomorrow", Titles.shownTag(show.copy(nextAir = "2026-12-15"), today))
        assertEquals("Airs today", Titles.shownTag(show.copy(nextAir = "2026-12-14"), today))
        assertEquals("Airs 1/2/2027", Titles.shownTag(show.copy(nextAir = "2027-02-01"), today))
        // nothing to come: its own tag
        assertEquals("Netflix Original", Titles.shownTag(show.copy(nextAir = ""), today))
        // a finale's news stays
        assertEquals("Season Finale", Titles.shownTag(show.copy(tag = "Season Finale"), today))
    }

    @Test
    fun aFilmSaysOutAndTheColoursFollow() {
        val film = Title(Kind.MOVIE, 2, "Film", premiered = "2026-12-20", tag = "Coming Soon")
        assertEquals("Out in 6 days", Titles.shownTag(film, today))
        assertEquals(0xFF0091FF, Titles.tagPill("Out in 6 days").first)
        assertEquals("Out 1/12/2027", Titles.shownTag(film.copy(premiered = "2027-12-01"), today))
        assertEquals(0xFF8E8E93, Titles.tagPill("Out 1/12/2027").first)
        // out already: no countdown
        assertEquals("", Titles.soonTag(film.copy(premiered = "2026-12-01"), today))
    }
}
