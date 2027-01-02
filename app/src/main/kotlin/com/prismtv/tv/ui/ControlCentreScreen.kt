package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.prismtv.core.weather.Weather
import com.prismtv.core.weather.WeatherKind
import com.prismtv.core.weather.WeatherWords
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.layout.ContentScale
import com.prismtv.core.music.MusicWords
import com.prismtv.tv.cc.CcNote
import com.prismtv.tv.cc.CcNowPlaying
import com.prismtv.tv.pictures.rememberPicture
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.NetworkWifi1Bar
import androidx.compose.material.icons.rounded.NetworkWifi3Bar
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PlayerGlyphs
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.cc.NetState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The Kodi skin's Control Centre (gen_skin.control_centre; 1080p px / 2 = dp): a column 430 px wide at x 1430, its
// right edge the capsule's; the line above on the bar's own line (the profile picture 60 px); then, 20 px apart,
// Power (205 x 204) beside the network pill over Do Not Disturb (205 x 92), Phone beside Sleep Timer, four circles
// of 92 px with their caption under them.
private val CC_X = 715.dp
private val CC_W = 215.dp
private val GAP = 10.dp
private val ROW = 46.dp
private val COL = 102.5.dp
private val BIG = 102.dp
private val CIRCLE = 46.dp
private val BANNER_TOP = 44.dp
private val FACE = 30.dp
private val CC_TOP = BANNER_TOP + FACE + GAP
private val SECOND_TOP = CC_TOP + BIG + GAP
private val CIRCLES_TOP = SECOND_TOP + ROW + GAP

/** What stands under the circles and their caption (the skin's circles block, 126 px, then 20 px). */
private val UNDER_CIRCLES = CIRCLES_TOP + 63.dp + GAP

/** Now Playing's card (the skin's CC_PLAYING: 230 px tall, its buttons' row at 166 px), then Watch Party's wide pill. */
private val NP_H = 115.dp
private val NP_TEXT = 69.dp
private val NP_W = CC_W - NP_TEXT - 8.dp
private val PARTY_TOP = UNDER_CIRCLES
private val PARTY_TOP_PLAYING = UNDER_CIRCLES + NP_H + GAP

/**
 * The weather's card (the skin's CC_WEATHER: 158 px tall with the weather, 84 px the short card), over Watch Party.
 * Its forecast: two days at the right (the skin's column is 430 px wide, under 480: two days beside the weather now),
 * each 36 dp, from [WX_DAYS_X].
 */
private val WX_H = 79.dp
private val WX_SHORT = 42.dp
private val WX_DAY = 36.dp
private val WX_DAYS_X = CC_W - 5.dp - WX_DAY * 2

/**
 * The notifications (the skin's, 1080p px / 2): a heading 20 dp tall with Clear All (76 dp in focus), then cards of a
 * pill's height; a card's Clear box is 56 dp wide.
 */
private val NOTE_HEAD = 20.dp
private val NOTE_H = ROW
private val NOTE_CLEAR_W = 56.dp
private val CLEAR_ALL_W = 76.dp

/** The skin's CC_DARK: the words on a white focus. */
private val CC_DARK = Color(0xFF111111)

/** The column is a list that scrolls (the skin's grouplist, its foot 12 px over the screen's): the focus stays in view. */
private val CC_FOOT = 534.dp

/** The card's buttons (the skin's npx_*): a symbol in the glass's ink; in focus dark on a near-white disc. */
private val NP_DISC = Color(0xFFF6F6F8)
private val NP_INK = Color(0xFF101014)

/** The skin's colours for a thing that is on: blue; Do Not Disturb purple, Sleep Timer orange (0.99.19). */
private val BLUE = Color(0xFF3088FF)
private val PURPLE = Color(0xFF7D7AFF)
private val ORANGE = Color(0xFFFF9F0A)
private val RED = Color(0xFFFF453A)

/** The skin's ds_ccdim: near-black at 45 % (Balanced, Dark), 30 % in Light (the launcher's, measured, 0.99.25). */
private fun ccDim(dark: Boolean) = Color(0xFF1B1C21).copy(alpha = if (dark) 0x73 / 255f else 0x4D / 255f)

