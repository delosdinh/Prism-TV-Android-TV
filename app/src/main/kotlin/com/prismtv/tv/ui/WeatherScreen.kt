package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.weather.Weather
import com.prismtv.core.weather.WeatherKind
import com.prismtv.core.weather.WeatherPage
import com.prismtv.core.weather.WeatherWords
import com.prismtv.design.components.PText
import com.prismtv.tv.weather.WeatherFocus
import com.prismtv.tv.weather.WeatherModel
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// The skin's Weather page (gen_skin.weather_window, 0.49.0; 1080p px / 2 = dp): a sky for the kind of weather behind
// everything; at the left the place, a large temperature, the sky and today's low and high over the Highlights card;
// in the middle the 7-day card; at the right the tiles (wind with a compass, UV, feels like, humidity, rain, the sun's
// times); Change Location and Refresh at the foot, where the weather is from on the right.

private val CARD = Color(10, 24, 60, 88)
private val CARD_LIT = Color(70, 96, 150, 104)
private val RAIN_BLUE = Color(0xFF7FD4FF)
private val CARD_SHAPE = RoundedCornerShape(17.dp)

/** A day's bar by temperature: one colour per 5 °C from -15 °C (gen_weather_art.TEMPS). */
private val TEMPS = listOf(
    Color(128, 96, 224), Color(96, 116, 236), Color(72, 144, 246), Color(70, 172, 250), Color(80, 200, 240),
    Color(92, 214, 204), Color(122, 220, 150), Color(190, 224, 100), Color(245, 214, 82), Color(255, 176, 62),
    Color(255, 128, 52), Color(245, 84, 62), Color(214, 54, 84),
)
private val UV_SCALE = listOf(Color(70, 200, 90), Color(240, 220, 60), Color(255, 150, 40), Color(240, 60, 60), Color(190, 80, 230))

/** Each kind's sky (gen_weather_art.SKIES): top, middle and the deep colour the lower half settles into, and its light. */
private class Sky(val top: Color, val mid: Color, val deep: Color, val sun: Float = 0f, val moon: Float = 0f, val flash: Float = 0f)

private fun skyOf(kind: WeatherKind, day: Boolean): Sky = when (kind) {
    WeatherKind.CLEAR -> if (day) Sky(Color(54, 122, 214), Color(96, 160, 232), Color(38, 86, 178), sun = 1f)
    else Sky(Color(8, 14, 38), Color(22, 34, 76), Color(16, 28, 70), moon = 1f)
    WeatherKind.PARTLY -> if (day) Sky(Color(70, 118, 196), Color(104, 150, 216), Color(40, 84, 172), sun = 0.8f)
    else Sky(Color(12, 18, 42), Color(30, 42, 82), Color(18, 30, 70), moon = 0.7f)
    WeatherKind.CLOUDY -> Sky(Color(84, 98, 124), Color(106, 120, 144), Color(60, 76, 108))
    WeatherKind.DRIZZLE -> Sky(Color(78, 92, 116), Color(98, 112, 134), Color(56, 70, 98))
    WeatherKind.RAIN -> Sky(Color(60, 72, 94), Color(82, 96, 118), Color(46, 60, 88))
    WeatherKind.STORM -> Sky(Color(26, 30, 44), Color(46, 54, 74), Color(26, 34, 54), flash = 0.6f)
    WeatherKind.SNOW -> Sky(Color(140, 152, 170), Color(164, 174, 190), Color(82, 98, 128))
    WeatherKind.FOG -> Sky(Color(150, 158, 168), Color(168, 174, 182), Color(92, 104, 124))
}

private fun mix(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
)

/** The sky's colour down the screen (gen_weather_art.sky without its clouds): top to middle, then into the deep colour. */
private fun skyAt(s: Sky, y: Float): Color {
    val a = (y / 0.42f).coerceIn(0f, 1f)
    val up = mix(s.top, s.mid, a)
    var b = ((y - 0.26f) / 0.62f).coerceIn(0f, 1f)
    b = b * b * (3 - 2 * b)
    return mix(up, s.deep, b)
}

