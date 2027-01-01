package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.prismtv.tv.home.RowStack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Rows
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.tv.pictures.rememberFetched
import com.prismtv.tv.pictures.rememberPicture
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import com.prismtv.design.theme.Inter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.glassPaleNow
import com.prismtv.core.weather.Weather
import com.prismtv.core.weather.WeatherWords
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.ownWords
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.FocusMotion
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.home.HomeArea
import com.prismtv.tv.home.HomeModel
import com.prismtv.tv.home.HomeTrailer
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PhotoLibrary

// The Kodi skin's Home at 1080p, halved into dp (gen_skin.py): the bar 86 px down, 64 high, its tabs 50 high and
// 4 apart, centred 96 px left of the middle; the right capsule ends 60 px from the right; the words 110 px in.
// Over the rows (ROWS_DOWN 24): the logo's box 254 px down (640 x 134), the line under the name 396, the facts 430,
// the synopsis 482 (820 wide, three lines); the row's name 708 and its cards 774. While the bar or the Spotlight
// has the focus the words sit 176 px lower (SPOT_DROP), the buttons 766 px down, and the first row peeks in 232 px
// lower (PEEK). A row of big posters rises 480 px (BIG_UP) and the words step aside. A row of wide cards, and the
// words over it, sit 71 px lower (gen_pages.WIDE_DOWN = 240 - 169): a wide card's foot is where a poster's is, with
// no gap under it (Trung, 9 Dec 2026: the row heights should follow the card, wide or poster, as in Kodi).
private val BAR_TOP = 43.dp
private val BAR_H = 32.dp
private val BAR_PAD = 3.5.dp
private val TAB_H = 25.dp
private val TAB_GAP = 2.dp
private val BAR_SHIFT = (-48).dp
private val CAPSULE_RIGHT = 30.dp
internal val HERO_X = 55.dp
private val LOGO_TOP = 127.dp
private val NAME_TOP = 142.dp
private val LINE_TOP = 198.dp
private val FACTS_TOP = 215.dp
private val PLOT_TOP = 241.dp
private val SPOT_DROP = 88.dp
private val BUTTONS_TOP = 383.dp
private val BUTTON_H = 30.dp
private val ROWS_TOP = 354.dp
private val PEEK = 116.dp

// Spotlight in the rows (the Kodi skin's text_anchor): the title's words sit just over the row, the synopsis's last
// line TEXT_GAP above the row's name, lower by what a shorter synopsis leaves free. Not while the bar or the Spotlight
// has the focus (its buttons sit under them). The gap: his pick of 29 Dec 2026, 23:57 Brisbane, from the Kodi project's
// samples, "b for both spotlight and peek" ("Roomier": 52 px from the synopsis's last letters to the row name's, Kodi's
// final numbers of 29 Dec measured on its test Kodi). Measured on the app's own pictures (CI's home-rows-dark and
// home-peek-rows, 1080p, PR 26's f8ac273): with a 35 px box gap the synopsis's last baseline stood 48 px over the row
// name's first letters in both layouts, whatever the lines (the measured synopsis is 4 px shorter than its lines: its
// first line's top and last line's foot are trimmed). So 39 px between the boxes gives the 52 px between the letters.
private val TEXT_GAP = 19.5.dp
private val BIG_UP = 240.dp
private val WIDE_DOWN = 35.5.dp
private val Drop = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

// More rows (Settings › Home › Home layout; his friend's ask, 21 Dec 2026): while the rows have the focus the hub bar
// steps away (Hide the bar in the rows, on for More rows from the start; off, see MORE_BAR_DOWN) and the title's words
// move up into its place, smaller (the logo 260 x 54, three lines of synopsis), and
// the focused row stands under them with the rows after it below, so two rows of posters, or two and a half of wide
// cards, show at once. Each row takes its name and its cards; the focused one also the room for the names under its
// cards as the focused card grows (MORE_LIT_GAP), the others a narrow gap (MORE_ROW_GAP: they write no names).
private val MORE_ROWS_TOP = 193.dp

/** Rows only: the focused row's top, under the hub bar; the picture asked for (it is blurred: a small one does). */
private val ROWS_ONLY_TOP = 92.dp
private const val ROWS_ONLY_PICTURE = 300

/** How long the focus rests before the next pictures are loaded ahead. */
private const val AHEAD_WAIT_MS = 400L

private val MORE_LIT_GAP = 36.dp
private val MORE_ROW_GAP = 14.dp

// Peek (Settings › Home › Home layout; Trung's list of 27 Dec 2026). His pick of 29 Dec 2026 (the Kodi project's
// samples, "b for both spotlight and peek"): while the rows have the focus the bar stays and every focused row stands
// in one place, its cards ending at 901 px whatever their shape (a row of wide cards' name at 666, of posters' at 595),
// and the next row always peeks in under it with its name and the tops of its cards (973; More rows' pitch). The words
// (the logo as small as More rows', two lines of synopsis) sit just over the row's name, TEXT_GAP above it as in
// Spotlight. Above the rows it is Spotlight's page.
private val PEEK_CARDS_FOOT = 450.5.dp

// More rows with its bar kept (Hide the bar in the rows off). His pick of 30 Dec 2026 on the Kodi skin's samples ("B but
// swap it. Synopsis to the right. Title to the left. Have decent amount of space in between but don't have the synopsis
// too much on the right"; the skin's 0.99.143, gen_skin MORE_BAR): the rows keep their place, the title art (its logo,
// or its name) stays at the left and comes MORE_BAR_DOWN lower, and the line, the facts and the synopsis stand right of
// it. Before this the words and the rows stood 56 dp lower, under the bar.
// His next word (the skin's 0.99.146, on 0.99.145 on his box: "maybe close the gap from the title and synopsis, like
// really no gap only a slight one. Remember to add the fade or shadow for readability but only in the area of texts"):
// a logo is only as wide as it is, so a fixed column left a gap as wide as the logo was narrow. Now the title art stands
// against a line at MORE_BAR_GUTTER (its box x 55 to 285 dp, 54 high: a logo set right and in the middle of its height,
// a name set right), and the line, facts and synopsis start MORE_BAR_GAP after it (x 305 to 715 dp); the soft pool
// lies under those words only.
private val MORE_BAR_DOWN = 83.dp
private val MORE_BAR_GUTTER = 285.dp
private val MORE_BAR_GAP = 20.dp
private val MORE_BAR_RIGHT = MORE_BAR_GUTTER + MORE_BAR_GAP - 55.dp

/**
 * The name with no logo beside the words (More rows with the bar kept), set right against MORE_BAR_GUTTER: one line at
 * its size when it fits the title art's box, else two lines at MORE_BAR_NAME_TWO, from its foot (two lines at 40 sp
 * reached the bar on CI, 30 Dec 2026).
 */
private val MORE_BAR_NAME_W = MORE_BAR_GUTTER - 55.dp
private val MORE_BAR_NAME_TWO = 30.sp

/** Rows only with its bar hidden: the rows rise this much into the bar's room. */
private val ROWS_ONLY_UP = 50.dp

/** How far the bar and the capsule slide up as they go (Hide the bar in the rows). */
private val BAR_TUCK = 24.dp

private val PLOT_W = 410.dp

