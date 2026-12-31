package com.prismtv.core.play

import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.key
import com.prismtv.core.sources.SourceFilters
import com.prismtv.core.sources.SourceFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** This TV and box (Trung, 23 Dec 2026): the report and the settings it suggests. */
class CapsCheckTest {
    private val defaults = mapOf(
        DvMode.ID to "auto", DvPlan.CONVERT_7 to "true", DvPlan.HDR10P_TO_DV to "false", DvPlan.DV_TO_HDR10P to "false",
        ToneMap.ID to "off", RateMatch.ID to "start_stop", PlayerSetup.BUF_MEMORY to "auto", PlayerSetup.BUF_AHEAD to "50",
        PlayerSetup.BUF_START to "2.5", PlayerSetup.BUF_STALL to "5", NetworkSetup.CACHE_ID to "off", NetworkSetup.CONNECTIONS_ID to "1",
    )

    private fun values(vararg changed: Pair<String, String>): (String) -> String = (defaults + changed).let { m -> { m[it] ?: "" } }

    /** The Shield on 23 Dec: Dolby Vision decoder, the TV says Dolby Vision and HDR10. */
    private val shield = BoxCaps(
        dvProfiles = setOf(4, 5, 8), tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10), refreshRates = listOf(23.976f, 24f, 50f, 59.94f, 60f),
        tunnelling = true, passthrough = listOf("Dolby Digital", "Dolby Digital Plus"), heapMb = 512,
        modes = listOf(ScreenMode(1, 3840, 2160, 60f), ScreenMode(2, 1920, 1080, 60f)), dovi = true,
    )

    @Test
    fun theReportSaysWhatTheBoxAndTvCanDoAndTheNetworksSpeed() {
        val r = CapsCheck.report(shield, values(NetworkSetup.CONNECTIONS_ID to "2"), CapsCheck.Net(312.4, 14), 9_000)
        val text = r.lines.joinToString("\n")
        assertTrue(text, text.contains("Dolby Vision decoder: profiles 4, 5, 8"))
        assertTrue(text, text.contains("HDR: Dolby Vision, HDR10"))
        assertTrue(text, text.contains("Picture: 3840 × 2160 · Refresh rates: 23.976, 24, 50, 59.94, 60 Hz"))
        assertTrue(text, text.contains("Speed: 312 Mbit/s down, 14 ms to answer. Enough for 4K remuxes."))
        // a Dolby Vision TV without HDR10+: HDR10+ as Dolby Vision; fast and roomy: the disk cache, and one connection
        // (two made big films start slower: 24 Dec 2026)
        assertEquals(listOf(DvPlan.HDR10P_TO_DV, NetworkSetup.CACHE_ID, NetworkSetup.CONNECTIONS_ID), r.suggestions.map { it.id })
        assertEquals("Off", r.suggestions[1].nowTitle)
        assertEquals("Auto", r.suggestions[1].suggestedTitle)
        assertEquals("Two", r.suggestions[2].nowTitle)
        assertEquals("One", r.suggestions[2].suggestedTitle)
        // already on one: nothing to suggest
        assertFalse(CapsCheck.report(shield, values(), CapsCheck.Net(312.4, 14), 9_000).suggestions.any { it.id == NetworkSetup.CONNECTIONS_ID })
    }

    @Test
    fun anAmlogicBoxIsToldToCheckItsOwnDolbyVisionOutput() {
        // the AM9 Pro, 24 Dec 2026: the TV said Dolby Vision, the box's own Dolby Vision mode was unset, the TV got HDR10
        val am9 = shield.copy(amlogic = true, dvProfiles = setOf(5, 8))
        val tip = "pick Standard under Dolby Vision mode"
        assertTrue(CapsCheck.report(am9, values(), null, null).lines.any { tip in it })
        assertFalse(CapsCheck.report(shield, values(), null, null).lines.any { tip in it })
        assertFalse(CapsCheck.report(am9.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)), values(), null, null).lines.any { tip in it })
    }

    @Test
    fun aBoxThatSwitchesTheTvItselfIsLeftToIt() {
        // the AM9 Pro, 24 Dec 2026: the box's own Automatic frame rate and Match frame rate both on, a 24 fps film at 60 Hz
        val am9 = shield.copy(amlogic = true, boxSwitches = true)
        val tip = "gives it a moment first"
        assertTrue(CapsCheck.report(am9, values(), null, null).lines.any { tip in it })
        assertFalse(CapsCheck.report(shield, values(), null, null).lines.any { tip in it })
        // and Match frame rate isn't suggested back on where the box switches
        val off = CapsCheck.report(am9, values(RateMatch.ID to RateMatch.OFF.stored), null, null)
        assertFalse(off.suggestions.any { it.id == RateMatch.ID })
    }

    @Test
    fun aTvThatHidesDolbyVisionIsExplainedAndHdrSettingsFollowWhatItTakes() {
        // the AM9 Pro on 23 Dec: Dolby Vision decoder, but the TV (through his HDMI switch) said HDR10 and HLG only
        val am9 = shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG), dvProfiles = setOf(5, 8))
        val r = CapsCheck.report(am9, values(DvMode.ID to "native"), CapsCheck.Net(90.0, 20), 2_000)
        val text = r.lines.joinToString("\n")
        assertTrue(text, text.contains("doesn’t say it takes it, so Dolby Vision films play in HDR10"))
        // and Dolby Vision with no HDR10 underneath hidden (24 Dec 2026; its own switch in Hide sources by format, 27 Dec)
        assertEquals(listOf(DvMode.ID, SourceFilters.HIDE_DV5), r.suggestions.map { it.id })
        // an HDR10+ TV with no Dolby Vision: Dolby Vision as HDR10+
        val plus = CapsCheck.report(am9.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HDR10_PLUS)), values(), null, null)
        assertTrue(plus.suggestions.any { it.id == DvPlan.DV_TO_HDR10P && it.suggested == "true" })
        // an SDR TV: HDR to SDR
        val sdr = CapsCheck.report(am9.copy(tvHdr = emptySet()), values(), null, null)
        assertTrue(sdr.suggestions.any { it.id == ToneMap.ID && it.suggested == ToneMap.AUTO.stored })
    }

    @Test
    fun withNoTvOnlyTheBoxAndNetworkAreSuggestedFor() {
        val noTv = shield.copy(tvHdr = null, modes = emptyList(), refreshRates = emptyList())
        val r = CapsCheck.report(noTv, values(DvMode.ID to "native", PlayerSetup.BUF_MEMORY to "384"), CapsCheck.Net(22.0, 40), null)
        val text = r.lines.joinToString("\n")
        assertTrue(text, text.contains("No TV is showing this box now"))
        assertTrue(text, text.contains("Enough for 1080p"))
        // no TV: Dolby Vision left as it is; the buffer fits the box's memory and the slow network
        assertEquals(listOf(PlayerSetup.BUF_MEMORY, PlayerSetup.BUF_AHEAD, PlayerSetup.BUF_START, PlayerSetup.BUF_STALL, SourceFilters.MAX_QUALITY), r.suggestions.map { it.id })
        assertEquals("384 MB", r.suggestions[0].nowTitle)
        assertEquals("120 s", r.suggestions[1].suggestedTitle)
        // the speed test that didn't answer
        assertTrue(CapsCheck.report(noTv, values(), CapsCheck.Net(null, null), null).lines.any { it.startsWith("Speed: couldn’t be measured") })
    }

    @Test
    fun androidsStandInScreenWithNoTvIsNotTakenForTheTv() {
        // the AM9 Pro on 23 Dec with the HDMI switch on the Shield: Android answered Dolby Vision, HDR10 and HLG for a stand-in
        // screen (his TV takes HDR10 and HLG); the HDMI plug said no TV
        val standIn = shield.copy(tvHdr = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG), dvProfiles = setOf(5, 8), tvConnected = false)
        val r = CapsCheck.report(standIn, values(DvMode.ID to "native"), CapsCheck.Net(272.0, 10), 9_000)
        val text = r.lines.joinToString("\n")
        assertTrue(text, text.contains("No TV is showing this box now"))
        assertTrue(text, !text.contains("HDR: Dolby Vision"))
        assertEquals(listOf(NetworkSetup.CACHE_ID), r.suggestions.map { it.id })
        assertEquals("No TV now", standIn.shortHdr())
        assertTrue(standIn.summary().startsWith("No TV is showing this box now."))
    }

    @Test
    fun theSummaryFitsOverTheButtonsAndTheReportComesInPages() {
        // his friend's photo, 23 Dec 2026: the whole report on one page was cut off ("THE NETWORK…")
        val r = CapsCheck.report(shield, values(), CapsCheck.Net(312.4, 14), 9_000)
        assertEquals(
            listOf(
                "Box: Dolby Vision 4, 5, 8 · 512 MB for Prism TV · 9 GB free", "TV: Dolby Vision, HDR10 · 3840 × 2160",
                "Network: 312 Mbit/s down · sources up to 187 Mbit/s first",
            ),
            r.summary,
        )
        assertEquals(listOf("The box", "The TV, as the box sees it", "The network"), r.sections.map { it.first })
        assertTrue(r.sections.all { it.second.isNotEmpty() && it.second.size <= 12 && it.second.none(String::isEmpty) })
        assertEquals(r.lines.count { it.isNotEmpty() }, r.sections.sumOf { it.second.size + 1 })
        // no TV: said in one line, and no picture size from a stand-in screen
        val standIn = shield.copy(tvConnected = false)
        assertEquals("TV: none is showing this box now", CapsCheck.report(standIn, values(), null, null).summary[1])
        assertEquals("Network: not measured (the speed test didn’t answer)", CapsCheck.report(standIn, values(), null, null).summary[2])
    }

    @Test
    fun theTvsDolbyVisionCanBeSaidByHandAndTheRowsForADolbyVisionTvHideWithout() {
        // his friend's TV (23 Dec 2026): HDR10 and HLG as Android reads it, through a soundbar
        val friend = shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG), dovi = true, dvProfiles = setOf(4, 5, 8))
        assertEquals("false", friend.answer(BoxCaps.TV_DOLBY))
        assertEquals("true", friend.withTvDolby(TvDolby.YES).answer(BoxCaps.TV_DOLBY))
        assertEquals("false", shield.withTvDolby(TvDolby.NO).answer(BoxCaps.TV_DOLBY))
        assertEquals(friend, friend.withTvDolby(TvDolby.AUTO))
        // no TV showing the box: nothing said by hand counts
        assertEquals("unknown", shield.copy(tvConnected = false, tvHdr = null).withTvDolby(TvDolby.YES).answer(BoxCaps.TV_DOLBY))
        // Profile 7 as 8.1 shows only while the TV may take Dolby Vision
        fun shown(caps: BoxCaps, told: String): Boolean {
            val v = values(TvDolby.ID to told)
            val c = caps.withTvDolby(told)
            val read: (String) -> String = { id -> c.answer(id) ?: v(id) }
            return AndroidCatalogue.tabs.first { it.name == "Playback" }.let { t ->
                AndroidCatalogue.shown(t, read).flatMap { it.second }.any { it.key == DvPlan.CONVERT_7 }
            }
        }
        val p7 = friend.copy(dvProfiles = setOf(4, 5, 8))
        assertFalse(shown(p7, TvDolby.AUTO))
        assertTrue(shown(p7, TvDolby.YES))
        // the report says what Android says and what Prism TV goes by
        val said = CapsCheck.report(friend, values(TvDolby.ID to TvDolby.YES), null, null)
        assertTrue(said.lines.any { it == "HDR: HDR10, HLG" })
        assertTrue(said.lines.any { it.startsWith("Dolby Vision: you’ve said the TV takes it") })
        assertTrue(said.summary[1], said.summary[1].contains("HLG (Dolby Vision as you said)"))
        assertTrue(CapsCheck.report(friend, values(), null, null).lines.any { it.contains("set The TV takes Dolby Vision to Yes") })
    }

    @Test
    fun whatTheCheckChangedIsKeptToPutBack() {
        val before = mapOf(NetworkSetup.CONNECTIONS_ID to "1", SourceFit.ID to "off")
        assertEquals(before, CapsCheck.undoOf(CapsCheck.undoText(before)))
        assertEquals(emptyMap<String, String>(), CapsCheck.undoOf(""))
        assertTrue(SourceFit.ID in CapsCheck.IDS && NetworkSetup.CONNECTIONS_ID in CapsCheck.IDS)
        // a slow-connection suggestion: the source order fitted to the speed when it was off
        val r = CapsCheck.report(shield, values(SourceFit.ID to SourceFit.OFF), CapsCheck.Net(30.0, 20), null)
        assertTrue(r.suggestions.any { it.id == SourceFit.ID && it.suggested == SourceFit.MEASURED })
    }

    @Test
    fun theConnectionIsNamedAndWeakWiFiIsWarnedOf() {
        val wifi = CapsCheck.Link(wired = false, signalDbm = -74, linkMbps = 144, mhz = 2437)
        val r = CapsCheck.report(shield, values(), CapsCheck.Net(80.0, 20, wifi), 2_000)
        val text = r.lines.joinToString("\n")
        assertTrue(text, text.contains("Connection: Wi-Fi 2.4 GHz, link 144 Mbit/s, signal -74 dBm (weak). Wi-Fi like this often can’t hold a 4K remux"))
        assertTrue(r.summary.joinToString("\n"), r.summary.any { it.startsWith("Network: 80 Mbit/s down · Wi-Fi 2.4 GHz (weak for 4K)") })
        val good = CapsCheck.Link(wired = false, signalDbm = -52, linkMbps = 866, mhz = 5180)
        val fine = CapsCheck.report(shield, values(), CapsCheck.Net(300.0, 10, good), 2_000)
        assertTrue(fine.lines.any { it == "Connection: Wi-Fi 5 GHz, link 866 Mbit/s, signal -52 dBm (good)." })
        val wired = CapsCheck.report(shield, values(), CapsCheck.Net(300.0, 10, CapsCheck.Link(wired = true)), 2_000)
        assertTrue(wired.lines.any { it == "Connection: wired (Ethernet)." })
        assertTrue(wired.summary.any { it.startsWith("Network: 300 Mbit/s down · wired") })
    }

    @Test
    fun aTvWithoutDolbyVisionA1080pTvASlowLinkAndPlainSurroundGetTheirSuggestions() {
        // no Dolby Vision on the TV: only Dolby Vision with no HDR10 underneath is hidden, never all of it
        val am9 = shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG), dvProfiles = setOf(5, 8))
        val suggested = CapsCheck.report(am9, values(), null, null).suggestions
        val dv = suggested.single { it.id == SourceFilters.HIDE_DV5 }
        assertEquals("true", dv.suggested)
        assertEquals("On", dv.suggestedTitle)
        assertEquals("Off", dv.nowTitle)
        assertFalse(suggested.any { it.id == SourceFilters.HIDE_DV })
        // already hiding all of it: left alone
        assertFalse(CapsCheck.report(am9, values(SourceFilters.HIDE_DV to "true"), null, null).suggestions.any { it.id == SourceFilters.HIDE_DV5 })
        // AV1 and VVC on a box that can't decode them itself (the Kodi add-on's 0.99.126); unknown decoders: nothing
        val noAv1 = CapsCheck.report(shield.copy(videoDecoders = setOf("HEVC", "AVC", "VP9")), values(), null, null)
        assertTrue(noAv1.suggestions.any { it.id == SourceFilters.HIDE_AV1 && it.suggested == "true" })
        assertTrue(noAv1.suggestions.any { it.id == SourceFilters.HIDE_VVC })
        assertTrue(noAv1.lines.any { it == "Video it decodes itself: HEVC, VP9, AVC" })
        val av1 = CapsCheck.report(shield.copy(videoDecoders = setOf("AV1", "HEVC")), values(), null, null)
        assertFalse(av1.suggestions.any { it.id == SourceFilters.HIDE_AV1 })
        assertFalse(CapsCheck.report(shield, values(), null, null).suggestions.any { it.id == SourceFilters.HIDE_AV1 || it.id == SourceFilters.HIDE_VVC })
        // a 1080p TV: no 4K sources
        val hd = shield.copy(modes = listOf(ScreenMode(2, 1920, 1080, 60f)))
        assertTrue(CapsCheck.report(hd, values(), null, null).suggestions.any { it.id == SourceFilters.MAX_QUALITY && it.suggested == "1080p" })
        assertFalse(CapsCheck.report(shield, values(), CapsCheck.Net(300.0, 10), null).suggestions.any { it.id == SourceFilters.MAX_QUALITY })
        // a slow link: the same
        assertTrue(CapsCheck.report(shield, values(), CapsCheck.Net(18.0, 30), null).suggestions.any { it.id == SourceFilters.MAX_QUALITY && it.suggestedTitle == "1080p" })
        // Surround AAC for soundbars turned off on a box that can do it: back on, as Dolby Digital Plus
        val encoder = shield.copy(encoder = true)
        val sound = CapsCheck.report(encoder, values(AudioConvert.ID to "off"), null, null).suggestions.single { it.id == AudioConvert.ID }
        assertEquals(AudioConvert.EAC3.stored, sound.suggested)
        assertFalse(CapsCheck.report(encoder, values(AudioConvert.ID to "eac3"), null, null).suggestions.any { it.id == AudioConvert.ID })
        assertTrue(SourceFilters.HIDE_DV5 in CapsCheck.IDS && SourceFilters.MAX_QUALITY in CapsCheck.IDS && AudioConvert.ID in CapsCheck.IDS)
    }

    @Test
    fun matchResolutionIsRecommendedByTheKindOfTv() {
        // Trung, 31 Dec 2026: off for a cheap TV with a good box, on for a high-end TV
        fun tip(caps: BoxCaps, vararg v: Pair<String, String>) =
            CapsCheck.report(caps, values(*v), null, null).suggestions.firstOrNull { it.id == ResolutionMatch.ID }
        val bright = shield.copy(tvPeakNits = 800f, shield = false)
        assertEquals("true", tip(bright)?.suggested)
        assertTrue(tip(bright)!!.why.startsWith("The TV states up to 800 nits in HDR"))
        assertTrue(CapsCheck.report(bright, values(), null, null).lines.contains("HDR brightness the TV states: up to 800 nits."))
        assertEquals(null, tip(bright, ResolutionMatch.ID to "true"))
        // an OLED's black, whatever its peak; the Shield's note
        val oled = shield.copy(tvPeakNits = null, tvBlackNits = 0.0047f, shield = true)
        assertEquals("true", tip(oled)?.suggested)
        assertTrue(tip(oled)!!.why.endsWith("its AI upscaling is then left out for those videos."))
        // a dim one, a TV with no HDR and a 1080p TV: off, said only when it is on
        val dim = shield.copy(tvPeakNits = 350f)
        assertEquals(null, tip(dim))
        assertEquals("false", tip(dim, ResolutionMatch.ID to "true")?.suggested)
        assertEquals("false", tip(shield.copy(tvHdr = emptySet()), ResolutionMatch.ID to "true")?.suggested)
        val tv1080 = shield.copy(modes = listOf(ScreenMode(1, 1920, 1080, 60f), ScreenMode(2, 1280, 720, 60f)), tvPeakNits = 900f)
        assertEquals("false", tip(tv1080, ResolutionMatch.ID to "true")?.suggested)
        assertEquals(null, tip(shield.copy(tvPeakNits = null, tvBlackNits = 0.005f)))
        // it states nothing (his OLED, 31 Dec 2026): 100 or 120 Hz and Dolby Vision or HDR10+ on, neither off, one no tip
        assertEquals(null, tip(shield))
        assertEquals(null, tip(shield, ResolutionMatch.ID to "true"))
        val fast = shield.copy(modes = shield.modes + ScreenMode(3, 3840, 2160, 120f))
        assertEquals("true", tip(fast)?.suggested)
        assertTrue(tip(fast)!!.why.startsWith("The TV takes 100 or 120 Hz and Dolby Vision or HDR10+"))
        assertEquals(null, tip(fast.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10))))
        assertEquals("false", tip(shield.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG)), ResolutionMatch.ID to "true")?.suggested)
        assertTrue(CapsCheck.report(shield, values(), null, null).lines.contains("HDR brightness: the TV doesn’t state it."))
        assertTrue(ResolutionMatch.ID in CapsCheck.IDS)
        // Android's stand-in for a TV that states nothing
        assertEquals(null, BoxCaps.statedPeak(500f, 500f, 0f))
        assertEquals(null, BoxCaps.statedPeak(0f, 0f, 0f))
        assertEquals(500f, BoxCaps.statedPeak(500f, 300f, 0.05f))
        assertEquals(null, BoxCaps.statedBlack(0f))
    }
}
