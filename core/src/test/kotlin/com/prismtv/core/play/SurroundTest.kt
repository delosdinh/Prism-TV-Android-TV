package com.prismtv.core.play

import com.prismtv.core.settings.AndroidCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Playback › Formats sent as they are: Kodi's passthrough switches, shown only for what the HDMI takes. */
class SurroundTest {
    private val caps = BoxCaps(passthrough = listOf("Dolby Digital", "Dolby Digital Plus", "Dolby Atmos", "DTS"))

    private fun setup(vararg set: Pair<String, String>): PlayerSetup {
        val values = AndroidCatalogue.defaults + set.toMap()
        return PlayerSetup.from({ values[it] ?: "" }, caps)
    }

    @Test
    fun everyFormatGoesAsItIsByDefault() {
        val s = setup()
        assertTrue(s.passthrough)
        assertEquals(Surround.entries.toSet(), s.surround)
    }

    @Test
    fun aFormatSwitchedOffIsDecodedAndTheBuildChanges() {
        val off = setup(Surround.TRUEHD.id to "false", Surround.DTS_HD.id to "false")
        assertEquals(setOf(Surround.DOLBY_DIGITAL, Surround.DOLBY_DIGITAL_PLUS, Surround.DTS), off.surround)
        assertTrue(off.buildKey() != setup().buildKey())
    }

    @Test
    fun onlyTheFormatsTheHdmiTakesAreListed() {
        assertEquals("true", caps.answer(Surround.DOLBY_DIGITAL.cap))
        assertEquals("true", caps.answer(Surround.DOLBY_DIGITAL_PLUS.cap))
        assertEquals("false", caps.answer(Surround.TRUEHD.cap))
        assertEquals("true", caps.answer(Surround.DTS.cap))
        assertEquals("false", caps.answer(Surround.DTS_HD.cap))
        assertNull(caps.answer("cap.pt.nothing"))
        assertEquals("true", caps.answer(BoxCaps.PASSTHROUGH))
        assertFalse(BoxCaps().answer(Surround.DTS.cap) == "true")
    }

    @Test
    fun theMenuHasASwitchPerFormatWithItsDefault() {
        val menu = AndroidCatalogue.switchMenus.getValue(Surround.MENU)
        assertEquals(Surround.entries.map { it.id }, menu.switches.map { it.id })
        assertTrue(menu.switches.all { it.default && it.parent == Surround.entries.first { s -> s.id == it.id }.cap })
        Surround.entries.forEach { assertEquals("true", AndroidCatalogue.defaults[it.id]) }
    }
}
