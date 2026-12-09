package com.prismtv.core.play

import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Row
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSetupTest {
    private val shield = BoxCaps(
        dvProfiles = setOf(4, 5, 7, 8), tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG),
        refreshRates = listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f), tunnelling = true,
        passthrough = listOf("Dolby Digital", "Dolby Digital Plus"), heapMb = 512,
    )

    @Test
    fun autoPlaysDolbyVisionOnlyWhereTheTvShowsIt() {
        assertEquals(DvRoute.DOLBY_FIRST, DvPlan.route(DvMode.AUTO, shield))
        // the TV says HDR10 only: the HDR10 picture first
        assertEquals(DvRoute.HDR10_FIRST, DvPlan.route(DvMode.AUTO, shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10))))
        // the box says nothing about the TV: nothing held back
        assertEquals(DvRoute.DOLBY_FIRST, DvPlan.route(DvMode.AUTO, shield.copy(tvHdr = null)))
        assertEquals(DvRoute.HDR10_FIRST, DvPlan.route(DvMode.HDR10, shield))
        assertEquals(DvRoute.DOLBY_FIRST, DvPlan.route(DvMode.NATIVE, shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10))))
    }

    @Test
    fun theFrameRateFitsTheFilm() {
        val rates = shield.refreshRates
        assertEquals(23.976f, BoxCaps.rateFor(23.976f, rates))
        assertEquals(24f, BoxCaps.rateFor(24f, rates))
        assertEquals(25f, BoxCaps.rateFor(25f, rates))
        assertEquals(59.94f, BoxCaps.rateFor(59.94f, rates))
        // 25 fps on a TV with 50 and 60 only: 50
        assertEquals(50f, BoxCaps.rateFor(25f, listOf(50f, 60f)))
        // 29.97 with 59.94 and 60: 59.94 (twice the rate, exactly)
        assertEquals(59.94f, BoxCaps.rateFor(29.97f, listOf(59.94f, 60f)))
        // 23.976 on a TV with 24 and 60 only: 24, the near one
        assertEquals(24f, BoxCaps.rateFor(23.976f, listOf(24f, 60f)))
        assertNull(BoxCaps.rateFor(23.976f, listOf(50f, 60f)))
        assertNull(BoxCaps.rateFor(0f, rates))
    }

    @Test
    fun settingsBecomeThePlayersSetup() {
        val values = mapOf(
            "lang_main" to "en", "lang_second" to "vi", "audio_order" to "original", "subtitle_mode" to "always",
            PlayerSetup.TUNNELLING to "true", PlayerSetup.DOWNMIX to "true", PlayerSetup.BUF_AHEAD to "120",
            PlayerSetup.BUF_START to "5", PlayerSetup.BUF_MEMORY to "384", DvMode.ID to "hdr10",
        )
        val s = PlayerSetup.from({ values[it] ?: AndroidCatalogue.defaults[it].orEmpty() }, shield, original = "ko")
        assertEquals(listOf("ko", "en", "vi"), s.audioLanguages)
        assertEquals(listOf("en", "vi"), s.myLanguages)
        assertEquals("always", s.subtitles)
        assertTrue(s.tunnelling)
        // stereo sound means nothing goes to an amplifier as it is
        assertTrue(s.downmix)
        assertFalse(s.passthrough)
        assertEquals(DvRoute.HDR10_FIRST, s.dv)
        assertEquals(120_000, s.buffer.minAheadMs)
        assertEquals(5_000, s.buffer.startMs)
        // 384 MB on a 512 MB box: cut to 60 % of what the box allows
        assertEquals(307 * 1024 * 1024, s.buffer.bytes)
    }

    @Test
    fun theDefaultsAreMedia3sOwn() {
        val s = PlayerSetup.from({ AndroidCatalogue.defaults[it].orEmpty() }, shield)
        assertEquals(50_000, s.buffer.minAheadMs)
        assertEquals(2_500, s.buffer.startMs)
        assertEquals(5_000, s.buffer.afterStallMs)
        assertEquals(0, s.buffer.behindMs)
        assertTrue(s.passthrough)
        assertFalse(s.tunnelling)
        assertEquals(listOf("en"), s.audioLanguages)
        assertEquals(BufferSetup.autoBytes(512), s.buffer.bytes)
        // tunnelled playback is never asked of a box without it
        val off = PlayerSetup.from({ if (it == PlayerSetup.TUNNELLING) "true" else AndroidCatalogue.defaults[it].orEmpty() }, shield.copy(tunnelling = false))
        assertFalse(off.tunnelling)
    }

    @Test
    fun stereoMixesEveryLayoutWithoutClipping() {
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 1f), Downmix.toStereo(2), 0f)
        Downmix.counts.forEach { n ->
            val m = Downmix.toStereo(n)
            assertEquals(n * 2, m.size)
            val left = (0 until n).sumOf { m[it * 2].toDouble() }
            val right = (0 until n).sumOf { m[it * 2 + 1].toDouble() }
            assertTrue("$n channels: left $left", left <= 1.0001 || n == 1)
            assertTrue("$n channels: right $right", right <= 1.0001 || n == 1)
        }
        // 5.1: the bass channel is left out, the centre goes to both sides alike
        val m = Downmix.toStereo(6)
        assertEquals(0f, m[3 * 2], 0f)
        assertEquals(m[2 * 2], m[2 * 2 + 1], 0f)
    }

    @Test
    fun playbackRowsAdaptToTheBox() {
        val tab = AndroidCatalogue.tabs.first { it.name == "Playback" }
        fun shownIds(caps: BoxCaps, set: Map<String, String> = emptyMap()): Set<String> =
            AndroidCatalogue.shown(tab) { id -> caps.answer(id) ?: set[id] ?: AndroidCatalogue.defaults[id].orEmpty() }
                .flatMap { it.second }.mapNotNull { (it as? Row.Stored)?.id }.toSet()
        val all = shownIds(shield)
        assertTrue(all.containsAll(listOf(DvMode.ID, RateMatch.ID, PlayerSetup.TUNNELLING, PlayerSetup.PASSTHROUGH, PlayerSetup.DOWNMIX, PlayerSetup.BUF_AHEAD)))
        val plain = shownIds(BoxCaps())
        // no Dolby Vision decoder, one refresh rate, no tunnelling, no surround out: those rows don't show
        assertFalse(DvMode.ID in plain)
        assertFalse(RateMatch.ID in plain)
        assertFalse(PlayerSetup.TUNNELLING in plain)
        assertFalse(PlayerSetup.PASSTHROUGH in plain)
        assertTrue(PlayerSetup.DOWNMIX in plain)
        // stereo on: surround "as it is" can't apply, so its row goes
        assertFalse(PlayerSetup.PASSTHROUGH in shownIds(shield, mapOf(PlayerSetup.DOWNMIX to "true")))
        // the groups sit after Languages and subtitles, before Trailers
        val groups = tab.groups.map { it.label }
        assertEquals(groups.indexOf("Languages and subtitles") + 1, groups.indexOf("Dolby Vision and HDR"))
        assertTrue(groups.indexOf("Buffer") < groups.indexOf("Trailers"))
    }

    @Test
    fun theSummarySaysWhatTheTvAndBoxCanDo() {
        assertEquals("Dolby Vision · HDR10 · HLG", shield.shortHdr())
        assertTrue(shield.summary().startsWith("The TV shows Dolby Vision, HDR10, HLG. The box decodes Dolby Vision profiles 4, 5, 7, 8."))
        assertEquals("Not reported", BoxCaps().shortHdr())
    }
}