/** Its slide in: from 30 dp right and 10 dp up, 240 ms, cubic out (the skin's 60,-20 px). */
private val CUBIC_OUT = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

@Composable
fun ControlCentreScreen(model: ControlCentreModel, clock: () -> String) {
    val p = LocalPalette.current
    val dim = ccDim(p.isDark)
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(240, easing = CUBIC_OUT)) }
    // the network and the Sleep Timer's minutes, looked at again while it is open
    var minute by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            model.refreshNetwork()
            minute++
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(dim))
        // its glass sees the page behind it (GlassOver in PrismRoot)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = (1f - t.value) * 30.dp.toPx()
                    translationY = (1f - t.value) * (-10).dp.toPx()
                },
        ) {
            Banner(model, clock, dim)
            val playing = model.nowPlaying != null
            val scroll by animateDpAsState(ccScroll(model.focus, model.noteAt, playing, model.weatherCard, model.weather != null), tween(320, easing = CUBIC_OUT), label = "ccScroll")
            // the tiles go while the network panel stands over them: its round corners showed the white Network pill
            // behind them (box test of preview 509)
            val tiles by animateFloatAsState(if (model.netOpen && model.netPanel != null) 0f else 1f, tween(160), label = "ccTiles")
            // what scrolls goes under the line above, as the skin's list ends at its top
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(BelowCut(CC_TOP - 10.dp))
                    .graphicsLayer {
                        translationY = -scroll.toPx()
                        alpha = tiles
                    },
            ) {
                Grid(model, dim, minute)
            }
            // the network panel over the column, out of the Network pill (the launcher's Connection panel)
            val panel = model.netPanel
            if (model.netOpen && panel != null) {
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(2_000)
                        panel.refresh()
                    }
                }
                NetPanelView(panel, model.netButton, CC_X + COL + GAP + COL, CC_TOP - scroll, dim)
            }
        }
    }
    // the Control Centre gone (a notification opened, the screensaver): the panel folds away, a speed test stops
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (model.netOpen) model.closeNet() } }
}

