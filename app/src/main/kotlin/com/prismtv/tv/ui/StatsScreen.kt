package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.sync.StatBar
import com.prismtv.core.sync.StatsLines
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.stats.StatsModel

// The skin's viewing stats page (tools/gen_stats.py, prismtv-stats.xml), laid out like iOS Screen Time: a black page
// and dark rounded cards whatever the look, as there. Every number below is the skin's 1080p px; px() halves it to dp.
private val PAGE = Color(0xFF000000)
private val CARD = Color(0xFF1C1C1E)
private val BLUE = Color(0xFF0A84FF)
private val ORANGE = Color(0xFFFF9F0A)
private val TEAL = Color(0xFF5AC8FA)
private val GREEN = Color(0xFF30D158)
private val GREY = Color(0xFF8E8E93)

private fun px(v: Number): Dp = (v.toFloat() / 2f).dp
private fun white(alpha: Int) = Color.White.copy(alpha = alpha / 255f)

/** The skin's fonts (Kodi px / 2 = sp). */
private enum class Font(val size: TextUnit, val weight: FontWeight) {
    TVTITLE(19.sp, FontWeight.SemiBold),
    CLOCK(26.sp, FontWeight.SemiBold),
    BODY(14.5.sp, FontWeight.Normal),
    SMALL(13.5.sp, FontWeight.Medium),
    TINY(12.sp, FontWeight.Medium),
    BADGE(9.sp, FontWeight.SemiBold),
}

/** The viewing stats page: up to three pages of cards, turned with Left and Right. */
@Composable
fun StatsScreen(model: StatsModel) {
    Box(Modifier.fillMaxSize().background(PAGE)) {
        Label(0, 36, 1920, 60, "Viewing Stats", Font.TVTITLE, Color.White, TextAlign.Center)
        val l = model.lines
        Label(0, 90, 1920, 34, l?.source.orEmpty(), Font.TINY, white(0x80), TextAlign.Center)
        Label(1210, 44, 600, 40, model.pageName, Font.SMALL, white(0xE6), TextAlign.End)
        Label(1210, 82, 600, 32, model.pageNumber, Font.TINY, white(0x80), TextAlign.End)
        if (l != null) {
            // each page fades in 220 ms and out 160 ms (sine), as the skin's paged groups
            for (n in 0..2) {
                AnimatedVisibility(
                    model.page == n,
                    enter = fadeIn(tween(220, easing = EaseInOutSine)),
                    exit = fadeOut(tween(160, easing = EaseInOutSine)),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        when (n) {
                            0 -> Overview(l)
                            1 -> FilmsAndShows(l)
                            else -> PeopleAndRecords(l)
                        }
                    }
                }
            }
        }
        if (model.message.isNotEmpty()) Label(0, 500, 1920, 60, model.message, Font.BODY, white(0xB3), TextAlign.Center)
    }
}

// ------------------------------------------------------------------------------------------------- page one

