package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedContent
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
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.browse.TmdbTrouble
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.FocusMotion
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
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
private val BIG_UP = 240.dp
private val WIDE_DOWN = 35.5.dp
private val Drop = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/** Home: the picture with its shades, the hub bar, the right capsule, the Spotlight or the focused title's words, the rows. */
@Composable
fun HomeScreen(model: HomeModel, active: Boolean, backdrop: Backdrop, ccOpen: Boolean = false, party: Int = 0, trailer: HomeTrailer? = null, avatar: String = "") {
    val env = LocalEnv.current
    val look = LocalLook.current
    // the hub on show is loaded (again after a new key)
    LaunchedEffect(model.shownHub, model.epoch) {
        if (model.loaded == null) runCatching { model.load(model.shownHub) }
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
    val wanted = rememberPicture(model.backdrop, 1920)
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (wanted != null) picture = wanted else if (model.backdrop == null) picture = null
    // the trailer (the skin's PTTrailerLive / PTTrailerIdle): the picture fades into it once it plays, and the page
    // fades away (1.2 s) when it goes full screen
    val pictureShown by animateFloatAsState(if (trailer?.live == true) 0f else 1f, tween(600), label = "trailerLive")
    val pageShown by animateFloatAsState(if (trailer?.going == true) 0f else 1f, tween(1200), label = "trailerGoing")
    Box(Modifier.fillMaxSize()) {
        if (trailer?.shown == true) {
            Box(Modifier.fillMaxSize().background(Color.Black)) { env.trailer(Modifier.fillMaxSize()) }
        }
        PicturePage(
            backdrop, picture, moving = active && look.backdropMotion && !look.lite, way = model.turnWay,
            pictureAlpha = pictureShown, shadesAlpha = pageShown,
        )
        if (pageShown > 0.01f) CompositionLocalProvider(LocalBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize().then(if (pageShown < 1f) Modifier.alpha(pageShown) else Modifier)) {
                val inRows = model.area == HomeArea.ROWS
                val rowShape = model.rows.getOrNull(model.rowAt)?.spec?.shape
                val bigRow = inRows && rowShape == Shape.BIG
                val wideRow = inRows && rowShape == Shape.LANDSCAPE
                val drop by animateDpAsState(
                    when {
                        !inRows -> SPOT_DROP
                        wideRow -> WIDE_DOWN
                        else -> 0.dp
                    },
                    tween(if (inRows) 320 else 360, easing = Drop), label = "drop",
                )
                val words by animateFloatAsState(if (bigRow) 0f else 1f, tween(200), label = "words")
                val title = model.focused
                if (title != null && words > 0.01f) {
                    Hero(title, Modifier.alpha(words).offset(y = drop), turning = model.turnWay != 0, plot = !model.hidePlot)
                } else if (title == null) {
                    model.trouble?.let { Trouble(it) }
                }
                if (!inRows && model.spotlight.isNotEmpty()) Spotlight(model)
                Rows(model, inRows, bigRow, wideRow)
                // the skin fades the whole bar (tabs and capsule, group 9100) out in 200 ms while the Control Centre is
                // open: its own line (time, date, Settings, profile) takes the capsule's place
                val shown by animateFloatAsState(if (ccOpen) 0f else 1f, tween(200), label = "barShown")
                if (shown > 0.01f) Box(Modifier.alpha(shown)) {
                    HubBar(model, ccOpen)
                    RightCapsule(focused = !ccOpen && model.area == HomeArea.CAPSULE, clock = env.clock, party = party, avatar = avatar)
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
internal fun Hero(t: Title, modifier: Modifier, turning: Boolean, plot: Boolean = true) {
    val shown = remember(t.key) { Animatable(0f) }
    LaunchedEffect(t.key) {
        if (turning) delay(500)
        shown.animateTo(1f, tween(if (turning) 150 else 220))
    }
    val logo = rememberPicture(t.logo.takeIf { it.isNotEmpty() }, 640)
    Box(modifier.fillMaxSize().padding(start = HERO_X).alpha(shown.value)) {
        if (logo != null) {
            Canvas(Modifier.offset(y = LOGO_TOP).size(320.dp, 67.dp)) { drawLogo(logo, size) }
        } else {
            PText(t.title, 48.sp, FontWeight.Bold, Color.White, Modifier.offset(y = NAME_TOP).widthIn(max = 650.dp), shadow = true, letterSpacing = (-0.5).sp)
        }
        val line = t.subtitle.ifEmpty { if (t.kind == Kind.EPISODE) t.showTitle else "" }
        if (line.isNotEmpty()) PText(line, 15.5.sp, FontWeight.Medium, Color.White, Modifier.offset(y = LINE_TOP), shadow = true)
        Row(Modifier.offset(y = FACTS_TOP).height(18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.meta.isNotEmpty()) PText(t.meta, 11.sp, FontWeight.Medium, Color(0xE6DCE3EE), shadow = true)
            t.state?.let { Pill(it.label, Color(it.colour), Color.White) }
            if (t.tag.isNotEmpty()) {
                val (bg, ink) = Titles.tagPill(t.tag)
                Pill(t.tag, Color(bg), Color(ink))
            }
        }
        if (plot && t.plot.isNotEmpty()) {
            PText(t.plot, 11.5.sp, FontWeight.Normal, Color(0xCCE1E7F0), Modifier.offset(y = PLOT_TOP).width(410.dp), maxLines = 3, lineHeight = 16.sp, shadow = true)
        }
    }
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
        modifier = Modifier.fillMaxSize().offset(y = top),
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
                    )
                    else -> Tab(hub.title, focused, active, icon = HUB_ICONS[hub.id], style = model.navStyle)
                }
            }
        }
    }
    if (tabX >= 0f) MenuDrop(model, open = model.menuOpen && !ccOpen, x = tabX.dp)
    }
}

