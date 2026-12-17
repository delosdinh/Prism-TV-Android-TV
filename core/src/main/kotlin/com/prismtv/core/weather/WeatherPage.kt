package com.prismtv.core.weather

import kotlin.math.roundToInt

/**
 * What the Weather page needs worked out (the add-on's weather_page.py, there for the skin, which cannot do sums):
 * where each day's low-to-high bar starts and how long it is against the week's coolest and warmest, where "now"
 * sits on today's, the UV index's words, the "feels like" sentence, tidy wind, rain and sun texts, and the forecast
 * in words for the Highlights card (the Bureau wrote those for the add-on; Open-Meteo gives none, so they are made
 * from its numbers here).
 */
object WeatherPage {
    /** A day's bar: where it starts and how long it is (parts of the week's span), and its colours' stops. */
    data class Bar(val start: Float, val width: Float, val from: Int, val to: Int)

    /** The colours of a day's bar follow its temperatures (like iOS): thirteen stops, 5 °C apart, from -15 °C. */
    const val BAR_FIRST = -15
    const val BAR_STEP = 5
    const val BAR_STOPS = 13

    /** Which colour stop a temperature (°C) is nearest: 0 (-15 and colder) to 12 (45 and hotter). */
    fun stop(celsius: Double): Int = ((celsius - BAR_FIRST) / BAR_STEP).roundToInt().coerceIn(0, BAR_STOPS - 1)

    private fun span(w: Weather): Pair<Double, Double> {
        val known = w.days.flatMap { listOf(it.lowC, it.highC) } + w.tempC
        val coolest = known.minOrNull() ?: 0.0
        val warmest = known.maxOrNull() ?: 0.0
        return coolest to maxOf(1.0, warmest - coolest)
    }

    /** Each day's bar (today's runs through "now" too); at least 5 % long, as the skin's. */
    fun bars(w: Weather): List<Bar> {
        val (coolest, span) = span(w)
        return w.days.mapIndexed { n, d ->
            val lo = if (n == 0) minOf(d.lowC, w.tempC) else d.lowC
            val hi = if (n == 0) maxOf(d.highC, w.tempC) else d.highC
            val start = ((lo - coolest) / span).toFloat().coerceIn(0f, 0.95f)
            val end = ((hi - coolest) / span).toFloat().coerceIn(0.05f, 1f)
            Bar(start, maxOf(0.05f, end - start), minOf(stop(lo), stop(hi)), maxOf(stop(lo), stop(hi)))
        }
    }

    /** Where "now" sits on the week's span (today's dot), 0..1. */
    fun nowAt(w: Weather): Float {
        val (coolest, span) = span(w)
        return ((w.tempC - coolest) / span).toFloat().coerceIn(0f, 1f)
    }

    /** Today's low and high for the top of the page ("L:13°   H:24°"), "now" counted in. */
    fun lowHigh(w: Weather, fahrenheit: Boolean): String {
        val today = w.days.firstOrNull() ?: return ""
        return "L:" + WeatherWords.degrees(minOf(today.lowC, w.tempC), fahrenheit) + "   H:" + WeatherWords.degrees(maxOf(today.highC, w.tempC), fahrenheit)
    }

    fun uvWords(uv: Double): String = when {
        uv < 3 -> "Low"
        uv < 6 -> "Moderate"
        uv < 8 -> "High"
        uv < 11 -> "Very High"
        else -> "Extreme"
    }

    fun uvNote(uv: Double): String = if (uv >= 3) "Sun protection recommended" else "No protection needed"

    /** Where the UV index sits on its scale (0..11 and over), 0..1. */
    fun uvAt(uv: Double): Float = (minOf(uv, 11.0) / 11.0).toFloat().coerceIn(0f, 1f)

    fun feelsNote(feels: Double, now: Double): String = when {
        feels - now >= 1 -> "Feels warmer than it is."
        now - feels >= 1 -> "Feels cooler than it is."
        else -> "About the same as it is."
    }

    private val POINTS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** Where the wind comes from, as a compass point (NNE); "" without one. */
    fun compass(degrees: Int?): String = degrees?.let { POINTS[((it % 360 + 360) % 360 * 16 + 180) / 360 % 16] } ?: ""

    /** The point's turn on the compass (0 for N, 22.5 for NNE...). */
    fun turn(point: String): Float = POINTS.indexOf(point).takeIf { it >= 0 }?.let { it * 22.5f } ?: 0f