/** The line above: the time and the full date, Prism TV's Settings (a small round button), the profile picture. */
@Composable
private fun Banner(model: ControlCentreModel, clock: () -> String, dim: Color) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(5_000)
        }
    }
    // in English, which the words tables put in the menus' language ("Do. 1. Jan."); the box's own language could
    // differ from the menus'
    val date = remember(time) { SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(Date()) }
    val faceX = CC_X + CC_W - FACE
    val setX = faceX - 6.dp - 24.dp
    // the words end beside the button; a long date grows to the left
    Row(
        Modifier.offset(x = setX - 7.dp - 230.dp, y = BANNER_TOP).width(230.dp).height(FACE),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PText(time, 15.sp, FontWeight.SemiBold, Color.White, shadow = true)
        PText(date, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.70f), shadow = true)
    }
    val setFocused = model.focus == CcItem.SETTINGS
    Lit(setFocused, Modifier.offset(x = setX, y = BANNER_TOP + 3.dp).size(24.dp), CircleShape, dim) {
        PIcon(Icons.Rounded.Tune, if (setFocused) f.text else glassText(), 13.dp)
    }
    val faceFocused = model.focus == CcItem.PROFILE
    val grow by animateFloatAsState(if (faceFocused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "face")
    Box(
        Modifier
            .offset(x = faceX, y = BANNER_TOP)
            .size(FACE)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(if (faceFocused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .padding(if (faceFocused) 3.dp else 0.dp)
            .glass(CircleShape, veil = dim),
        contentAlignment = Alignment.Center,
    ) {
        // the profile's own picture (the launcher's Prism avatar), else the plain one on the glass
        val face = model.face
        if (hasAvatar(face)) AvatarDisc(face, FACE) else PIcon(Icons.Rounded.Person, glassText(), 20.dp)
    }
}

@Composable
private fun Grid(model: ControlCentreModel, dim: Color, minute: Int) {
    val net = model.net
    val right = CC_X + COL + GAP

    // Power: two pills tall, its symbol over its name
    Lit(model.focus == CcItem.POWER, Modifier.offset(CC_X, CC_TOP).size(COL, BIG), RoundedCornerShape(26.dp), dim) { focused ->
        val ink = inkOf(focused)
        Box(Modifier.fillMaxSize()) {
            PIcon(Icons.Rounded.PowerSettingsNew, ink, 46.dp, Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
            PText("Power", 12.sp, FontWeight.Medium, ink, Modifier.align(Alignment.TopCenter).padding(top = 77.dp))
        }
    }
    Pill(
        model.focus == CcItem.NETWORK, right, CC_TOP, dim,
        icon = when {
            net.kind == NetState.Kind.ETHERNET -> Icons.Rounded.SettingsEthernet
            net.kind == NetState.Kind.NONE -> Icons.Rounded.WifiOff
            net.bars >= 3 -> Icons.Rounded.Wifi
            net.bars == 2 -> Icons.Rounded.NetworkWifi3Bar
            else -> Icons.Rounded.NetworkWifi1Bar
        },
        on = net.connected, tint = BLUE, line1 = net.title, line2 = net.subtitle,
    )
    Pill(model.focus == CcItem.DND, right, CC_TOP + ROW + GAP, dim, Icons.Rounded.DarkMode, model.dnd, PURPLE, "Do Not", "Disturb", both = true)
    Pill(model.focus == CcItem.PHONE, CC_X, SECOND_TOP, dim, Icons.Rounded.PhoneIphone, model.phoneRunning, BLUE, "Phone", if (model.phoneRunning) "On" else "Off")
    val left = remember(minute, model.sleepEnds) { model.sleepLeft() }
    // the skin's PTSleepSub: Sleep Timer while off; while it runs, the minutes left, and Cancel in focus
    val sleepFocused = model.focus == CcItem.SLEEP
    Pill(
        sleepFocused, right, SECOND_TOP, dim, Icons.Rounded.Timer, left > 0, ORANGE,
        "Sleep", when {
            left > 0 && sleepFocused -> "Cancel"
            left > 0 -> "$left min"
            else -> "Timer"
        }, both = true,
    )

    val circles = listOf(
        CcItem.REFRESH to Icons.Rounded.Refresh,
        CcItem.SOUNDS to (if (model.sounds) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff),
        CcItem.SAVER to Icons.Rounded.Landscape,
        CcItem.ANDROID to Icons.Rounded.Settings,
    )
    circles.forEachIndexed { i, (item, icon) ->
        val focused = model.focus == item
        val mute = item == CcItem.SOUNDS && !model.sounds
        Lit(
            focused, Modifier.offset(CC_X + 0.5.dp + (CIRCLE + GAP) * i, CIRCLES_TOP).size(CIRCLE), CircleShape, dim,
            fill = if (focused && mute) RED else null,
        ) { f ->
            val ink = when {
                mute && f -> Color.White
                mute -> RED
                else -> inkOf(f)
            }
            PIcon(icon, ink, 20.dp)
        }
    }
    val hint = model.hint
    PText(
        hint.orEmpty(), 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.70f),
        Modifier.offset(CC_X, CIRCLES_TOP + CIRCLE + 4.dp).width(CC_W).alpha(if (hint != null) 1f else 0f),
        align = TextAlign.Center, shadow = true,
    )
    val playing = model.nowPlaying
    LaunchedEffect(playing == null) { model.cardGone() }
    if (playing != null) NowPlayingCard(model, playing, dim)
    // the weather's card under them (with the weather off, none), then Watch Party: its symbol blue and its second
    // line the code and how many watch while a party is on
    val under = if (playing != null) PARTY_TOP_PLAYING else PARTY_TOP
    val weather = model.weather
    if (model.weatherCard) WeatherCard(model.focus == CcItem.WEATHER, under, dim, weather, model.fahrenheit)
    val party = model.party
    val partyY = under + weatherSpace(model.weatherCard, weather != null)
    Pill(
        model.focus == CcItem.PARTY, CC_X, partyY, dim, Icons.Rounded.Groups,
        party != null, BLUE, "Watch Party", party ?: "Join with a code", width = CC_W,
    )
    // the notifications under it: their heading with Clear All, then a card each
    val notes = model.notes.take(model.noteRows)
    if (notes.isNotEmpty()) {
        val headY = partyY + ROW + GAP
        NotesHeading(model.focus == CcItem.CLEAR_ALL, headY, dim)
        notes.forEachIndexed { i, note ->
            NoteCard(
                note, headY + NOTE_HEAD + GAP + (NOTE_H + GAP) * i, dim,
                focused = model.focus == CcItem.NOTE && model.noteAt == i,
                open = model.focus == CcItem.NOTE_CLEAR && model.noteAt == i,
            )
        }
    }
}

/**
 * The notifications' heading (the skin's, 0.99.58: white on the dimmed picture, not on glass) and Clear All: a small
 * glass x at the right that opens into a white pill with its words while in focus (the launcher's).
 */
@Composable
private fun NotesHeading(focused: Boolean, y: Dp, dim: Color) {
    val open by animateFloatAsState(if (focused) 1f else 0.26f, tween(180, easing = CUBIC_OUT), label = "clearAll")
    Box(Modifier.offset(CC_X, y).size(CC_W, NOTE_HEAD)) {
        PText(
            "Notifications", 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.95f),
            Modifier.offset(3.dp, 0.dp).width(150.dp).height(NOTE_HEAD).wrapContentHeight(Alignment.CenterVertically), shadow = true,
        )
        if (!focused && open < 0.3f) {
            Box(
                Modifier.align(Alignment.TopEnd).size(NOTE_HEAD).glass(CircleShape, role = GlassRole.CONTROL, veil = dim),
                contentAlignment = Alignment.Center,
            ) {
                PIcon(Icons.Rounded.Close, glassText(), 9.dp)
            }
        } else {
            // the pill grows from the x's place at the right edge (the skin's zoom from 26 % about its right end)
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(CLEAR_ALL_W, NOTE_HEAD)
                    .graphicsLayer {
                        scaleX = open
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                    }
                    .clip(RoundedCornerShape(NOTE_HEAD / 2))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                PText("Clear All", 11.sp, FontWeight.Medium, CC_DARK.copy(alpha = ((open - 0.26f) / 0.74f).coerceIn(0f, 1f)))
            }
        }
    }
}

