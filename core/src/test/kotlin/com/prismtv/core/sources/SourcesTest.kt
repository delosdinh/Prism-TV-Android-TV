package com.prismtv.core.sources

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.Web
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Playing
import com.prismtv.core.play.Progress
import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private fun stream(name: String, description: String, size: Long = 0, url: String = "https://example.invalid/v.mkv") =
        Stream(url, emptyMap(), name, description, "", "", size, "Test")

    @Test
    fun describesWhatTheSourceListShows() {
        val s = Sources.describe(
            stream("[TB+] Example 4K", "Film.2023.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-GRP\n💾 58.3 GB ⚙️ TorBox"),
        )
        assertEquals(2160, s.resolution)
        assertEquals("4K", s.pill)
        assertTrue(s.dv)
        assertEquals("remux", s.source)
        assertEquals("7.1", s.channels)
        assertTrue(s.atmos)
        assertEquals(true, s.cached)
        assertEquals("TorBox", s.service)
        assertEquals("Cached · TorBox", s.status)
        assertEquals("4K UHD (2160p)", s.qualityName)
        assertEquals(listOf("DV", "HDR10", "REMUX", "ATMOS", "TrueHD", "7.1"), s.chips.map { it.label })
        assertEquals("58.3 GB", s.size)
        assertEquals(listOf("Remux", "Dolby Vision", "TrueHD Atmos 7.1"), s.tags)
        assertFalse(s.cam)
    }

    @Test
    fun aUsenetSourceIsTaggedFirstByItsAddonsWords() {
        for (words in listOf("Usenet 1080p", "NzbDAV · 4K", "via NZBHydra", "2 NZBs", "Newsgroup", "Easynews+", "NNTP server")) {
            val s = Sources.describe(stream(words, "Film.2023.1080p.WEB-DL"))
            assertTrue(words, s.usenet)
            assertEquals(words, "USENET", s.chips.first().label)
        }
        assertFalse(Sources.describe(stream("Torrentio 1080p", "Film.2023.1080p.WEB-DL")).usenet)
    }

    @Test
    fun notCachedIsNotReady() {
        val s = Sources.describe(stream("[RD download] Example", "Film.2023.1080p.WEB-DL.DDP5.1.H.264 not cached"))
        assertEquals(false, s.cached)
        assertEquals("1080p", s.pill)
        assertEquals(listOf("WEB-DL", "DD+ 5.1", "AVC"), s.tags)
    }

    @Test
    fun arrangesTheBestFirstAndCamsAndNoticesLast() {
        val all = listOf(
            stream("A", "Film 720p WEB-DL 2.1 GB ⚡"),
            stream("B", "Film 2160p REMUX DV 60 GB ⚡"),
            stream("C", "Film HDCAM 2160p 3 GB ⚡"),
            stream("D", "Visit our site for more"),
            stream("E", "Film 1080p BluRay 12 GB ⚡"),
        ).mapIndexed { i, s -> Sources.describe(s, i) }
        assertEquals(listOf("B", "E", "A", "C", "D"), Sources.arrange(all).map { it.stream.name })
        assertEquals(listOf("B", "C"), Sources.arrange(all, "4k").map { it.stream.name })
        assertEquals(listOf("B"), Sources.arrange(all, "remux").map { it.stream.name })
    }

    @Test
    fun cleansSymbolsATvFontMayNotDraw() {
        assertEquals("58 GB · TorBox", Sources.clean("💾 58 GB / 🇬🇧 / 🇫🇷 TorBox"))
    }

    @Test
    fun asksEveryAddonForTheEpisodeAndSkipsOnesThatDoNotGiveStreams() {
        val web = Web { _, url, _ ->
            when {
                url == "https://one.example/manifest.json" -> HttpAnswer(200, """{"id":"one","name":"One","resources":["stream"],"types":["series"],"idPrefixes":["tt"]}""")
                url == "https://two.example/manifest.json" -> HttpAnswer(200, """{"id":"two","name":"Two","resources":["catalog"],"types":["series"]}""")
                url.startsWith("https://one.example/stream/series/tt0903747%3A1%3A2") -> HttpAnswer(200, """{"streams":[{"url":"https://cdn.example/a.mkv","name":"One 1080p","description":"Show S01E02 1080p WEB-DL"},{"infoHash":"abc"}]}""")
                else -> HttpAnswer(404, "")
            }
        }
        val found = Sources.find(web, listOf("https://one.example/manifest.json", "https://two.example/manifest.json", "https://three.example/manifest.json"), "series", "tt0903747", 1, 2)
        assertEquals(listOf("One", "three.example"), found.map { it.addon })
        assertEquals(1, found[0].sources.size)
        assertEquals(1080, found[0].sources[0].resolution)
        assertFalse(found[1].answered)
    }

    @Test
    fun slowAddonsShareOneWaitInsteadOfEachAddingTheirOwn() {
        // two add-ons that never answer in time, then one that does: the list comes after one wait, not two
        val web = Web { _, url, _ ->
            when {
                url.startsWith("https://dead") -> { Thread.sleep(3_000); HttpAnswer(0, "") }
                url == "https://one.example/manifest.json" -> HttpAnswer(200, """{"id":"one","name":"One","resources":["stream"],"types":["movie"],"idPrefixes":["tt"]}""")
                url.startsWith("https://one.example/stream/movie/tt0133093") -> HttpAnswer(200, """{"streams":[{"url":"https://cdn.example/m.mkv","name":"One 2160p","description":"Film 2160p WEB-DL"}]}""")
                else -> HttpAnswer(404, "")
            }
        }
        val links = listOf("https://dead1.example/manifest.json", "https://dead2.example/manifest.json", "https://one.example/manifest.json")
        val start = System.nanoTime()
        val found = Sources.find(web, links, "movie", "tt0133093", waitS = 1)
        val tookMs = (System.nanoTime() - start) / 1_000_000
        assertEquals(listOf("One"), found.map { it.addon })
        assertTrue("took $tookMs ms", tookMs < 1_600)
    }

    @Test
    fun moreThanEightAddonsAreAllAskedAtOnce() {
        // nine add-ons that each take 600 ms: with eight at a time the ninth started late and missed a 1 s wait
        val web = Web { _, url, _ ->
            val n = Regex("https://a(\\d)\\.example").find(url)?.groupValues?.get(1)
            when {
                n == null -> HttpAnswer(404, "")
                url.endsWith("manifest.json") -> { Thread.sleep(600); HttpAnswer(200, """{"id":"a$n","name":"A$n","resources":["stream"],"types":["movie"],"idPrefixes":["tt"]}""") }
                else -> HttpAnswer(200, """{"streams":[{"url":"https://cdn.example/$n.mkv","name":"A$n 1080p","description":"Film 1080p"}]}""")
            }
        }
        val links = (1..9).map { "https://a$it.example/manifest.json" }
        val found = Sources.find(web, links, "movie", "tt0133093", waitS = 1)
        assertEquals(9, found.size)
    }

    @Test
    fun theSameAddonFromTwoPlacesIsAskedOnce() {
        assertEquals("addon.example/abc", AddonLinks.same("https://Addon.example/abc/manifest.json"))
        assertEquals("addon.example/abc", AddonLinks.same("stremio://addon.example/abc/"))
        val kept = mutableMapOf("addon_links" to "https://a.example/manifest.json, https://b.example/manifest.json", "source_addons_off" to "https://b.example/manifest.json")
        val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })
        val links = AddonLinks(Accounts(Web { _, _, _ -> HttpAnswer(404, "") }, keep))
        assertEquals(listOf("https://a.example/manifest.json"), links.forStreams())
        // no account signed in: nothing from accounts, whatever is typed
        assertEquals(emptyList<Pair<String, String>>(), links.fromAccountsOnce())
    }

    @Test
    fun keepsThePlaceAndResumesOnlyInTheMiddle() {
        val kept = mutableMapOf<String, String>()
        val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })
        val progress = Progress(keep, Accounts(Web { _, _, _ -> HttpAnswer(404, "") }, keep)) { 5 }
        val film = Playing(603, "tt0133093")
        val episode = Playing(1396, "tt0903747", 1, 2)
        assertEquals(0, progress.resumeAt(film))
        progress.keepPlace(film, 30 * 60_000L, 120 * 60_000L)
        assertEquals(30 * 60_000L, progress.resumeAt(film))
        progress.keepPlace(episode, 60_000L, 3_000_000L)
        assertEquals(0, progress.resumeAt(episode))        // under 2 %: start from the beginning
        progress.keepPlace(film, 115 * 60_000L, 120 * 60_000L)
        assertEquals(0, progress.resumeAt(film))           // past 92 %: watched
        assertEquals("""{"show":{"ids":{"tmdb":1396,"imdb":"tt0903747"}},"episode":{"season":1,"number":2},"progress":45.5}""", episode.scrobble(45.5))
    }

    @Test
    fun scrobblesOnlyToTheAccountsSentTo() {
        val kept = mutableMapOf(
            "trakt_client_id" to "id", "trakt_token" to """{"access_token":"a","refresh_token":"r","expires_at":4102444800}""",
            "sync_main" to "trakt",
        )
        val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })
        val web = Web { _, _, _ -> HttpAnswer(201, "{}") }
        val progress = Progress(keep, Accounts(web, keep))
        progress.scrobble(Playing(603, "tt0133093"), "start", 1.0)
        assertEquals(listOf("https://api.trakt.tv/scrobble/start"), web.asked.map { it.second })
    }

    @Test
    fun aSizeReadsAsTheAddonWritesItAndTheFileSizeAgrees() {
        // AIOStreams' line says 57.9 GB and sends the file's size in bytes: both read 57.9 GB (not 53.9, in 1024s)
        assertEquals("57.9 GB", Sources.describe(stream("[TB⚡] AIOStreams 4K", "📦 57.9 GB 📊 71.2 Mbps ⚡Ready (TB)", size = 57_900_000_000L)).size)
        assertEquals("57.9 GB", Sources.describe(stream("A", "Film 2160p REMUX 57.9 GB")).size)
        assertEquals("57.9 GB", Sources.describe(stream("A", "Film 2160p REMUX 53.92 GiB")).size)
        assertEquals("700 MB", Sources.describe(stream("A", "Film 480p 700 MB")).size)
        // its cached mark: AIOStreams' "⚡Ready" is cached, "❌ Not Ready" is not
        assertEquals(true, Sources.describe(stream("AIOStreams 4K", "⚡Ready (TB) 🔍STorz")).cached)
        assertEquals(false, Sources.describe(stream("AIOStreams 4K", "❌ Not Ready (TB) 🔍STorz")).cached)
    }
}
