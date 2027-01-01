package com.prismtv.tv.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.live.Game
import com.prismtv.core.live.GuideRow
import com.prismtv.core.live.Side
import com.prismtv.core.live.Sport
import com.prismtv.design.components.PText
import com.prismtv.design.components.ownWords
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.live.SportModel
import com.prismtv.tv.pictures.rememberPicture

// The skin's prismtv-sport.xml (tools/gen_sport.py), 1080p px halved into dp: a Settings-type page. The name 20 down;
// the tabs 125 wide from 56 down, centred; the days 82 wide from 98 down and the leagues 145 wide from 133 down, both
// from 59 in; the games from 172 down, two to a row in slots 428 x 108 (the card 414 x 98 at 7,5); Live Channels' line
// 98 down, its channels from 125 down, three to a row in slots 285 x 88 (the card 273 x 78 at 6,5).
private val LEFT = 59.dp
private val WIDE = 842.dp
private val SEG_H = 28.dp
private val GAME_W = 428.dp
private val GAME_H = 108.dp
private val CHAN_W = 285.dp
private val CHAN_H = 88.dp
private val CARD_ROUND = RoundedCornerShape(12.dp)
private val PILL = RoundedCornerShape(14.dp)

// the skin's fonts (Kodi px / 2 = sp)
private val TVTITLE = 19.sp
private val BODY = 14.5.sp
private val SMALL = 13.5.sp
private val TINY = 12.sp
private val BADGE = 9.sp
private val TEMP = 31.sp
private val TITLE = 23.sp

// the skin's focus: 180 ms, cubic out
private val CUBIC_OUT = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val LIVE_RED = Color(0xFFFF453A)

@Composable
fun SportScreen(model: SportModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        PText("Sport", TVTITLE, FontWeight.SemiBold, p.text.copy(alpha = 0.9f), Modifier.offset(0.dp, 22.dp).width(960.dp), align = TextAlign.Center)
        // the tabs (Scores, Live Channels, Guide): plain words, the open one on a lens, the focused one white
        val tabs = SportModel.Tab.entries
        Box(Modifier.offset((960.dp - 125.dp * tabs.size) / 2 + 3.5.dp, 56.dp)) {
            tabs.forEachIndexed { i, t ->
                Segment(t.label, SMALL, 118.dp, t == model.tab, model.area == SportModel.Area.TABS && model.tabAt == i, Modifier.offset(125.dp * i, 0.dp))
            }
        }
        if (model.tab == SportModel.Tab.SCORES) Scores(model) else Channels(model)
    }
}

@Composable
private fun Scores(model: SportModel) {
    val p = LocalPalette.current
    val env = LocalEnv.current
    Box(Modifier.offset(LEFT, 98.dp)) {
        model.days.forEachIndexed { i, d ->
            Segment(model.dayLabel(d), SMALL, 75.dp, d == model.day, model.area == SportModel.Area.DATES && model.dayAt == i, Modifier.offset(82.dp * i, 0.dp))
        }
    }
    // the leagues: a strip that moves along as the focus goes past its last chip in view (a Kodi list, 200 ms)
    val shift by animateDpAsState(-145.dp * model.leagueFirst, tween(200, easing = CUBIC_OUT), label = "leagues")
    Box(Modifier.offset(LEFT, 133.dp).size(WIDE, SEG_H + 14.dp).clip(RoundedCornerShape(0.dp))) {
        model.leagues.forEachIndexed { i, name ->
            if (i >= model.leagueFirst - 1 && i <= model.leagueFirst + SportModel.LEAGUES_SHOWN) {
                Segment(model.leagueLabel(name), TINY, 138.dp, name == model.league, model.area == SportModel.Area.LEAGUES && model.leagueAt == i, Modifier.offset { IntOffset((145.dp * i + shift).roundToPx(), 7.dp.roundToPx()) })
            }
        }
    }
    val scroll by animateDpAsState(-GAME_H * model.gameRow, tween(220, easing = CUBIC_OUT), label = "games")
    Box(Modifier.offset(LEFT - 7.dp, 172.dp).size(GAME_W * 2, 348.dp).clip(RoundedCornerShape(0.dp))) {
        model.shown.forEachIndexed { i, g ->
            val row = i / SportModel.GAME_COLUMNS
            if (row >= model.gameRow - 1 && row <= model.gameRow + SportModel.GAME_ROWS) {
                GameCard(
                    g, Sport.statusText(g, env.timeAt), model.area == SportModel.Area.GAMES && model.gameAt == i,
                    Modifier.offset { IntOffset((GAME_W * (i % SportModel.GAME_COLUMNS) + 7.dp).roundToPx(), (GAME_H * row + 5.dp + scroll).roundToPx()) },
                )
            }
        }
    }
    if (model.message.isNotEmpty()) {
        PText(model.message, BODY, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(LEFT, 210.dp).width(WIDE), align = TextAlign.Center)
    }
    PText("Scores from ESPN  ·  channels from your own guide", BADGE, FontWeight.Medium, p.text.copy(alpha = 0.5f), Modifier.offset(450.dp, 522.dp).width(451.dp), align = TextAlign.End)
}