/** Where the title's words stand: Spotlight's (and every layout's above the rows), More rows' or Peek's in the rows. */
private class HeroPlaces(
    val logoTop: Dp, val logoW: Dp, val logoH: Dp, val nameTop: Dp, val nameSize: TextUnit, val lineTop: Dp,
    val factsTop: Dp, val plotTop: Dp, val plotW: Dp = PLOT_W, val plotLines: Int = 3,
    /** How far right the line, the facts and the synopsis stand of the title art (More rows with the bar kept). */
    val wordsX: Dp = 0.dp,
    /**
     * The name with no logo: its widest; set, it takes up to two lines and keeps its foot where one line's is, and the
     * title art (a logo or the name) is set right in its box of this width.
     */
    val nameW: Dp? = null,
) {
    /** The title art [by] lower in a box [nameW] wide, set right; the line, facts and synopsis [right] of it. */
    fun beside(by: Dp, right: Dp, nameW: Dp) =
        HeroPlaces(logoTop + by, nameW, logoH, nameTop + by, nameSize, lineTop, factsTop, plotTop, plotW, plotLines, right, nameW)
}

private val SPOT_PLACES = HeroPlaces(LOGO_TOP, 320.dp, 67.dp, NAME_TOP, 48.sp, LINE_TOP, FACTS_TOP, PLOT_TOP)
private val MORE_PLACES = HeroPlaces(30.dp, 260.dp, 54.dp, 36.dp, 40.sp, 90.dp, 109.dp, 133.dp)
private val MORE_BESIDE = MORE_PLACES.beside(MORE_BAR_DOWN, MORE_BAR_RIGHT, MORE_BAR_NAME_W)
/**
 * Peek in the rows: Spotlight's words, the logo (or the name) as small as More rows', from its foot, two lines of
 * synopsis; moved down to the row ([peekDown]).
 */
private val PEEK_PLACES = HeroPlaces(LOGO_TOP + 67.dp - 54.dp, 260.dp, 54.dp, NAME_TOP, 40.sp, LINE_TOP, FACTS_TOP, PLOT_TOP, PLOT_W, 2)

/** Where the title's words stand on Home: Spotlight's, More rows' in the rows (the bar gone, or kept: beside), Peek's. */
internal enum class HeroAt { SPOTLIGHT, MORE, MORE_BESIDE, PEEK }

private fun HeroAt.places(): HeroPlaces = when (this) {
    HeroAt.SPOTLIGHT -> SPOT_PLACES
    HeroAt.MORE -> MORE_PLACES
    HeroAt.MORE_BESIDE -> MORE_BESIDE
    HeroAt.PEEK -> PEEK_PLACES
}

/** How tall a row is in More rows (and Peek): its name, its cards and the room under them ([lit]: the focused row's). */
private fun moreRowHeight(shape: Shape, lit: Boolean): Dp = 33.dp + cardSize(shape).h + if (lit) MORE_LIT_GAP else MORE_ROW_GAP

/** Peek: where the focused row's name stands, so its cards end at [PEEK_CARDS_FOOT] whatever their shape. */
private fun peekRowTop(shape: Shape): Dp = PEEK_CARDS_FOOT - cardSize(shape).h - 33.dp

/** How long the row guide stays after the last move from row to row. */
private const val GUIDE_HOLD_MS = 2_000L

/** How long the focus rests above the rows before the other hubs' Spotlights are got ready. */
private const val WARM_WAIT_MS = 1_200L

