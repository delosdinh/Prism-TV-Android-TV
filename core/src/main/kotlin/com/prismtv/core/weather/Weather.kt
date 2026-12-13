package com.prismtv.core.weather

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.arr
import com.prismtv.core.net.double
import com.prismtv.core.net.fetch
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The kinds of weather the symbols show (the skin's wx_* pictures, the launcher's WeatherKind). */
enum class WeatherKind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

/** A day of the forecast: its short name (Mon), its weather and its high and low in °C. */
data class WeatherDay(val name: String, val code: Int, val highC: Double, val lowC: Double)

/**
 * The weather now at [place] (a WMO weather code, as Open-Meteo gives it) and the days ahead, today first. The skin
 * read these from Kodi's weather add-on (Window(Weather).Property(Current.*, Day<n>.*)); Android has none, so Prism
 * TV asks Open-Meteo (free, no account), as the launcher does.
 */
data class Weather(
    val tempC: Double,
    val code: Int,
    val isDay: Boolean,
    val place: String,
    val days: List<WeatherDay> = emptyList(),
) {
    val kind: WeatherKind get() = WeatherWords.kind(code)

    /** The sky in words ("Partly Cloudy"), as the Control Centre's card shows it. */
    val conditions: String get() = WeatherWords.conditions(code, isDay)

    /** The days after today (the Control Centre's card shows the next two, as the skin's Day1 and Day2). */
    val ahead: List<WeatherDay> get() = days.drop(1)
}

/** Where the weather is for: a place picked in Settings, or the one the internet connection says. */
data class WeatherPlace(val name: String, val lat: Double, val lon: Double, val area: String = "") {
    /** What a pick list shows: the place and its region and country. */
    val title: String get() = if (area.isEmpty()) name else "$name, $area"

    /** As Settings keeps it (setting [WeatherWords.PLACE]). */
    val stored: String
        get() = buildJsonObject {
            put("name", name)
            put("lat", lat)
            put("lon", lon)
            put("area", area)
        }.toString()

    companion object {
        /** A place as Settings keeps it; null for Automatic, Off or anything unreadable. */
        fun of(stored: String): WeatherPlace? {
            val o = parseJson(stored).obj ?: return null
            val lat = o["lat"].double ?: return null
            val lon = o["lon"].double ?: return null
            return WeatherPlace(o["name"].str, lat, lon, o["area"].str)
        }
    }
}

object WeatherWords {
    /** Settings › System › Android TV › Weather: "" (Automatic, from the internet connection), "off", or a place. */
    const val PLACE = "weather_place"
    const val OFF = "off"

    /** Temperature: Automatic (the box's country: Fahrenheit in the US and a few others), Celsius or Fahrenheit. */
    const val UNIT = "weather_unit"

    /** Where Fahrenheit is the everyday unit (the launcher's list). */
    private val FAHRENHEIT_LANDS = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")

    fun fahrenheit(unit: String, country: String = Locale.getDefault().country): Boolean = when (unit) {
        "c" -> false
        "f" -> true
        else -> country.uppercase() in FAHRENHEIT_LANDS
    }

    /** A temperature as shown: whole degrees in the unit, with the degree sign (the skin's "$INFO[...]°"). */
    fun degrees(celsius: Double, fahrenheit: Boolean): String =
        "${(if (fahrenheit) celsius * 9.0 / 5.0 + 32.0 else celsius).roundToInt()}°"

    fun kind(code: Int): WeatherKind = when (code) {
        0 -> WeatherKind.CLEAR
        1, 2 -> WeatherKind.PARTLY
        3 -> WeatherKind.CLOUDY
        45, 48 -> WeatherKind.FOG
        in 51..57 -> WeatherKind.DRIZZLE
        in 61..67, in 80..82 -> WeatherKind.RAIN
        in 71..77, 85, 86 -> WeatherKind.SNOW
        in 95..99 -> WeatherKind.STORM
        else -> WeatherKind.CLOUDY
    }

    /** The sky in words (the launcher's: "Sunny" by day, "Clear" at night). */
    fun conditions(code: Int, isDay: Boolean): String = when (kind(code)) {
        WeatherKind.CLEAR -> if (isDay) "Sunny" else "Clear"
        WeatherKind.PARTLY -> if (code == 1) (if (isDay) "Mostly Sunny" else "Mostly Clear") else "Partly Cloudy"
        WeatherKind.CLOUDY -> "Cloudy"
        WeatherKind.FOG -> "Fog"
        WeatherKind.DRIZZLE -> "Drizzle"
        WeatherKind.RAIN -> if (code in 80..82) "Showers" else "Rain"
        WeatherKind.SNOW -> "Snow"
        WeatherKind.STORM -> "Thunderstorms"
    }

    /** "Mon" for a date of Open-Meteo's ("2026-12-14"); "" for anything else. */
    fun dayName(date: String): String = runCatching {
        LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
    }.getOrDefault("")

