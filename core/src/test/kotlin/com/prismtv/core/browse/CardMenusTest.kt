package com.prismtv.core.browse

import com.prismtv.core.accounts.Keep
import com.prismtv.core.sync.HiddenRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A card's long-press menu as the add-on makes it (kodi_items.py on Home, windows.card_menu on a page). */
class CardMenusTest {
    private val film = Title(kind = Kind.MOVIE, tmdb = 603, title = "The Matrix")
    private val ep = Title(kind = Kind.EPISODE, tmdb = 1399, title = "Winter Is Coming", season = 1, episode = 1, airDate = "2011-04-17")

    @Test fun homeFilmInOrder() {
        val rows = CardMenus.home(film.copy(progress = 40), CardState(canRate = true, rating = 8, listed = true))
        assertEquals(
            listOf("Resume", "Details", "Choose a source", "Play from the beginning", "Your rating: 8 · Change…", "Mark as watched", "Remove from Watchlist"),
            rows.map { it.words },
        )
        assertTrue(rows.last().red)
        assertEquals("play_arrow", rows.first().symbol)
    }

    @Test fun homeEpisodeOfContinueWatching() {
        // watched before (a series watched again): Mark episode as watched as well as Mark as unwatched (his list of
        // 27 Dec 2026)
        val rows = CardMenus.home(ep.copy(hide = HideMark("continue", "tv:show:tmdb:1399", "2026-12-09T10:00:00Z")), CardState(watched = true, canRate = true))
        assertEquals(
            listOf("Play", "Go to show", "Choose a source", "Rate the show…", "Mark episode as watched", "Mark as unwatched", "Mark season 1 as watched", "Remove from Continue Watching"),
            rows.map { it.words },
        )
        assertEquals(MenuDo.HIDE, rows.last().does)
        assertEquals(MenuDo.EPISODE_WATCHED, rows[4].does)
        assertEquals("check_circle", rows[4].symbol)
        // not watched yet: the one mark, in its words
        val fresh = CardMenus.home(ep, CardState())
        assertEquals(listOf("Mark episode as watched"), fresh.map { it.words }.filter { it.startsWith("Mark") && "season" !in it })
    }

    @Test fun homeShowHasNoPlay() {
        val rows = CardMenus.home(Title(kind = Kind.TV, tmdb = 1, title = "Show"), CardState())
        assertEquals(listOf("Details", "Add to Watchlist"), rows.map { it.words })
        assertTrue(CardMenus.home(Title(kind = Kind.PERSON, tmdb = 2, title = "Person"), CardState()).isEmpty())
    }

    @Test fun pageEpisode() {
        val rows = CardMenus.page(ep, CardState(), synopsis = true)
        assertEquals(
            listOf("Full synopsis", "Play", "Choose a source", "Mark as watched", "Mark season 1 as watched", "Mark earlier episodes as watched"),
            rows.map { it.words },
        )
        assertEquals("history", rows.last().symbol)
    }

    @Test fun airedOnly() {
        val eps = (1..4).map { ep.copy(episode = it, airDate = if (it < 4) "2026-12-0$it" else "2026-12-20") }
        assertEquals(listOf(1, 2, 3), CardMenus.aired(eps, "2026-12-09").map { it.episode })
        assertEquals(listOf(1, 2), CardMenus.aired(eps, "2026-12-09", before = 2).map { it.episode })
    }

    @Test fun watchedRowsAreGreen() {
        // the Kodi skin's 0.99.140, his "make mark episode as watched and mark season as watching as green"
        for (w in listOf("Mark as watched", "Mark episode as watched", "Mark season 2 as watched", "Mark earlier episodes as watched")) {
            assertTrue(w, MenuWords.green(w))
            assertTrue(w, MenuRow(w, MenuDo.WATCHED).green)
        }
        for (w in listOf("Mark as unwatched", "Play", "Remove from Continue Watching")) assertFalse(w, MenuWords.green(w))
        // a song is liked; the heart
        assertEquals("favorite" to false, MenuWords.of("Like"))
        assertEquals(MenuWords.MINUS to true, MenuWords.of("Remove from Liked Songs"))
        // the menu fits its longest rows (Kodi's 552 px)
        assertEquals(276f, MenuPlace.MENU_W)
    }

    @Test fun placeUnderOverBeside() {
        // a poster in the second row: room under it
        assertEquals(MenuPlace.Mode.BELOW, MenuPlace.near(40f, 200f, 90f, 135f, 5).mode)
        // a card low on the screen: over it
        val above = MenuPlace.near(700f, 380f, 150f, 90f, 5)
        assertEquals(MenuPlace.Mode.ABOVE, above.mode)
        assertEquals(700f + 150f - MenuPlace.MENU_W, above.x)
        // a tall card with no room above or below: beside it
        assertEquals(MenuPlace.Mode.BESIDE, MenuPlace.near(40f, 60f, 200f, 420f, 9).mode)
    }

    @Test fun hiddenRowsKeepTheirMark() {
        val kept = HashMap<String, String>()
        val rows = HiddenRows(Keep({ kept[it].orEmpty() }, { id, v -> kept[id] = v }))
        rows.hide(HideMark("next_up", "tv:show:tmdb:1399", "2:3"))
        val now = rows.snapshot()
        assertTrue(HiddenRows.isHidden(now, "next_up", "tv:show:tmdb:1399", "2:3"))
        assertFalse(HiddenRows.isHidden(now, "next_up", "tv:show:tmdb:1399", "2:4"))
        assertFalse(HiddenRows.isHidden(now, "continue", "tv:show:tmdb:1399", "2:3"))
    }
}