/** Home: the picture with its shades, the hub bar, the right capsule, the Spotlight or the focused title's words, the rows. */
@Composable
fun HomeScreen(
    model: HomeModel, active: Boolean, backdrop: Backdrop, ccOpen: Boolean = false, party: Int = 0, trailer: HomeTrailer? = null,
    avatar: String = "", who: String = "", weather: Weather? = null, fahrenheit: Boolean = false, alerts: Int = 0,
    /** A film plays on behind Home (Back from the player): it shows where the picture was, under the shades. */
    filmBehind: Boolean = false,
) {
    val env = LocalEnv.current
    val look = LocalLook.current
    // the hub on show is loaded (again after a new key)
    LaunchedEffect(model.shownHub, model.epoch) {
        if (model.loaded == null) runCatching { model.load(model.shownHub) }
        else runCatching { model.refreshIfStale(model.shownHub) }
    }
    // the other hubs' Spotlights got ready while the focus is above the rows: their titles, and the picture and logo
    // of the title each would open on, so a change of hub shows its Spotlight at once (the add-on's spotwarm, 0.99.116)
    val above = model.area != HomeArea.ROWS
    LaunchedEffect(active, above, model.epoch, model.loaded != null) {
        if (!active || !above || model.loaded == null) return@LaunchedEffect
        delay(WARM_WAIT_MS)
        for (hub in model.otherHubs) {
            if (!model.hasFeed(hub)) runCatching { model.load(hub) }
            val t = model.spotlightOf(hub).firstOrNull() ?: continue
            t.fanart.ifEmpty { t.landscape }.takeIf { it.isNotEmpty() }?.let { runCatching { env.pictures.load(it, 1920) } }
            t.logo.takeIf { it.isNotEmpty() }?.let { runCatching { env.pictures.load(it, 640) } }
        }
    }
    // the Spotlight turns every 9 s while Home is in front; any move restarts the wait
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var since = FocusMotion.now()
        while (true) {
            delay(500)
            // (not while the Spotlight's trailer plays: the add-on's turn would cut it off a second in)
            if (trailer?.playing == true) since = FocusMotion.now()
            else if (model.turn(FocusMotion.now(), since)) since = FocusMotion.now()
        }
    }
    // the picture: the one asked for once it has come, the one before until then
    // (Rows only: a small copy, made smaller still and blurred, or none on Plain dark)
    val rowsOnly = model.rowsOnly
    val wanted = rememberPicture(model.backdrop.takeUnless { rowsOnly && model.rowsDark }, if (rowsOnly) ROWS_ONLY_PICTURE else 1920)
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (wanted != null) picture = wanted else if (model.backdrop == null || (rowsOnly && model.rowsDark)) picture = null
    val blurred = remember(picture, rowsOnly) { if (rowsOnly) picture?.let { blurredSmall(it) } else null }
    // the next pictures, loaded once the focus rests (the cards either side in the rows; above them the card Down lands
    // on), so the picture and the bar's glass over it change at once (the Kodi skin's 0.99.140); not on a lite box
    val ahead = if (active && !look.lite && !(rowsOnly && model.rowsDark)) model.backdropsAhead else emptyList()
    LaunchedEffect(ahead) {
        if (ahead.isEmpty()) return@LaunchedEffect
        delay(AHEAD_WAIT_MS)
        ahead.forEach { runCatching { env.pictures.load(it, if (rowsOnly) ROWS_ONLY_PICTURE else 1920) } }
    }
    // the trailer (the skin's PTTrailerLive / PTTrailerIdle): the picture fades into it once it plays, and the page
    // fades away (1.2 s) when it goes full screen
    val pictureShown by animateFloatAsState(if (trailer?.live == true || filmBehind) 0f else 1f, tween(if (filmBehind) 1 else 600), label = "trailerLive")
    val pageShown by animateFloatAsState(if (trailer?.going == true) 0f else 1f, tween(1200), label = "trailerGoing")
    val inRows = model.area == HomeArea.ROWS
    val rowShape = model.rows.getOrNull(model.rowAt)?.spec?.shape
    val bigRow = inRows && rowShape == Shape.BIG
    val wideRow = inRows && rowShape == Shape.LANDSCAPE
    val more = model.moreRows
    val peek = model.peek
    // Peek's focused row: its cards end at one place whatever their shape (a big posters row rises as in Spotlight)
    val peekTop = peekRowTop(if (rowShape == Shape.LANDSCAPE) Shape.LANDSCAPE else Shape.POSTER)
    // Hide the bar in the rows (Settings › Home, each layout its own; on for More rows from the start): the bar and the
    // capsule slide away while the rows have the focus, and come back as the focus leaves them (Up from the first row,
    // or Back)
    val barGone = inRows && model.barHides
    // More rows in the rows: the words go to the top (with the bar kept, the title art lower at the left and the rest
    // right of it; a row of big posters still sends them away), and a deeper shade lies over the lower part of the
    // picture, under the rows
    val compact = more && inRows
    val heroAt = when {
        compact -> if (barGone) HeroAt.MORE else HeroAt.MORE_BESIDE
        peek && inRows -> HeroAt.PEEK
        else -> HeroAt.SPOTLIGHT
    }
    val deep by animateFloatAsState(if (compact) 1f else 0f, tween(360, easing = Drop), label = "rowsShade")
    // the soft pool under the words moved right of the title art (the skin's halo follows them, MORE_BAR_POOL)
    val pool by animateFloatAsState(if (heroAt == HeroAt.MORE_BESIDE && !bigRow) 1f else 0f, tween(320, easing = Drop), label = "besidePool")
    // the row guide: up as the focus moves from row to row (not for the moves before Home was drawn), gone 2 s after
    var guideUp by remember { mutableStateOf(false) }
    val movesAtStart = remember { model.rowMoves }
    LaunchedEffect(model.rowMoves) {
        if (model.rowMoves == movesAtStart) return@LaunchedEffect
        guideUp = true
        delay(GUIDE_HOLD_MS)
        guideUp = false
    }
    Box(Modifier.fillMaxSize()) {
        if (trailer?.shown == true) {
            Box(Modifier.fillMaxSize().background(Color.Black)) { env.trailer(Modifier.fillMaxSize()) }
        }
        PicturePage(
            backdrop, if (rowsOnly) blurred else picture, moving = !rowsOnly && active && look.backdropMotion && !look.lite, way = model.turnWay,
            pictureAlpha = pictureShown, shadesAlpha = pageShown,
            shades = if (rowsOnly) { page -> rowsOnlyShade(page) } else { page ->
                homeShades(page)
                rowsShade(page, deep)
                besidePool(page, pool)
            },
        )
        if (pageShown > 0.01f) CompositionLocalProvider(LocalBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize().then(if (pageShown < 1f) Modifier.alpha(pageShown) else Modifier)) {
                val drop by animateDpAsState(
                    when {
                        !inRows -> SPOT_DROP
                        more -> 0.dp
                        peek -> wordsDown(model.focused, !model.hidePlot, 2, peekTop).coerceAtLeast(-PLOT_TOP)
                        wideRow -> WIDE_DOWN + wordsDown(model.focused, !model.hidePlot, 3, ROWS_TOP).coerceAtLeast(0.dp)
                        else -> wordsDown(model.focused, !model.hidePlot, 3, ROWS_TOP).coerceAtLeast(0.dp)
                    },
                    tween(if (inRows) 320 else 360, easing = Drop), label = "drop",
                )
                val words by animateFloatAsState(if (bigRow) 0f else 1f, tween(200), label = "words")
                val title = model.focused
                // "View All" isn't a title: the hero goes quiet (gen_skin)
                if (title != null && (Rows.isViewAll(title) || rowsOnly)) Unit
                else if (title != null && words > 0.01f) {
                    Hero(
                        title, Modifier.alpha(words).offset { IntOffset(0, drop.roundToPx()) }, turning = model.turnWay != 0, plot = !model.hidePlot,
                        plotFocused = model.plotFocused, onCut = if (!inRows) model::cut else null, at = heroAt,
                    )
                } else if (title == null) {
                    model.trouble?.let { Trouble(it) }
                }
                if (!inRows && model.spotlight.isNotEmpty()) Spotlight(model)
                when {
                    rowsOnly -> RowsOnly(model, inRows, rise = barGone)
                    more -> MoreRows(model, inRows, bigRow, MORE_ROWS_TOP)
                    peek -> MoreRows(model, inRows, bigRow, peekTop)
                    else -> Rows(model, inRows, bigRow, wideRow)
                }
                RowGuide(model, shown = guideUp && inRows && model.rowGuide && active && !ccOpen)
                // the skin fades the whole bar (tabs and capsule, group 9100) out in 200 ms while the Control Centre is
                // open: its own line (time, date, Settings, profile) takes the capsule's place. Hide the bar in the rows
                // fades it the same way while the rows have the focus, as it slides up a little
                val shown by animateFloatAsState(if (ccOpen || barGone) 0f else 1f, tween(200), label = "barShown")
                val tuck by animateDpAsState(if (barGone && !ccOpen) BAR_TUCK else 0.dp, tween(200, easing = Drop), label = "barTuck")
                if (model.side) {
                    SideMenu(model, focused = !ccOpen && model.area == HomeArea.BAR, avatar = avatar, who = who, clock = env.clock)
                } else if (shown > 0.01f) Box(Modifier.graphicsLayer { alpha = shown; translationY = -tuck.toPx() }) {
                    HubBar(model, ccOpen)
                    RightCapsule(focused = !ccOpen && model.area == HomeArea.CAPSULE, clock = env.clock, party = party, avatar = avatar, weather = weather, fahrenheit = fahrenheit, alerts = alerts)
                }
            }
        }
    }
}

/**
 * The focused title's words: its logo (or name), the line under it, its facts with its state and tag pills, and
 * three lines of synopsis. A turn takes the words away at once; they come back as the new picture lands.
 */
