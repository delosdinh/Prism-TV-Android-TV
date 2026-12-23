package com.prismtv.core.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings › Sounds: what is heard and how loud (the add-on's sounds.py rules). */
class SoundsTest {
    private fun reader(vararg pairs: Pair<String, String>): (String) -> String? = mapOf(*pairs)::get

    @Test
    fun everyCueIsHeardByDefault() {
        Cue.entries.forEach { assertEquals(it, Sounds.pick(it, reader())) }
        assertEquals(0.5f, Sounds.volume(Cue.FocusSmall, reader()), 0.001f)
        assertEquals("ui_startup", Sounds.hello(reader()))
    }

    @Test
    fun interfaceSoundsOffIsSilence() {
        val off = reader(Sounds.ON to "false")
        Cue.entries.forEach { assertNull(Sounds.pick(it, off)) }
        assertNull(Sounds.hello(off))
    }

    @Test
    fun eachKindHasItsSwitch() {
        val r = reader(Sounds.KEYS to "false", Sounds.RESULT to "false")
        assertNull(Sounds.pick(Cue.Key, r))
        assertNull(Sounds.pick(Cue.Delete, r))
        assertNull(Sounds.pick(Cue.Error, r))
        assertEquals(Cue.Click, Sounds.pick(Cue.Click, r))
        assertEquals(Cue.Notify, Sounds.pick(Cue.Notify, r))
    }

    @Test
    fun withoutSoundsByFocusEveryMoveIsTheSmallTick() {
        val r = reader(Sounds.BY_FOCUS to "false")
        assertEquals(Cue.FocusSmall, Sounds.pick(Cue.FocusLarge, r))
        assertEquals(Cue.FocusSmall, Sounds.pick(Cue.FocusApp, r))
        assertEquals(Cue.FocusSmall, Sounds.pick(Cue.FocusKey, r))
        assertNull(Sounds.pick(Cue.FocusLarge, reader(Sounds.NAV to "false")))
    }

    @Test
    fun volumeAndStartUpFollowSettings() {
        assertEquals(0.3f, Sounds.volume(Cue.Click, reader(Sounds.VOLUME to "50")), 0.001f)
        assertEquals(0.1f, Sounds.level(reader(Sounds.VOLUME to "3")), 0.001f)
        assertEquals("ui_startup_crystal", Sounds.hello(reader(Sounds.HELLO to "crystal")))
        assertNull(Sounds.hello(reader(Sounds.HELLO to "off")))
    }
}