/**
 * A notification's card (the skin's, 1080p px / 2): the episode's picture at the left, "Show  ·  S1 E2" and when it
 * is out beside it. Left or Right ([open]) slides it 66 dp aside and its Clear box comes in at the right, fading in
 * and growing from 70 %; OK there clears it.
 */
@Composable
private fun NoteCard(note: CcNote, y: Dp, dim: Color, focused: Boolean, open: Boolean) {
    val slide by animateDpAsState(if (open) NOTE_CLEAR_W + GAP else 0.dp, tween(190, easing = CUBIC_OUT), label = "noteSlide")
    val shown by animateFloatAsState(if (open) 1f else 0f, tween(190, easing = CUBIC_OUT), label = "noteClear")
    if (shown > 0.01f) {
        Box(
            Modifier
                .offset(CC_X + CC_W - NOTE_CLEAR_W, y)
                .size(NOTE_CLEAR_W, NOTE_H)
                .graphicsLayer {
                    alpha = shown
                    val z = 0.7f + 0.3f * shown
                    scaleX = z
                    scaleY = z
                }
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.95f)),
        ) {
            PIcon(Icons.Rounded.Close, CC_DARK, 14.dp, Modifier.offset(21.dp, 9.dp))
            PText(
                "Clear", 11.sp, FontWeight.Medium, CC_DARK,
                Modifier.offset(0.dp, 24.dp).width(NOTE_CLEAR_W).height(14.dp).wrapContentHeight(Alignment.CenterVertically), align = TextAlign.Center,
            )
        }
    }
    Lit(focused, Modifier.offset { IntOffset((CC_X - slide).roundToPx(), y.roundToPx()) }.size(CC_W, NOTE_H), RoundedCornerShape(18.dp), dim) { f ->
        val ink = inkOf(f)
        val soft = ink.copy(alpha = if (f) 0.60f else 0.70f)
        Box(Modifier.fillMaxSize()) {
            val pic = rememberPicture(note.picture.takeIf { it.isNotEmpty() }, 240)
            Box(Modifier.offset(9.dp, 7.5.dp).size(55.dp, 31.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF262A35))) {
                if (pic != null) Image(pic, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
            PText(note.title, 12.sp, FontWeight.Medium, ink, Modifier.offset(71.dp, 7.5.dp).width(CC_W - 82.dp).height(16.dp).wrapContentHeight(Alignment.CenterVertically))
            PText(note.whenText, 11.sp, FontWeight.Medium, soft, Modifier.offset(71.dp, 23.dp).width(CC_W - 82.dp).height(15.dp).wrapContentHeight(Alignment.CenterVertically))
        }
    }
}