@Composable
internal fun Hero(
    t: Title, modifier: Modifier, turning: Boolean, plot: Boolean = true, plotFocused: Boolean = false, onCut: ((Boolean) -> Unit)? = null,
    /** Where the words stand: More rows' in the rows higher and smaller, Peek's with a shorter synopsis; they fade in again at a new place. */
    at: HeroAt = HeroAt.SPOTLIGHT,
) {
    val shown = remember(t.key, at) { Animatable(0f) }
    LaunchedEffect(t.key, at) {
        if (turning) delay(500)
        shown.animateTo(1f, tween(if (turning) 150 else 220))
    }
    val p = at.places()
    // the logo on its way: neither it nor the name yet (as Kodi's image), then it fades in; no logo: the name
    val fetched = rememberFetched(t.logo, 640)
    val logo = fetched.picture
    val logoIn = remember(t.key) { Animatable(if (logo != null) 1f else 0f) }
    LaunchedEffect(t.key, logo != null) { if (logo != null) logoIn.animateTo(1f, tween(150)) }
    Box(modifier.fillMaxSize().padding(start = HERO_X).alpha(shown.value)) {
        if (logo != null) {
            Canvas(Modifier.offset(y = p.logoTop).size(p.logoW, p.logoH).alpha(logoIn.value)) { drawLogo(logo, size, right = p.nameW != null) }
        } else if (fetched.done) {
            val raw = !t.ownName
            val nameW = p.nameW
            if (nameW == null) {
                PText(t.title, p.nameSize, FontWeight.Bold, Color.White, Modifier.offset(y = p.nameTop).widthIn(max = 650.dp), shadow = true, letterSpacing = (-0.5).sp, raw = raw)
            } else {
                // beside the words: a name that fits stays one line at its size; a longer one takes two smaller lines
                // upwards (two at the full size would reach the bar), its foot where one line's is; set right
                val k = LocalLook.current.textSize.scale
                val density = LocalDensity.current
                val measurer = rememberTextMeasurer()
                val fits = remember(t.title, k, density) {
                    measurer.measure(
                        t.title, TextStyle(fontFamily = Inter, fontSize = p.nameSize * k, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
                        constraints = Constraints(maxWidth = with(density) { nameW.roundToPx() }), density = density,
                    ).lineCount <= 1
                }
                val size = if (fits) p.nameSize else MORE_BAR_NAME_TWO
                val foot = p.nameTop + with(density) { (p.nameSize * 1.2f * k).toDp() }
                val tall = with(density) { (size * 1.2f * k).toDp() } * 2
                Box(Modifier.offset(y = foot - tall).size(nameW, tall), contentAlignment = Alignment.BottomEnd) {
                    PText(t.title, size, FontWeight.Bold, Color.White, Modifier.widthIn(max = nameW), maxLines = if (fits) 1 else 2, shadow = true, letterSpacing = (-0.5).sp, raw = raw, align = TextAlign.End)
                }
            }
        }
        val line = t.subtitle.ifEmpty { if (t.kind == Kind.EPISODE) t.showTitle else "" }
        if (line.isNotEmpty()) PText(line, 15.5.sp, FontWeight.Medium, Color.White, Modifier.offset(p.wordsX, p.lineTop), shadow = true)
        Row(Modifier.offset(p.wordsX, p.factsTop).height(18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.meta.isNotEmpty()) PText(t.meta, 11.sp, FontWeight.Medium, Color(0xE6DCE3EE), shadow = true)
            t.state?.let { Pill(it.label, Color(it.colour), Color.White) }
            // its tag, or when it is still to come the days left or its day (Titles.shownTag)
            val tag = Titles.shownTag(t)
            if (tag.isNotEmpty()) {
                val (bg, ink) = Titles.tagPill(tag)
                Pill(tag, Color(bg), Color(ink))
            }
        }
        if (plot && t.plot.isNotEmpty()) {
            // a channel's "Now: … · Next: …" is Prism TV's own line (a story is drawn as it is)
            val ours = t.channel.isNotEmpty() && (t.plot.startsWith("Now: ") || t.plot.startsWith("Next: "))
            val story = if (ours) ownWords(t.plot) else t.plot
            if (onCut == null) {
                PText(story, 11.5.sp, FontWeight.Normal, Color(0xCCE1E7F0), Modifier.offset(p.wordsX, p.plotTop).width(p.plotW), maxLines = p.plotLines, lineHeight = 16.sp, shadow = true, raw = true)
            } else MorePlot(
                story, PLOT_TOP, PLOT_W, 3, 11.5.sp, 16.sp, Color(0xCCE1E7F0), plotFocused, onCut,
                plate = DpRect(-8, -5, 16, 57),
            )
        } else if (onCut != null) {
            LaunchedEffect(t.key) { onCut(false) }
        }
    }
}

/**
 * How much lower the title's words sit over the rows (Spotlight's, Peek's): the focused title's synopsis, as the [Hero]
 * draws it ([lines] at most, at the chosen text size), ends [TEXT_GAP] over the row's name at [rowTop]. Negative when
 * the words must rise.
 */
@Composable
private fun wordsDown(t: Title?, plot: Boolean, lines: Int, rowTop: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val k = LocalLook.current.textSize.scale
    val text = if (plot && t != null && !Rows.isViewAll(t)) t.plot else ""
    val high = remember(text, k, density, lines) {
        if (text.isEmpty()) 0 else measurer.measure(
            text,
            TextStyle(fontFamily = Inter, fontSize = 11.5.sp * k, fontWeight = FontWeight.Normal, lineHeight = 16.sp * k),
            overflow = TextOverflow.Ellipsis,
            maxLines = lines,
            constraints = Constraints(maxWidth = with(density) { PLOT_W.roundToPx() }),
            density = density,
        ).size.height
    }
    return rowTop - TEXT_GAP - PLOT_TOP - with(density) { high.toDp() }
}

/** A state or tag in its colour (the skin's pill_tag, 30 px high, capitals). */
@Composable
private fun Pill(text: String, bg: Color, ink: Color) {
    Box(Modifier.height(15.dp).background(bg, RoundedCornerShape(50)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        PText(text.uppercase(), 10.sp, FontWeight.Bold, ink, letterSpacing = 0.4.sp)
    }
}

/** Nothing to show and why: no key, a refused key, or no network. */
@Composable
private fun Trouble(trouble: TmdbTrouble) {
    val (head, line) = when (trouble) {
        TmdbTrouble.NO_KEY -> "Add your TMDb key" to "Titles, pictures and rows come from TMDb. Add your own key in Settings › Accounts."
        TmdbTrouble.KEY_REFUSED -> "TMDb didn’t accept the key" to "Check the TMDb key in Settings › Accounts."
        TmdbTrouble.OFFLINE -> "Couldn’t reach TMDb" to "Check the box’s network. Home tries again when you come back to it."
    }
    Column(Modifier.padding(start = HERO_X).offset(y = NAME_TOP + SPOT_DROP)) {
        PText(head, 32.sp, FontWeight.Bold, Color.White, shadow = true)
        Spacer(Modifier.height(8.dp))
        PText(line, 13.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.width(460.dp), maxLines = 3, shadow = true)
    }
}

/**
 * The rows: one at a time while they have the focus (the next row's name stays off the screen, his ask), sliding
 * up or down a row; the first one peeking in at the foot while the bar or the Spotlight has the focus.
 */
@Composable
private fun Rows(model: HomeModel, inRows: Boolean, bigRow: Boolean, wideRow: Boolean) {
    val rows = model.rows
    if (rows.isEmpty()) return
    val top by animateDpAsState(
        when {
            !inRows -> ROWS_TOP + PEEK
            bigRow -> ROWS_TOP - BIG_UP
            wideRow -> ROWS_TOP + WIDE_DOWN
            else -> ROWS_TOP
        },
        tween(360, easing = Drop), label = "rowsTop",
    )
    val at = if (inRows) model.rowAt.coerceIn(0, rows.size - 1) else 0
    AnimatedContent(
        targetState = at,
        modifier = Modifier.fillMaxSize().offset { IntOffset(0, top.roundToPx()) },
        transitionSpec = {
            val down = targetState > initialState
            (slideInVertically(tween(320, easing = Drop)) { h -> if (down) h / 3 else -h / 3 } + fadeIn(tween(220))) togetherWith
                (slideOutVertically(tween(260, easing = Drop)) { h -> if (down) -h / 3 else h / 3 } + fadeOut(tween(160)))
        },
        label = "row",
    ) { r ->
        val row = rows.getOrNull(r) ?: return@AnimatedContent
        HomeRow(row, model.cardAt(r), model.firstAt(r), lit = inRows && r == model.rowAt, titles = model.cardTitles)
    }
}

/**
 * More rows (Settings › Home › Home layout; his friend's ask, 21 Dec 2026, "see more than one row at a time", as in
 * Nuvio, "but still keep enough space for the title art and synopsis"): the focused row stands under the title's words
 * at the top and the rows after it follow one under another down the screen, their names showing; the row before it
 * slides up and fades away under the words as the focus moves down. The rows slide together as Spotlight's row does
 * (360 ms, easing out). A row of big posters rises as in Spotlight and the words step aside. While the bar or the
 * Spotlight has the focus the first row peeks in at the foot, as in Spotlight. Only the focused row writes the names
 * under its cards (the rows under it are a look ahead, and the last one's names would be cut by the screen's foot).
 * Peek stacks its rows the same way from [stackTop] (the focused row's cards ending at one place, [peekRowTop]),
 * under its words, so the next row peeks in at the foot.
 */
@Composable
private fun MoreRows(model: HomeModel, inRows: Boolean, bigRow: Boolean, stackTop: Dp) {
    val rows = model.rows
    if (rows.isEmpty()) return
    val at = if (inRows) model.rowAt.coerceIn(0, rows.size - 1) else 0
    val top = when {
        !inRows -> ROWS_TOP + PEEK
        bigRow -> ROWS_TOP - BIG_UP
        else -> stackTop
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heights = rows.mapIndexed { i, row -> moreRowHeight(row.spec.shape, lit = inRows && i == at).value }
        val places = RowStack.places(heights, at, top.value, maxHeight.value)
        for ((r, y) in places) key(model.shownHub, r) {
            val row = rows[r]
            val lit = inRows && r == model.rowAt
            val shownY by animateDpAsState(y.dp, tween(360, easing = Drop), label = "moreRowTop")
            val kept by animateFloatAsState(if (r < at) 0f else 1f, tween(if (r < at) 180 else 240), label = "moreRowSeen")
            // a row that comes into the stack (at the foot as the rows rise, or a new hub's) fades in where it stands
            val come = remember { Animatable(0f) }
            LaunchedEffect(Unit) { come.animateTo(1f, tween(240)) }
            // the slide and the fade are read where the row is placed and drawn, never while it is composed: a row in
            // motion is not built again every frame (his "a bit laggy", 22 Dec 2026), only when it shows or goes
            val showing by remember { derivedStateOf { kept * come.value > 0.01f } }
            if (showing) {
                HomeRow(
                    row, model.cardAt(r), model.firstAt(r), lit = lit,
                    modifier = Modifier
                        .offset { IntOffset(0, shownY.roundToPx()) }
                        .graphicsLayer { alpha = (kept * come.value).coerceIn(0f, 1f) },
                    captions = lit, titles = model.cardTitles,
                )
            }
        }
    }
}

/**
 * Rows only (Settings › Home › Home layout; Trung's yes, 23 Dec 2026): the hub bar stays at the top and the rows fill
 * the screen under it, the focused row first ([ROWS_ONLY_TOP]) and the rows after it below, as More rows stacks them;
 * no Spotlight, logo or synopsis. The focused row's heading line carries the focused card's name, year, length and
 * rating on its right. [rise]: the bar has gone (Hide the bar in the rows), the rows rise into its room.
 */
@Composable
private fun RowsOnly(model: HomeModel, inRows: Boolean, rise: Boolean) {
    val rows = model.rows
    if (rows.isEmpty()) return
    val at = model.rowAt.coerceIn(0, rows.size - 1)
    // a card whose row brought no length (TMDb's lists don't): looked up once the focus rests on it
    val focused = model.focused?.takeUnless { Rows.isViewAll(it) }
    LaunchedEffect(focused?.kind, focused?.tmdb) {
        if (focused != null) {
            delay(LENGTH_AFTER_MS)
            model.lookUpLength(focused)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heights = rows.mapIndexed { i, row -> moreRowHeight(row.spec.shape, lit = inRows && i == at).value }
        val places = RowStack.places(heights, at, (if (rise) ROWS_ONLY_TOP - ROWS_ONLY_UP else ROWS_ONLY_TOP).value, maxHeight.value)
        for ((r, y) in places) key(model.shownHub, r) {
            val row = rows[r]
            val lit = inRows && r == model.rowAt
            val shownY by animateDpAsState(y.dp, tween(360, easing = Drop), label = "rowsOnlyTop")
            val kept by animateFloatAsState(if (r < at) 0f else 1f, tween(if (r < at) 180 else 240), label = "rowsOnlySeen")
            val come = remember { Animatable(0f) }
            LaunchedEffect(Unit) { come.animateTo(1f, tween(240)) }
            val showing by remember { derivedStateOf { kept * come.value > 0.01f } }
            if (showing) {
                HomeRow(
                    row, model.cardAt(r), model.firstAt(r), lit = lit,
                    modifier = Modifier
                        .offset { IntOffset(0, shownY.roundToPx()) }
                        .graphicsLayer { alpha = (kept * come.value).coerceIn(0f, 1f) },
                    captions = lit, titles = model.cardTitles,
                    facts = if (lit) focused?.let { RowStack.facts(model.withLength(it)) }.orEmpty() else "",
                )
            }
        }
    }
}

/** How long the focus rests on a card before Rows only looks up its length (a quick move along the row asks nothing). */
private const val LENGTH_AFTER_MS = 400L

/** Rows only's shade: the blurred picture darkened all over, a little more at the foot. */
private fun DrawScope.rowsOnlyShade(page: Size) {
    drawRect(Color.Black.copy(alpha = 0.5f))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.3f)), startY = page.height * 0.5f, endY = page.height))
}

