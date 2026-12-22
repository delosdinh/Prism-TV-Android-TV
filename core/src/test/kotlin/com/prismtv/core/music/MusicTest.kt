package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Collections

/** A made-up web: answers by the start of the address; every address asked is noted. */
private class FakeWeb(private val answers: Map<String, String>) : Http {
    val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    override fun get(url: String, headers: Map<String, String>): HttpAnswer {
        asked += url
        val hit = answers.entries.filter { url.startsWith(it.key) }.maxByOrNull { it.key.length } ?: return HttpAnswer(404, "")
        return HttpAnswer(200, hit.value)
    }
}

class MusicTest {
    @Test
    fun `titles lose an add-on's marks and the explicit note`() {
        assertEquals("Birds of a Feather" to true, MusicWords.clean("◗◖ Birds of a Feather [Explicit]"))
        assertEquals("Song", MusicWords.plainTitle("Song (explicit) "))
        assertEquals("3:05", MusicWords.length(185))
        assertEquals("1:02:03", MusicWords.length(3723))
        assertEquals("", MusicWords.length(0))
    }

    @Test
    fun `quality labels as Apple Music words`() {
        assertEquals(listOf("Dolby Atmos"), MusicWords.qualityOf("eac3"))
        assertEquals(listOf("Lossless"), MusicWords.qualityOf("flac", 16, 44100))
        assertEquals(listOf("Hi-Res Lossless"), MusicWords.qualityOf("FLAC", 24, 96000))
        assertEquals(emptyList<String>(), MusicWords.qualityOf("mp3"))
        val a = MusicItem("x", MusicKind.TRACK, "1", quality = listOf("Lossless"))
        val b = MusicItem("x", MusicKind.TRACK, "2", quality = listOf("Hi-Res Lossless", "Dolby Atmos"))
        assertEquals(listOf("Dolby Atmos", "Hi-Res Lossless"), MusicWords.albumQuality(listOf(a, b)))
        assertEquals(listOf("Dolby Atmos"), MusicWords.albumQuality(listOf(b, a.copy(quality = emptyList()))))
    }

    @Test
    fun `the same song from two add-ons shows once and keeps the other's id`() {
        val one = MusicItem("eclipse", MusicKind.TRACK, "k1|a", title = "Song", artist = "Artist", duration = 200)
        val two = MusicItem("eclipse", MusicKind.TRACK, "k2|b", title = "Song", artist = "Artist", duration = 201, isrc = "US123")
        val merged = MusicWords.mergeFound(listOf(Found(tracks = listOf(one)), Found(tracks = listOf(two))))
        assertEquals(1, merged.tracks.size)
        assertEquals(listOf("k2|b"), merged.tracks[0].alts)
        assertEquals("US123", merged.tracks[0].isrc)
        assertTrue(MusicWords.match(one, two.copy(title = "Song - Remastered 2011", artist = "Artist, Other")))
        assertFalse(MusicWords.match(one, two.copy(title = "Other Song")))
    }

    @Test
    fun `an item goes to JSON and back unchanged`() {
        val t = MusicItem("catalog", MusicKind.TRACK, "dz:1", title = "T", artist = "A", duration = 3, quality = listOf("Lossless"), alts = listOf("k|1"), explicit = true)
        assertEquals(t, MusicItem.of(t.toJson()))
    }

    @Test
    fun `an Eclipse add-on reads its catalogues, albums and streams`() {
        val base = "https://addon.example/tok123"
        val web = FakeWeb(
            mapOf(
                "$base/manifest.json" to """{"name":"Nebula","resources":["search","stream","resolve"],"catalogs":[{"id":"top","name":"Top"}]}""",
                "$base/catalog/top" to """{"items":[{"type":"album","id":"al1","title":"Album ◗","artist":"A","artworkURL":"https://p/1.jpg"}]}""",
                "$base/album/al1" to """{"id":"al1","title":"Album","artworkURL":"https://p/1.jpg","tracks":[{"id":"t1","title":"One","artist":"A","durationMs":200000,"format":"flac"}]}""",
                "$base/stream/t1" to """{"url":"https://cdn/t1.flac","codec":"flac","bitDepth":24,"sampleRate":96000}""",
            ),
        )
        val a = EclipseAddon("$base/manifest.json?lang=en", web)
        val rows = a.rows()
        assertEquals("Top", rows[0].title)
        val album = rows[0].items[0]
        assertEquals("Album", album.title)
        assertEquals("${a.key}|al1", album.id)
        val tracks = a.tracksOf(album)
        assertEquals(200, tracks[0].duration)
        assertEquals("https://p/1.jpg", tracks[0].art)
        val s = EclipseMusic(listOf(a)).stream(tracks[0])
        assertEquals("https://cdn/t1.flac", s.url)
        assertEquals(listOf("Hi-Res Lossless"), s.quality)
        assertEquals("Nebula", s.via)
        assertTrue(web.asked.all { it.contains("lang=en") })
    }