@Composable
fun WeatherScreen(model: WeatherModel) {
    val w = model.weather
    val f = model.fahrenheit
    val sky = skyOf(w?.kind ?: WeatherKind.PARTLY, w?.isDay ?: true)
    Box(Modifier.fillMaxSize()) {
        SkyPicture(sky)
        if (w != null) {
            Head(w, f)
            Highlights(model.focus == WeatherFocus.HIGHLIGHTS, w, f)
            Forecast(model, w, f)
            Tiles(w, f, model.h24)
            PText(
                "Open-Meteo  ·  Updated ${WeatherPage.clock(timeOf(w.at), model.h24)}", 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.6f),
                Modifier.offset(360.dp, 495.dp).width(555.dp).height(24.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.End,
            )
        } else {
            PText(
                "No weather yet. Change Location picks its place.", 15.5.sp, FontWeight.SemiBold, Color.White,
                Modifier.offset(45.dp, 60.dp).width(560.dp),
            )
        }
        WeatherPill("Change Location", model.focus == WeatherFocus.CHANGE, 45.dp, 130.dp)
        WeatherPill("Refresh", model.focus == WeatherFocus.REFRESH, 182.dp, 90.dp)
        AnimatedVisibility(model.hoursOpen && w != null, enter = fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.96f), exit = fadeOut(tween(180))) {
            if (w != null) Hours(w, f, model.h24)
        }
    }
}

/** "HH:mm" of [ms] in the box's time, as the place's times are written ("2026-12-13T15:04"). */
private fun timeOf(ms: Long): String =
    if (ms <= 0L) "" else java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.ROOT).format(java.util.Date(ms))

@Composable
private fun SkyPicture(s: Sky) {
    val stops = (0..12).map { i -> (i / 12f).let { y -> y to skyAt(s, y) } }.toTypedArray()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = stops)))
    // the sun's or moon's glow, high in the middle; a storm's flash at the left
    val light = maxOf(s.sun, s.moon)
    if (light > 0f) {
        val reach = if (s.sun > 0f) 0.30f else 0.16f
        val strength = light * (if (s.sun > 0f) 0.85f else 0.45f)
        Glow(Color(255, 250, 235), 0.52f, -0.02f, reach, strength)
    }
    if (s.flash > 0f) Glow(Color(150, 160, 200), 0.30f, 0.16f, 0.20f, 0.55f * s.flash)
}

/** A soft round light (a Gaussian, as the sky's halo): centre at [cx] of the width and [cy] of the height. */
@Composable
private fun Glow(colour: Color, cx: Float, cy: Float, reach: Float, strength: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.height * reach * 2.2f
        val stops = (0..8).map { i -> (i / 8f).let { t -> t to colour.copy(alpha = strength * exp(-(t * 2.2f) * (t * 2.2f))) } }.toTypedArray()
        drawCircle(Brush.radialGradient(colorStops = stops, center = Offset(size.width * cx, size.height * cy), radius = r), r, Offset(size.width * cx, size.height * cy))
    }
}

@Composable
private fun Head(w: Weather, f: Boolean) {
    val shadow = true
    Box(Modifier.offset(45.dp, 35.dp).width(280.dp)) {
        PText(w.place, 23.sp, FontWeight.Bold, Color.White, Modifier.fillMaxWidth().height(30.dp), align = TextAlign.Center, shadow = shadow, raw = true)
        PText(
            WeatherWords.degrees(w.tempC, f), 75.sp, FontWeight.Light, Color.White,
            Modifier.offset(5.dp, 31.dp).fillMaxWidth().height(100.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.Center, shadow = shadow,
        )
        PText(w.conditions, 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(0.dp, 134.dp).fillMaxWidth().height(23.dp), align = TextAlign.Center, shadow = shadow, sense = "weather")
        PText(WeatherPage.lowHigh(w, f), 15.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.9f), Modifier.offset(0.dp, 157.dp).fillMaxWidth().height(22.dp), align = TextAlign.Center, shadow = shadow)
    }
}