/**
 * More rows with the bar kept: a soft dark pool under the words right of the title art ([k]: 0 none, 1 all of it), as
 * Home's left-side shade is faint that far right. An oval round the line, facts and synopsis only (x 305 to 715 dp;
 * the skin's 0.99.146: the pools go with the synopsis, the left shade stays under the title).
 */
private fun DrawScope.besidePool(page: Size, k: Float) {
    if (k <= 0.01f) return
    val dp = page.width / 960f
    val centre = Offset((HERO_X.value + MORE_BAR_RIGHT.value + PLOT_W.value / 2f) * dp, 140f * dp)
    val rx = (PLOT_W.value / 2f + 75f) * dp
    val ry = 120f * dp
    withTransform({ scale(1f, ry / rx, centre) }) {
        drawCircle(
            Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.32f * k), Color.Black.copy(alpha = 0.16f * k), Color.Transparent), centre, rx),
            radius = rx, center = centre,
        )
    }
}

/** More rows' deeper shade over the lower part of the picture, under the rows ([k]: 0 none, 1 all of it). */
private fun DrawScope.rowsShade(page: Size, k: Float) {
    if (k <= 0.01f) return
    val from = page.height * 0.32f
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.3f * k)), startY = from, endY = page.height * 0.62f),
        topLeft = Offset(0f, from),
        size = Size(page.width, page.height - from),
    )
}

/**
 * The row guide (Settings › Home › Row guide; his friend's ask, 21 Dec 2026: a floating panel with "the name of each
 * row in the hub" and which one is in focus, that doesn't "take over the screen"): the hub's name and its rows on a
 * slim glass plate at the right edge, the focused row lit as the bar's open page is (his word of 30 Dec 2026, on the
 * Kodi skin's 0.99.142: "with the row guide, make the focused row blue like the navigation bar": Apple's blue on the
 * bar's soft pill; it was the focused glass's bright pill), the pill gliding from name to name in 220 ms. It slides in 10 dp from the right and fades in (200 ms) as the focus moves from
 * row to row, and fades away (300 ms) two seconds after the last move. At most nine names show; a longer list scrolls
 * with the focus, a name at a cut end dimmed.
 */
