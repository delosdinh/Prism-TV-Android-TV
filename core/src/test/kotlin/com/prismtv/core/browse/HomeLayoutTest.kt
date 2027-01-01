package com.prismtv.core.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edit Home's layout (the add-on's rows.py edits): kept, read back, cleaned. */
class HomeLayoutTest {
    @Test
    fun editsAreKeptAndReadBack() {
        var l = HomeLayout.read("")
        assertEquals(Rows.DEFAULTS["movies"], l["movies"])
        l = HomeLayout.move(l, "movies", 0, 1)
        l = HomeLayout.toggleHidden(l, "movies", 0)
        l = HomeLayout.setShape(l, "movies", 1, Shape.BIG)
        l = HomeLayout.setTop10(l, "movies", 2, true)
        l = HomeLayout.add(l, "movies", "trending_tv")
        l = HomeLayout.remove(l, "movies", 3)
        val back = HomeLayout.read(HomeLayout.write(l))
        assertEquals(l, back)
        val rows = back.getValue("movies")
        assertEquals("recent_movies", rows[0].id)
        assertTrue(rows[0].hidden)
        assertEquals(Shape.BIG, rows[1].shape)
        assertTrue(rows[2].top10)
        assertEquals(Shape.POSTER, rows[2].shape)
        assertEquals("trending_tv", rows.last().id)
        assertFalse("trending_tv" in HomeLayout.addable(back, "movies"))
        assertEquals(Rows.DEFAULTS["movies"], HomeLayout.reset(back, "movies")["movies"])
        // unknown rows dropped, a broken file is the defaults
        assertEquals(listOf("next_up"), HomeLayout.read("""{"tv":[{"id":"nope"},{"id":"next_up","shape":"poster"}]}""")["tv"]!!.map { it.id })
        assertEquals(Rows.DEFAULTS["tv"], HomeLayout.read("{broken")["tv"])
    }

    @Test
    fun newInstallsHaveFourPagesInTheBarAndFourInTheMenu() {
        val start = BarOrder.defaults()
        assertEquals(listOf("movies", "tv", "discover", "music", "upcoming", "servers", "iptv", "photos"), start.map { it.id })
        assertEquals("4 in the bar  ·  4 in the Prism menu  ·  0 off", BarOrder.summary(start, "Prism"))
        assertEquals(listOf("In the bar", "In the Prism menu", "Off"), BarOrder.Place.entries.map { BarOrder.heading(it, "Prism") })
    }

    @Test
    fun theBarsPagesMoveAlongTheBarIntoTheMenuTabAndToOff() {
        // Photos switched off, as new installs had it before 21 Dec 2026
        val start = BarOrder.defaults().map { if (it.id == "photos") it.copy(place = BarOrder.Place.OFF) else it }
        assertEquals(listOf("movies", "tv", "discover", "music", "upcoming", "servers", "iptv", "photos"), start.map { it.id })
        assertEquals(listOf(BarOrder.Place.BAR, BarOrder.Place.BAR, BarOrder.Place.BAR, BarOrder.Place.BAR, BarOrder.Place.MENU,
            BarOrder.Place.MENU, BarOrder.Place.MENU, BarOrder.Place.OFF), start.map { it.place })
        assertEquals("4 in the bar  ·  3 in the Prism menu  ·  1 off", BarOrder.summary(start, "Prism"))
        assertEquals("Tab 4 after Watch Now", BarOrder.where(start, 3, "Prism"))
        assertEquals("Row 1 of the Prism menu", BarOrder.where(start, 4, "Prism"))
        // Music down: over the bar's end into the menu (it stays where it is in the list), then along the menu
        val (once, at) = BarOrder.moved(start, 3, 1)
        assertEquals(3, at)
        assertEquals(BarOrder.Place.MENU, once[3].place)
        val (twice, at2) = BarOrder.moved(once, 3, 1)
        assertEquals(4, at2)
        assertEquals("music", twice[4].id)
        // the list's end: nothing; Photos up goes back into the menu
        assertEquals(start to 7, BarOrder.moved(start, 7, 1))
        assertEquals(BarOrder.Place.MENU, BarOrder.moved(start, 7, -1).first[7].place)
        // what it writes: the order, each page's switch, and its menu switch unless it is off
        val c = BarOrder.changes(twice)
        assertEquals("movies,tv,discover,upcoming,music,servers,iptv,photos", c[BarOrder.ID])
        assertEquals("true", c["more_music"])
        assertEquals("false", c["hub_photos"])
        assertEquals(null, c["more_photos"])
        // read back from the settings it wrote
        val back = BarOrder.pages(BarOrder.read(c.getValue(BarOrder.ID)), { c["hub_$it"] == "true" }, { c["more_$it"] == "true" })
        assertEquals(twice, back)
        // a page put straight into a place goes to that place's end
        assertEquals(listOf("tv", "discover", "music", "upcoming", "servers", "iptv", "movies", "photos"), BarOrder.placed(start, 0, BarOrder.Place.MENU).map { it.id })
        assertEquals("Prism", BarOrder.moreName("Nonsense"))
    }

    @Test
    fun anEditedWatchNowGainsChannelsWatchedLatelyOnce() {
        // a layout written before 1 Jan 2027 (version 2): Watch Now edited, Recently Watched · Series moved first
        val watch = listOf("recent_shows", "continue_movies", "next_up").map { RowSpec(it, Shape.LANDSCAPE) }
        val v2 = HomeLayout.write(mapOf("watch" to watch)).replace("\"_v\":${HomeLayout.VERSION}", "\"_v\":2")
        val up = HomeLayout.migrate(v2)!!
        assertEquals(listOf("recent_shows", Rows.LIVE_RECENT, "continue_movies", "next_up"), HomeLayout.read(up).getValue("watch").map { it.id })
        // written since: never changed again, so the row taken away stays away
        assertEquals(null, HomeLayout.migrate(up))
        val without = HomeLayout.remove(HomeLayout.read(up), "watch", 1)
        assertEquals(null, HomeLayout.migrate(HomeLayout.write(without)))
        // no Recently Watched · Series: at the end; already there: not twice; an unedited Watch Now follows the defaults
        val other = HomeLayout.write(mapOf("watch" to listOf(RowSpec("next_up", Shape.LANDSCAPE)))).replace("\"_v\":${HomeLayout.VERSION}", "\"_v\":2")
        assertEquals(listOf("next_up", Rows.LIVE_RECENT), HomeLayout.read(HomeLayout.migrate(other)!!).getValue("watch").map { it.id })
        val twice = HomeLayout.write(mapOf("watch" to listOf(RowSpec(Rows.LIVE_RECENT, Shape.LANDSCAPE)))).replace("\"_v\":${HomeLayout.VERSION}", "\"_v\":2")
        assertEquals(listOf(Rows.LIVE_RECENT), HomeLayout.read(HomeLayout.migrate(twice)!!).getValue("watch").map { it.id })
        val movies = HomeLayout.write(mapOf("movies" to Rows.DEFAULTS.getValue("movies"))).replace("\"_v\":${HomeLayout.VERSION}", "\"_v\":2")
        val movUp = HomeLayout.migrate(movies)!!
        assertFalse(movUp.contains("\"watch\""))
        assertTrue(Rows.LIVE_RECENT in HomeLayout.read(movUp).getValue("watch").map { it.id })
    }
}