/** The room the weather's card takes over Watch Party. */
private fun weatherSpace(shown: Boolean, full: Boolean): Dp = if (!shown) 0.dp else (if (full) WX_H else WX_SHORT) + GAP

/** How far the column is scrolled for [focus]: none until what has the focus would pass the list's foot. */
private fun ccScroll(focus: CcItem, noteAt: Int, playing: Boolean, weatherShown: Boolean, weatherFull: Boolean): Dp {
    val under = if (playing) PARTY_TOP_PLAYING else PARTY_TOP
    val party = under + weatherSpace(weatherShown, weatherFull)
    val head = party + ROW + GAP
    val bottom = when {
        focus.onCard -> UNDER_CIRCLES + NP_H
        focus == CcItem.WEATHER -> under + (if (weatherFull) WX_H else WX_SHORT)
        focus == CcItem.PARTY -> party + ROW
        focus == CcItem.CLEAR_ALL -> head + NOTE_HEAD
        focus == CcItem.NOTE || focus == CcItem.NOTE_CLEAR -> head + NOTE_HEAD + GAP + (NOTE_H + GAP) * noteAt + NOTE_H
        else -> 0.dp
    }
    return (bottom + 4.dp - CC_FOOT).coerceAtLeast(0.dp)
}

/** Everything below [top]: what scrolls away goes under the line above. */
private class BelowCut(private val top: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, with(density) { top.toPx() }, size.width, size.height))
}

/**
 * The weather's card (the skin's 9245, 1080p px / 2): its symbol and the temperature on the first line, the sky and
 * the place under them, and the next two days at the right, each its short name, symbol, high and low. Without the
 * weather yet, the short card (9246) says how to set it. OK: the weather's page (the place, with none yet).
 */
@Composable
private fun WeatherCard(focused: Boolean, y: Dp, dim: Color, weather: Weather?, fahrenheit: Boolean) {
    Lit(focused, Modifier.offset(CC_X, y).size(CC_W, if (weather != null) WX_H else WX_SHORT), RoundedCornerShape(15.dp), dim) { f ->
        val ink = inkOf(f)
        val soft = ink.copy(alpha = if (f) 0.60f else 0.70f)
        Box(Modifier.fillMaxSize()) {
            if (weather == null) {
                WeatherGlyph(WeatherKind.PARTLY, true, 24.dp, soft, Modifier.offset(10.dp, 9.dp))
                PText(
                    "No weather yet. OK to pick its place.", 11.sp, FontWeight.Medium, soft,
                    Modifier.offset(42.dp, 4.dp).width(CC_W - 50.dp).height(34.dp).wrapContentHeight(Alignment.CenterVertically), maxLines = 2,
                )
                return@Box
            }
            val words = WX_DAYS_X - 16.dp
            WeatherGlyph(weather.kind, weather.isDay, 28.dp, ink, Modifier.offset(11.dp, 9.dp))
            PText(
                WeatherWords.degrees(weather.tempC, fahrenheit), 19.sp, FontWeight.SemiBold, ink,
                Modifier.offset(46.dp, 8.dp).width(WX_DAYS_X - 50.dp).height(30.dp).wrapContentHeight(Alignment.CenterVertically),
            )
            PText(weather.conditions, 12.sp, FontWeight.Medium, ink, Modifier.offset(12.dp, 41.dp).width(words).height(15.dp), sense = "weather")
            PText(weather.place, 11.sp, FontWeight.Medium, soft, Modifier.offset(12.dp, 56.dp).width(words).height(15.dp))
            weather.ahead.take(2).forEachIndexed { k, d ->
                val x = WX_DAYS_X + WX_DAY * k
                PText(d.name, 12.sp, FontWeight.Medium, soft, Modifier.offset(x, 8.5.dp).width(WX_DAY).height(14.dp), align = TextAlign.Center)
                WeatherGlyph(WeatherWords.kind(d.code), true, 18.dp, ink, Modifier.offset(x + 9.dp, 24.5.dp))
                PText(WeatherWords.degrees(d.highC, fahrenheit), 11.sp, FontWeight.Medium, ink, Modifier.offset(x, 44.5.dp).width(WX_DAY).height(13.dp), align = TextAlign.Center)
                PText(WeatherWords.degrees(d.lowC, fahrenheit), 11.sp, FontWeight.Medium, soft, Modifier.offset(x, 56.5.dp).width(WX_DAY).height(13.dp), align = TextAlign.Center)
            }
        }
    }
}

