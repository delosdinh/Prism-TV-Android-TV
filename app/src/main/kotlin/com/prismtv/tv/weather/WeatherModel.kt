package com.prismtv.tv.weather

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.weather.Weather
import com.prismtv.core.weather.WeatherPage
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** What has the focus on the Weather page (the skin's ids: 9100 Highlights, 9101 Today, 9001 Change Location, 2 Refresh). */
enum class WeatherFocus { HIGHLIGHTS, TODAY, CHANGE, REFRESH }

/**
 * The Weather page (the skin's MyWeather.xml, 0.49.0: Kodi's Weather window laid out after iOS 27's Weather app for a
 * TV). Opens on Change Location. Left and Right along the two buttons (round, a rail); Up from them to Highlights; Right
 * from Highlights to Today, OK there for Today by the hour (a card over the page; OK or Back closes it); OK on
 * Highlights reads the forecast in words in full. Back closes the page.
 */
class WeatherModel(
    private val motion: FocusMotion,
    private val weatherNow: () -> Weather?,
    private val fahrenheitNow: () -> Boolean,
    private val h24Now: () -> Boolean,
    /** Change Location: the weather's choices (Automatic, a place, none). */
    private val changePlace: () -> Unit,
    /** Refresh: the weather asked for again now. */
    private val refresh: () -> Unit,
    /** OK on Highlights: the words in full (the place, the forecast). */
    private val readAll: (String, String) -> Unit,
    private val close: () -> Unit,
) {
    var focus by mutableStateOf(WeatherFocus.CHANGE)
        private set

    /** Today by the hour is open over the page. */
    var hoursOpen by mutableStateOf(false)
        private set

    val weather: Weather? get() = weatherNow()
    val fahrenheit: Boolean get() = fahrenheitNow()
    val h24: Boolean get() = h24Now()

    /** Today can be selected while there are hours to show (the skin's pt.wxp.hours). */
    val hasHours: Boolean get() = (weather?.hours?.size ?: 0) > 1

    fun open() {
        focus = WeatherFocus.CHANGE
        hoursOpen = false
    }

    fun onKey(k: Nav): Boolean {
        if (hoursOpen) {
            if (k == Nav.BACK || k == Nav.OK) {
                hoursOpen = false
                motion.moved(0f, 0f)
            }
            return true
        }
        val to: WeatherFocus? = when (focus) {
            WeatherFocus.CHANGE, WeatherFocus.REFRESH -> when (k) {
                Nav.LEFT, Nav.RIGHT -> if (focus == WeatherFocus.CHANGE) WeatherFocus.REFRESH else WeatherFocus.CHANGE
                Nav.UP -> WeatherFocus.HIGHLIGHTS
                else -> null
            }
            WeatherFocus.HIGHLIGHTS -> when (k) {
                Nav.DOWN -> WeatherFocus.CHANGE
                Nav.RIGHT -> if (hasHours) WeatherFocus.TODAY else null
                else -> null
            }
            WeatherFocus.TODAY -> when (k) {
                Nav.LEFT -> WeatherFocus.HIGHLIGHTS
                Nav.DOWN -> WeatherFocus.CHANGE
                else -> null
            }
        }
        when {
            to != null -> {
                val (dx, dy) = when (k) {
                    Nav.LEFT -> -1f to 0f
                    Nav.RIGHT -> 1f to 0f
                    Nav.UP -> 0f to -1f
                    else -> 0f to 1f
                }
                focus = to
                motion.moved(dx, dy)
            }
            k == Nav.OK -> press()
            k == Nav.BACK -> close()
            k == Nav.UP || k == Nav.DOWN || k == Nav.LEFT || k == Nav.RIGHT -> motion.bumped(
                if (k == Nav.LEFT) -1f else if (k == Nav.RIGHT) 1f else 0f,
                if (k == Nav.UP) -1f else if (k == Nav.DOWN) 1f else 0f,
            )
            else -> Unit
        }
        return true
    }

    private fun press() {
        when (focus) {
            WeatherFocus.CHANGE -> changePlace()
            WeatherFocus.REFRESH -> refresh()
            WeatherFocus.HIGHLIGHTS -> weather?.let { readAll(it.place.ifEmpty { "Weather" }, WeatherPage.highlights(it, fahrenheit)) }
            WeatherFocus.TODAY -> if (hasHours) hoursOpen = true
        }
    }
}
