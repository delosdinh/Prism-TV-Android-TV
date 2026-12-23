package com.prismtv.tv

import com.prismtv.core.weather.SampleWeather
import com.prismtv.core.weather.Weather
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.weather.WeatherFocus
import com.prismtv.tv.weather.WeatherModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherModelTest {
    private val did = mutableListOf<String>()
    private var weather: Weather? = SampleWeather.weather
    private val model = WeatherModel(
        FocusMotion(), { weather }, { false }, { false },
        changePlace = { did += "change" }, refresh = { did += "refresh" },
        readAll = { place, text -> did += "read:$place:${text.take(13)}" }, close = { did += "close" },
    )

    private fun keys(vararg k: Nav) = k.forEach { model.onKey(it) }

    @Test
    fun theButtonsHighlightsAndTodayMoveAsTheSkinsDo() {
        model.open()
        assertEquals(WeatherFocus.CHANGE, model.focus)
        keys(Nav.RIGHT)
        assertEquals(WeatherFocus.REFRESH, model.focus)
        keys(Nav.RIGHT)                     // the two buttons go round
        assertEquals(WeatherFocus.CHANGE, model.focus)
        keys(Nav.OK)
        assertEquals(listOf("change"), did)
        keys(Nav.LEFT, Nav.OK)
        assertEquals("refresh", did.last())
        keys(Nav.UP)                        // Highlights; OK reads it all
        assertEquals(WeatherFocus.HIGHLIGHTS, model.focus)
        keys(Nav.OK)
        assertEquals("read:Cupertino:Partly Cloudy", did.last())
        keys(Nav.RIGHT)                     // Today; OK opens the hours, OK or Back closes them
        assertEquals(WeatherFocus.TODAY, model.focus)
        keys(Nav.OK)
        assertTrue(model.hoursOpen)
        keys(Nav.LEFT)
        assertEquals(WeatherFocus.TODAY, model.focus)
        keys(Nav.BACK)
        assertFalse(model.hoursOpen)
        assertFalse("close" in did)
        keys(Nav.LEFT)
        assertEquals(WeatherFocus.HIGHLIGHTS, model.focus)
        keys(Nav.DOWN, Nav.BACK)
        assertEquals("close", did.last())
    }

    @Test
    fun withoutHoursTodayCannotBeSelected() {
        weather = SampleWeather.weather.copy(hours = emptyList())
        model.open()
        keys(Nav.UP, Nav.RIGHT)
        assertEquals(WeatherFocus.HIGHLIGHTS, model.focus)
        weather = null
        keys(Nav.OK)
        assertTrue(did.isEmpty())
    }
}
