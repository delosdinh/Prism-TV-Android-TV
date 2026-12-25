package com.prismtv.core.sources

import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide Dolby Vision sources (all, or without HDR10) and Highest quality (24 Dec 2026). */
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
        assertTrue(SourceFilters.keeps(alone, "false", 0))
        assertFalse(SourceFilters.keeps(alone, SourceFilters.DV_ALONE, 0))
        assertTrue(SourceFilters.keeps(layered, SourceFilters.DV_ALONE, 0))
        assertFalse(SourceFilters.keeps(layered, "true", 0))
        assertEquals(1080, SourceFilters.most("1080p"))
        assertFalse(SourceFilters.keeps(layered, "false", SourceFilters.most("1080p")))
        assertTrue(SourceFilters.keeps(hd, "false", SourceFilters.most("1080p")))
        assertFalse(SourceFilters.keeps(hd, "false", SourceFilters.most("720p")))
        assertTrue(SourceFilters.keeps(unknown, "false", SourceFilters.most("720p")))
    }
}