@Composable
private fun Overview(l: StatsLines) {
    // card A: the total, the weekdays, TV against films
    val ax = 110
    val ay = 130
    val aw = 820
    Card(ax, ay, aw, 470)
    Label(ax + 40, ay + 26, 400, 34, "Total watched", Font.SMALL, white(0x99))
    Label(ax + 40, ay + 60, 500, 80, l.hours, Font.CLOCK)
    Label(ax + 380, ay + 76, 400, 50, l.counts, Font.SMALL, white(0xB3), TextAlign.End)
    var top = ay + 170
    var h = 170
    Grid(ax + 40, top, aw - 120, h)
    l.days.forEachIndexed { d, day ->
        val x = ax + 64 + d * 96
        VBar(day.level, x, top, 64, h, BLUE)
        Label(x - 16, top + h + 6, 64 + 32, 30, day.label, Font.TINY, white(0x99), TextAlign.Center)
    }
    Label(ax + aw - 74, top - 16, 70, 30, l.dayMax, Font.BADGE, white(0x80))
    Label(ax + 40, ay + 400, 360, 30, "TV episodes", Font.SMALL, TEAL)
    Label(ax + 40, ay + 430, 360, 30, l.tv, Font.SMALL)
    Label(ax + 330, ay + 400, 300, 30, "Movies", Font.SMALL, ORANGE)
    Label(ax + 330, ay + 430, 300, 30, l.films, Font.SMALL)
    Label(ax + 560, ay + 400, 240, 30, "Shows", Font.SMALL, white(0x99))
    Label(ax + 560, ay + 430, 240, 30, l.shows, Font.SMALL)

    // card B: the time of day
    val bx = 110
    val by = 630
    Card(bx, by, aw, 410)
    Label(bx + 40, by + 24, 500, 34, "Time of day", Font.SMALL, white(0x99))
    top = by + 80
    h = 200
    Grid(bx + 40, top, aw - 80, h)
    l.hourLevels.forEachIndexed { hr, level -> VBar(level, bx + 46 + hr * 31, top, 22, h, if (hr in 6 until 18) TEAL else BLUE) }
    for ((hr, text) in listOf(0 to "12 am", 6 to "6 am", 12 to "12 pm", 18 to "6 pm")) Label(bx + 40 + hr * 31, top + h + 6, 120, 30, text, Font.TINY, white(0x99))
    Label(bx + 40, by + 340, 740, 40, l.peak, Font.SMALL, white(0xE6))

    // card C: the most-watched shows (like Screen Time's Most Used), or the latest films
    val cx = 990
    val cy = 130
    val cw = 820
    Card(cx, cy, cw, 560)
    Label(cx + 40, cy + 22, 500, 34, l.mostLabel, Font.SMALL, white(0x99))
    l.most.take(6).forEachIndexed { k, r ->
        val y = cy + 72 + k * 80
        Poster(r.poster, cx + 40, y)
        Label(cx + 110, y - 2, 640, 40, r.title, Font.BODY)
        if (l.mostShows) {
            Track(cx + 110, y + 48, 520, 10)
            HBar(r.level, cx + 110, y + 48, 520, 10, GREY)
        } else {
            Label(cx + 110, y + 38, 520, 34, r.sub, Font.TINY, white(0x99))
        }
        Label(cx + 640, y + 36, 140, 34, r.count, Font.TINY, white(0x99), TextAlign.End)
        if (k < 5) Line(cx + 110, y + 76, cw - 150, 0x1F)
    }

    // card D: genres
    val dx = 990
    val dy = 720
    Card(dx, dy, cw, 320)
    Label(dx + 40, dy + 22, 500, 34, "Genres", Font.SMALL, white(0x99))
    l.genres.take(5).forEachIndexed { k, g ->
        val y = dy + 70 + k * 48
        Label(dx + 40, y, 220, 40, g.label, Font.SMALL)
        HBar(g.level, dx + 270, y + 14, 440, 14, BLUE)
        Label(dx + 700, y, 80, 40, g.count, Font.TINY, white(0x99), TextAlign.End)
    }
}

// ------------------------------------------------------------------------------------------------- page two

