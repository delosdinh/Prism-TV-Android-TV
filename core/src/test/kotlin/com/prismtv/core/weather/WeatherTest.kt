package com.prismtv.core.weather

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
    private val forecast = """
        {"current":{"temperature_2m":21.6,"weather_code":2,"is_day":0},
         "daily":{"time":["2026-12-13","2026-12-14","2026-12-15"],"weather_code":[2,61,0],
                  "temperature_2m_max":[24.1,19.5,26.0],"temperature_2m_min":[13.2,11.0,14.4]}}
    """.trimIndent()

    private class Asked(val answers: (String) -> HttpAnswer) : Http {
        val urls = mutableListOf<String>()
        override fun get(url: String, headers: Map<String, String>): HttpAnswer = answers(url).also { urls += url }
    }

    @Test
    fun theForecastGivesTheWeatherNowAndTheDaysAhead() {
        val w = WeatherWords.parse(forecast, "Somewhere")!!
        assertEquals(21.6, w.tempC, 0.0)
        assertFalse(w.isDay)
        assertEquals("Partly Cloudy", w.conditions)
        assertEquals(WeatherKind.PARTLY, w.kind)
        assertEquals(listOf("Sun", "Mon", "Tue"), w.days.map { it.name })
        // the card shows the days after today, as the skin's Day1 and Day2
        assertEquals(listOf("Mon", "Tue"), w.ahead.map { it.name })
        assertEquals(WeatherKind.RAIN, WeatherWords.kind(w.ahead[0].code))
        assertNull(WeatherWords.parse("{}", "x"))
        assertNull(WeatherWords.parse("not json", "x"))
    }

    @Test
    fun degreesAreWholeInTheUnitChosenOrTheCountrysOwn() {
        assertEquals("22°", WeatherWords.degrees(21.6, false))
        assertEquals("71°", WeatherWords.degrees(21.6, true))
        assertEquals("-3°", WeatherWords.degrees(-2.6, false))
        assertTrue(WeatherWords.fahrenheit("", "US"))
        assertFalse(WeatherWords.fahrenheit("", "AU"))
        assertTrue(WeatherWords.fahrenheit("f", "AU"))
        assertFalse(WeatherWords.fahrenheit("c", "US"))
        assertEquals("Sunny", WeatherWords.conditions(0, true))
        assertEquals("Clear", WeatherWords.conditions(0, false))
        assertEquals("Showers", WeatherWords.conditions(81, true))
        assertEquals("Thunderstorms", WeatherWords.conditions(95, true))
    }

    @Test
    fun aPlaceIsKeptAsSettingsKeepsItAndPlacesComeFromTheSearch() {
        val p = WeatherPlace("Springfield", -27.5, 153.0, "Somewhere, Country")
        assertEquals(p, WeatherPlace.of(p.stored))
        assertNull(WeatherPlace.of(""))
        assertNull(WeatherPlace.of(WeatherWords.OFF))
        val found = WeatherWords.places(
            """{"results":[{"name":"Springfield","latitude":39.8,"longitude":-89.6,"admin1":"Illinois","country":"United States"},
                {"name":"Springfield","latitude":-27.6,"longitude":152.9,"admin1":"Queensland","country":"Australia"},
                {"latitude":1,"longitude":2}]}""",
        )
        assertEquals(listOf("Springfield, Illinois, United States", "Springfield, Queensland, Australia"), found.map { it.title })
        assertTrue(WeatherWords.places("{}").isEmpty())
    }

    @Test
    fun automaticTemperaturesFollowThePlacesCountryNotOnlyTheBoxs() {
        // his AM9 Pro (set to the United States) showed 67° beside the launcher's 19° (21 Dec 2026)
        val found = WeatherWords.places("""{"results":[{"name":"Springfield","latitude":-27.6,"longitude":152.9,"country":"Australia","country_code":"AU"}]}""")
        assertEquals("AU", found.single().country)
        assertEquals(found.single(), WeatherPlace.of(found.single().stored))
        val here = WeatherWords.located("""{"city":"Springfield","latitude":-27.6,"longitude":152.9,"country_code":"au"}""")
        assertEquals("AU", here?.country)
        // a place kept before countries were kept still reads, with none
        assertEquals("", WeatherPlace.of("""{"name":"Springfield","lat":1.0,"lon":2.0,"area":""}""")?.country)
        assertFalse(WeatherWords.fahrenheit("", here!!.country))
    }

    @Test
    fun theSourceKeepsTheForecastHalfAnHourAndFindsTheConnectionsPlaceOnceADay() {
        var now = 1_000_000L
        val http = Asked { url ->
            when {
                url.startsWith(WeatherSource.FORECAST) -> HttpAnswer(200, forecast)
                url.startsWith("https://ipapi.co") -> HttpAnswer(429, "")
                url.startsWith("https://ipwho.is") -> HttpAnswer(200, """{"success":true,"city":"Town","latitude":-27.47,"longitude":153.02}""")
                else -> HttpAnswer(404, "")
            }
        }
        val source = WeatherSource(http, MemoryCache(), clock = { now })
        val w = source.forChoice("")!!
        assertEquals("Town", w.place)
        assertTrue(http.urls.any { it.contains("latitude=-27.470") && it.contains("forecast_days=7") })
        val asked = http.urls.size
        source.forChoice("")
        assertEquals(asked, http.urls.size)
        now += WeatherSource.KEPT_MS + 1
        source.forChoice("")
        assertEquals(asked + 1, http.urls.size)
        // a place picked: its own name; off: nothing asked
        assertEquals("Springfield", source.forChoice(WeatherPlace("Springfield", 1.0, 2.0).stored)!!.place)
        val before = http.urls.size
        assertNull(source.forChoice(WeatherWords.OFF))
        assertEquals(before, http.urls.size)
    }

    @Test
    fun aPlaceIsLookedForInTheMenusLanguage() {
        val http = Asked { HttpAnswer(200, """{"results":[{"name":"München","latitude":48.14,"longitude":11.58,"country_code":"DE","admin1":"Bayern"}]}""") }
        val source = WeatherSource(http, MemoryCache())
        assertEquals("München", source.search("Munich", "de").single().name)
        assertTrue(http.urls.last().contains("language=de"))
        source.search("Munich")
        assertTrue(http.urls.last().contains("language=en"))
    }
}
