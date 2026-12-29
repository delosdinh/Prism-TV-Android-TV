package com.prismtv.core.sources

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which episode a file is by its name, and the next episode carrying on from the same season pack or release. */
class EpisodeNamesTest {
    private fun named(n: String) = EpisodeNames.named(n).toList()

    @Test
    fun episodesAreReadFromFileNames() {
        assertEquals(listOf(2 to 5), named("Crazy.Ex-Girlfriend.S02E05.1080p.WEB-DL.DD5.1.H264-GRP.mkv"))
        assertEquals(listOf(2 to 5), named("Crazy Ex-Girlfriend - 2x05 - A Title (1920x1080 x264).mkv"))
        assertEquals(listOf(2 to 5), named("Show.2x05.DD5.1x264-GRP.mkv"))
        assertEquals(listOf(1 to 5), named("T01E05 - Josh e eu somos boas pessoas!.mp4"))
        for (none in listOf("crazy.ex-girlfriend.105.hdtv-lol.mp4", "Cap.105_106", "Show.DD5.1x264-GRP")) assertEquals(none, emptyList<Pair<Int, Int>>(), named(none))
        assertEquals(listOf(2 to 5), named("crazy_ex-girlfriend_s02_e05_720p.mkv"))
        assertEquals(listOf(2 to 5), named("Show S2 E5 - 720p"))
        assertEquals(listOf(2 to 5), named("Show.S02E05-720p.WEB-GRP"))
        assertEquals(listOf(2 to 5), named("Show Season 2, Episode 5"))
        assertEquals(listOf(2 to 5), named("Show S02.Ep05.WEB"))
        assertEquals(listOf(2 to 5), named("[Group] Show S2 - 05 [1080p].mkv"))
        assertEquals(listOf(2019 to 12), named("Daily.S2019E12.WEB"))
        // two or more in one file
        assertEquals(listOf(1 to 1, 1 to 2), named("Show.S01E01E02.1080p"))
        assertEquals(listOf(1 to 1, 1 to 2), named("Show.S01E01-E02.1080p"))
        assertEquals(listOf(1 to 1, 1 to 2, 1 to 3), named("Show.S01E01-03.1080p"))
        assertEquals(listOf(1 to 1, 1 to 2), named("Show S01E01 & E02"))
        assertEquals(listOf(1 to 1, 1 to 2), named("Show 1x01-02 HDTV"))
        // none: a pack's folder, a film, a picture's size, a sound's channels
        for (n in listOf("Show.S01-S04.Complete.1080p.WEB-DL", "Show Season 2 Complete", "Film.2015.1080p.DD5.1.x264-GRP", "Show 1920x1080", "")) assertEquals(n, emptyList<Pair<Int, Int>>(), named(n))
    }

    @Test
    fun aFileAgainstTheEpisodeAskedFor() {
        assertEquals(EpisodeFit.SAME, EpisodeNames.fit("Show.S02E05.mkv", 2, 5))
        assertEquals(EpisodeFit.SAME, EpisodeNames.fit("Show.S02E04-E05.mkv", 2, 5))
        assertEquals(EpisodeFit.OTHER, EpisodeNames.fit("Show.S01E18.mkv", 2, 5))
        assertEquals(EpisodeFit.UNKNOWN, EpisodeNames.fit("Show.Season.2.mkv", 2, 5))
        // the file's own name before the description's, which can name the episode asked for
        assertEquals(EpisodeFit.OTHER, EpisodeNames.fit(src("Show.S01E18.1080p.WEB.mkv", desc = "S02E05"), 2, 5))
        // no file name: the end of the link, then the description
        assertEquals(EpisodeFit.OTHER, EpisodeNames.fit(src("", url = "https://a.invalid/x/Show%20S01E18%20%5B1080p%5D.mkv?key=1", desc = "S02E05"), 2, 5))
        assertEquals(EpisodeFit.SAME, EpisodeNames.fit(src("", url = "https://a.invalid/play", desc = "Show.S01-S04.1080p\nShow.S02E05.mkv"), 2, 5))
    }

    @Test
    fun theNameTheServerGivesTheFile() {
        assertEquals("Show S01E18.mkv", EpisodeNames.dispositionName("attachment; filename=\"Show S01E18.mkv\""))
        assertEquals("Show S01E18.mkv", EpisodeNames.dispositionName("attachment; filename=\"x.mkv\"; filename*=UTF-8''Show%20S01E18.mkv"))
        assertEquals("Show.S01E18.mkv", EpisodeNames.dispositionName("inline; filename=Show.S01E18.mkv"))
        assertEquals("", EpisodeNames.dispositionName("inline"))
        assertEquals("Show S01E18 A+B.mkv", EpisodeNames.linkName("https://cdn.invalid/d/KEY/Show%20S01E18%20A+B.mkv"))
        assertEquals("", EpisodeNames.linkName("https://cdn.invalid"))
    }

