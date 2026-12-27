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
        // tunnelled playback is on by default on the Shield only (Trung, 23 Dec 2026: Amlogic boxes stuck after a
        // pause); true black bars are on everywhere
        assertFalse(s.tunnelling)
        assertTrue(PlayerSetup.from({ AndroidCatalogue.defaultsFor("NVIDIA")[it].orEmpty() }, shield).tunnelling)
        assertFalse(PlayerSetup.from({ AndroidCatalogue.defaultsFor("Xiaomi")[it].orEmpty() }, shield).tunnelling)
        assertFalse(PlayerSetup.from({ AndroidCatalogue.defaultsFor("Amlogic")[it].orEmpty() }, shield).tunnelling)
        assertTrue(s.trueBlack)
        assertEquals(listOf("en"), s.audioLanguages)
        assertEquals(BufferSetup.autoBytes(512), s.buffer.bytes)
        // tunnelled playback is never asked of a box without it
        val off = PlayerSetup.from({ if (it == PlayerSetup.TUNNELLING) "true" else AndroidCatalogue.defaults[it].orEmpty() }, shield.copy(tunnelling = false))
        assertFalse(off.tunnelling)
    }

    @Test
    fun theAmlogicSoundGuardIsOnByDefaultOnAmlogicBoxesOnly() {
        val am9 = shield.copy(amlogic = true, tunnelling = true)
        val defaults = { id: String -> AndroidCatalogue.defaults[id].orEmpty() }
        // Trung, 24 Dec 2026 ("Keep it until fixed"): on by default, and only an Amlogic box has it
        assertTrue(PlayerSetup.from(defaults, am9).soundGuard)
        assertFalse(PlayerSetup.from(defaults, shield).soundGuard)
        assertFalse(PlayerSetup.from({ if (it == PlayerSetup.SOUND_GUARD) "false" else defaults(it) }, am9).soundGuard)
        // its row shows only where the box is Amlogic and its HDMI takes sound as it is
        assertEquals("true", am9.answer(BoxCaps.AMLOGIC))
        assertEquals("false", shield.answer(BoxCaps.AMLOGIC))
        assertEquals("true", AndroidCatalogue.rows.getValue(PlayerSetup.SOUND_GUARD).defaultText)
        // the rest of the sound settings say what they say
        assertTrue(PlayerSetup.from(defaults, am9).passthrough)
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
        // one resolution: no Match resolution
        assertFalse(ResolutionMatch.ID in plain)
        assertTrue(ResolutionMatch.ID in shownIds(shield.copy(modes = listOf(ScreenMode(1, 1920, 1080, 60f), ScreenMode(2, 3840, 2160, 60f)))))
        // the groups sit after Languages and subtitles (subtitle style first), before Trailers
        val groups = tab.groups.map { it.label }
        assertEquals(groups.indexOf("Languages and subtitles") + 1, groups.indexOf("Subtitle style"))
        // Sound and picture's headings (the Kodi add-on's 0.99.131): Sound, Picture, Network and buffer
        assertEquals(groups.indexOf("Subtitle style") + 1, groups.indexOf("Sound"))
        assertEquals(groups.indexOf("Sound") + 1, groups.indexOf("Picture"))
        assertEquals(groups.indexOf("Picture") + 1, groups.indexOf("Network and buffer"))
        assertTrue(groups.indexOf("Network and buffer") < groups.indexOf("Trailers"))
        assertEquals(0, groups.indexOf("This TV and box"))
    }

    @Test
    fun theSummarySaysWhatTheTvAndBoxCanDo() {
        assertEquals("Dolby Vision · HDR10 · HLG", shield.shortHdr())
        assertTrue(shield.summary().startsWith("The TV shows Dolby Vision, HDR10, HLG. The box decodes Dolby Vision profiles 4, 5, 7, 8."))
        assertEquals("Not reported", BoxCaps().shortHdr())
    }

    @Test
    fun matchResolutionPicksTheSmallestModeThatHoldsThePicture() {
        var id = 0
        val modes = listOf(1280 to 720, 1920 to 1080, 3840 to 2160).flatMap { (w, h) ->
            listOf(23.976f, 24f, 50f, 59.94f, 60f).map { ScreenMode(++id, w, h, it) }
        }
        val uhd60 = modes.first { it.height == 2160 && it.rate == 60f }
        // a 1080p film at 23.976 on a 4K TV at 60 Hz: 1080p at 23.976
        val m = BoxCaps.pickMode(modes, uhd60, 23.976f, 1920, 1080, matchRate = true, matchSize = true)!!
        assertEquals(1920 to 1080, m.width to m.height)
        assertEquals(23.976f, m.rate)
        // a scope film (1920 x 800): 1080p, not 720p
        assertEquals(1080, BoxCaps.pickMode(modes, uhd60, 24f, 1920, 800, true, true)!!.height)
        // resolution only: the rate stays the nearest to the one the TV is on
        val res = BoxCaps.pickMode(modes, uhd60, 23.976f, 1280, 720, matchRate = false, matchSize = true)!!
        assertEquals(720 to 60f, res.height to res.rate)
        // rate only: the resolution stays
        assertEquals(2160, BoxCaps.pickMode(modes, uhd60, 24f, 1920, 1080, matchRate = true, matchSize = false)!!.height)
        // a 4K film on a 4K TV at 60 with rate off: nothing to change
        assertNull(BoxCaps.pickMode(modes, uhd60, 24f, 3840, 2160, matchRate = false, matchSize = true))
        // bigger than any mode (8K): the largest
        assertEquals(2160, BoxCaps.pickMode(modes, modes.first(), null, 7680, 4320, false, true)!!.height)
        assertTrue(BoxCaps(modes = modes).resolutionSwitching)
        assertFalse(BoxCaps(modes = modes.filter { it.height == 1080 }).resolutionSwitching)
    }

    @Test
    fun subtitleStyleComesFromItsRows() {
        val values = mapOf("sub_size" to "large", "sub_colour" to "yellow", "sub_edge" to "shadow", "sub_background" to "shaded", "sub_position" to "raised", "sub_bold" to "true", "sub_own_style" to "false")
        val st = SubtitleStyle.from { values[it].orEmpty() }
        assertEquals(0.065f, st.size)
        assertEquals(SubtitleStyle.Edge.SHADOW, st.edge)
        assertEquals(SubtitleStyle.Back.SHADED, st.background)
        assertEquals(0.14f, st.bottom)
        assertTrue(st.bold)
        assertFalse(st.ownStyles)
        // nothing stored: the defaults, the same as the rows'
        assertEquals(SubtitleStyle(), SubtitleStyle.from { AndroidCatalogue.defaults[it].orEmpty() })
    }

    @Test
    fun hdr10AndHdr10PlusAsDolbyVisionAreTwoSettingsNarrowedToTheSource() {
        // the Kodi add-on's 0.99.131: "HDR10 as Dolby Vision" and "HDR10+ as Dolby Vision" are separate rows
        val both = PlayerSetup(hdr10pToDv = true, hdr10ToDv = true)
        assertTrue(both.forSource(hdr10plus = true, dv = false).hdr10pToDv)
        assertFalse(both.forSource(hdr10plus = true, dv = false).dvFromHdr10)
        assertTrue(both.forSource(hdr10plus = false, dv = false).dvFromHdr10)
        assertFalse("a Dolby Vision source is left as it is", both.forSource(hdr10plus = false, dv = true).hdr10pToDv)
        val plusOnly = PlayerSetup(hdr10pToDv = true)
        assertFalse(plusOnly.forSource(hdr10plus = false, dv = false).hdr10pToDv)
        val hdr10Only = PlayerSetup(hdr10ToDv = true)
        assertFalse(hdr10Only.forSource(hdr10plus = true, dv = false).hdr10pToDv)
        assertTrue(hdr10Only.forSource(hdr10plus = false, dv = false).hdr10pToDv)
    }
}

