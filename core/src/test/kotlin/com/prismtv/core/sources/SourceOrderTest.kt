package com.prismtv.core.sources

import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add-on's own tests of its source order and languages (test_features, test_v031, test_v051), ported. */
class SourceOrderTest {
    private fun src(desc: String, gb: Int, name: String = "[TB+]") =
        Sources.describe(Stream("https://example.invalid/$gb.mkv", emptyMap(), name, "$desc $gb GB", "", "", 0, "AIOStreams"))

    @Test
    fun audioLanguagesAsTheAddOnReadsThem() {
        assertEquals(listOf("en", "vi"), Languages.audioIn("Movie 2024 1080p WEB-DL", "🗣 🇬🇧 🇻🇳 | 8 GB"))
        // flags with nothing saying they are audio: often the subtitles' languages too
        assertEquals(emptyList<String>(), Languages.audioIn("South Park 1999 1080p", "🇬🇧 / 🇫🇷 / 🇻🇳"))
        assertEquals(emptyList<String>(), Languages.audioIn("South.Park.1999.1080p.BluRay.ENG.FRE.VIE.x264"))
        assertEquals(listOf("vi"), Languages.audioIn("Movie.2024.1080p.Dual.Audio.ENG.VIE"))
        assertEquals(listOf("vi"), Languages.audioIn("Phim.2024.Thuyet.Minh.1080p"))
        assertEquals(emptyList<String>(), Languages.audioIn("Movie 2024 1080p Vietsub"))
        assertEquals(emptyList<String>(), Languages.audioIn("Movie 2024", "Subs: English, Vietnamese"))
        assertEquals(listOf("en", "vi"), Languages.audioIn("Movie 2024", "Audio: English | Vietnamese", "Subs: French"))
        assertEquals(emptyList<String>(), Languages.audioIn("Rocky VI 1985 1080p"))
        assertEquals(listOf("en"), Languages.audioIn("Movie 2024", "🔊 English | Multi Subs: Vietnamese, English"))
        assertEquals(listOf("en"), Languages.audioIn("Movie 2024", "Dual Audio 🇬🇧 💬 🇻🇳 🇬🇧"))
        assertEquals(listOf("en"), Languages.audioIn("Movie 2024", "Audio: English  Subs: Vietnamese"))
        assertEquals(listOf("en"), Languages.audioIn("Movie.2024.1080p.WEB-DL.English.Vietnamese.Subs"))
        assertEquals(emptyList<String>(), Languages.audioIn("Movie 2024", "Subtitles - Vietnamese"))
        assertEquals(emptyList<String>(), Languages.audioIn("Movie 1080p\nSubtitles:\nVietnamese, English"))
        assertEquals(emptyList<String>(), Languages.audioIn("Phụ đề tiếng Việt"))
        assertEquals(listOf("vi"), Languages.audioIn("Thuyết Minh"))
        assertEquals(listOf("vi"), Languages.audioIn("Subs\n🗣 Vietnamese"))
        assertEquals(listOf("vi", "vi", "en", "en", "en", "", "de"), listOf("vie", "vi", "en-AU", "eng", "English", "", "ger").map { Languages.code(it) })
    }

    @Test
    fun suggestedOrderAndTheSecondLanguage() {
        val web = src("Movie.2160p.WEB-DL.DV.HDR.DDP5.1.Atmos", 20)
        val remuxHdr = src("Movie.2160p.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos", 60)
        val remuxDv = src("Movie.2160p.BluRay.REMUX.DV.HDR10.TrueHD.7.1.Atmos", 58)
        val remuxDv7 = src("Movie.2160p.BluRay.REMUX.DV.P7.FEL.HDR10.TrueHD.7.1.Atmos", 55)
        val remuxDtsx = src("Movie.2160p.BluRay.REMUX.DV.P7.FEL.HDR10.DTS-X.7.1", 54)
        val imax = src("Movie.IMAX.2160p.BluRay.REMUX.DV.P7.FEL.DTS-X.7.1", 50)
        val hd = src("Movie.1080p.BluRay.REMUX.DV.P7.DTS-X.7.1", 40)
        // his order: resolution, source, Dolby Vision (profile 7 first; before the size since 25 Dec 2026), size in
        // quarter steps, IMAX, 7.1, DTS:X
        assertEquals(listOf(imax, remuxDtsx, remuxDv7, remuxDv, remuxHdr, web, hd), Sources.arrange(listOf(hd, web, remuxHdr, remuxDv, remuxDv7, remuxDtsx, imax)))
        // his Jurassic Park list (25 Dec 2026): the 75.5 GB Dolby Vision remux before the 123.6 GB HDR10 one with DTS:X
        val bigHdr = src("Jurassic.Park.1993.2160p.UHD.BluRay.REMUX.HDR10.HEVC.DTS-X.7.1", 124)
        val dvAtmos = src("Jurassic.Park.1993.2160p.UHD.BluRay.REMUX.DV.P7.HDR10.HEVC.TrueHD.7.1.Atmos", 76)
        assertEquals(listOf(dvAtmos, bigHdr), Sources.arrange(listOf(bigHdr, dvAtmos)))
        assertTrue(remuxDv7.dv7)
        assertFalse(remuxDv.dv7)
        val vi1 = src("Movie.1080p.WEB-DL.Thuyet.Minh", 4)
        val vi2 = src("Movie.2160p.WEB-DL 🗣 🇻🇳", 9)
        assertEquals(listOf(remuxDv7, vi2, vi1, web, hd), Sources.arrange(listOf(hd, web, vi1, remuxDv7, vi2), second = "vi"))
        // the best source already has the language: it stays first
        val plain = src("Movie.1080p.WEB-DL", 6)
        assertEquals(listOf(vi2, vi1, plain), Sources.arrange(listOf(plain, vi1, vi2), second = "vi"))
        // the one played last time never jumps above the suggestion; it leads the second-language group
        val kept = vi1.copy(remembered = true)
        val vi3 = src("Movie.1080p.WEB-DL 🗣 🇻🇳", 7)
        assertEquals(listOf(remuxDv7, kept, vi3, web, hd), Sources.arrange(listOf(hd, web, vi3, kept, remuxDv7), second = "vi"))
        assertEquals(listOf(remuxDv7, kept), Sources.arrange(listOf(hd, web, kept, remuxDv7)).take(2))
    }