    /** Open-Meteo's forecast answer, for [place]'s name; null without the weather now. */
    fun parse(json: String?, place: String): Weather? {
        val root = parseJson(json).obj ?: return null
        val now = root["current"].obj ?: return null
        val temp = now["temperature_2m"].double ?: return null
        val code = now["weather_code"].int ?: return null
        val daily = root["daily"].obj
        val dates = daily?.get("time").arr
        val codes = daily?.get("weather_code").arr
        val highs = daily?.get("temperature_2m_max").arr
        val lows = daily?.get("temperature_2m_min").arr
        val days = dates.indices.mapNotNull { i ->
            val high = highs.getOrNull(i).double ?: return@mapNotNull null
            val low = lows.getOrNull(i).double ?: return@mapNotNull null
            WeatherDay(dayName(dates[i].str), codes.getOrNull(i).int ?: 3, high, low)
        }
        return Weather(temp, code, (now["is_day"].int ?: 1) == 1, place, days)
    }

    /** Open-Meteo's place search answer: up to eight places, each with its region and country. */
    fun places(json: String?): List<WeatherPlace> = parseJson(json).obj?.get("results").objs.mapNotNull { o ->
        val lat = o["latitude"].double ?: return@mapNotNull null
        val lon = o["longitude"].double ?: return@mapNotNull null
        val name = o["name"].str.ifEmpty { return@mapNotNull null }
        val area = listOf(o["admin1"].str, o["country"].str).filter { it.isNotEmpty() && it != name }.distinct().joinToString(", ")
        WeatherPlace(name, lat, lon, area)
    }.take(8)

    /** The internet connection's place (ipapi.co, else ipwho.is): its city and where it is. */
    fun located(json: String?): WeatherPlace? {
        val o = parseJson(json).obj ?: return null
        if (o["error"].str == "true" || o["success"].str == "false") return null
        val lat = o["latitude"].double ?: return null
        val lon = o["longitude"].double ?: return null
        return WeatherPlace(o["city"].str, lat, lon)
    }
}

/**
 * Asks Open-Meteo for the weather (kept half an hour, as the launcher) and for places by name, and finds the internet
 * connection's place (kept a day). Blocking: call it off the main thread. Nothing here is logged: a place is private.
 */
class WeatherSource(private val http: Http, private val cache: Cache, private val clock: () -> Long = System::currentTimeMillis) {
    /** The weather at [place] now and for the next days; null when it can't be had (nor an older answer). */
    fun at(place: WeatherPlace): Weather? {
        val url = withQuery(
            FORECAST,
            mapOf(
                "latitude" to "%.3f".format(Locale.ROOT, place.lat), "longitude" to "%.3f".format(Locale.ROOT, place.lon),
                "current" to "temperature_2m,weather_code,is_day",
                "daily" to "weather_code,temperature_2m_max,temperature_2m_min",
                "forecast_days" to DAYS, "timezone" to "auto",
            ),
        )
        val body = cache.fetch("weather:$url", KEPT_MS, clock()) { http.get(url).takeIf { it.ok }?.body }
        return WeatherWords.parse(body, place.name)
    }

    /** Places called [name] (Open-Meteo's geocoding), the likeliest first. */
    fun search(name: String): List<WeatherPlace> {
        if (name.isBlank()) return emptyList()
        val url = withQuery(GEOCODE, mapOf("name" to name.trim(), "count" to 8, "language" to "en", "format" to "json"))
        return WeatherWords.places(http.get(url).takeIf { it.ok }?.body)
    }

    /** Where the internet connection says this box is (city level), else null. */
    fun located(): WeatherPlace? {
        val body = cache.fetch("weather:located", LOCATED_MS, clock()) {
            LOCATORS.firstNotNullOfOrNull { u -> http.get(u).takeIf { it.ok }?.body?.takeIf { WeatherWords.located(it) != null } }
        }
        return WeatherWords.located(body)
    }

    /** The weather for Settings' choice ([stored] as [WeatherWords.PLACE] keeps it): off, a place, or Automatic. */
    fun forChoice(stored: String): Weather? = when (stored) {
        WeatherWords.OFF -> null
        else -> (WeatherPlace.of(stored) ?: located())?.let(::at)
    }

    companion object {
        const val FORECAST = "https://api.open-meteo.com/v1/forecast"
        const val GEOCODE = "https://geocoding-api.open-meteo.com/v1/search"
        val LOCATORS = listOf("https://ipapi.co/json/", "https://ipwho.is/")
        const val KEPT_MS = 30L * 60 * 1000
        const val LOCATED_MS = 24L * 60 * 60 * 1000

        /** Today and the three days after it (the card shows two; a wider one three). */
        const val DAYS = 4
    }
}

/** Made-up weather for the debug build's pictures (no place of anyone's). */
object SampleWeather {
    val weather = Weather(
        21.4, 2, true, "Cupertino",
        listOf(
            WeatherDay("Sun", 2, 23.0, 12.0), WeatherDay("Mon", 0, 25.0, 13.0), WeatherDay("Tue", 61, 19.0, 11.0),
            WeatherDay("Wed", 3, 20.0, 10.0),
        ),
    )
}
