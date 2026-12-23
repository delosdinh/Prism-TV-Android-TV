package com.prismtv.tv

import com.prismtv.tv.player.PlayerModel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The paused screen's length, as Kodi prints Player.Duration(h:mm) (an unknown format, so its guess). */
class PausedLengthTest {
    @Test
    fun underAnHourIsMinutesAndSeconds() {
        assertEquals("45:00", PlayerModel.kodiLength(45 * 60_000L))
        assertEquals("02:00", PlayerModel.kodiLength(120_400L))
        assertEquals("00:09", PlayerModel.kodiLength(9_999L))
    }

    @Test
    fun fromAnHourIsHoursMinutesAndSeconds() {
        assertEquals("01:00:00", PlayerModel.kodiLength(3_600_000L))
        assertEquals("01:52:03", PlayerModel.kodiLength((1 * 3600 + 52 * 60 + 3) * 1000L))
        assertEquals("10:05:00", PlayerModel.kodiLength((10 * 3600 + 5 * 60) * 1000L))
    }
}
