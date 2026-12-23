package com.prismtv.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherPageTest {
    private val w = SampleWeather.weather

    @Test
    fun eachDaysBarIsSetAgainstTheWeeksCoolestAndWarmest() {
        val bars = WeatherPage.bars(w)
        assertEquals(7, bars.size)
        // the week runs 9..26 °C: Thursday's low is the coolest, Saturday's high the warmest
        assertEquals(0f, bars[4].start, 0.001f)
        assertEquals(1f, bars[6].start + bars[6].width, 0.001f)
        // colours by temperature: 9 °C is stop 5 (rounded), 26 °C stop 8
        assertEquals(5, bars[4].from)
        assertEquals(8, bars[6].to)
        assertEquals(0, WeatherPage.stop(-30.0))
        assertEquals(12, WeatherPage.stop(50.0))
        // "now" (21.4) on today's bar
        assertEquals((21.4f - 9f) / 17f, WeatherPage.nowAt(w), 0.001f)
        assertEquals("L:12°   H:23°", WeatherPage.lowHigh(w, false))
    }

    @Test
    fun theTilesWordsAreTheAddOns() {
        assertEquals("Low", WeatherPage.uvWords(2.0))
        assertEquals("Very High", WeatherPage.uvWords(9.0))
        assertEquals("No protection needed", WeatherPage.uvNote(1.0))
        assertEquals("Feels cooler than it is.", WeatherPage.feelsNote(20.2, 21.4))
        assertEquals("About the same as it is.", WeatherPage.feelsNote(21.0, 21.4))
        assertEquals("NE", WeatherPage.compass(45))
        assertEquals("N", WeatherPage.compass(355))
        assertEquals("NNE", WeatherPage.compass(20))
        assertEquals("", WeatherPage.compass(null))
        assertEquals(45f, WeatherPage.turn("NE"), 0f)
        assertEquals("2.4 mm", WeatherPage.rain(2.4, false))
        assertEquals("6 mm", WeatherPage.rain(6.0, false))
        assertEquals(9, WeatherPage.speed(14.0, true))
    }

    @Test
    fun timesAreTheBoxsTwelveOrTwentyFourHours() {
        assertEquals("6:12 am", WeatherPage.clock("2026-12-13T06:12", false))
        assertEquals("7:48 pm", WeatherPage.clock("2026-12-13T19:48", false))
        assertEquals("12:05 am", WeatherPage.clock("2026-12-13T00:05", false))
        assertEquals("19:48", WeatherPage.clock("2026-12-13T19:48", true))
        assertEquals("", WeatherPage.clock("", true))
        assertEquals("Now", WeatherPage.hour("2026-12-13T14:00", true, false))
        assertEquals("3 pm", WeatherPage.hour("2026-12-13T15:00", false, false))
        assertEquals("12 pm", WeatherPage.hour("2026-12-13T12:00", false, false))
        assertEquals("15:00", WeatherPage.hour("2026-12-13T15:00", false, true))
    }

    @Test
    fun theHighlightsSayNowTodayTheWindAndTheNextDays() {
        val text = WeatherPage.highlights(w, false)
        assertTrue(text, text.startsWith("Partly Cloudy now and 21°."))
        assertTrue(text, "Today: partly cloudy, a high of 23° and a low of 12°, with a 10% chance of rain." in text)
        assertTrue(text, "Wind from the north-east at 14 km/h, gusting to 27." in text)
        assertTrue(text, "Tomorrow: sunny, 13° to 25°." in text)
        assertTrue(text, "Tuesday: rain, 11° to 19°, 70% chance of rain." in text)
    }

    @Test
    fun theWholeForecastIsReadFromOpenMeteo() {
        val json = """
            {"current":{"temperature_2m":18.0,"apparent_temperature":16.5,"relative_humidity_2m":71,"weather_code":61,"is_day":1,
                        "wind_speed_10m":20.5,"wind_direction_10m":200,"wind_gusts_10m":41.0},
             "hourly":{"time":["2026-12-13T14:00","2026-12-13T15:00"],"temperature_2m":[18.0,17.2],"weather_code":[61,63],
                       "precipitation_probability":[80,90],"is_day":[1,1],"uv_index":[2.5,1.0]},
             "daily":{"time":["2026-12-13"],"weather_code":[61],"temperature_2m_max":[20.0],"temperature_2m_min":[14.0],
                      "precipitation_probability_max":[90],"precipitation_sum":[12.3],"uv_index_max":[4.0],
                      "sunrise":["2026-12-13T04:45"],"sunset":["2026-12-13T18:40"]}}
        """.trimIndent()
        val got = WeatherWords.parse(json, "Town")!!
        assertEquals(16.5, got.feelsC!!, 0.0)
        assertEquals(71, got.humidity)
        assertEquals(200, got.windDeg)
        assertEquals("SSW", WeatherPage.compass(got.windDeg))
        assertEquals(2.5, got.uv!!, 0.0)
        assertEquals(2, got.hours.size)
        assertEquals(90, got.hours[1].rainChance)
        val d = got.days.single()
        assertEquals(90, d.rainChance)
        assertEquals(12.3, d.rainMm!!, 0.0)
        assertEquals("4:45 am", WeatherPage.clock(d.sunrise, false))
    }
}