/**
 * Now Playing's card (the skin's CC_PLAYING, 1080p px / 2): the cover at the left, "NOW PLAYING", the song and its
 * artist, its bar and time, then Previous, Play / Pause, Stop and Next in a row under the words. The whole card takes
 * the focus first, lit and a little larger as every control here (OK opens Now Playing, or the film).
 */
@Composable
private fun NowPlayingCard(model: ControlCentreModel, music: CcNowPlaying, dim: Color) {
    val song = music.song
    var pos by remember { mutableLongStateOf(music.positionMs) }
    LaunchedEffect(song?.key) {
        while (true) {
            pos = music.positionMs
            delay(1_000)
        }
    }
    val length = music.durationMs
    Lit(model.focus == CcItem.NP_ART, Modifier.offset(CC_X, UNDER_CIRCLES).size(CC_W, NP_H), RoundedCornerShape(15.dp), dim) { lit ->
        val ink = inkOf(lit)
        val soft = ink.copy(alpha = if (lit) 0.60f else 0.70f)
        Box(Modifier.fillMaxSize()) {
            val cover = rememberPicture(song?.art?.takeIf { it.isNotEmpty() }, 200)
            Box(Modifier.offset(6.dp, 19.dp).size(57.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(51.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF262A35)), contentAlignment = Alignment.Center) {
                    if (cover != null) Image(cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    else PIcon(if (music.live) Icons.Rounded.LiveTv else if (music.film) Icons.Rounded.Movie else Icons.Rounded.MusicNote, Color.White.copy(alpha = 0.4f), 18.dp)
                }
            }
            PText("NOW PLAYING", 12.sp, FontWeight.Medium, soft, Modifier.offset(NP_TEXT, 8.dp).width(NP_W).height(14.dp))
            PText(song?.title.orEmpty(), 15.5.sp, FontWeight.SemiBold, ink, Modifier.offset(NP_TEXT, 22.dp).width(NP_W).height(18.dp), raw = true)
            PText(song?.artist.orEmpty(), 13.5.sp, FontWeight.Medium, soft, Modifier.offset(NP_TEXT, 40.dp).width(NP_W).height(15.dp), raw = true)
            if (music.live) {
                // a channel has no length: "Live" where the bar and time stand (box test of preview 509: a 1:00 bar)
                PText("Live", 11.sp, FontWeight.SemiBold, soft, Modifier.offset(NP_TEXT, 60.dp).width(NP_W).height(16.dp))
            } else {
                val part = if (length > 0) (pos.toFloat() / length).coerceIn(0f, 1f) else 0f
                val bar = RoundedCornerShape(50)
                Box(Modifier.offset(NP_TEXT, 59.dp).size(NP_W, 3.dp).clip(bar).background(ink.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(bar).background(ink))
                }
                val time = MusicWords.length((pos / 1000).toInt()).ifEmpty { "0:00" } +
                    (if (length > 0) " / " + MusicWords.length((length / 1000).toInt()) else "")
                PText(time, 9.sp, FontWeight.SemiBold, soft, Modifier.offset(NP_TEXT, 65.dp).width(NP_W).height(14.dp))
            }
            Row(Modifier.offset(NP_TEXT, 83.dp).height(24.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                CardButton(if (music.film) PlayerGlyphs.Back10 else PlayerGlyphs.Previous, model.focus == CcItem.NP_PREV, ink, if (music.film) 16.dp else 13.dp)
                CardButton(if (music.playing) PlayerGlyphs.Pause else PlayerGlyphs.Play, model.focus == CcItem.NP_PLAY, ink)
                CardButton(PlayerGlyphs.Stop, model.focus == CcItem.NP_STOP, ink)
                CardButton(if (music.film) PlayerGlyphs.Forward10 else PlayerGlyphs.Next, model.focus == CcItem.NP_NEXT, ink, if (music.film) 16.dp else 13.dp)
            }
        }
    }
}

/**
 * A button of Now Playing's card: 24 dp, the skin's own symbol (npx_*: a 48 px button, the symbol 52 of its 96, 64 for
 * the skip ones), so 13 dp, 16 dp for 10 seconds back and ahead.
 */
@Composable
private fun CardButton(icon: ImageVector, focused: Boolean, ink: Color, glyph: Dp = 13.dp) {
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "npButton")
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (lit > 0.01f) Box(Modifier.matchParentSize().alpha(lit).clip(CircleShape).background(NP_DISC))
        PIcon(icon, if (focused) NP_INK else ink, glyph)
    }
}