/** A card of the page: an even dark veil that takes the sky's colour; in focus a lighter veil with a white rim. */
@Composable
private fun Card(x: Dp, y: Dp, width: Dp, height: Dp, title: String, focused: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier
            .offset(x, y)
            .size(width, height)
            .clip(CARD_SHAPE)
            .background(if (focused) CARD_LIT else CARD)
            .then(if (focused) Modifier.border(1.dp, Color.White.copy(alpha = 0.92f), CARD_SHAPE) else Modifier),
    ) {
        PText(title, 10.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.65f), Modifier.offset(15.dp, 9.dp).width(width - 30.dp).height(16.dp), letterSpacing = 0.6.sp)
        content()
    }
}

@Composable
private fun Highlights(focused: Boolean, w: Weather, f: Boolean) {
    Card(45.dp, 250.dp, 280.dp, 228.dp, "HIGHLIGHTS", focused) {
        if (focused) {
            PText("OK TO READ ALL", 10.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(115.dp, 9.dp).width(150.dp).height(16.dp), align = TextAlign.End, letterSpacing = 0.6.sp)
        }
        PText(
            WeatherPage.highlights(w, f), 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.95f),
            Modifier.offset(15.dp, 31.dp).width(250.dp).height(186.dp), maxLines = 10, lineHeight = 18.5.sp,
        )
    }
}

@Composable
private fun Forecast(model: WeatherModel, w: Weather, f: Boolean) {
    val bars = WeatherPage.bars(w)
    val now = WeatherPage.nowAt(w)
    val barX = 181.dp
    val barW = 65.dp
    Card(345.dp, 40.dp, 300.dp, 438.dp, "7-DAY FORECAST") {
        w.days.take(7).forEachIndexed { n, d ->
            Box(Modifier.offset(0.dp, 32.dp + 57.dp * n).fillMaxWidth().height(57.dp)) {
                if (n == 0 && model.hasHours) {
                    val lit by animateFloatAsState(if (model.focus == WeatherFocus.TODAY) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "wxToday")
                    if (lit > 0.01f) {
                        Box(Modifier.offset(5.dp, (-1).dp).size(290.dp, 55.dp).graphicsLayer { alpha = lit }.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0x38 / 255f)))
                    }
                }
                val rain = d.rainChance?.takeIf { it >= 10 }
                PText(if (n == 0) "Today" else d.name, 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 0.dp).width(75.dp).height(53.dp).wrapContentHeight(Alignment.CenterVertically))
                WeatherGlyph(WeatherWords.kind(d.code), true, 26.dp, Color.White, Modifier.offset(93.dp, if (rain == null) 14.5.dp else 8.dp))
                if (rain != null) PText("$rain%", 11.sp, FontWeight.Medium, RAIN_BLUE, Modifier.offset(81.dp, 33.dp).width(50.dp).height(15.dp), align = TextAlign.Center)
                val lo = if (n == 0) minOf(d.lowC, w.tempC) else d.lowC
                val hi = if (n == 0) maxOf(d.highC, w.tempC) else d.highC
                PText(WeatherWords.degrees(lo, f), 15.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0x8C / 255f), Modifier.offset(128.dp, 0.dp).width(45.dp).height(53.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.End)
                // the week's span, and the day's stretch of it in its temperatures' colours
                Box(Modifier.offset(barX, 24.5.dp).size(barW, 4.dp).clip(CircleShape).background(Color(10, 24, 64, 0x3A)))
                bars.getOrNull(n)?.let { b ->
                    val colours = TEMPS.subList(b.from, b.to + 1).let { if (it.size == 1) it + it else it }
                    Box(Modifier.offset(barX + barW * b.start, 24.5.dp).size(barW * b.width, 4.dp).clip(CircleShape).background(Brush.horizontalGradient(colours)))
                }
                if (n == 0) NowDot(Modifier.offset(barX - 5.dp + barW * now, 21.5.dp))
                PText(WeatherWords.degrees(hi, f), 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(250.dp, 0.dp).width(38.dp).height(53.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.End)
                if (n < 6) Box(Modifier.offset(15.dp, 55.dp).size(270.dp, 0.5.dp).background(Color.White.copy(alpha = 0x24 / 255f)))
                if (n == 0 && model.focus == WeatherFocus.TODAY) {
                    PText("OK FOR HOURS", 10.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(150.dp, (-23).dp).width(135.dp).height(16.dp), align = TextAlign.End, letterSpacing = 0.6.sp)
                }
            }
        }
    }
}

