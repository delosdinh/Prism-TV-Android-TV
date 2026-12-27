package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DvDecodersTest {
    private val dolby = listOf("dv")
    private val hevc = listOf("hevc", "hevc.sw")
    private val av1 = listOf("av1")

    /** The decoders a video goes to, as the player's video renderer asks: Dolby Vision ones taking it, the base's, the rest. */
    private fun order(mode: DvMode, caps: BoxCaps, codecs: String, taking: List<String>, base: List<String>, pqFull: Boolean = false, dolbyOnly: Boolean = false) =
        DvDecoders.order(DvPlan.route(mode, caps), DvDecoders.hasOwnPicture(codecs, pqFull), dolbyOnly, taking, base, dolby - taking.toSet())

    private val tvDv = setOf(BoxCaps.Hdr.DOLBY_VISION, BoxCaps.Hdr.HDR10, BoxCaps.Hdr.HLG)
    private val box = BoxCaps(dvProfiles = setOf(5, 8, 10), tvHdr = tvDv)

    @Test
    fun theCodecsStringNamesTheProfileAndThePictureUnderneath() {
        assertEquals(8, DvDecoders.profile("dvhe.08.06"))
        assertEquals(10, DvDecoders.profile("dav1.10.06"))
        assertEquals(DvDecoders.HEVC, DvDecoders.baseMime("dvhe.08.06"))
        assertEquals(DvDecoders.HEVC, DvDecoders.baseMime("dvh1.08.06"))
        assertEquals(DvDecoders.AVC, DvDecoders.baseMime("dva1.09.05"))
        assertEquals(DvDecoders.AV1, DvDecoders.baseMime("dav1.10.06"))
        assertNull(DvDecoders.baseMime(null))
        assertNull(DvDecoders.baseMime("hvc1.2.4.L153"))
        assertTrue(DvDecoders.hasOwnPicture("dvhe.08.06", pqFullRange = false))
        assertTrue(DvDecoders.hasOwnPicture("dvhe.07.06", pqFullRange = false))
        assertFalse(DvDecoders.hasOwnPicture("dvhe.05.06", pqFullRange = false))
        assertTrue(DvDecoders.hasOwnPicture("dav1.10.06", pqFullRange = false))
        // 10.0: Dolby's own colours in a full-range PQ picture, none to show as it is
        assertFalse(DvDecoders.hasOwnPicture("dav1.10.06", pqFullRange = true))
    }

    @Test
    fun profile81GoesToTheDolbyVisionDecoderWhateverAndroidSaysOfTheTv() {
        // the TV listed with Dolby Vision
        assertEquals(listOf("dv", "hevc", "hevc.sw"), order(DvMode.AUTO, box, "dvhe.08.06", dolby, hevc))
        // Android lists nothing for the TV: Media3 alone took the HEVC decoder here (Trung, 20 Dec 2026)
        assertEquals(listOf("dv", "hevc", "hevc.sw"), order(DvMode.AUTO, box.copy(tvHdr = null), "dvhe.08.06", dolby, hevc))
        // "Dolby Vision as it is" with a TV Android lists as HDR10 only
        assertEquals(listOf("dv", "hevc", "hevc.sw"), order(DvMode.NATIVE, box.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)), "dvhe.08.06", dolby, hevc))
    }

    @Test
    fun theHdr10PictureFirstOnlyWhenAskedOrTheTvSaysNo() {
        assertEquals(listOf("hevc", "hevc.sw", "dv"), order(DvMode.HDR10, box, "dvhe.08.06", dolby, hevc))
        assertEquals(listOf("hevc", "hevc.sw", "dv"), order(DvMode.AUTO, box.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10)), "dvhe.08.06", dolby, hevc))
    }

    @Test
    fun av1DolbyVisionUsesTheAv1DecoderUnderneathNotHevc() {
        // a Dolby Vision decoder that takes profile 10
        assertEquals(listOf("dv", "av1"), order(DvMode.AUTO, box, "dav1.10.06", dolby, av1))
        // one that doesn't: the AV1 picture first, the Dolby Vision decoder only as the last try
        assertEquals(listOf("av1", "dv"), order(DvMode.AUTO, box, "dav1.10.06", emptyList(), av1))
        // asked for the HDR10 picture
        assertEquals(listOf("av1", "dv"), order(DvMode.HDR10, box, "dav1.10.06", dolby, av1))
    }

    @Test
    fun aPictureThatCantBeShownAsItIsGoesToDolbyVisionFirst() {
        assertEquals(listOf("dv", "hevc", "hevc.sw"), order(DvMode.HDR10, box, "dvhe.05.06", dolby, hevc))
        assertEquals(listOf("dv", "av1"), order(DvMode.HDR10, box, "dav1.10.06", dolby, av1, pqFull = true))
        // played again on the Dolby Vision decoders alone
        assertEquals(listOf("dv"), order(DvMode.AUTO, box, "dvhe.05.06", dolby, hevc, dolbyOnly = true))
        // a box with none: the HEVC decoder, then the player stops it in plain words
        assertEquals(hevc, DvDecoders.order(DvRoute.DOLBY_FIRST, false, true, emptyList(), hevc, emptyList()))
    }

    @Test
    fun streamInfoSaysWhyItPlayedAsHdr10() {
        assertEquals("the box has no Dolby Vision decoder", DvDecoders.whyHdr10(8, DvMode.AUTO, box.copy(dvProfiles = emptySet())))
        assertEquals("the box’s Dolby Vision decoder doesn’t take profile 10 (AV1)", DvDecoders.whyHdr10(10, DvMode.AUTO, box.copy(dvProfiles = setOf(5, 8))))
        assertEquals("Settings › Playback › Dolby Vision says HDR10 picture", DvDecoders.whyHdr10(8, DvMode.HDR10, box))
        assertEquals("Android says the TV doesn’t show Dolby Vision", DvDecoders.whyHdr10(8, DvMode.AUTO, box.copy(tvHdr = setOf(BoxCaps.Hdr.HDR10))))
        assertEquals("the Dolby Vision decoder didn’t start", DvDecoders.whyHdr10(8, DvMode.AUTO, box))
        val line = DvDecoders.logLine("dvhe.08.06", DvMode.AUTO, box.copy(tvHdr = null), "c2.vendor.hevc.decoder", asDolby = false, told = 8)
        assertEquals(
            "Dolby Vision dvhe.08.06: decoder c2.vendor.hevc.decoder, as the picture underneath, because the Dolby Vision decoder didn’t start" +
                " · TV (as Android says): doesn’t say · box's Dolby Vision profiles: 5, 8, 10 · setting: Auto (recommended)",
            line,
        )
    }

    @Test
    fun streamInfoNamesTheCodecUnderneathAndTheProfile() {
        assertEquals("HEVC", DvDecoders.baseName("dvhe.08.06"))
        assertEquals("HEVC", DvDecoders.baseName("dvh1.05.06"))
        assertEquals("AV1", DvDecoders.baseName("dav1.10.06"))
        assertEquals("AVC", DvDecoders.baseName("dva1.09.05"))
        assertNull(DvDecoders.baseName(null))
        val p = DvDecoders.Picture.HDR10
        assertEquals("8.1", DvDecoders.profileName(8, p))
        assertEquals("8.4", DvDecoders.profileName(8, DvDecoders.Picture.HLG))
        assertEquals("8.2", DvDecoders.profileName(8, DvDecoders.Picture.SDR))
        assertEquals("8", DvDecoders.profileName(8, null))
        assertEquals("10.1", DvDecoders.profileName(10, p))
        assertEquals("10", DvDecoders.profileName(10, null))
        assertEquals("9.2", DvDecoders.profileName(9, DvDecoders.Picture.SDR))
        assertEquals("7", DvDecoders.profileName(7, p))
        assertEquals("5", DvDecoders.profileName(5, p))
    }

    @Test
    fun theSetupCarriesTheModeAndWhatTheBoxSays() {
        val s = PlayerSetup.from({ if (it == DvMode.ID) "native" else "" }, box)
        assertEquals(DvMode.NATIVE, s.dvMode)
        assertEquals(setOf(5, 8, 10), s.dvCaps.dvProfiles)
        assertEquals(tvDv, s.dvCaps.tvHdr)
    }
}