/**
 * The menu tab's drop-down (the skin's menu_drop, 0.99.4: "The drop down should be Liquid Glass and window should
 * start at the tab"): the side menu's glass plate 5 dp under the bar, from the tab's left edge, a row per page kept
 * in it (150 x 32 dp, 2 dp apart, 7 dp in), the page's symbol 10 dp in and its name 35 dp in. It slides 6 dp down
 * and fades in (200 ms) as the tab takes the focus, and fades out (120 ms).
 */
@Composable
private fun MenuDrop(model: HomeModel, open: Boolean, x: androidx.compose.ui.unit.Dp) {
    val list = model.menuHubs
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    androidx.compose.animation.AnimatedVisibility(
        visible = open && list.isNotEmpty(),
        modifier = Modifier.offset(x = x, y = BAR_TOP + BAR_H + 5.dp),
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

@Composable
private fun Tab(title: String?, focused: Boolean, active: Boolean, icon: ImageVector? = null, style: String = "text", modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "tab")
    val w = rememberWobble(focused, look.focusSway)
    // The skin (PTNavCol): focused, the appearance's focused text on the bright pill; the open hub, Apple's blue
    // (light on light glass, dark on the rest; Trung, 9 Dec 2026: "the text of the selected tab" blue, as in Kodi)
    val ink = when {
        focused -> f.text
        active -> if (look.glassLook == GlassLook.LIGHT) AppleBlue.Light else AppleBlue.Dark
        else -> glassText(GlassRole.BAR)
    }
    val shape = RoundedCornerShape(TAB_H / 2)
    Box(
        modifier
            .wobble(w, shift = 4f, tilt = 0f, bump = 5f)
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

/** The skin's hub icons (hub_<name>_26x26.png) as the nearest rounded symbols. */
private val HUB_ICONS: Map<String, ImageVector> = mapOf(
    "watch" to Icons.Rounded.Home, "movies" to Icons.Rounded.Movie, "tv" to Icons.Rounded.Tv,
    "discover" to Icons.Rounded.Explore, "music" to Icons.Rounded.MusicNote, "upcoming" to Icons.Rounded.Schedule,
    "servers" to Icons.Rounded.Dns, "iptv" to Icons.Rounded.LiveTv, "youtube" to Icons.Rounded.SmartDisplay,
    "addons" to Icons.Rounded.Extension, "photos" to Icons.Rounded.PhotoLibrary,
)

/** The right capsule: the time, the alerts bell and the profile picture. On Kodi it is where the Control Centre opens. */
@Composable
private fun RightCapsule(focused: Boolean, clock: () -> String, party: Int = 0, avatar: String = "") {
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
                Spacer(Modifier.width(9.dp))
                PIcon(Icons.Rounded.Notifications, ink, 15.dp)
                Spacer(Modifier.width(9.dp))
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
    val on = model.area == HomeArea.SPOTLIGHT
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
