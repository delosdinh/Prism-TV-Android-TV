package com.prismtv.tv.sources

import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.core.stremio.Stream

/**
 * Made-up sources for the debug build's pictures of the source list (CI has no add-ons). Every name here is
 * invented; the links lead nowhere.
 */
object SampleSources {
    val item = PlayItem(SampleFeed.title(0).copy(imdb = "tt0000000"))

    private const val GB = 1024L * 1024 * 1024

    private val ROWS = listOf(
        Triple("Sample Streams | Made up", "Northern.Lights.2020.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-SAMPLE\n⚡ Made-up service", 58.3),
        Triple("Sample Streams | Made up", "Northern.Lights.2020.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR10+.H.265-SAMPLE\n⚡ Made-up service", 21.7),
        Triple("Second Source", "Northern Lights (2020) 1080p BluRay x265 10bit DTS-HD MA 5.1\n⚡ cached", 14.2),
        Triple("Second Source", "Northern Lights 2020 1080p WEB-DL DD+ 5.1 H.264\n⏳ not cached", 6.4),
        Triple("Sample Streams | Made up", "Northern.Lights.2020.720p.WEB.h264-SAMPLE\n⚡", 2.1),
        Triple("Third One", "Northern Lights 2020 MULTI 1080p WEBRip AAC 2.0 x264", 3.3),
        Triple("Third One", "Northern Lights 2020 480p DVDRip AAC", 0.9),
    )

    fun sources(): List<Source> = ROWS.mapIndexed { i, (addon, text, gb) ->
        val name = text.substringBefore('\n')
        Sources.describe(
            Stream(
                url = "https://example.invalid/sample/$i.mkv", headers = emptyMap(), name = addon, description = text,
                bingeGroup = "", filename = "$name.mkv", size = (gb * GB).toLong(), addon = addon,
            ),
            i,
        )
    }
}
