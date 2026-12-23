package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Listen Now's own rows: your artists, For You, New from Your Artists and Artists Like Yours. */
class ForYouTest {
    private fun song(id: String, title: String, artist: String, artistId: String = "") =
        MusicItem("catalog", MusicKind.TRACK, id, title = title, artist = artist, artistId = artistId)

    private fun artist(id: String, name: String) = MusicItem("catalog", MusicKind.ARTIST, id, title = name)

    @Test
    fun yourArtistsAreThoseYouFollowThenLikeThenPlayed() {
        val d = MusicLibrary.Data(
            songs = listOf(song("dz:1", "One", "Nova, Guest", "dz:70"), song("dz:2", "Two", "Nova"), song("dz:3", "Three", "Pike")),
            artists = listOf(artist("dz:90", "Orbit")),
            recent = listOf(song("dz:4", "Four", "Quill") to 1L, song("dz:5", "Five", "Pike") to 0L),
        )
        val seeds = ForYou.seeds(d)
        // Orbit followed (5), Nova two liked songs (4), Pike one liked and one played (3), Quill played (1)
        assertEquals(listOf("Orbit", "Nova", "Pike", "Quill"), seeds.map { it.name })
        assertEquals("dz:90", seeds[0].id)
        assertEquals("dz:70", seeds[1].id)                 // the id a liked song brought
        assertEquals("", seeds[3].id)
        assertTrue(ForYou.seeds(MusicLibrary.Data()).isEmpty())
    }

    @Test
    fun forYouTakesTheRadiosInTurnsWithoutWhatYouLike() {
        val a = listOf(song("a1", "A1", "Nova"), song("a2", "A2", "Nova"), song("a3", "A3", "Nova"), song("a4", "A4", "Nova"), song("a5", "Liked", "Nova"))
        val b = listOf(song("b1", "B1", "Pike"), song("a1x", "A1 (Remastered)", "Nova"), song("b2", "B2", "Pike"))
        val mix = ForYou.mix(listOf(a, b), liked = listOf(song("x", "Liked", "Nova")))
        // in turns; "A1 (Remastered)" is A1 again; three of Nova's at most; the liked song left out
        assertEquals(listOf("a1", "b1", "a2", "a3", "b2"), mix.map { it.id })
    }

    @Test
    fun newFromYourArtistsIsTheLastFourMonthsNewestFirst() {
        fun album(id: String, title: String) = MusicItem("catalog", MusicKind.ALBUM, id, title = title, artist = "Nova")
        val today = LocalDate.of(2026, 12, 21)
        val got = ForYou.fresh(listOf(
            album("old", "Old") to "2025-01-01",
            album("s", "Glow") to "2026-10-02",
            album("a", "Glow") to "2026-11-30",
            album("n", "Nightfall") to "2026-12-01",
            album("later", "Later") to "2027-02-01",
        ), today)
        assertEquals(listOf("n", "a"), got.map { it.id })
    }

    @Test
    fun artistsLikeYoursAreThoseYoursShare() {
        val yours = listOf(ForYou.Seed("Nova"), ForYou.Seed("Pike"))
        val got = ForYou.likeYours(listOf(
            listOf(artist("1", "Echo"), artist("2", "Pike"), artist("3", "Drift")),
            listOf(artist("3", "Drift"), artist("4", "Moss")),
        ), yours)
        assertEquals(listOf("Drift", "Echo", "Moss"), got.map { it.title })
    }

    @Test
    fun listenNowShowsYourRowsFromTheCatalogue() {
        val web = object : Http {
            val answers = mapOf(
                "https://api.deezer.com/search/artist" to """{"data":[{"id":71,"name":"Pike"}]}""",
                "https://api.deezer.com/artist/70/radio" to """{"data":[{"id":11,"title":"Glass","artist":{"id":70,"name":"Nova"},"album":{"id":5,"title":"G"}},{"id":12,"title":"Tide","artist":{"id":80,"name":"Moss"},"album":{"id":6,"title":"T"}}]}""",
                "https://api.deezer.com/artist/71/radio" to """{"data":[{"id":13,"title":"Run","artist":{"id":71,"name":"Pike"},"album":{"id":7,"title":"R"}}]}""",
                "https://api.deezer.com/artist/70/related" to """{"data":[{"id":80,"name":"Moss"}]}""",
                "https://api.deezer.com/artist/71/related" to """{"data":[{"id":80,"name":"Moss"},{"id":81,"name":"Echo"}]}""",
                "https://api.deezer.com/artist/70/albums" to """{"data":[{"id":21,"title":"Nightfall","release_date":"2026-12-01","record_type":"album"},{"id":22,"title":"Best Of","release_date":"2026-12-10","record_type":"compile"}]}""",
                "https://api.deezer.com/artist/71/albums" to """{"data":[{"id":23,"title":"Old","release_date":"2019-03-01","record_type":"album"}]}""",
            )
            override fun get(url: String, headers: Map<String, String>): HttpAnswer {
                val hit = answers.entries.filter { url.startsWith(it.key) }.maxByOrNull { it.key.length } ?: return HttpAnswer(404, "")
                return HttpAnswer(200, hit.value)
            }
        }
        var lib = ""
        val library = MusicLibrary({ lib }, { lib = it })
        library.toggle(song("dz:1", "Glass", "Nova", "dz:70"))
        library.toggle(song("dz:9", "Up", "Pike"))
        val cat = CatalogMusic(web, MemoryCache(), { EclipseMusic(emptyList()) }, { "AU" }, pause = {})
        val now = java.time.ZonedDateTime.of(2026, 12, 21, 12, 0, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val off = mapOf("music_plex" to "false", "music_jellyfin" to "false", "music_emby" to "false", "music_eclipse" to "false")
        val hub = MusicHub(web, MemoryCache(), { off[it].orEmpty() }, { null }, library, { now }, { }, mapOf("catalog" to cat))
        val rows = hub.yourRows()
        assertEquals(listOf("For You", "New from Your Artists", "Artists Like Yours"), rows.map { it.title })
        // Glass is liked already, so Nova's radio gives Tide after Pike's Run
        assertEquals(listOf("Run", "Tide"), rows[0].items.map { it.title })
        assertEquals(listOf("Nightfall"), rows[1].items.map { it.title })
        assertEquals("Nova", rows[1].items[0].artist)
        assertEquals(listOf("Moss", "Echo"), rows[2].items.map { it.title })
        // no catalogue stand-in (the made-up music): nothing asked
        val none = MusicHub(web, MemoryCache(), { "" }, { null }, library, { now }, { }, mapOf("plex" to cat))
        assertTrue(none.yourRows().isEmpty())
    }
}
