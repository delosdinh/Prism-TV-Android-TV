package com.prismtv.core.sources

import com.prismtv.core.stremio.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fit sources to my connection (Trung, 23 Dec 2026): sources too big for the measured speed go after those that fit. */
class SourceFitTest {
    private fun source(name: String, gb: Double, i: Int, cached: Boolean = true) = Sources.describe(
        Stream(url = "https://example.com/$i", headers = emptyMap(), name = "TorBox\n4K", description = name, bingeGroup = "", filename = name, size = 0, addon = "AIOStreams"), i,
    ).copy(bytes = (gb * 1_000_000_000).toLong(), cached = cached)

    @Test
    fun theLimitIsAShareOfTheSpeedMeasuredOrChosen() {
        assertEquals(90.0, SourceFit.limitMbit(SourceFit.MEASURED, "150")!!, 0.01)
        assertEquals(30.0, SourceFit.limitMbit("50", "150")!!, 0.01)
        assertNull(SourceFit.limitMbit(SourceFit.OFF, "150"))
        // nothing measured yet: no limit
        assertNull(SourceFit.limitMbit(SourceFit.MEASURED, ""))
        assertEquals(47, SourceFit.runtime(47, episode = true))
        assertEquals(60, SourceFit.runtime(0, episode = true))
        assertEquals(150, SourceFit.runtime(0, episode = false))
    }

    @Test
    fun aSourceTooBigForTheConnectionGoesAfterThoseThatFit() {
        // his Breaking Bad episode (47 min): a 38.8 GB WEB-DL (about 110 Mbit/s) and an 8 GB one (about 23 Mbit/s)
        val heavy = source("Breaking.Bad.S01E07.2160p.WEB-DL.H264.mkv", 38.8, 0)
        val light = source("Breaking.Bad.S01E07.2160p.WEB-DL.H265.mkv", 8.0, 1)
        assertEquals(110.0, Sources.mbit(heavy, 47)!!, 1.0)
        assertEquals("AVC", heavy.codec)
        // unlimited: 4K in HEVC before 4K in H.264, though the H.264 file is bigger
        assertEquals(listOf(1, 0), Sources.arrange(listOf(heavy, light)).map { it.order })
        // two H.264 files: the bigger first, as before
        val avcSmall = source("Breaking.Bad.S01E07.2160p.WEB-DL.H264.mkv", 20.0, 2)
        assertEquals(listOf(0, 2), Sources.arrange(listOf(avcSmall, heavy)).map { it.order })
        // 100 Mbit/s measured: 60 Mbit/s for a source, so the big one goes second and is tagged
        val marked = Sources.markHeavy(listOf(heavy, light), 47, SourceFit.limitMbit(SourceFit.MEASURED, "100"))
        val arranged = Sources.arrange(marked)
        assertEquals(listOf(1, 0), arranged.map { it.order })
        assertTrue(arranged[1].heavy && arranged[1].chips.first().label == "TOO BIG")
        assertFalse(arranged[0].heavy)
        // a fitting source that would have to download first still comes after one that plays now
        val notCached = light.copy(cached = false)
        assertEquals(listOf(0, 1), Sources.arrange(Sources.markHeavy(listOf(heavy, notCached), 47, 60.0)).map { it.order })
        // two H.264 files, the bigger too big: the smaller first
        assertEquals(listOf(2, 0), Sources.arrange(Sources.markHeavy(listOf(heavy, avcSmall), 47, 60.0)).map { it.order })
        // no limit, or no running time and no size: none marked
        assertTrue(Sources.markHeavy(listOf(heavy, light), 47, null).none { it.heavy })
        assertTrue(Sources.markHeavy(listOf(heavy.copy(bytes = 0)), 47, 60.0).none { it.heavy })
    }
}