    @Test
    fun sortByAndVagueEntries() {
        val a = src("Movie.2160p.WEB-DL", 10).copy(order = 2)
        val b = src("Movie.1080p.BluRay.REMUX", 30).copy(order = 1)
        val c = src("Movie.720p.WEB-DL", 2).copy(order = 0)
        assertEquals(listOf(b, a, c), Sources.arrange(listOf(a, b, c), sort = "size"))
        assertEquals(listOf(a, b, c), Sources.arrange(listOf(c, b, a), sort = "quality"))
        assertEquals(c, Sources.arrange(listOf(a, b, c), sort = "addon").first())
        // no resolution and no size: last, unless in the second language
        val vague = Sources.describe(Stream("https://example.invalid/x", emptyMap(), "AIO", "something", "", "", 0, "AIO"))
        val vagueVi = vague.copy(langs = listOf("vi"), order = 1)
        val out = Sources.arrange(listOf(vague, vagueVi, a, b), second = "vi")
        assertEquals(vague, out.last())
        assertEquals(vagueVi, out[1])
    }

    @Test
    fun nextEpisodePrefersTheSameKindOfSource() {
        fun st(name: String, desc: String, binge: String = "") =
            Sources.describe(Stream("https://example.invalid/$name", emptyMap(), "[TB+] AIOStreams", desc, binge, name, 20L shl 30, "AIOStreams"))
        val played = st("Show.S04E06.2160p.DV.HDR.WEB.EAC3.5.1.H265-FRQC.mkv", "2160p WEB-DL DV HDR DDP HEVC TorBox")
        val kept = Sources.remember(played)
        assertEquals("frqc", kept.profile["group"])
        val next = listOf(
            st("Show.S04E07.2160p.BluRay.REMUX.TrueHD-FGT.mkv", "2160p BluRay REMUX TrueHD TorBox"),
            st("Show.S04E07.1080p.WEB.H264-FRQC.mkv", "1080p WEB-DL AVC TorBox"),
            st("Show.S04E07.2160p.DV.HDR.WEB.EAC3.5.1.H265-FRQC.mkv", "2160p WEB-DL DV HDR DDP HEVC TorBox"),
        )
        val out = Sources.carryOn(next, kept)
        assertTrue(out[0].stream.filename.endsWith("H265-FRQC.mkv") && out[0].remembered && out.size == 3)
        // nothing like it (another resolution only): the order stays as it was
        assertFalse(Sources.carryOn(listOf(next[1]), kept)[0].remembered)
        // the binge group wins over the kind
        val grouped = st("Show.S04E07.2160p.BluRay.REMUX.TrueHD-FGT.mkv", "2160p BluRay REMUX TrueHD TorBox", binge = "g1")
        assertEquals("g1", Sources.carryOn(listOf(next[2], grouped), kept.copy(bingeGroup = "g1"))[0].stream.bingeGroup)
    }

    @Test
    fun failedServersAndDownloadingClips() {
        val a = src("Movie.2160p.BluRay.REMUX", 60)
        val b = src("Movie.1080p.WEB-DL", 5)
        val silent = Sources.markSilent(listOf(a, b), setOf("example.invalid"))
        assertTrue(silent.all { it.silent })
        // the row says so, as a warning, whether it is cached or not (as Kodi's)
        assertEquals("Server not answering", silent[0].copy(cached = true).status)
        assertTrue(silent[0].copy(cached = true).warns)
        assertTrue(a.copy(otherEpisode = "S01E09", cached = true).warns)
        assertFalse(a.copy(cached = true).warns)
        assertEquals(0.0, silent[0].score[0], 0.0)
        val notReady = Sources.markNotReady(listOf(a), setOf(Sources.fileMark(a)))
        assertEquals(false, notReady[0].cached)
        assertTrue(Sources.isPlaceholder(60.0, 45))
        assertFalse(Sources.isPlaceholder(2700.0, 45))
        assertFalse(Sources.isPlaceholder(60.0, 10))
    }
}