@Composable
private fun RowGuide(model: HomeModel, shown: Boolean) {
    val rows = model.rows
    val look = LocalLook.current
    // (Kodi 0.99.146, his "With the row guide, can it use the same blur as the context menu?") in Light it stands on the
    // long-press menu's Light glass (the picture lifted and washed white); elsewhere the bar's glass, blurred as the menu's
    val menu = rememberMenuGlass()
    val onMenuGlass = menu.light
    val ink = if (onMenuGlass) menu.ink else glassText(GlassRole.BAR)
    val blue = openBlue(onMenuGlass || glassPaleNow())
    val slide = with(LocalDensity.current) { 10.dp.roundToPx() }
    Box(Modifier.fillMaxSize().padding(end = CAPSULE_RIGHT), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(
            visible = shown && rows.size > 1,
            enter = fadeIn(tween(200)) + slideInHorizontally(tween(260, easing = Drop)) { slide },
            exit = fadeOut(tween(300)),
        ) {
            val n = rows.size
            val at = model.rowAt.coerceIn(0, n - 1)
            val count = minOf(n, RowStack.GUIDE_ROWS)
            val start = RowStack.guideStart(n, at)
            val scroll by animateDpAsState(GUIDE_ROW_H * start, tween(260, easing = Drop), label = "guideScroll")
            val lit by animateDpAsState(GUIDE_ROW_H * at, tween(220, easing = Drop), label = "guideLit")
            val hub = (model.hubs + model.menuHubs).firstOrNull { it.id == model.shownHub }?.title.orEmpty()
            Column(
                Modifier
                    .width(IntrinsicSize.Max)
                    .then(
                        if (onMenuGlass) menu.place.glass(RoundedCornerShape(18.dp), role = GlassRole.BAR, shadow = true, tint = menu.tint, pictureFilter = menu.picture)
                        else Modifier.glass(RoundedCornerShape(18.dp), role = GlassRole.BAR, shadow = true),
                    )
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            ) {
                if (hub.isNotEmpty()) {
                    PText(hub.uppercase(), 9.5.sp, FontWeight.SemiBold, ink.copy(alpha = 0.55f), Modifier.padding(start = 10.dp, end = 10.dp, bottom = 4.dp), letterSpacing = 0.6.sp)
                }
                Box(Modifier.fillMaxWidth().height(GUIDE_ROW_H * count).clipToBounds()) {
                    Box(
                        Modifier
                            .offset { IntOffset(0, (lit - scroll).roundToPx()) }
                            .fillMaxWidth()
                            .height(GUIDE_ROW_H)
                            .clip(RoundedCornerShape(GUIDE_ROW_H / 2))
                            .background(ink.copy(alpha = 0.14f)),
                    )
                    // the whole list, unbounded by the window it scrolls in (a bounded column squeezes the rows past it to nothing)
                    Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -scroll.roundToPx()) }) {
                        rows.forEachIndexed { i, r ->
                            val on = i == at
                            // a name at an end where more are hidden is dimmed: the list goes on that way
                            val cut = (i == start && start > 0) || (i == start + count - 1 && start + count < n)
                            Box(Modifier.height(GUIDE_ROW_H).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                                PText(
                                    r.spec.title, 12.sp, if (on) FontWeight.SemiBold else FontWeight.Medium,
                                    if (on) blue else ink.copy(alpha = if (cut) 0.4f else 0.8f), Modifier.widthIn(max = 190.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A row of the row guide. */
private val GUIDE_ROW_H = 26.dp

/**
 * The open hub's blue words on their soft pill (the bar, the side menu, the row guide): Light's pale glass keeps Apple's
 * blue; (Kodi 0.99.154, his test of 0.99.153: the row guide's lit row hard to read, its blue looking doubled) where the
 * words are white, the light blue the skin gives its soft pill (OPEN_BLUE_SOFT): 0091FF read 1.3 to 3.0 : 1 on the
 * app's 14 % white pill over the bar's glass, A8D6FF 2.1 to 6.6 : 1. The app's pill is soft in every step, so the
 * skin's deep blue for its solid Frosted pill (0.99.156's #00389A) does not apply here.
 */
private fun openBlue(pale: Boolean): Color = if (pale) AppleBlue.Light else OPEN_BLUE_SOFT

private val OPEN_BLUE_SOFT = Color(0xFFA8D6FF)

@Composable
private fun HubBar(model: HomeModel, ccOpen: Boolean) {
    val hubs = model.hubs
    val onBar = model.area == HomeArea.BAR && !ccOpen
    val inMenu = onBar && model.menuAt >= 0
    // where the menu tab stands (its drop-down starts at the tab, the skin's "window should start at the tab")
    var tabX by remember { mutableStateOf(-1f) }
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().padding(top = BAR_TOP), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .offset(x = BAR_SHIFT)
                .height(BAR_H)
                .glass(RoundedCornerShape(BAR_H / 2), role = GlassRole.BAR, shadow = true)
                .padding(BAR_PAD),
            horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            hubs.forEachIndexed { i, hub ->
                // in the menu, its tab stays selected (the skin's MORE_LIT), the row in focus is the menu's
                val focused = onBar && !inMenu && i == model.barAt
                val active = (!onBar || inMenu) && i == model.barAt
                when (hub.id) {
                    HomeModel.SEARCH -> {
                        Box(Modifier.width(1.dp).height(13.dp).background(glassText(GlassRole.BAR).copy(alpha = 0.35f)))
                        Spacer(Modifier.width(6.dp))
                        Tab(null, focused, active)
                    }
                    HomeModel.MORE -> Tab(
                        hub.title, focused, active, icon = Icons.Rounded.ChangeHistory, style = model.navStyle,
                        modifier = Modifier.onGloballyPositioned { tabX = it.positionInRoot().x / density },
                        // cut glass while in focus, its menu open, or one of its hubs the open one (MORE_LIT)
                        prism = (onBar && i == model.barAt) || model.menuHubOpen,
                    )
                    else -> Tab(hub.title, focused, active, icon = HUB_ICONS[hub.id], style = model.navStyle)
                }
            }
        }
    }
    if (tabX >= 0f) MenuDrop(model, open = model.menuOpen && !ccOpen, x = tabX.dp, y = BAR_TOP + BAR_H + 5.dp)
    }
}

/**
 * The menu tab's drop-down (the skin's menu_drop, 0.99.4: "The drop down should be Liquid Glass and window should
 * start at the tab"): the side menu's glass plate 5 dp under the bar, from the tab's left edge, a row per page kept
 * in it (150 x 32 dp, 2 dp apart, 7 dp in), the page's symbol 10 dp in and its name 35 dp in. It slides 6 dp down
 * and fades in (200 ms) as the tab takes the focus, and fades out (120 ms).
 */
@Composable
private fun MenuDrop(model: HomeModel, open: Boolean, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp) {
    val list = model.menuHubs
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    androidx.compose.animation.AnimatedVisibility(
        visible = open && list.isNotEmpty(),
        modifier = Modifier.offset(x = x, y = y),
        enter = fadeIn(tween(160)) + slideInVertically(tween(200, easing = Drop)) { -it / 20 },
        exit = fadeOut(tween(120)),
    ) {
        Column(
            Modifier
                .glass(RoundedCornerShape(20.dp), role = GlassRole.BAR, shadow = true)
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            list.forEachIndexed { n, hub ->
                val lit = n == model.menuAt
                val ink = if (lit) f.text else glassText(GlassRole.BAR).copy(alpha = 0.85f)
                Row(
                    Modifier
                        .size(150.dp, 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .then(if (lit) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom))) else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(10.dp))
                    HUB_ICONS[hub.id]?.let { PIcon(it, ink, 16.dp) }
                    Spacer(Modifier.width(9.dp))
                    PText(hub.title, 13.5.sp, FontWeight.Medium, ink)
                }
            }
        }
    }
}

/**
 * The menu tab's word while lit (gen_textures.SPECTRUM: his "Spectral identity" swatch, made bright so it reads on
 * the pearl pill, his pick B2 of 7 Dec 2026), and the pill's pearl white, left to right.
 */
private val SPECTRUM = listOf(
    0xFF41A9F5, 0xFF75A1F8, 0xFF8F9BF9, 0xFFA395F9, 0xFFBE8AF9, 0xFFD97CF8, 0xFFF871C9, 0xFFF87B8C, 0xFFF48526, 0xFFDC930C, 0xFF0ABB45,
).map { Color(it) }
private val PEARL = listOf(Color(0xFFE4EAF6), Color(0xFFEEE0DA))

/**
 * The menu tab's lit pill (gen_textures.crystal_pill and prism_glow, 0.99.16 to 0.99.96): pearl white, the word's
 * colours as a soft haze that breathes (12 % to 17 % over 2.6 s), a gloss along the top, a bright rim, and a soft
 * white glow round it.
 */
@Composable
private fun CrystalPill(modifier: Modifier, moving: Boolean) {
    val haze = if (moving) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "prism")
        t.animateFloat(0.12f, 0.17f, androidx.compose.animation.core.infiniteRepeatable(tween(2600), androidx.compose.animation.core.RepeatMode.Reverse), label = "haze").value
    } else 0.12f
    val shape = RoundedCornerShape(TAB_H / 2)
    Box(modifier) {
        // the glow: 5 dp of soft white round the pill
        for (k in 1..3) {
            Box(Modifier.matchParentSize().padding(0.dp).graphicsLayer { scaleX = 1f + k * 0.05f; scaleY = 1f + k * 0.12f }
                .background(Color.White.copy(alpha = 0.10f), shape))
        }
        Box(Modifier.matchParentSize().clip(shape).background(Brush.horizontalGradient(PEARL)))
        Box(Modifier.matchParentSize().clip(shape).alpha(haze * 2f).background(Brush.horizontalGradient(listOf(Color.Transparent) + SPECTRUM.map { it.copy(alpha = 0.5f) } + Color.Transparent)))
        Box(Modifier.matchParentSize().clip(shape).background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.42f), 0.45f to Color.White.copy(alpha = 0f))))
        Box(Modifier.matchParentSize().border(0.5.dp, Color.White.copy(alpha = 0.84f), shape))
    }
}