@Composable
private fun FilmsAndShows(l: StatsLines) {
    val ax = 110
    val ay = 130
    val aw = 820
    Card(ax, ay, aw, 330)
    Label(ax + 40, ay + 22, 500, 34, "Last 12 months", Font.SMALL, white(0x99))
    val top = ay + 84
    val h = 170
    Grid(ax + 40, top, aw - 120, h)
    l.months.take(12).forEachIndexed { m, month ->
        val x = ax + 58 + m * 58
        VBar(month.level, x, top, 36, h, BLUE)
        // (a month's short name: "May" alone is a whole month's too)
        Label(x - 12, top + h + 6, 60, 30, month.label, Font.TINY, white(0x99), TextAlign.Center, sense = "month")
    }
    Label(ax + aw - 74, top - 16, 70, 30, l.monthMax, Font.BADGE, white(0x80))
    // genres by kind, side by side
    val gy = ay + 350
    Card(ax, gy, 400, 560)
    Label(ax + 36, gy + 22, 330, 34, "Movie genres", Font.SMALL, ORANGE)
    BarRows(l.filmGenres, ax + 36, gy + 80, 328, 5, ORANGE, gap = 92, stacked = true)
    Card(ax + 420, gy, 400, 560)
    Label(ax + 456, gy + 22, 330, 34, "Show genres", Font.SMALL, TEAL)
    BarRows(l.showGenres, ax + 456, gy + 80, 328, 5, TEAL, gap = 92, stacked = true)
    // right: shows in progress, decades
    val cx = 990
    val cy = 130
    val cw = 820
    Card(cx, cy, cw, 560)
    Label(cx + 40, cy + 22, 300, 34, "Shows in progress", Font.SMALL, white(0x99))
    Label(cx + 290, cy + 18, 490, 40, "${l.completion}  ${l.completionSub}".trim(), Font.TINY, white(0xB3), TextAlign.End)
    l.progress.take(6).forEachIndexed { k, r ->
        val y = cy + 72 + k * 80
        Poster(r.poster, cx + 40, y)
        Label(cx + 110, y - 2, 640, 40, r.title, Font.BODY)
        Track(cx + 110, y + 48, 520, 10)
        HBar(r.level, cx + 110, y + 48, 520, 10, GREEN)
        Label(cx + 640, y + 36, 140, 34, r.count, Font.TINY, white(0x99), TextAlign.End)
        if (k < 5) Line(cx + 110, y + 76, cw - 150, 0x1F)
    }
    val dx = 990
    val dy = 720
    Card(dx, dy, cw, 320)
    Label(dx + 40, dy + 16, 500, 34, "Decades", Font.SMALL, white(0x99))
    BarRows(l.decades, dx + 40, dy + 52, cw - 80, 7, BLUE, nameW = 120, gap = 37)
}

// ----------------------------------------------------------------------------------------------- page three

@Composable
private fun PeopleAndRecords(l: StatsLines) {
    val ax = 110
    val ay = 130
    val aw = 820
    Card(ax, ay, 400, 560)
    Label(ax + 36, ay + 22, 330, 34, "Most seen actors", Font.SMALL, white(0x99))
    l.actors.take(6).forEachIndexed { k, a ->
        val y = ay + 72 + k * 80
        Face(a.thumb, ax + 36, y)
        Label(ax + 116, y - 2, 260, 36, a.name, Font.SMALL)
        Label(ax + 116, y + 30, 260, 30, a.count, Font.TINY, white(0x99))
    }
    Card(ax + 420, ay, 400, 560)
    Label(ax + 456, ay + 22, 330, 34, "Directors and creators", Font.SMALL, white(0x99))
    l.makers.take(6).forEachIndexed { k, a ->
        val y = ay + 72 + k * 80
        Label(ax + 456, y - 2, 330, 36, a.name, Font.SMALL)
        Label(ax + 456, y + 30, 330, 30, a.count, Font.TINY, white(0x99))
    }
    val ny = ay + 580
    Card(ax, ny, aw, 330)
    Label(ax + 40, ny + 22, 500, 34, "Networks and studios", Font.SMALL, white(0x99))
    BarRows(l.networks, ax + 40, ny + 72, aw - 80, 5, BLUE, nameW = 260, gap = 48)
    val cx = 990
    val cy = 130
    val cw = 820
    Card(cx, cy, cw, 910)
    Label(cx + 40, cy + 22, 500, 34, "Records", Font.SMALL, white(0x99))
    l.records.take(8).forEachIndexed { k, (name, value) ->
        val y = cy + 80 + k * 100
        Label(cx + 40, y, 700, 32, name, Font.TINY, white(0x99))
        Label(cx + 40, y + 34, cw - 80, 44, value, Font.BODY)
        if (k < 7) Line(cx + 40, y + 90, cw - 80, 0x1F)
    }
}

// --------------------------------------------------------------------------------------------------- pieces

/** A dark rounded card (the skin's white_rr.png, corner 16 px, in 1C1C1E). */
@Composable
private fun Card(x: Int, y: Int, w: Int, h: Int) {
    Box(Modifier.offset(px(x), px(y)).size(px(w), px(h)).background(CARD, RoundedCornerShape(8.dp)))
}