    @Test
    fun animeIsNotJudged() {
        val t = Title(kind = Kind.TV, tmdb = 1, title = "A")
        assertTrue(EpisodeNames.judged(t.copy(language = "en", genres = listOf("Animation"))))
        assertTrue(EpisodeNames.judged(t.copy(language = "ja", genres = listOf("Drama"))))
        assertFalse(EpisodeNames.judged(t.copy(language = "ja", genres = listOf("Animation", "Action & Adventure"))))
    }

    private fun src(file: String, url: String = "https://a.invalid/$file", desc: String = "", binge: String = "", addon: String = "One", gb: Long = 2, name: String = "[TB+] $addon") =
        Sources.describe(Stream(url, emptyMap(), name, desc, binge, file, gb * 1_000_000_000, addon))

    @Test
    fun otherEpisodesGoLastAndSaySo() {
        val right = src("Show.S02E05.720p.WEB.mkv")
        val wrong = src("Show.S01E18.2160p.WEB.mkv", gb = 20)
        val silent = src("", url = "https://a.invalid/p/1", desc = "2160p 30 GB", gb = 30)
        val all = Sources.markOtherEpisodes(listOf(wrong, right, silent), 2, 5)
        assertEquals(listOf("S01E18", "", ""), all.map { it.otherEpisode })
        assertEquals("S01E18", all[0].chips.first().label)
        assertEquals("Holds S01E18", all[0].status)
        for (sort in listOf("recommended", "size", "quality", "addon")) assertEquals(wrong.stream, Sources.arrange(all, sort = sort).last().stream)
        // no source names the episode asked for (a show numbered another way): none is called wrong
        assertFalse(Sources.markOtherEpisodes(listOf(wrong, silent), 2, 5).any { it.holdsOther })
        // unless its server sent another episode before
        assertEquals(listOf("", "S01E01"), Sources.markOtherEpisodes(listOf(wrong, silent), 2, 5, mapOf(Sources.linkMark(silent) to "S01E01"), byName = false).map { it.otherEpisode })
        // a film has none
        assertEquals(listOf(wrong), Sources.markOtherEpisodes(listOf(wrong), null, null))
    }

    @Test
    fun theNextEpisodeCarriesOnFromTheSameSeasonPack() {
        val pack = "0123456789abcdef0123456789abcdef01234567"
        fun inPack(e: String, addon: String = "One") = src("Show.$e.Name.$e.1080p.BluRay.x265-PACK.mkv", url = "https://a.invalid/tb/KEY/$pack/null/3/Show.$e.mkv", addon = addon)
        val played = inPack("S02E05")
        val kept = Sources.remember(played)
        assertEquals(pack, kept.hash)
        val best = src("Show.S02E06.2160p.REMUX.DV-BIG.mkv", gb = 40)
        val same = inPack("S02E06")
        val alike = src("Show.S02E06.1080p.BluRay.x265-OTHER.mkv")
        val out = Sources.carryOn(listOf(best, alike, same), kept)
        assertEquals(listOf(same.stream, best.stream, alike.stream), out.map { it.stream })
        assertTrue(out[0].remembered)
        // two add-ons have the pack: the one that played
        assertEquals("One", Sources.carryOn(listOf(best, inPack("S02E06", "Two"), same), kept)[0].stream.addon)
        // the pack's file for this episode is another episode, or isn't ready: not that one
        val marked = Sources.markOtherEpisodes(listOf(best, inPack("S02E01")), 2, 6)
        assertEquals(best.stream, Sources.carryOn(marked, kept)[0].stream)
        assertEquals(best.stream, Sources.carryOn(listOf(best, same.copy(cached = false)), kept)[0].stream)
        // a season pack named in the binge group alone
        assertEquals(pack, Sources.hashOf(src("a.mkv", url = "https://a.invalid/play/1", binge = "one|" + pack.uppercase())))
        assertEquals("", Sources.hashOf(src("a.mkv", binge = "one|1080p|web")))
        // beside the link; the server's own name is no torrent
        assertEquals(pack, Sources.hashOf(src("a.mkv").let { it.copy(stream = it.stream.copy(infoHash = pack)) }))
        assertEquals("", Sources.hashOf(src("a.mkv", url = "https://$pack.invalid/x.mkv")))
    }

