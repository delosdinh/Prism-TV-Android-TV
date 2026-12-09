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
}
