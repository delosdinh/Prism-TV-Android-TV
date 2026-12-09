package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from the Kodi add-on's tests (tests/test_v09999.py, test_v099104.py). */
class AutoLookTest {
    @Test
    fun theClockTimesTheWeatherTellsAreRead() {
        assertEquals(4 * 60 + 45, AutoLook.minutes("4:45am"))
        assertEquals(18 * 60 + 34, AutoLook.minutes("6:34pm"))
        assertEquals(18 * 60 + 34, AutoLook.minutes("6:34 PM"))
        assertEquals(18 * 60 + 34, AutoLook.minutes("18:34"))
        assertEquals(5 * 60 + 7, AutoLook.minutes("05.07"))
        assertEquals(10, AutoLook.minutes("12:10am"))
        assertEquals(12 * 60 + 10, AutoLook.minutes("12:10pm"))
        for (text in listOf("", null, "soon", "25:00", "6:75", "13:00pm", "0:30am")) assertNull(text, AutoLook.minutes(text))
    }

    @Test
    fun sunriseAndSunsetComeFromTheWeatherOrAreSevenAndSeven() {
        assertEquals(285 to 1114, AutoLook.sun(285, 1114))
        assertEquals(420 to 1140, AutoLook.RISE to AutoLook.SET)
        assertEquals(AutoLook.RISE to AutoLook.SET, AutoLook.sun(null, null))
        assertEquals(AutoLook.RISE to AutoLook.SET, AutoLook.sun(285, null))
        assertEquals(AutoLook.RISE to AutoLook.SET, AutoLook.sun(19 * 60, 6 * 60))
        assertEquals(0 to 1080, AutoLook.sun(0, 1080))      // midnight is a time like any other
    }

    @Test
    fun automaticIsLightFromSunriseToSunsetAndDarkOutside() {
        assertEquals(Appearance.DARK, AutoLook.look(284, 285, 1114))
        assertEquals(Appearance.LIGHT, AutoLook.look(285, 285, 1114))
        assertEquals(Appearance.LIGHT, AutoLook.look(1113, 285, 1114))
        assertEquals(Appearance.DARK, AutoLook.look(1114, 285, 1114))
        assertEquals(Appearance.DARK, AutoLook.look(0, 285, 1114))
        assertEquals(Appearance.DARK, AutoLook.look(23 * 60 + 59, 285, 1114))
        assertEquals(Appearance.LIGHT, AutoLook.resolve(SystemColour.AUTOMATIC, 12 * 60, 285, 1114))
        assertEquals(Appearance.DARK, AutoLook.resolve(SystemColour.AUTOMATIC, 22 * 60, 285, 1114))
        // a colour chosen by hand is itself
        assertEquals(Appearance.LIGHT, AutoLook.resolve(SystemColour.LIGHT, 22 * 60))
        assertEquals(Appearance.BALANCED, AutoLook.resolve(SystemColour.BALANCED, 12 * 60))
        assertEquals(Appearance.DARK, AutoLook.resolve(SystemColour.DARK, 12 * 60))
        // 7 am and 7 pm when the weather tells nothing (test_v099104)
        assertEquals(Appearance.DARK, AutoLook.look(6 * 60 + 59))
        assertEquals(Appearance.LIGHT, AutoLook.look(7 * 60))
        assertEquals(Appearance.DARK, AutoLook.look(19 * 60))
    }

    @Test
    fun theClockChangesTheColourOnlyAtAQuietMoment() {
        assertEquals(5, AutoLook.IDLE_SECONDS)
        assertTrue(AutoLook.quiet(homeInFront = true, overlayShown = false, playing = false, idleSeconds = 30, screensaver = false))
        assertFalse(AutoLook.quiet(true, false, false, 4, false))      // the remote is in use
        assertFalse(AutoLook.quiet(true, false, true, 30, false))      // music under Home
        assertFalse(AutoLook.quiet(true, false, false, 30, true))      // ending a screensaver can switch the TV on
        assertFalse(AutoLook.quiet(true, true, false, 30, false))      // a pop-up or a page over Home
        assertFalse(AutoLook.quiet(false, false, false, 30, false))    // not Home
    }
}