    @Test
    fun `a song another add-on found plays from the next one by its resolve`() {
        val one = "https://one.example"
        val two = "https://two.example"
        val web = FakeWeb(
            mapOf(
                "$one/manifest.json" to """{"name":"One","resources":["stream"]}""",
                "$two/manifest.json" to """{"name":"Two","resources":["resolve","stream"]}""",
                "$two/resolve" to """{"item":{"id":"x9"}}""",
                "$two/stream/x9" to """{"url":"https://cdn/x9"}""",
            ),
        )
        val e = EclipseMusic(listOf(EclipseAddon(one, web), EclipseAddon(two, web)))
        val song = MusicItem("eclipse", MusicKind.TRACK, "${e.order(MusicItem("eclipse", MusicKind.TRACK, ""))[0].key}|gone", title = "S", artist = "A")
        assertEquals("https://cdn/x9", e.stream(song).url)
    }

    @Test
    fun `an empty Listen Now says in the log which host failed and how`() {
        val dead = object : Http {
            override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "", "UnknownHostException")
        }
        val lines = Collections.synchronizedList(ArrayList<String>())
        val links = MusicHub.eclipseLinks("https://e.example/manifest.json")
        val c = CatalogMusic(dead, MemoryCache(), { EclipseMusic(links.map { EclipseAddon(it, dead) }) }, { "AU" }, pause = {}, log = { lines += it })
        assertTrue(c.rows().isEmpty())
        assertTrue(lines.toString(), lines.contains("Music catalogue: api.deezer.com answered nothing (UnknownHostException)"))
        assertTrue(lines.toString(), lines.contains("Music catalogue: rss.marketingtools.apple.com answered nothing (UnknownHostException)"))
        // never the link itself (its query)
        assertFalse(lines.any { "?" in it || "/chart" in it })
    }

    @Test
    fun `the catalogue's charts and Deezer rows`() {
        val web = FakeWeb(
            mapOf(
                "https://rss.marketingtools.apple.com/api/v2/au/music/most-played/50/songs.json" to """{"feed":{"results":[{"id":"1","name":"Hit","artistName":"Star","artworkUrl100":"https://a/100x100bb.jpg"}]}}""",
                "https://api.deezer.com/chart/0" to """{"tracks":{"data":[{"id":5,"title":"Trend","artist":{"id":9,"name":"B"},"album":{"id":3,"title":"Al","cover_xl":"https://c"},"duration":180}]}}""",
            ),
        )
        val links = MusicHub.eclipseLinks("https://e.example/manifest.json")
        val c = CatalogMusic(web, MemoryCache(), { EclipseMusic(links.map { EclipseAddon(it, web) }) }, { "AU" }, pause = {})
        val rows = c.rows()
        assertEquals("Top Songs in Australia", rows[0].title)
        assertEquals("https://a/1000x1000bb.jpg", rows[0].items[0].art)
        val trending = rows.first { it.title == "Trending Songs" }.items[0]
        assertEquals("dz:5", trending.id)
        assertEquals("dz:9", trending.artistId)
        assertEquals(180, trending.duration)
    }

    @Test
    fun `the library likes, remembers what played and keeps playlists`() {
        var text = ""
        var now = 1_700_000_000_000L
        val lib = MusicLibrary({ text }, { text = it }, { now })
        val song = MusicItem("plex", MusicKind.TRACK, "1", title = "S", art = "https://p")
        assertTrue(lib.toggle(song))
        assertTrue(lib.has(song))
        assertEquals("Liked Songs", lib.shelf("playlists")[0].title)
        assertFalse(lib.toggle(song))
        lib.played(song)
        now += 2 * 86_400_000L
        lib.played(song.copy(id = "2"))
        val rows = lib.historyRows(ZoneOffset.UTC)
        assertEquals(listOf("Today", "This Week"), rows.map { it.title })
        val id = lib.newPlaylist("Road")!!
        assertEquals(2, lib.addToPlaylist(id, listOf(song, song.copy(id = "2"), song)))
        assertEquals("https://p", lib.shelf("playlists")[0].art)
        assertEquals(2, lib.clearHistory())
        assertTrue(lib.recentRow().isEmpty())
    }

    @Test
    fun `synced lyrics with Apple's pauses`() {
        val lines = Lrc.parse("[ar:Someone]\n[offset:500]\n[00:10.50]First\n[00:30.00]Second\n[00:31.00][00:40.00]Again")
        assertEquals(listOf(10.0, 29.5, 30.5, 39.5), lines.map { it.at })
        val paused = Lrc.withPauses(lines)
        assertEquals("", paused[0].words)
        assertEquals(16.0, paused[2].at, 0.001)
        assertEquals(1, Lrc.lineAt(paused, 10.0))
        assertEquals(-1, Lrc.lineAt(Lrc.parse("[00:05.00]x"), 1.0))
    }

    @Test
    fun `lyrics come from LRCLIB's copy timed for the length that plays`() {
        val copies = """[
            {"trackName":"Song","artistName":"Star","duration":215.0,"syncedLyrics":"[00:12.00]Radio edit","plainLyrics":"Radio edit"},
            {"trackName":"Song","artistName":"Star","duration":241.0,"syncedLyrics":"[00:30.00]Album","plainLyrics":"Album"},
            {"trackName":"Song (Live)","artistName":"Star","duration":300.0,"syncedLyrics":"[00:50.00]Live","plainLyrics":"Live"}
        ]"""
        val web = FakeWeb(mapOf("https://lrclib.net/api/search" to copies))
        val lyrics = Lyrics(web, MemoryCache(), "1")
        val song = MusicItem("catalog", MusicKind.TRACK, "dz:1", title = "Song", artist = "Star", duration = 215)
        assertEquals("Radio edit", lyrics.get(song, web = true).lines.first { it.words.isNotEmpty() }.words)
        // the stream that plays is the album's: its own copy, kept apart from the listed length's
        assertEquals("Album", lyrics.get(song, web = true, seconds = 240).lines.first { it.words.isNotEmpty() }.words)
        // no timed copy near the length: the words only, never lines that would run wrong
        val far = lyrics.get(song.copy(id = "dz:2"), web = true, seconds = 400)
        assertTrue(far.lines.isEmpty())
        assertTrue(far.plain.isNotEmpty())
    }

    @Test
    fun `Listen Now shows a kept copy and asks the source again behind it`() {
        var now = 0L
        var asked = 0
        val src = object : MusicSource {
            override val kind = "plex"
            override fun ready() = true
            override fun rows(): List<MusicRow> { asked++; return listOf(MusicRow("R$asked", listOf(MusicItem("plex", MusicKind.ALBUM, "$asked")))) }
        }
        val later = ArrayList<() -> Unit>()
        val off = mapOf("music_catalog" to "false", "music_jellyfin" to "false", "music_emby" to "false", "music_eclipse" to "false")
        val hub = MusicHub(FakeWeb(emptyMap()), MemoryCache(), { off[it].orEmpty() }, { null }, MusicLibrary({ "" }, {}), { now }, { later += it }, mapOf("plex" to src))
        assertEquals(listOf("R1"), hub.homeRows().map { it.title })
        now += 10 * 60_000L
        assertEquals(listOf("R1"), hub.homeRows().map { it.title })
        assertEquals(1, asked)
        now += 40 * 60_000L
        assertEquals(listOf("R1"), hub.homeRows().map { it.title })
        assertEquals(1, later.size)
        later.removeAt(0)()
        assertEquals(listOf("R2"), hub.homeRows().map { it.title })
        assertEquals(listOf("https://a.example/manifest.json", "https://b.example"),
            MusicHub.eclipseLinks("https://a.example/manifest.json, https://b.example\nhttps://a.example/manifest.json"))
    }

    @Test
    fun `with no add-on links the charts still show while YouTube can play their songs`() {
        // the AM9 Pro, 22 Dec 2026: Plex only, no Eclipse links: Listen Now was empty although YouTube was on
        val plexOnly = mapOf("music_jellyfin" to "false", "music_emby" to "false")
        fun kinds(settings: Map<String, String>) =
            MusicHub(FakeWeb(emptyMap()), MemoryCache(), { settings[it].orEmpty() }, { null }, MusicLibrary({ "" }, {})).sources().map { it.kind }
        assertEquals(listOf("catalog"), kinds(plexOnly))
        assertEquals(emptyList<String>(), kinds(plexOnly + ("music_youtube" to "false")))
        assertEquals(listOf("catalog", "eclipse"), kinds(plexOnly + ("music_youtube" to "false") + (MusicHub.ECLIPSE_LINKS to "https://e.example/manifest.json")))
    }
}