/** The "now" mark on a bar: a white dot in a dark ring (gen_weather_art.dot). */
@Composable
private fun NowDot(modifier: Modifier) {
    Box(modifier.size(10.dp).clip(CircleShape).background(Color(16, 34, 78, 235)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun Tiles(w: Weather, f: Boolean, h24: Boolean) {
    val rx = 665.dp
    val half = 121.5.dp
    val soft = Color.White.copy(alpha = 0xD9 / 255f)
    val point = WeatherPage.compass(w.windDeg)
    val unit = WeatherPage.speedUnit(f)
    Card(rx, 40.dp, 250.dp, 125.dp, "WIND") {
        val rows = listOf(
            "Wind" to (w.windKmh?.let { "${WeatherPage.speed(it, f)} $unit" } ?: ""),
            "Gusts" to (w.gustKmh?.let { "${WeatherPage.speed(it, f)} $unit" } ?: ""),
            "Direction" to point,
        )
        rows.forEachIndexed { k, (name, value) ->
            PText(name, 13.5.sp, FontWeight.Medium, Color.White, Modifier.offset(15.dp, 31.dp + 28.dp * k).width(75.dp).height(26.dp).wrapContentHeight(Alignment.CenterVertically))
            PText(value, 13.5.sp, FontWeight.Medium, Color(0xFFBFE0FF), Modifier.offset(50.dp, 31.dp + 28.dp * k).width(85.dp).height(26.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.End)
            if (k < 2) Box(Modifier.offset(15.dp, 58.dp + 28.dp * k).size(120.dp, 0.5.dp).background(Color.White.copy(alpha = 0x24 / 255f)))
        }
        Compass(Modifier.offset(143.dp, 17.dp), point, w.windKmh?.let { WeatherPage.speed(it, f) }, unit)
    }
    Card(rx, 172.dp, half, 98.dp, "UV INDEX") {
        w.uv?.let { uv ->
            PText("${uv.toInt()}", 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 26.dp).width(40.dp).height(31.dp).wrapContentHeight(Alignment.CenterVertically))
            PText(WeatherPage.uvWords(uv), 11.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(48.dp, 32.dp).width(68.dp).height(20.dp).wrapContentHeight(Alignment.CenterVertically))
            Box(Modifier.offset(15.dp, 62.dp).size(91.5.dp, 4.dp).clip(CircleShape).background(Brush.horizontalGradient(UV_SCALE)))
            NowDot(Modifier.offset(10.dp + 91.5.dp * WeatherPage.uvAt(uv), 59.dp))
            PText(WeatherPage.uvNote(uv), 11.sp, FontWeight.Medium, soft, Modifier.offset(15.dp, 69.dp).width(98.dp).height(27.dp), maxLines = 2, lineHeight = 13.sp)
        }
    }
    Card(rx + half + 7.dp, 172.dp, half, 98.dp, "FEELS LIKE") {
        w.feelsC?.let { feels ->
            PText(WeatherWords.degrees(feels, f), 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 26.dp).width(90.dp).height(31.dp).wrapContentHeight(Alignment.CenterVertically))
            PText(WeatherPage.feelsNote(feels, w.tempC), 11.sp, FontWeight.Medium, soft, Modifier.offset(15.dp, 61.dp).width(98.dp).height(33.dp), maxLines = 2, lineHeight = 13.sp)
        }
    }
    Card(rx, 277.dp, half, 98.dp, "HUMIDITY") {
        w.humidity?.let { PText("$it%", 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 26.dp).width(90.dp).height(31.dp).wrapContentHeight(Alignment.CenterVertically)) }
    }
    val today = w.days.firstOrNull()
    Card(rx + half + 7.dp, 277.dp, half, 98.dp, "RAIN") {
        today?.rainMm?.let { mm ->
            PText(WeatherPage.rain(mm, f), 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 26.dp).width(95.dp).height(31.dp).wrapContentHeight(Alignment.CenterVertically))
            PText("today", 11.sp, FontWeight.Medium, soft, Modifier.offset(15.dp, 57.dp).width(98.dp).height(15.dp))
        }
        today?.rainChance?.let { PText("$it% chance", 11.sp, FontWeight.Medium, RAIN_BLUE, Modifier.offset(15.dp, 74.dp).width(98.dp).height(15.dp)) }
    }
    Card(rx, 382.dp, 250.dp, 96.dp, "SUNRISE AND SUNSET") {
        PText("Sunrise", 11.sp, FontWeight.Medium, soft, Modifier.offset(15.dp, 29.dp).width(100.dp).height(15.dp))
        PText(WeatherPage.clock(today?.sunrise.orEmpty(), h24), 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(15.dp, 45.dp).width(115.dp).height(35.dp).wrapContentHeight(Alignment.CenterVertically))
        PText("Sunset", 11.sp, FontWeight.Medium, soft, Modifier.offset(135.dp, 29.dp).width(100.dp).height(15.dp))
        PText(WeatherPage.clock(today?.sunset.orEmpty(), h24), 26.sp, FontWeight.SemiBold, Color.White, Modifier.offset(135.dp, 45.dp).width(115.dp).height(35.dp).wrapContentHeight(Alignment.CenterVertically))
    }
}