/** Dark words on the bright focus, the glass's ink at rest. */
@Composable
private fun inkOf(focused: Boolean): Color = if (focused) glassFocus(LocalLook.current.glassLook).text else glassText()

/**
 * A pill of the grid (gen_skin._cc_pill): its symbol at the left, its words beside it (one line in the middle, or a
 * name over its state). While its thing is on the symbol is in [tint]; in focus, white on a disc of [tint].
 */
@Composable
private fun Pill(
    focused: Boolean,
    x: Dp,
    y: Dp,
    dim: Color,
    icon: ImageVector,
    on: Boolean,
    tint: Color,
    line1: String,
    line2: String,
    both: Boolean = false,
    width: Dp = COL,
) {
    Lit(focused, Modifier.offset(x, y).size(width, ROW), RoundedCornerShape(18.dp), dim) { f ->
        val ink = inkOf(f)
        Box(Modifier.fillMaxSize()) {
            if (f && on) Box(Modifier.offset(7.dp, 10.dp).size(26.dp).clip(CircleShape).background(tint))
            PIcon(
                icon,
                when {
                    f && on -> Color.White
                    on -> tint
                    else -> ink
                },
                20.dp, Modifier.offset(10.dp, 13.dp),
            )
            val soft = if (both) ink else ink.copy(alpha = if (f) 0.60f else 0.70f)
            PText(line1, 12.sp, FontWeight.Medium, ink, Modifier.offset(38.dp, 7.5.dp).width(width - 43.dp).height(16.dp))
            PText(line2, if (both) 12.sp else 11.sp, FontWeight.Medium, soft, Modifier.offset(38.dp, 23.dp).width(width - 43.dp).height(16.dp))
        }
    }
}

/**
 * A control of the Control Centre: the glass of the Material design at rest (seeing Home's picture under the dim);
 * in focus the bright neutral surface, a little larger (the skin's 1.06).
 */
@Composable
private fun Lit(
    focused: Boolean,
    modifier: Modifier,
    shape: Shape,
    dim: Color,
    fill: Color? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "ccGrow")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "ccLit")
    Box(
        modifier
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .glass(shape, role = GlassRole.CONTROL, shadow = focused, veil = dim),
        contentAlignment = Alignment.Center,
    ) {
        if (lit > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .alpha(lit)
                    .background(if (fill != null) Brush.verticalGradient(listOf(fill, fill)) else Brush.verticalGradient(listOf(f.top, f.bottom)), shape),
            )
        }
        content(focused)
    }
}
