package com.prismtv.core.profiles

import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.Found
import com.prismtv.core.browse.HubFeed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.net.MemoryCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class RestrictionsTest {
    @Test
    fun ratingsReadAsTheAddonReadsThem() {
        assertEquals(0, Restrictions.ageOf("G"))
        assertEquals(7, Restrictions.ageOf("pg"))
        assertEquals(13, Restrictions.ageOf("PG-13"))
        assertEquals(15, Restrictions.ageOf("MA15+"))
        assertEquals(14, Restrictions.ageOf("TV-14"))
        assertEquals(13, Restrictions.ageOf("M"))
        assertEquals(17, Restrictions.ageOf("TV-MA"))
        assertNull(Restrictions.ageOf(""))
        assertNull(Restrictions.ageOf("NR"))
        assertNull(Restrictions.ageOf("A"))
        val film = Title(Kind.MOVIE, 1, "A film")
        assertTrue(Restrictions.allowed(film, "PG", 7))
        assertFalse(Restrictions.allowed(film, "PG-13", 7))
        assertFalse("no rating: hidden while a limit is set", Restrictions.allowed(film, "", 14))
        assertTrue(Restrictions.allowed(film, "", null))
        assertTrue("not a film or a show", Restrictions.allowed(Title(Kind.PERSON, 2, "Someone"), "", 0))
    }

    @Test
    fun theStateIsKeptInTheAddonsShapeWithItsPinHash() {
        // the add-on's kids.json, written by Kodi: the same PIN works here
        val salt = "0123456789abcdef"
        val pinHash = MessageDigest.getInstance("SHA-256").digest("$salt:2468".toByteArray()).joinToString("") { "%02x".format(it) }
        val kodi = """{"pin": "$pinHash", "salt": "$salt", "on": true, "hide": {"search": true, "live": false, "music": true}, "max_age": 7}"""
        val l = Restrictions.read(kodi)
        assertTrue(l.active)
        assertEquals(7, l.limit)
        assertTrue(Restrictions.check(l, "2468"))
        assertFalse(Restrictions.check(l, "1357"))
        assertTrue(l.hides("search"))
        assertFalse(l.hides("live"))
        assertTrue(l.hubHidden("music"))
        assertTrue("Upcoming cannot be sifted", l.hubHidden("upcoming"))
        assertFalse(l.hubHidden("iptv"))
        assertEquals(l, Restrictions.read(Restrictions.write(l)))
        // no limit: written as null, read back as null
        val free = l.copy(maxAge = null, on = false)
        assertNull(Restrictions.read(Restrictions.write(free)).maxAge)
        assertNull(free.limit)
        assertFalse(free.hides("search"))
        assertEquals("", Restrictions.write(Limits()))
        // a new PIN: a new salt, the old PIN no longer works
        val changed = Restrictions.withPin(l, "9999")
        assertTrue(Restrictions.check(changed, "9999"))
        assertFalse(Restrictions.check(changed, "2468"))
        assertTrue(Restrictions.goodPin("0000"))
        assertFalse(Restrictions.goodPin("123"))
        assertFalse(Restrictions.goodPin("12a4"))
    }

    @Test
    fun aRestrictedProfileSeesOnlyTitlesWithinItsRating() = runBlocking {
        val kids = Title(Kind.MOVIE, 1, "Kids film", cert = "G")
        val teen = Title(Kind.MOVIE, 2, "Teen film")      // no rating on the card: looked up once
        val show = Title(Kind.EPISODE, 3, "Episode 4", showTitle = "A show", season = 1, episode = 4)
        val inner = object : Feed {
            override suspend fun hub(id: String) = HubFeed(
                listOf(kids, teen),
                listOf(
                    FilledRow(RowSpec("trending_movies", Shape.POSTER), listOf(kids, teen, show)),
                    FilledRow(RowSpec(RowSpec.ADDON, Shape.POSTER), listOf(kids)),
                    FilledRow(RowSpec("popular_tv", Shape.POSTER), listOf(teen)),
                ),
            )
            override suspend fun search(text: String) = Found(listOf(kids, teen), emptyList(), listOf(Title(Kind.PERSON, 9, "Someone")))
        }
        val asked: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())  // the lookups run side by side
        val certs = TitleCerts(MemoryCache(), { kind, id ->
            asked += "${kind.path}:$id"
            if (id == 2) "PG-13" else "TV-Y"
        }, { 1_000L })
        var limits = Limits(pin = "x", on = true, hide = mapOf("addons" to true), maxAge = 7)
        val feed = RestrictedFeed(inner, { limits }, certs)
        val hub = feed.hub("home")
        assertEquals(listOf("Kids film"), hub.spotlight.map { it.title })
        assertEquals(listOf("trending_movies"), hub.rows.map { it.spec.id })
        assertEquals(listOf("Kids film", "Episode 4"), hub.rows.first().titles.map { it.title })
        // each rating looked up once (the episode's from its show)
        feed.hub("home")
        assertEquals(listOf("movie:2", "tv:3"), asked.sorted())
        assertEquals(Found(listOf(kids), emptyList(), emptyList()), feed.search("film"))
        assertNull(feed.person(Title(Kind.PERSON, 9, "Someone")))
        // off: everything as it is
        limits = limits.copy(on = false)
        assertEquals(3, feed.hub("home").rows.size)
    }
}