    @Test
    fun aPacksOwnNameWhereNoTorrentIsNamed() {
        fun name(desc: String) = Sources.packName(src("a.mkv", desc = desc))
        // the Kodi add-on's own cases (test_v099140_episodes.py)
        assertEquals(
            "crazyexgirlfriends01s04completeseries1080pwebripx265hiqve",
            name("Crazy.Ex-Girlfriend.S01-S04.COMPLETE.SERIES.1080p.WEBRip.x265-HiQVE\nCrazy.Ex-Girlfriend.S01.1080p.WEBRip.x265-HiQVE/Crazy.Ex-Girlfriend.S01E05.mkv"),
        )
        assertEquals("crazyexgirlfriends011080pamznwebdlteamhd", name("1080p WEB-DL\nCrazy.Ex-Girlfriend.S01.1080p.AMZN.WEB-DL-TeamHD/S01E05.mkv"))
        assertTrue(name("Чокнутая бывшая / Crazy Ex-Girlfriend / Сезон: 1 / Серии: 1-18 из 18 [WEB-DL]").isNotEmpty())
        assertEquals("shows01e01e181080pwebdlgrp", name("Show.S01E01-E18.1080p.WEB-DL-GRP\nShow.S01E05.mkv"))
        for (none in listOf("Crazy.Ex-Girlfriend.S01E05.1080p.WEB-DL-MOLY", "Season 1\nS01E05.mkv", "4K · Dolby Vision · Atmos")) assertEquals(none, "", name(none))

        fun of(seasons: String, e: Int, addon: String = "One") =
            src("S01E0$e.mkv", url = "https://a.invalid/$seasons/$e", addon = addon, desc = "Crazy Ex-Girlfriend (2015) $seasons [1080p WEB-DL x265 AAC 5.1]-CPT\nSeason 1/S01E0$e.mkv")
        val kept = Sources.remember(of("S01-S04", 5))
        val best = src("Crazy.Ex-Girlfriend.S01E06.2160p.REMUX.mkv", gb = 40)
        val same = of("S01-S04", 6)
        assertEquals(same.stream, Sources.carryOn(listOf(best, of("S01-S02", 6), same), kept)[0].stream)
        // another add-on's pack of that name is not the same source: the kind most like it, the first of two alike
        assertEquals(of("S01-S02", 6).stream, Sources.carryOn(listOf(best, of("S01-S02", 6), of("S01-S04", 6, "Two")), kept)[0].stream)
    }

    @Test
    fun theSameReleaseWithoutAPack() {
        val played = src("Show.S02E05.First.Name.1080p.AMZN.WEB-DL.DDP5.1.H.264-GRP.mkv", url = "https://a.invalid/1")
        val kept = Sources.remember(played)
        assertEquals("show|1080p amzn web-dl ddp5 1 h 264-grp", kept.release)
        val same = src("Show.S02E06.Another.Name.1080p.AMZN.WEB-DL.DDP5.1.H.264-GRP.mkv", url = "https://a.invalid/2", addon = "Two")
        val best = src("Show.S02E06.Another.Name.2160p.WEB-DL.DDP5.1.H.265-GRP.mkv", url = "https://a.invalid/3")
        assertEquals(same.stream, Sources.carryOn(listOf(best, same), kept)[0].stream)
        // a film, or a name with nothing after the episode: no release
        assertEquals("", Sources.releaseOf(src("Film.2015.1080p.WEB-GRP.mkv")))
        assertEquals("", Sources.releaseOf(src("Show.S02E05.mkv")))
    }

    @Test
    fun aDebridServicesStandInClip() {
        for (clip in listOf("download_failed.mp4", "downloading.mp4", "no_matching_file.mp4", "Not-Ready.mp4", "failed_opening_video.mp4", "limits_exceeded.mkv"))
            assertTrue(clip, EpisodeNames.standIn(clip))
        // a film's own name is never one, nor an episode's
        for (film in listOf("", "Downloading.Nancy.2008.1080p.mkv", "The.Comedy.of.Errors.mp4", "Show.S02E05.Not.Found.mkv", "movie.mkv", "Trial.and.Error.1997.mkv"))
            assertFalse(film, EpisodeNames.standIn(film))
    }

    @Test
    fun aPackThatSentAnotherEpisodeGoesLastForTheWholeShow() {
        fun of(pack: String, e: Int, addon: String = "One") =
            src("S01E0$e.mkv", url = "https://a.invalid/$pack/$e", addon = addon, desc = "Crazy Ex-Girlfriend (2015) $pack [1080p WEB-DL x265 AAC 5.1]-CPT\nSeason 1/S01E0$e.mkv")
        val bad = Sources.packMark(of("S01-S04", 5))
        assertTrue(bad.isNotEmpty())
        assertEquals("a single episode's release is no pack", "", Sources.packMark(src("Show.S02E05.1080p.WEB-GRP.mkv")))
        val single = src("Crazy.Ex-Girlfriend.S01E06.1080p.WEB-GRP.mkv")
        val marked = Sources.markOtherEpisodes(listOf(of("S01-S04", 6), of("S01-S02", 6), single), 1, 6, badPacks = setOf(bad))
        assertEquals(listOf(Sources.ANOTHER, "", ""), marked.map { it.otherEpisode })
        assertEquals("OTHER EP", marked[0].chips.first().label)
        assertEquals(of("S01-S04", 6).stream, Sources.arrange(marked).last().stream)
        // two packs that name their file alike are told apart
        assertFalse(Sources.linkMark(of("S01-S04", 5).let { it.copy(stream = it.stream.copy(url = "")) }) == Sources.linkMark(of("S01-S02", 5).let { it.copy(stream = it.stream.copy(url = "")) }))
    }
}