@Composable
private fun Channels(model: SportModel) {
    val p = LocalPalette.current
    PText(model.channelsInfo, SMALL, FontWeight.Medium, p.text.copy(alpha = 0.7f), Modifier.offset(LEFT, 98.dp).width(WIDE), align = TextAlign.Center)
    val scroll by animateDpAsState(-CHAN_H * model.chanRow, tween(220, easing = CUBIC_OUT), label = "sportChannels")
    Box(Modifier.offset(LEFT - 6.dp, 125.dp).size(CHAN_W * 3, 395.dp).clip(RoundedCornerShape(0.dp))) {
        model.channels.forEachIndexed { i, r ->
            val row = i / SportModel.CHAN_COLUMNS
            if (row >= model.chanRow - 1 && row <= model.chanRow + SportModel.CHAN_ROWS) {
                ChannelCard(r, model.channelLine(r), model.area == SportModel.Area.CHANNELS && model.chanAt == i, Modifier.offset { IntOffset((CHAN_W * (i % SportModel.CHAN_COLUMNS) + 6.dp).roundToPx(), (CHAN_H * row + 5.dp + scroll).roundToPx()) })
            }
        }
    }
}

/**
 * A segment of a strip (gen_sport.seg_list): plain words; the one chosen rests on a lens; the focused one is white
 * with dark words and grows to 105 % in 180 ms.
 */
@Composable
private fun Segment(words: String, size: TextUnit, width: Dp, chosen: Boolean, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.05f else 1f, tween(180, easing = CUBIC_OUT), label = "segment")
    Box(
        modifier.size(width, SEG_H).graphicsLayer { scaleX = grow; scaleY = grow }
            .then(
                when {
                    focused -> Modifier.clip(PILL).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)))
                    chosen -> Modifier.glass(PILL)
                    else -> Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val ink = when {
            focused -> p.focusText
            chosen -> p.text
            else -> p.text.copy(alpha = 0.8f)
        }
        // in the menus' language a day can be longer than the pill ("Aujourd’hui 1"): it is made smaller to fit
        val shown = ownWords(words)
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val k = LocalLook.current.textSize.scale
        val fit = remember(shown, size, k, width, density) {
            val style = androidx.compose.ui.text.TextStyle(fontFamily = com.prismtv.design.theme.Inter, fontSize = size * k, fontWeight = FontWeight.Medium)
            val wide = measurer.measure(shown, style, softWrap = false, maxLines = 1).size.width
            val room = with(density) { (width - 8.dp).toPx() }
            if (wide > room && wide > 0) size * (room / wide) else size
        }
        PText(shown, fit, FontWeight.Medium, ink, Modifier.width(width), align = TextAlign.Center, raw = true)
    }
}