    private val WIND_WORDS = mapOf(
        "N" to "the north", "NNE" to "the north-north-east", "NE" to "the north-east", "ENE" to "the east-north-east",
        "E" to "the east", "ESE" to "the east-south-east", "SE" to "the south-east", "SSE" to "the south-south-east",
        "S" to "the south", "SSW" to "the south-south-west", "SW" to "the south-west", "WSW" to "the west-south-west",
        "W" to "the west", "WNW" to "the west-north-west", "NW" to "the north-west", "NNW" to "the north-north-west",
    )

    /** A speed in the unit (km/h, or mph with Fahrenheit), whole. */
    fun speed(kmh: Double, imperial: Boolean): Int = (if (imperial) kmh / 1.609344 else kmh).roundToInt()

    fun speedUnit(imperial: Boolean): String = if (imperial) "mph" else "km/h"

    /** Rain in the unit: "2.4 mm" (or inches with Fahrenheit). */
    fun rain(mm: Double, imperial: Boolean): String =
        if (imperial) "%.2f in".format(java.util.Locale.ROOT, mm / 25.4).replace(".00 in", " in") else "%s mm".format(trim(mm))

    private fun trim(v: Double): String = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else "%.1f".format(java.util.Locale.ROOT, v)

    /** "4:45 am" (or "4:45" with the box's 24 hours) for a time of the place ("2026-12-13T04:45"); "" otherwise. */
    fun clock(iso: String, h24: Boolean): String {
        val t = iso.substringAfter('T', "")
        val h = t.substringBefore(':').toIntOrNull() ?: return ""
        val m = t.substringAfter(':', "").take(2).toIntOrNull() ?: return ""
        return if (h24) "%d:%02d".format(h, m) else "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "am" else "pm")
    }

    /** An hour's name for Today by the hour: "Now" first, then "3 pm" (or "15:00"). */
    fun hour(iso: String, first: Boolean, h24: Boolean): String {
        if (first) return "Now"
        val h = iso.substringAfter('T', "").substringBefore(':').toIntOrNull() ?: return ""
        return if (h24) "%d:00".format(h) else "%d %s".format(if (h % 12 == 0) 12 else h % 12, if (h < 12) "am" else "pm")
    }

    /** The forecast in words for the Highlights card: now, today, the wind, then the next two days. */
    fun highlights(w: Weather, fahrenheit: Boolean): String {
        fun deg(c: Double) = WeatherWords.degrees(c, fahrenheit)
        val out = mutableListOf<String>()
        out += "${w.conditions} now and ${deg(w.tempC)}" + (w.feelsC?.takeIf { (it - w.tempC).let { d -> d >= 2 || d <= -2 } }?.let { ", feeling like ${deg(it)}" } ?: "") + "."
        w.days.firstOrNull()?.let { d ->
            val chance = d.rainChance?.takeIf { it >= 10 }?.let { ", with a $it% chance of rain" } ?: ""
            out += "Today: ${WeatherWords.conditions(d.code, true).lowercase()}, a high of ${deg(maxOf(d.highC, w.tempC))} and a low of ${deg(minOf(d.lowC, w.tempC))}$chance."
        }
        val point = compass(w.windDeg)
        w.windKmh?.takeIf { it >= 1 && point.isNotEmpty() }?.let { kmh ->
            val gust = w.gustKmh?.takeIf { it >= kmh + 10 }?.let { ", gusting to ${speed(it, fahrenheit)}" } ?: ""
            out += "Wind from ${WIND_WORDS.getValue(point)} at ${speed(kmh, fahrenheit)} ${speedUnit(fahrenheit)}$gust."
        }
        w.uv?.takeIf { it >= 3 }?.let { out += "UV index ${it.roundToInt()} (${uvWords(it).lowercase()}): sun protection recommended." }
        w.days.drop(1).take(2).forEachIndexed { i, d ->
            val name = if (i == 0) "Tomorrow" else d.name.let { DAY_NAMES[it] ?: it }
            val chance = d.rainChance?.takeIf { it >= 30 }?.let { ", $it% chance of rain" } ?: ""
            out += "$name: ${WeatherWords.conditions(d.code, true).lowercase()}, ${deg(d.lowC)} to ${deg(d.highC)}$chance."
        }
        return out.joinToString(" ")
    }

    private val DAY_NAMES = mapOf(
        "Mon" to "Monday", "Tue" to "Tuesday", "Wed" to "Wednesday", "Thu" to "Thursday", "Fri" to "Friday",
        "Sat" to "Saturday", "Sun" to "Sunday",
    )
}