/**
 * The wind's compass (gen_weather_art.dial / needle): a ring of fine ticks, heavier every 30°, with N, E, S and W; the
 * needle points from where the wind comes (its dot) to where it goes (its head); the speed in the middle.
 */
@Composable
private fun Compass(modifier: Modifier, point: String, speed: Int?, unit: String) {
    Box(modifier.size(96.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val c = size.width / 2f
            for (k in 0 until 120) {
                if (k % 30 == 0) continue
                val ang = Math.toRadians(k * 3.0)
                val major = k % 10 == 0
                val r0 = c * (if (major) 0.76f else 0.80f)
                val r1 = c * 0.93f
                drawLine(
                    Color.White.copy(alpha = if (major) 150 / 255f else 84 / 255f),
                    Offset(c + sin(ang).toFloat() * r0, c - cos(ang).toFloat() * r0),
                    Offset(c + sin(ang).toFloat() * r1, c - cos(ang).toFloat() * r1),
                    strokeWidth = if (major) 1.5.dp.toPx() else 1.dp.toPx(),
                )
            }
            drawCircle(Color(10, 24, 60, 70), c * 0.5f, Offset(c, c))
        }
        if (point.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize().rotate(WeatherPage.turn(point))) {
                val c = size.width / 2f
                val stroke = 2.3.dp.toPx()
                drawLine(Color.White, Offset(c, c * 0.14f), Offset(c, c * 0.46f), stroke, StrokeCap.Round)
                drawCircle(Color.White, c * 0.075f, Offset(c, c * 0.12f))
                drawLine(Color.White, Offset(c, c * 1.54f), Offset(c, c * 1.80f), stroke, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(c, c * 1.95f)
                    lineTo(c - c * 0.085f, c * 1.76f)
                    lineTo(c + c * 0.085f, c * 1.76f)
                    close()
                }
                drawPath(head, Color.White)
            }
        }
        val letter = Color.White.copy(alpha = 0.7f)
        listOf(Triple("N", 38.dp, 1.dp), Triple("S", 38.dp, 82.dp), Triple("E", 80.dp, 41.5.dp), Triple("W", (-4).dp, 41.5.dp)).forEach { (l, x, y) ->
            PText(l, 9.sp, FontWeight.SemiBold, letter, Modifier.offset(x, y).width(20.dp).height(13.dp), align = TextAlign.Center)
        }
        if (speed != null) {
            PText("$speed", 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(23.dp, 32.dp).width(50.dp).height(19.dp), align = TextAlign.Center)
            PText(unit, 9.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.8f), Modifier.offset(23.dp, 49.dp).width(50.dp).height(13.dp), align = TextAlign.Center)
        }
    }
}