@Composable
private fun Tab(
    title: String?, focused: Boolean, active: Boolean, icon: ImageVector? = null, style: String = "text", modifier: Modifier = Modifier,
    prism: Boolean = false,
) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val lit by animateFloatAsState(if (focused || prism) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "tab")
    // no lean on the bar's tabs (Trung, 14 Dec 2026: "no wobbly in the navigation bar"): only the cards lean
    // The skin (PTNavCol): focused, the appearance's focused text on the bright pill; the open hub, Apple's blue
    // (light on light glass, dark on the rest; Trung, 9 Dec 2026: "the text of the selected tab" blue, as in Kodi)
    val ink = when {
        prism -> Color(0xFF1C1C1E)
        focused -> f.text
        active -> openBlue(glassPaleNow())
        else -> glassText(GlassRole.BAR)
    }
    val shape = RoundedCornerShape(TAB_H / 2)
    if (prism && title != null) {
        Box(modifier.height(TAB_H).widthIn(min = TAB_H), contentAlignment = Alignment.Center) {
            CrystalPill(Modifier.matchParentSize().alpha(lit), moving = !look.lite)
            val words = TextStyle(
                fontFamily = Inter, fontSize = 13.5.sp * look.textSize.scale, fontWeight = FontWeight.Medium,
                brush = Brush.horizontalGradient(SPECTRUM),
            )
            when {
                style == "icons" && icon != null -> Box(Modifier.width(33.dp), contentAlignment = Alignment.Center) { PIcon(icon, SPECTRUM[3], 13.dp) }
                style != "text" && icon != null -> Row(Modifier.padding(start = 9.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    PIcon(icon, SPECTRUM[0], 13.dp)
                    Spacer(Modifier.width(4.dp))
                    BasicText(ownWords(title), style = words, maxLines = 1)
                }
                else -> BasicText(ownWords(title), Modifier.padding(horizontal = 14.dp), style = words, maxLines = 1)
            }
        }
        return
    }
    Box(
        modifier
            .height(TAB_H)
            .widthIn(min = TAB_H)
            .clip(shape)
            .then(if (active) Modifier.background(glassText(GlassRole.BAR).copy(alpha = 0.14f)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (lit > 0.01f) {
            Box(Modifier.matchParentSize().alpha(lit).background(Brush.verticalGradient(listOf(f.top, f.bottom))))
        }
        when {
            title == null -> PIcon(Icons.Rounded.Search, ink, 16.dp)
            icon == null || style == "text" -> PText(title, 13.5.sp, FontWeight.Medium, ink, Modifier.padding(horizontal = 14.dp))
            // the skin: icons only, a 66 px tab with the 26 px icon in its middle
            style == "icons" -> Box(Modifier.width(33.dp), contentAlignment = Alignment.Center) { PIcon(icon, ink, 13.dp) }
            // icons and text: the icon 18 px in, the name 8 px after it
            else -> Row(Modifier.padding(start = 9.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                PIcon(icon, ink, 13.dp)
                Spacer(Modifier.width(4.dp))
                PText(title, 13.5.sp, FontWeight.Medium, ink)
            }
        }
    }
}

/**
 * The side menu (Settings › Home › Bar position: Side; the skin's group 9500, 0.80.0 and 0.99.14): the bar on its
 * side, a floating glass plate 20 dp in and 24 dp down, 210 dp wide and as tall as its rows; the profile's picture
 * (36 dp) with its name and the time at its top; then Search, Watch Now, the bar's pages and the menu tab's row
 * (186 x 32 dp rows, 2 dp apart, from 89 dp down), the menu tab's fly-out beside its row. With the focus on the
 * content it slides 260 dp away to the left and fades (360 ms); with the focus on it the screen dims 35 %.
 */
@Composable
private fun SideMenu(model: HomeModel, focused: Boolean, avatar: String, who: String, clock: () -> String) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val f = glassFocus(look.glassLook)
    val dim by animateFloatAsState(if (focused) 0.35f else 0f, tween(300), label = "sideDim")
    val shown by animateFloatAsState(if (focused) 1f else 0f, tween(300), label = "sideShown")
    val shift by animateDpAsState(if (focused) 0.dp else (-260).dp, tween(360, easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)), label = "sideShift")
    if (dim > 0.005f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    if (shown < 0.01f) return
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(5_000)
        }
    }
    val items = model.sideItems
    val ink = glassText(GlassRole.BAR)
    val blue = openBlue(glassPaleNow())
    Box(Modifier.fillMaxSize().offset { IntOffset(shift.roundToPx(), 0) }.alpha(shown)) {
        Box(Modifier.offset(20.dp, 24.dp).size(210.dp, (76 + items.size * 34).dp).glass(RoundedCornerShape(20.dp), role = GlassRole.BAR, shadow = true))
        Box(Modifier.offset(35.dp, 39.dp)) {
            if (hasAvatar(avatar)) AvatarDisc(avatar, 36.dp)
            else Box(Modifier.size(36.dp).clip(CircleShape).background(ink.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                PIcon(Icons.Rounded.Person, ink, 24.dp)
            }
        }
        PText(who.ifEmpty { "Main" }, 15.5.sp, FontWeight.Medium, ink, Modifier.offset(80.dp, 40.dp).width(135.dp))
        PText(time, 13.5.sp, FontWeight.Normal, ink.copy(alpha = 0.7f), Modifier.offset(80.dp, 58.dp).width(135.dp))
        Column(Modifier.offset(32.dp, 89.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items.forEachIndexed { i, hub ->
                val lit = focused && model.menuAt < 0 && i == model.sideAt
                val open = hub.id == model.shownHub && !lit
                val prism = hub.id == HomeModel.MORE && ((focused && i == model.sideAt) || model.menuHubOpen)
                val rowInk = when {
                    prism -> Color(0xFF1C1C1E)
                    lit -> f.text
                    open -> blue
                    else -> ink.copy(alpha = 0.85f)
                }
                val shape = RoundedCornerShape(16.dp)
                Box(Modifier.size(186.dp, 32.dp), contentAlignment = Alignment.CenterStart) {
                    when {
                        prism -> CrystalPill(Modifier.matchParentSize(), moving = !look.lite)
                        lit -> Box(Modifier.matchParentSize().clip(shape).background(Brush.verticalGradient(listOf(f.top, f.bottom))))
                        open -> Box(Modifier.matchParentSize().clip(shape).background(ink.copy(alpha = 0.14f)))
                    }
                    val icon = when (hub.id) {
                        HomeModel.SEARCH -> Icons.Rounded.Search
                        HomeModel.MORE -> Icons.Rounded.ChangeHistory
                        else -> HUB_ICONS[hub.id]
                    }
                    icon?.let { PIcon(it, if (prism) SPECTRUM[0] else rowInk, 16.dp, Modifier.offset(x = 11.dp)) }
                    if (prism) {
                        BasicText(
                            ownWords(hub.title), Modifier.offset(x = 38.dp), maxLines = 1,
                            style = TextStyle(fontFamily = Inter, fontSize = 13.5.sp * look.textSize.scale, fontWeight = FontWeight.Medium, brush = Brush.horizontalGradient(SPECTRUM)),
                        )
                    } else {
                        PText(hub.title, 13.5.sp, FontWeight.Medium, rowInk, Modifier.offset(x = 38.dp).width(140.dp))
                    }
                }
            }
        }
    }
    // the menu tab's fly-out beside its row (where its rows fit below; higher when the menu is long)
    MenuDrop(model, open = model.menuOpen && focused, x = 236.dp, y = 82.dp + (model.flyRow * 34).dp)
}

/** The skin's hub icons (hub_<name>_26x26.png) as the nearest rounded symbols. */
private val HUB_ICONS: Map<String, ImageVector> = mapOf(
    "watch" to Icons.Rounded.Home, "movies" to Icons.Rounded.Movie, "tv" to Icons.Rounded.Tv,
    "discover" to Icons.Rounded.Explore, "music" to Icons.Rounded.MusicNote, "upcoming" to Icons.Rounded.Schedule,
    "servers" to Icons.Rounded.Dns, "iptv" to Icons.Rounded.LiveTv, "youtube" to Icons.Rounded.SmartDisplay,
    "addons" to Icons.Rounded.Extension, "photos" to Icons.Rounded.PhotoLibrary,
)

/** The notifications' badge on the bell (iOS's system red, the skin's badge.png). */
private val BADGE_RED = Color(0xFFFF3B30)

/** The right capsule: the time, the alerts bell and the profile picture. On Kodi it is where the Control Centre opens. */
@Composable
private fun RightCapsule(focused: Boolean, clock: () -> String, party: Int = 0, avatar: String = "", weather: Weather? = null, fahrenheit: Boolean = false, alerts: Int = 0) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val f = glassFocus(look.glassLook)
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "capsule")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "capsuleLit")
    val ink = if (focused) f.text else glassText(GlassRole.BAR)
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(5_000)
        }
    }
    val shape = RoundedCornerShape(BAR_H / 2)
    Box(Modifier.fillMaxWidth().padding(top = BAR_TOP, end = CAPSULE_RIGHT), contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .graphicsLayer { scaleX = grow; scaleY = grow }
                .height(BAR_H)
                .glass(shape, role = GlassRole.BAR, shadow = true),
            contentAlignment = Alignment.Center,
        ) {
            if (lit > 0.01f) {
                Box(Modifier.matchParentSize().alpha(lit).background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape))
            }
            Row(Modifier.padding(start = 10.dp, end = 4.5.dp), verticalAlignment = Alignment.CenterVertically) {
                // in a Watch Party the capsule grows at its left (the skin's party_mark, 83 px): Google's "groups", how
                // many are watching, and a hairline before the time
                if (party > 0) {
                    PIcon(Icons.Rounded.Groups, ink, 15.dp)
                    PText("$party", 13.5.sp, FontWeight.Medium, ink, Modifier.padding(start = 2.dp).width(15.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                    Box(Modifier.padding(start = 3.5.dp, end = 5.dp).size(1.dp, 13.dp).background(ink.copy(alpha = 0.3f)))
                }
                PText(time, 13.5.sp, FontWeight.Medium, ink, Modifier.widthIn(min = 52.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                // the weather's symbol and its temperature (the skin's 0.99.14 order: time, weather, notifications, profile)
                if (weather != null) {
                    Spacer(Modifier.width(5.dp))
                    WeatherGlyph(weather.kind, weather.isDay, 17.dp, ink)
                    PText(
                        WeatherWords.degrees(weather.tempC, fahrenheit), 13.5.sp, FontWeight.Medium, ink,
                        Modifier.widthIn(min = 26.dp), align = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.width(4.dp))
                } else {
                    Spacer(Modifier.width(9.dp))
                }
                // the bell, with the notifications' count on a red badge at its top right (the skin's 18 dp group:
                // the badge 11 dp at 8, 5.5)
                Box(Modifier.size(18.dp, BAR_H)) {
                    PIcon(Icons.Rounded.Notifications, ink, 15.dp, Modifier.align(Alignment.CenterStart))
                    if (alerts > 0) Box(
                        Modifier.offset(8.dp, 5.5.dp).size(11.dp).clip(CircleShape).background(BADGE_RED),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(if (alerts > 99) "99" else "$alerts", 9.sp, FontWeight.SemiBold, Color.White, align = androidx.compose.ui.text.style.TextAlign.Center, scaled = false)
                    }
                }
                Spacer(Modifier.width(6.dp))
                // the profile's own picture (the launcher's Prism avatar), else the plain one in the accent colour
                if (hasAvatar(avatar)) AvatarDisc(avatar, 23.dp)
                else Box(
                    Modifier
                        .size(23.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.95f), p.accent.copy(alpha = 0.7f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    PIcon(Icons.Rounded.Person, Color.White, 16.dp)
                }
            }
        }
    }
}

/** The Spotlight's buttons and page dots (its words are the [Hero]'s). */
@Composable
private fun Spotlight(model: HomeModel) {
    // not while the synopsis above holds the focus ("MORE"): two lit at once on his boxes (21 Dec 2026)
    val on = model.area == HomeArea.SPOTLIGHT && !model.plotFocused
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = HERO_X, top = BUTTONS_TOP),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton("Play", Icons.Rounded.PlayArrow, on && model.buttonAt == 0, Modifier.widthIn(min = 85.dp), height = BUTTON_H, textSize = 13.5.sp)
            GlassButton("More Info", Icons.Rounded.Info, on && model.buttonAt == 1, Modifier.widthIn(min = 93.dp), height = BUTTON_H, textSize = 13.5.sp)
        }
        if (model.spotlight.size > 1 && model.rows.isEmpty()) {
            PageDots(model.spotlight.size, model.spotAt, Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp))
        } else if (model.spotlight.size > 1) {
            // over the peeking row: the dots sit under the buttons, as the skin's (DOTS_Y 874 px)
            PageDots(model.spotlight.size, model.spotAt, Modifier.align(Alignment.TopCenter).padding(top = 440.dp))
        }
    }
}

/**
 * The Spotlight's page dots, the launcher's (its HomeScreen PageDots; Trung, 9 Dec 2026: "the spotlight on the
 * launcher is better"): centred 28 dp above the foot, 7 dp dots 7 dp apart, white at 42 %; the title on show is a
 * capsule 18 dp wide at 95 %, which grows out of its dot and draws back into it as the Spotlight turns.
 */
@Composable
private fun PageDots(count: Int, index: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == index) 18.dp else 7.dp, label = "dot")
            Box(Modifier.size(w, 7.dp).background(Color.White.copy(alpha = if (i == index) 0.95f else 0.42f), CircleShape))
        }
    }
}