/** A Kodi label: one line, centred in its height, cut with "…" when too long. */
@Composable
private fun Label(x: Int, y: Int, w: Int, h: Int, text: String, font: Font, colour: Color = Color.White, align: TextAlign = TextAlign.Start, sense: String? = null) {
    if (text.isEmpty()) return
    Box(
        Modifier.offset(px(x), px(y)).size(px(w), px(h)),
        contentAlignment = when (align) {
            TextAlign.Center -> Alignment.Center
            TextAlign.End -> Alignment.CenterEnd
            else -> Alignment.CenterStart
        },
    ) {
        PText(text, font.size, font.weight, colour, Modifier.fillMaxWidth(), align = align, sense = sense)
    }
}

/** The chart's lines: [lines] + 1 hairlines in white at 15 %, from the top to the bottom of the bars. */
@Composable
private fun Grid(x: Int, top: Int, w: Int, h: Int, lines: Int = 3) {
    for (k in 0..lines) Line(x, top + h * k / lines, w, 0x26)
}

@Composable
private fun Line(x: Int, y: Int, w: Int, alpha: Int) {
    Box(Modifier.offset(px(x), px(y)).size(px(w), 0.5.dp).background(white(alpha)))
}

/** A vertical bar standing on top + h, as tall as its level (at least 2 %, as the skin's zoom). */
@Composable
private fun VBar(level: Int, x: Int, top: Int, w: Int, h: Int, colour: Color) {
    val f = maxOf(level, 2) / 100f
    Box(Modifier.offset(px(x), px(top + h * (1f - f))).size(px(w), px(h * f)).background(colour, RoundedCornerShape(1.5.dp)))
}

/** A horizontal bar growing from x to its level (at least 1 %). */
@Composable
private fun HBar(level: Int, x: Int, top: Int, w: Int, h: Int, colour: Color) {
    val f = maxOf(level, 1) / 100f
    Box(Modifier.offset(px(x), px(top)).size(px(w * f), px(h)).background(colour, RoundedCornerShape(1.5.dp)))
}

/** The bar's track: white at 20 % under a show's bar. */
@Composable
private fun Track(x: Int, top: Int, w: Int, h: Int) {
    Box(Modifier.offset(px(x), px(top)).size(px(w), px(h)).background(white(0x33), RoundedCornerShape(1.5.dp)))
}

/** Rows of a name, a bar to its level and the count; stacked: the bar under the name (the narrow cards). */
@Composable
private fun BarRows(rows: List<StatBar>, x: Int, y: Int, w: Int, n: Int, colour: Color, nameW: Int = 220, gap: Int = 48, stacked: Boolean = false) {
    rows.take(n).forEachIndexed { k, r ->
        val top = y + k * gap
        if (stacked) {
            Label(x, top, w - 100, 40, r.label, Font.SMALL)
            Track(x, top + 48, w, 10)
            HBar(r.level, x, top + 48, w, 10, colour)
        } else {
            Label(x, top, nameW, 40, r.label, Font.SMALL)
            HBar(r.level, x + nameW + 10, top + 14, w - nameW - 110, 14, colour)
        }
        Label(x + w - 90, top, 90, 40, r.count, Font.TINY, white(0x99), TextAlign.End)
    }
}

/** A poster, 48 x 72 px, its corners rounded as the skin's poster mask. */
@Composable
private fun Poster(url: String, x: Int, y: Int) {
    val picture = rememberPicture(url, 120)
    Box(Modifier.offset(px(x), px(y)).size(px(48), px(72)).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2C2C2E))) {
        if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
    }
}

/** An actor's face in a circle, 64 px; the skin's avatar when TMDb has none. */
@Composable
private fun Face(url: String, x: Int, y: Int) {
    val picture = rememberPicture(url, 160)
    Box(Modifier.offset(px(x), px(y)).size(px(64)).clip(CircleShape).background(Color(0xFF3A3A3C)), contentAlignment = Alignment.Center) {
        if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
        else PIcon(Icons.Rounded.Person, white(0x99), px(40))
    }
}