/** Change Location and Refresh (the skin's pills: glass at rest, white with dark words in focus, a little larger). */
@Composable
private fun WeatherPill(text: String, focused: Boolean, x: Dp, width: Dp) {
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "wxPill")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "wxPillLit")
    Box(
        Modifier
            .offset(x, 493.dp)
            .size(width, 28.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.18f + 0.77f * lit)),
        contentAlignment = Alignment.Center,
    ) {
        PText(text, 13.5.sp, FontWeight.Medium, if (focused) Color(0xFF1C1C1E) else Color.White, align = TextAlign.Center)
    }
}

/**
 * Today by the hour (the skin's prismtv-hours.xml, 0.59.0): a card over the dimmed page, like the iOS Weather app's
 * hourly card: a small heading and a hairline, then for each of eight hours its time, symbol, chance of rain and
 * temperature. OK or Back closes it.
 */
@Composable
private fun Hours(w: Weather, f: Boolean, h24: Boolean) {
    val col = 86.dp
    val pad = 22.dp
    val width = pad * 2 + col * 8
    Box(Modifier.fillMaxSize().background(Color(4, 6, 12, 0xCC)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width, 178.dp).clip(CARD_SHAPE).background(Color(16, 22, 40, 246))) {
            PText("HOURLY FORECAST", 10.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.65f), Modifier.offset(pad, 13.dp).height(16.dp), letterSpacing = 0.6.sp)
            PText(w.place.uppercase(), 10.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.65f), Modifier.offset(width - pad - 350.dp, 13.dp).width(350.dp).height(16.dp), align = TextAlign.End, letterSpacing = 0.6.sp, raw = true)
            Box(Modifier.offset(pad, 38.dp).size(width - pad * 2, 1.dp).background(Color.White.copy(alpha = 0.2f)))
            w.hours.take(8).forEachIndexed { n, h ->
                Box(Modifier.offset(pad + col * n, 52.dp).width(col).fillMaxHeight()) {
                    PText(WeatherPage.hour(h.time, n == 0, h24), 13.5.sp, FontWeight.Medium, Color.White, Modifier.fillMaxWidth().height(18.dp), align = TextAlign.Center)
                    WeatherGlyph(WeatherWords.kind(h.code), h.isDay, 30.dp, Color.White, Modifier.offset(28.dp, 24.dp))
                    PText(h.rainChance?.takeIf { it >= 10 }?.let { "$it%" } ?: "", 10.5.sp, FontWeight.SemiBold, Color(0xFF81CFFA), Modifier.offset(0.dp, 60.dp).fillMaxWidth().height(15.dp), align = TextAlign.Center)
                    PText(WeatherWords.degrees(h.tempC, f), 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.offset(0.dp, 83.dp).fillMaxWidth().height(22.dp), align = TextAlign.Center)
                }
            }
        }
    }
}
