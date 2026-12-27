package com.prismtv.core.sources

import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide sources by format (Dolby Vision, profile 5, HDR10+, HDR, AV1, VVC) and Highest quality. */
class SourceFiltersTest {
    private fun source(name: String) = Sources.describe(
        Stream(url = "https://example.com/1", headers = emptyMap(), name = "TorBox", description = name, bingeGroup = "", filename = name, size = 0, addon = "AIOStreams"), 0,
    )

    @Test
    fun dolbyVisionWithNoHdr10UnderneathIsToldApartByItsName() {
        assertTrue(source("Show.S01E01.2160p.NF.WEB-DL.DV.H265.mkv").dvAlone)
        assertFalse(source("Show.S01E01.2160p.WEB-DL.DV.HDR10.H265.mkv").dvAlone)
        assertFalse(source("Film.2019.2160p.BluRay.REMUX.DV.HEVC.TrueHD.mkv").dvAlone)
        assertFalse(source("Film.2019.2160p.HYBRID.DV.H265.mkv").dvAlone)
        assertFalse(source("Film.2019.2160p.WEB-DL.HDR10.H265.mkv").dvAlone)
    }

    @Test
    fun theFiltersKeepWhatTheSettingsAllow() {
        val alone = source("Show.S01E01.2160p.NF.WEB-DL.DV.H265.mkv")
        val layered = source("Show.S01E01.2160p.WEB-DL.DV.HDR10.H265.mkv")
        val hd = source("Show.S01E01.1080p.WEB-DL.H264.mkv")
        val unknown = source("Show S01E01")
        val none = emptySet<String>()
        assertTrue(SourceFilters.keeps(alone, none, 0))
        assertFalse(SourceFilters.keeps(alone, setOf(SourceFilters.HIDE_DV5), 0))
        assertTrue(SourceFilters.keeps(layered, setOf(SourceFilters.HIDE_DV5), 0))
        assertFalse(SourceFilters.keeps(layered, setOf(SourceFilters.HIDE_DV), 0))
        assertEquals(1080, SourceFilters.most("1080p"))
        assertFalse(SourceFilters.keeps(layered, none, SourceFilters.most("1080p")))
        assertTrue(SourceFilters.keeps(hd, none, SourceFilters.most("1080p")))
        assertFalse(SourceFilters.keeps(hd, none, SourceFilters.most("720p")))
        assertTrue(SourceFilters.keeps(unknown, none, SourceFilters.most("720p")))
    }

    /** Hide sources by format (the Kodi add-on's 0.99.126 menu, 27 Dec 2026): each switch leaves out its own format. */
    @Test
    fun eachFormatSwitchLeavesOutItsOwnFormat() {
        val av1 = source("Film.2024.2160p.WEB-DL.AV1.mkv")
        val vvc = source("Film.2024.2160p.WEB-DL.VVC.mkv")
        val plus = source("Film.2024.2160p.WEB-DL.HDR10+.H265.mkv")
        val hdr = source("Film.2024.2160p.WEB-DL.HDR.H265.mkv")
        val sdr = source("Film.2024.1080p.WEB-DL.H264.mkv")
        assertEquals("VVC", vvc.codec)
        assertFalse(SourceFilters.keeps(av1, setOf(SourceFilters.HIDE_AV1), 0))
        assertTrue(SourceFilters.keeps(av1, setOf(SourceFilters.HIDE_VVC), 0))
        assertFalse(SourceFilters.keeps(vvc, setOf(SourceFilters.HIDE_VVC), 0))
        assertFalse(SourceFilters.keeps(plus, setOf(SourceFilters.HIDE_HDR10P), 0))
        assertTrue(SourceFilters.keeps(hdr, setOf(SourceFilters.HIDE_HDR10P), 0))
        assertFalse(SourceFilters.keeps(plus, setOf(SourceFilters.HIDE_HDR), 0))
        assertFalse(SourceFilters.keeps(hdr, setOf(SourceFilters.HIDE_HDR), 0))
        assertTrue(SourceFilters.keeps(sdr, SourceFilters.FORMATS.map { it.first }.toSet(), 0))
        assertEquals(setOf(SourceFilters.HIDE_AV1), SourceFilters.hidden { if (it == SourceFilters.HIDE_AV1) "true" else "false" })
    }
}