/** A Settings card: the rows' resting colour, white and grown to 103 % in focus. */
@Composable
private fun Card(w: Dp, h: Dp, focused: Boolean, modifier: Modifier, content: @Composable (ink: Color, sub: Color) -> Unit) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.03f else 1f, tween(180, easing = CUBIC_OUT), label = "sportCard")
    Box(
        modifier.size(w, h).graphicsLayer { scaleX = grow; scaleY = grow; shadowElevation = if (focused) 14.dp.toPx() else 0f; shape = CARD_ROUND }
            .clip(CARD_ROUND)
            .background(if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle))),
    ) {
        if (focused) content(p.focusText, p.focusText.copy(alpha = 0.62f)) else content(p.text.copy(alpha = 0.95f), p.text.copy(alpha = 0.6f))
    }
}

/**
 * A game (gen_sport.game_pieces): each side's badge and name, the score large between them (the start time before
 * the game), the league above it and the state below (red while live).
 */
@Composable
private fun GameCard(g: Game, status: String, focused: Boolean, modifier: Modifier) {
    Card(414.dp, 98.dp, focused, modifier) { ink, sub ->
        SideOf(g.home, 75.dp, ink, sub)
        SideOf(g.away, 339.dp, ink, sub)
        val mid = Modifier.offset(132.dp, 0.dp).width(150.dp)
        PText(g.league, TINY, FontWeight.Medium, sub, mid.offset(0.dp, 7.dp), align = TextAlign.Center)
        if (g.scored) {
            PText("${g.home.score}  –  ${g.away.score}", TEMP, FontWeight.SemiBold, ink, mid.offset(0.dp, 24.dp), align = TextAlign.Center, scaled = false)
            PText(status, TINY, if (g.live) FontWeight.Bold else FontWeight.Medium, if (g.live) LIVE_RED else sub, mid.offset(0.dp, 62.dp), align = TextAlign.Center)
        } else {
            PText(status, TITLE, FontWeight.SemiBold, ink, mid.offset(0.dp, 31.dp), align = TextAlign.Center, scaled = false)
        }
    }
}

/** A side: its badge (44 dp, kept whole; its initials on a disc when it has none) and its name under it. */
@Composable
private fun SideOf(s: Side, centre: Dp, ink: Color, sub: Color) {
    val logo = rememberPicture(s.logo.ifEmpty { null }, 200)
    Box(Modifier.offset(centre - 22.dp, 20.dp).size(44.dp)) {
        if (logo != null) {
            Canvas(Modifier.fillMaxSize()) { drawFit(logo, size) }
        } else {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(sub.copy(alpha = 0.18f)))
            PText(s.short.take(3).ifEmpty { initials(s.name) }, 12.sp, FontWeight.Bold, sub, Modifier.offset(0.dp, 13.dp).width(44.dp), align = TextAlign.Center)
        }
    }
    PText(s.name, SMALL, FontWeight.Medium, ink, Modifier.offset(centre - 67.dp, 69.dp).width(134.dp), align = TextAlign.Center, raw = true)
}

/** A sport channel (gen_sport.channel_pieces): its logo, its name, and what is on now (else its group). */
@Composable
private fun ChannelCard(r: GuideRow, line: String, focused: Boolean, modifier: Modifier) {
    Card(273.dp, 78.dp, focused, modifier) { ink, sub ->
        val logo = rememberPicture(r.channel.logo.ifEmpty { null }, 200)
        Box(Modifier.offset(11.dp, 14.dp).size(75.dp, 50.dp)) {
            if (logo != null) Canvas(Modifier.fillMaxSize()) { drawFit(logo, size) }
            else PText(initials(r.channel.name), 15.sp, FontWeight.Bold, sub, Modifier.offset(0.dp, 15.dp).width(75.dp), align = TextAlign.Center)
        }
        PText(r.channel.name, BODY, FontWeight.Medium, ink, Modifier.offset(97.dp, 15.dp).width(165.dp), raw = true)
        PText(line, TINY, FontWeight.Normal, sub, Modifier.offset(97.dp, 37.dp).width(165.dp), maxLines = 2)
    }
}
