package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StarOutline
import com.prismtv.tv.accounts.CardAction
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.Credit
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.ModuleFocus
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.ownWords
import com.prismtv.design.components.glassFocus
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.color
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.title.TitleButton
import com.prismtv.tv.title.TitleModel
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.glassText
import androidx.compose.foundation.basicMarquee
import com.prismtv.tv.home.CardTrailer
import com.prismtv.tv.title.TitlePart
import com.prismtv.core.play.Extra
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import com.prismtv.tv.pictures.rememberPictureNow
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// The add-on's title page halved into dp (prismtv-title.xml): the words 55 in; the logo's box 105 down (300 x 85),
// the facts 202, the synopsis 253 (400 wide), the crew 335, the buttons 366 (36 high; Play a pill, the rest round);
// the rows start 440 down, the first peeking in; going down a row brings it up to 60 from the top.
private val X = 55.dp
private val LOGO_TOP = 105.dp
private val NAME_TOP = 125.dp
private val FACTS_TOP = 202.dp
private val PLOT_TOP = 253.dp
private val CREW_TOP = 335.dp
private val BUTTONS_TOP = 366.dp
private val PARTS_TOP = 440.dp
private val PART_AT = 60.dp
private val Ease = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/** Each row's height on the page. */
private fun heightOf(p: TitlePart): Dp = when (p) {
    TitlePart.BUTTONS -> 0.dp
    TitlePart.SEASONS -> 40.dp
    TitlePart.EPISODES -> 250.dp
    TitlePart.EXTRAS -> 190.dp
    TitlePart.CAST -> 150.dp
    TitlePart.MORE -> 200.dp
    TitlePart.FACTS -> 135.dp
}

@Composable
fun TitleScreen(model: TitleModel, trailer: CardTrailer? = null) {
    val t = model.title ?: return
    val look = LocalLook.current
    LaunchedEffect(model.opened) { model.load() }
    LaunchedEffect(model.opened, model.full) { model.loadExtras() }
    LaunchedEffect(model.wantedSeason) { model.wantedSeason?.let { model.loadSeason(it) } }
    val backdrop = rememberBackdrop(look.blurLevel)
    // the picture the title came with (the card's, the one Home showed) stays while its page is open: the details
    // that come a moment later can name another backdrop, which swapped in under the words
    val art = t.fanart.ifEmpty { t.landscape }
    val firstArt = remember(t.key) { art }
    val picture = rememberPictureNow(firstArt.ifEmpty { art }, 1920)
    // the card stage (gen_pages.py): 1 the card, 0 the full page; the page zooms between the two in 420 ms
    val stage by animateFloatAsState(if (model.staged) 1f else 0f, tween(STAGE_MS, easing = InOut), label = "stage")
    val stageTick = model.stageTick
    // Left / Right: the stage slides one card along (520 ms, quick at first, soft at the end)
    val slide = remember(stageTick) { Animatable(model.slideFrom.toFloat()) }
    // the side cards slide in once the card has grown; after Left / Right they are there already
    val sidesIn = remember(stageTick) { Animatable(if (model.slideFrom != 0) 1f else 0f) }
    // the card grows out of the card pressed on Home (the skin's grow_effects, GROW_MS)
    val spot = LocalCardSpot.current
    val from = remember(stageTick) {
        spot?.takeIf { model.staged && model.slideFrom == 0 && it.w > 0f }?.let { Rect(it.x, it.y, it.x + it.w, it.y + it.h) }
    }
    // what grows: the stage's own picture, else any copy of it in memory, else the card's own picture (Home's copy);
    // with none in memory at all the stage fades in where it stands rather than a grey screen with no card on it
    val source = LocalEnv.current.pictures
    val cardPicture = remember(stageTick) { spot?.picture?.takeIf { from != null }?.let { source.cached(it, spot.pictureWidth) } }
    val growPicture = picture ?: cardPicture
    val fadeIn = remember(stageTick) { from != null && growPicture == null }
    val grow = remember(stageTick) { Animatable(if (from != null && !fadeIn) 0f else 1f) }
    // the surround (FF48484C) comes as the card starts to grow, over the page it grew from (the skin: 60 ms in,
    // 380 ms, sine), so the card grows over the grey
    val veil = remember(stageTick) { Animatable(if (from != null) 0f else 1f) }
    LaunchedEffect(stageTick) {
        launch { slide.animateTo(0f, tween(SLIDE_MS, easing = SlideEase)) }
        launch { grow.animateTo(1f, tween(GROW_MS, easing = GrowEase)) }
        launch {
            if (veil.value < 1f) {
                delay(VEIL_AT)
                veil.animateTo(1f, tween(VEIL_MS, easing = SineOut))
            }
        }
        launch {
            if (sidesIn.value < 1f) {
                delay(SIDES_AT)
                sidesIn.animateTo(1f, tween(SIDES_MS, easing = SlideEase))
            }
        }
        // the card's words come in a moment after it (0.9 s after Left / Right)
        if (!model.textIn) {
            delay(if (model.slideFrom != 0) 900 else 1250)
            model.textIn = true
        }
    }
    // (the words go at once when the card slides along: the new title's words never fade out)
    val words by animateFloatAsState(if (model.textIn) 1f else 0f, if (model.textIn) tween(300) else snap(), label = "stageWords")
    val growing = grow.value < 0.999f
    // going down to the rows (prismtv-title.xml): the picture grows to 116 % about (960, 260) px and rises 70 px
    // (560 ms, cubic out; back up the same way), and a veil of E6060A12 comes over the whole page in 300 ms so the
    // episodes' and the other rows' words read on a bright picture
    val inRows = model.part != TitlePart.BUTTONS && !model.canStage
    val rowsVeil by animateFloatAsState(if (inRows) 1f else 0f, tween(300, easing = LinearEasing), label = "rowsVeil")
    val rowsGrow by animateFloatAsState(if (inRows) 1f else 0f, tween(560, easing = if (inRows) EaseOutCubic else EaseInCubic), label = "rowsGrow")
    val density = LocalDensity.current
    val growAt = with(density) { Offset(ROWS_GROW_X.toPx(), ROWS_GROW_Y.toPx()) }
    val growUp = with(density) { ROWS_RISE.toPx() }
    // the seasons' side bar sees the page really behind it
    GlassOver(
        open = model.bar.open || model.rateMenu,
        page = {
            Box(Modifier.fillMaxSize()) {
                if (model.canStage) {
                    val surround = veil.value * stage
                    if (surround > 0.001f) Canvas(Modifier.fillMaxSize()) { drawRect(SURROUND, alpha = surround) }
                    if (stage > 0.001f) StageSides(model.sides, slide.value, sidesIn.value, stage)
                }
                Box(
                    Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(PIC_H)
                        .graphicsLayer {
                            val k = 1f - (1f - STAGE) * stage
                            scaleX = k
                            scaleY = k
                            transformOrigin = TransformOrigin(0.5f, STAGE_CY / PIC_H)
                            translationX = slide.value * PITCH.toPx()
                            alpha = if (growing) 0f else if (fadeIn) veil.value else 1f
                            if (stage > 0.001f) {
                                clip = true
                                shape = RoundedCornerShape(topStart = STAGE_RADIUS / STAGE * stage, topEnd = STAGE_RADIUS / STAGE * stage)
                            }
                        }
                        .background(Color(0xFF0E1015)),
                ) {
                    // the card's own trailer, behind its words, zoomed past the bars many trailers carry; the picture
                    // gives way to it once its first pictures are out
                    if (trailer?.shown == true) {
                        val zoom = trailer.zoom
                        Box(Modifier.fillMaxWidth().height(PAGE_H).background(Color.Black).graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                            LocalEnv.current.trailer(Modifier.fillMaxSize())
                        }
                    }
                    val pictureShown by animateFloatAsState(if (trailer?.live == true) 0f else 1f, tween(500), label = "cardTrailer")
                    // the shades reach the card's foot on the stage (they stopped at the page's foot, a line across
                    // the card's lower end), the page's foot on the full page
                    val shadeTo = (PAGE_H.value + (PIC_H.value - PAGE_H.value) * stage) / PIC_H.value
                    val parallaxPx = with(LocalDensity.current) { PARALLAX.toPx() } / STAGE
                    PicturePage(
                        backdrop, picture, moving = look.backdropMotion && !look.lite && !model.canStage,
                        // (as the stage slides along, a card's shades come with it to the middle and go as it leaves:
                        // the card going away had lost its shades in one frame)
                        shades = { homeShades(Size(it.width, it.height * shadeTo), 1f - abs(slide.value).coerceAtMost(1f)) },
                        pictureAlpha = pictureShown,
                        // on the stage a new title's picture comes with its card, at once; as the cards slide the
                        // picture moves a little slower than its card (the Apple TV app's parallax)
                        instant = model.canStage,
                        pan = { -slide.value * parallaxPx },
                        grow = { PictureGrow(1f + (ROWS_GROW - 1f) * rowsGrow, growAt, -growUp * rowsGrow) },
                        // (both read as the page is drawn: the page is not composed again for each frame of them)
                        over = { if (rowsVeil > 0.001f) drawRect(ROWS_VEIL, alpha = rowsVeil) },
                    )
                    CompositionLocalProvider(LocalBackdrop provides backdrop) {
                        val parts = model.parts.drop(1)
                        // where each row starts, and how far the page has gone up to bring the focused one to its place
                        val tops = parts.runningFold(0.dp) { y, p -> y + heightOf(p) }
                        val at = parts.indexOf(if (model.part == TitlePart.EPISODES) TitlePart.SEASONS else model.part)
                        val lift by animateDpAsState(if (at < 0) 0.dp else PARTS_TOP + tops[at] - PART_AT, tween(380, easing = Ease), label = "lift")
                        Box(Modifier.fillMaxSize().offset { IntOffset(0, -lift.roundToPx()) }) {
                            // on the card only its words show, and those a moment after it
                            Box(Modifier.alpha(if (model.canStage) words else 1f)) { TitleWords(t, model) }
                            // the rows below come with the full page
                            if (stage < 0.999f) Box(Modifier.alpha(1f - stage)) {
                                parts.forEachIndexed { i, p ->
                                    Box(Modifier.offset(y = PARTS_TOP + tops[i])) { Part(model, t, p) }
                                }
                            }
                        }
                    }
                }
                // the picture on its way from the card to the stage: only it moves
                if (growing && from != null) GrowingCard(growPicture, from, grow.value)
            }
        },
        over = {
            // the long-press menu's glass over the page, which it sees blurred, words and all (0.99.119)
            SeasonsBarView(model.bar, menuGlass = true)
            AnimatedVisibility(model.rateMenu, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                CardMenu("Rate ${t.title}", "", model.rateRows.map { CardAction(it) {} }, model.rateAt)
            }
        },
    )
}

// The rows' parallax and veil (prismtv-title.xml, halved).
private const val ROWS_GROW = 1.16f
private val ROWS_GROW_X = 480.dp
private val ROWS_GROW_Y = 130.dp
private val ROWS_RISE = 35.dp
private val ROWS_VEIL = Color(0xE6060A12)

// The card stage (gen_pages.py, halved): the page drawn at 89 % about (960, 400) px, its picture 1210 px tall so the
// card runs past the bottom of the screen; the card's top corners 44 px round; the neighbours 1739 px apart (75 px of
// each shows, 30 px from the card); the surround FF48484C. Timings measured on his Apple TV videos (0.60.0).
private const val STAGE = 0.89f
private val STAGE_CY = 200.dp
private val PIC_H = 605.dp
private val PAGE_H = 540.dp
private val PITCH = 869.5.dp
private val STAGE_RADIUS = 22.dp
private const val STAGE_MS = 420
private const val GROW_MS = 560
private const val SLIDE_MS = 520
private const val SIDES_AT = 700L
private const val SIDES_MS = 620
private val SURROUND = Color(0xFF48484C)
private const val VEIL_AT = 60L
private const val VEIL_MS = 380
private val SineOut = CubicBezierEasing(0.61f, 1f, 0.88f, 1f)

/** How far a card's picture lags its card as the stage slides one card along (a card's place from the middle, times this). */
private val PARALLAX = 60.dp
private val InOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val SlideEase = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f)
private val GrowEase = CubicBezierEasing(0.3f, 0.05f, 0.15f, 1f)

/** Where the card stands on the stage, in dp on the screen. */
private val StageRect = Rect(
    480f - 480f * STAGE, STAGE_CY.value * (1f - STAGE),
    480f + 480f * STAGE, STAGE_CY.value * (1f - STAGE) + PIC_H.value * STAGE,
)

/** The titles beside the card: their pictures, round-cornered like it, peeking in at the sides. */
@Composable
private fun StageSides(sides: Pair<Title?, Title?>, slide: Float, shown: Float, stage: Float) {
    val left = rememberPictureNow(sides.first?.let { it.fanart.ifEmpty { it.landscape } }, 1920)
    val right = rememberPictureNow(sides.second?.let { it.fanart.ifEmpty { it.landscape } }, 1920)
    Canvas(Modifier.fillMaxSize().alpha(stage * shown)) {
        val r = CornerRadius(STAGE_RADIUS.toPx())
        listOf(-1 to left, 1 to right).forEach { (n, pic) ->
            pic ?: return@forEach
            val dx = (n + slide) * PITCH.toPx() + n * (1f - shown) * 40.dp.toPx()
            val box = Rect(StageRect.left.dp.toPx() + dx, StageRect.top.dp.toPx(), StageRect.right.dp.toPx() + dx, StageRect.bottom.dp.toPx())
            val path = Path().apply { addRoundRect(RoundRect(box, r, r, CornerRadius.Zero, CornerRadius.Zero)) }
            clipPath(path) {
                // the parallax: the picture lags its card by its place from the middle
                val pan = -(n + slide) * PARALLAX.toPx()
                drawPicture(pic, coverRect(IntSize(pic.width, pic.height), box.size, 1.04f).panned(pan, box.size).translate(box.topLeft))
                // the card leaving the middle keeps its shades as it goes, fading as it reaches its side
                translate(box.left, box.top) { homeShades(box.size, 1f - abs(n + slide).coerceAtMost(1f)) }
            }
        }
    }
}

/** The pressed card's picture growing to the stage (the skin's one zoom about the point that stays put). */
@Composable
private fun GrowingCard(picture: ImageBitmap?, from: Rect, t: Float) {
    picture ?: return
    Canvas(Modifier.fillMaxSize()) {
        val a = Rect(from.left.dp.toPx(), from.top.dp.toPx(), from.right.dp.toPx(), from.bottom.dp.toPx())
        val b = Rect(StageRect.left.dp.toPx(), StageRect.top.dp.toPx(), StageRect.right.dp.toPx(), StageRect.bottom.dp.toPx())
        val box = Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))
        val r = CornerRadius(lerp(8.dp.toPx(), STAGE_RADIUS.toPx(), t))
        // the card's own corners all round at first; the stage's bottom ones are past the screen's edge
        val path = Path().apply { addRoundRect(RoundRect(box, r, r, r, r)) }
        clipPath(path) {
            // on the stage the picture is under the page's shades: the shrink's first frame and the grow's last are the
            // stage as it stands (the shades went in one frame: a bright flash, his of 14 Dec 2026)
            drawPicture(picture, coverRect(IntSize(picture.width, picture.height), box.size, 1.04f).translate(box.topLeft))
            translate(box.left, box.top) { homeShades(box.size, t) }
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

// gen_pages.SHRINK: the page goes first, the picture starts back 90 ms later and takes 430 ms (cubic in-out)
private const val SHRINK_WAIT = 90L
private const val SHRINK_MS = 430
private val ShrinkEase = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

/**
 * The card leaving the stage (Up or Back): the surround and the words go at once, so the row shows, and the card's
 * picture shrinks back into the card in focus (the skin's shrink_effect; "the grey should go first so the hub shows
 * while it shrinks"). After Left / Right that is the card the stage ended on: the row followed it.
 */
@Composable
fun StageShrink(model: TitleModel) {
    val t = model.shrinkFrom ?: return
    val tick = model.shrinkTick
    // the stage's own picture, else any copy of it in memory, else the card's own (Home's copy)
    val own = rememberPictureNow(model.shrinkArt.ifEmpty { t.fanart.ifEmpty { t.landscape } }, 1920)
    val spot = LocalCardSpot.current ?: return
    val source = LocalEnv.current.pictures
    val card = remember(tick) { spot.picture?.let { source.cached(it, spot.pictureWidth) } }
    val picture = own ?: card
    val run = remember(tick) { Animatable(1f) }
    // the grey goes first (the skin: 120 ms), so the row shows while the card goes back into it
    val veil = remember(tick) { Animatable(1f) }
    var done by remember(tick) { mutableStateOf(false) }
    LaunchedEffect(tick) {
        launch { veil.animateTo(0f, tween(VEIL_OUT_MS, easing = SineOut)) }
        delay(SHRINK_WAIT)
        run.animateTo(0f, tween(SHRINK_MS, easing = ShrinkEase))
        done = true
    }
    if (done) return
    if (veil.value > 0.001f) Canvas(Modifier.fillMaxSize()) { drawRect(SURROUND, alpha = veil.value) }
    if (picture == null || spot.w <= 0f) return
    GrowingCard(picture, Rect(spot.x, spot.y, spot.x + spot.w, spot.y + spot.h), run.value)
}

private const val VEIL_OUT_MS = 120

@Composable
private fun TitleWords(t: Title, model: TitleModel) {
    val logo = rememberPicture(t.logo.takeIf { it.isNotEmpty() }, 640)
    Box(Modifier.fillMaxSize().padding(start = X)) {
        if (logo != null) {
            Canvas(Modifier.offset(y = LOGO_TOP).size(300.dp, 85.dp)) { drawLogo(logo, size) }
        } else {
            PText(t.title, 48.sp, FontWeight.Bold, Color.White, Modifier.offset(y = NAME_TOP).widthIn(max = 650.dp), shadow = true, letterSpacing = (-0.5).sp, raw = true)
        }
        Row(Modifier.offset(y = FACTS_TOP).height(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.meta.isNotEmpty()) PText(t.meta, 11.sp, FontWeight.Medium, Color(0xF0E6EBF5), shadow = true)
            t.state?.let { TagPill(it.label, Color(it.colour), Color.White) }
            val tag = Titles.shownTag(t)
            if (tag.isNotEmpty()) {
                val (bg, ink) = Titles.tagPill(tag)
                TagPill(tag, Color(bg), Color(ink))
            }
        }
        if (t.plot.isNotEmpty()) {
            // a cut synopsis ends in "… MORE" and can take the focus (the skin's 105); OK shows all of it
            if (model.staged) {
                PText(t.plot, 11.5.sp, FontWeight.Normal, Color(0xE6E1E7F0), Modifier.offset(y = PLOT_TOP).width(400.dp), maxLines = 4, lineHeight = 16.5.sp, shadow = true, raw = true)
            } else MorePlot(t.plot, PLOT_TOP, 400.dp, 4, 11.5.sp, 16.5.sp, Color(0xE6E1E7F0), model.plotFocused, model::cut, plate = DpRect(-9, -6, 18, 90))
        }
        val crew = Titles.crewLine(t)
        if (crew.isNotEmpty()) PText(crew, 12.sp, FontWeight.Normal, Color(0xCCD2D9E6), Modifier.offset(y = CREW_TOP), shadow = true)
        Row(Modifier.offset(y = BUTTONS_TOP), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // the card shows Play alone (the skin's stage hides the other buttons)
            (if (model.staged) model.buttons.take(1) else model.buttons).forEachIndexed { i, b ->
                val on = model.part == TitlePart.BUTTONS && i == model.buttonAt && !model.plotFocused
                if (b == TitleButton.PLAY) {
                    GlassButton(model.playLabel, Icons.Rounded.PlayArrow, on, Modifier.widthIn(min = 100.dp), height = 36.dp, textSize = 13.5.sp)
                } else {
                    GlassButton(null, iconOf(b, model.isOn(b)), on, Modifier.size(36.dp), height = 36.dp)
                }
            }
            // how long is left, beside the buttons while Play resumes (the skin's playhint)
            val hint = model.playHint
            if (hint.isNotEmpty()) PText(hint, 12.5.sp, FontWeight.Medium, Color(0xD9E6EBF5), Modifier.padding(start = 4.dp), shadow = true)
        }
        // the bar under the buttons: how far Play's title or episode was watched (the skin's 190, 300 x 6 px)
        val pct = model.playPercent
        if (pct > 0) {
            Canvas(Modifier.offset(y = BUTTONS_TOP + 41.dp).size(150.dp, 3.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = 0.33f), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * pct / 100f, size.height), cornerRadius = r)
            }
        }
        if (model.part == TitlePart.BUTTONS && model.buttonAt > 0) {
            PText(model.labelOf(model.buttons[model.buttonAt]), 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(y = BUTTONS_TOP + 44.dp + if (pct > 0) 6.dp else 0.dp), shadow = true)
        }
    }
}

private fun iconOf(b: TitleButton, on: Boolean) = when (b) {
    TitleButton.PLAY -> Icons.Rounded.PlayArrow
    TitleButton.SOURCES -> Icons.AutoMirrored.Rounded.List
    TitleButton.TRAILER -> Icons.Rounded.Movie
    // on the watchlist: a tick in place of the plus; rated: the star filled; watched: the tick in its circle
    TitleButton.WATCHLIST -> if (on) Icons.Rounded.Check else Icons.Rounded.Add
    TitleButton.RATE -> if (on) Icons.Rounded.Star else Icons.Rounded.StarOutline
    TitleButton.WATCHED -> if (on) Icons.Rounded.CheckCircle else Icons.Rounded.Check
    TitleButton.PARTY -> Icons.Rounded.Groups
}


@Composable
private fun TagPill(text: String, bg: Color, ink: Color) {
    Box(Modifier.height(15.dp).background(bg, RoundedCornerShape(50)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        PText(text.uppercase(), 10.sp, FontWeight.Bold, ink, letterSpacing = 0.4.sp)
    }
}

@Composable
private fun Part(model: TitleModel, t: Title, p: TitlePart) {
    val lit = model.part == p
    when (p) {
        TitlePart.SEASONS -> Seasons(model, t, lit)
        TitlePart.EPISODES -> Episodes(model, lit)
        TitlePart.EXTRAS -> ExtrasRow(model.extras, t.fanart.ifEmpty { t.landscape }, model.at(p), model.first(p), lit)
        TitlePart.CAST -> People(t.castAndCrew, model.at(p), model.first(p), lit)
        TitlePart.MORE -> CardRow("More Like This", t.recommendations, Shape.POSTER, model.at(p), model.first(p), lit)
        TitlePart.FACTS -> Facts(t.facts, lit)
        TitlePart.BUTTONS -> Unit
    }
}

/**
 * The seasons as pills (prismtv-title.xml list 300, 0.99.117): each season's name ("Season 1: Murder House" when it has
 * its own) on a pill as wide as the show's longest name needs, one of three widths (205, 270 or 350 dp; 14 dp of room
 * inside each end), 5 dp apart. In focus a white pill with dark words that scroll when still too long; the season on
 * show keeps a glass pill while the focus is elsewhere; the rest are words alone. OK opens the seasons side bar.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Seasons(model: TitleModel, t: Title, lit: Boolean) {
    val look = LocalLook.current
    val labels = t.seasonList.map { ownWords(seasonTitle(it.number, it.name)) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = look.textSize.scale
    val pill = remember(labels, k, density) {
        val style = androidx.compose.ui.text.TextStyle(fontFamily = com.prismtv.design.theme.Inter, fontSize = 13.5.sp * k, fontWeight = FontWeight.SemiBold)
        val widest = with(density) { (labels.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0).toDp() }
        SEASON_PILLS.firstOrNull { widest <= (it - SEASON_PAD * 2) * 0.97f } ?: SEASON_PILLS.last()
    }
    val step = pill + 5.dp
    // the list scrolls only when the focus would leave the screen (Kodi's list): as many pills as fit after X
    val inView = ((960.dp - X - 20.dp) / step).toInt().coerceAtLeast(1)
    val firstHeld = remember { IntArray(1) }
    val at = model.at(TitlePart.SEASONS)
    firstHeld[0] = when {
        at < firstHeld[0] -> at
        at > firstHeld[0] + inView - 1 -> at - inView + 1
        else -> firstHeld[0]
    }.coerceIn(0, (t.seasonList.size - inView).coerceAtLeast(0))
    val scroll by animateDpAsState(-(step * firstHeld[0]), tween(200, easing = Ease), label = "seasons")
    Box(Modifier.fillMaxWidth().padding(start = X).offset { IntOffset(scroll.roundToPx(), 0) }) {
        t.seasonList.forEachIndexed { i, s ->
            val chosen = i == model.at(TitlePart.SEASONS)
            val focused = lit && chosen
            val sway = look.focusSway && !look.lite
            val grow by animateFloatAsState(if (focused) 1.06f else 1f, growSpec(focused, sway), label = "seasonTab")
            Box(
                Modifier.offset(x = step * i).graphicsLayer { scaleX = grow; scaleY = grow }
                    .size(pill, 30.dp)
                    .then(
                        when {
                            focused -> Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                            chosen -> Modifier.glass(RoundedCornerShape(50), role = GlassRole.CONTROL)
                            else -> Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                PText(
                    labels[i], 13.5.sp, FontWeight.SemiBold,
                    when {
                        focused -> Color(0xFF101521)
                        chosen -> glassText(GlassRole.CONTROL)
                        else -> Color.White.copy(alpha = 0.7f)
                    },
                    Modifier.padding(horizontal = SEASON_PAD).then(if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
                    align = TextAlign.Center, shadow = !focused && !chosen,
                )
            }
        }
    }
}

/** The season pills' three widths (textfit.PILLS: 410, 540, 700 px) and the room inside each end (PILL_PAD 28 px). */
private val SEASON_PILLS = listOf(205.dp, 270.dp, 350.dp)
private val SEASON_PAD = 14.dp

/** "Season 1: Murder House" when a season has its own name (items.season_title); "Specials" for season 0. */
internal fun seasonTitle(number: Int, name: String): String {
    if (number == 0) return name.ifEmpty { "Specials" }
    val generic = "Season $number"
    return if (name.isNotEmpty() && name != generic && !name.lowercase().startsWith("season ")) "$generic: $name" else generic
}

/** The episode cards' size and spacing (prismtv-title.xml list 310: 450 px apart, the still 420 x 236 px). */
private val EP_W = 210.dp
private val EP_H = 118.dp
private val EP_STEP = 225.dp
private val EP_ROUND = RoundedCornerShape(10.dp)

/**
 * The skin's tvOS episode cards (prismtv-title.xml, list 310): the still with its running time at its foot, then
 * EPISODE n, the name, the plot (three lines) and "42 min · 30 Sep 1984 · M". The focused card grows to 110 % with
 * the launcher's springs and tilt, and its words sit on a frosted plate under it; while the season tabs have the
 * focus, the chosen episode's words rest in line with the others.
 */
@Composable
private fun Episodes(model: TitleModel, lit: Boolean) {
    val eps = model.episodes
    if (eps.isEmpty()) return
    val at = model.at(TitlePart.EPISODES)
    val first = model.first(TitlePart.EPISODES)
    val scroll by animateDpAsState(-(EP_STEP * first), tween(260, easing = Ease), label = "episodes")
    Box(Modifier.fillMaxWidth().offset { IntOffset((X + scroll).roundToPx(), 10.dp.roundToPx()) }) {
        val range = (first - 1).coerceAtLeast(0)..minOf(eps.size - 1, first + 5)
        // spoilers (windows.py): an episode not watched nor begun shows a blurred picture, and with Hide no name or plot
        fun spoilOf(i: Int): String {
            val mark = (eps[i].season ?: 0) to (eps[i].episode ?: 0)
            return if (mark in model.marks.watched || (model.marks.part[mark] ?: 0) > 0) "show" else model.spoilers
        }
        // the focused episode's glow first, under the row (from the picture the card shows: a hidden one's is blurred)
        for (i in range) key("glow", i) {
            val (url, width) = episodePicture(eps[i], spoilOf(i).let { it == "blur" || it == "hide" })
            GlowUnder(url, EP_GLOW, width, lit && i == at, EP_W, EP_H, EP_GROW, Modifier.offset(x = EP_STEP * i))
        }
        for (i in range) key(i) {
            val mark = (eps[i].season ?: 0) to (eps[i].episode ?: 0)
            val watched = mark in model.marks.watched
            val part = model.marks.part[mark] ?: 0
            val spoil = spoilOf(i)
            EpisodeCard(
                if (spoil == "hide") eps[i].copy(title = "", plot = "") else eps[i], focused = lit && i == at, chosen = i == at, Modifier.offset(x = EP_STEP * i),
                watched = watched, part = part, blur = spoil == "blur" || spoil == "hide",
            )
        }
    }
}

/** An episode's picture and the width it is asked at: a blurred still is TMDb's smallest one (the add-on's w92). */
private fun episodePicture(e: Title, blur: Boolean): Pair<String, Int> {
    val still = e.still.ifEmpty { e.landscape }
    return if (blur) still.replace(Regex("/t/p/[a-z0-9]+/"), "/t/p/w92/") to 92 else still to 400
}

private const val EP_GROW = 1.10f
private val EP_GLOW by lazy { glowKind(EP_W, EP_H, 10.dp, EP_GROW) }

@Composable
private fun EpisodeCard(e: Title, focused: Boolean, chosen: Boolean, modifier: Modifier, watched: Boolean = false, part: Int = 0, blur: Boolean = false) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) EP_GROW else 1f, growSpec(focused, sway), label = "epGrow")
    val lift = ((grow - 1f) / (EP_GROW - 1f)).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    // the chosen episode's words: on their plate while the episodes have the focus, else in line (0.46.0)
    val raised by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "epWords")
    // a blurred still is TMDb's smallest one, stretched (the add-on's w92), softened further where Android can blur
    val (url, width) = episodePicture(e, blur)
    val picture = rememberPicture(url, width)
    val shade = glowShade(focused, url, EP_GLOW)
    val mins = Titles.runtimeText(e.runtime)
    Box(modifier.width(EP_W).height(240.dp).then(spotOf(focused, 233.dp))) {
        if (chosen && raised > 0.01f) {
            // the frosted plate under the focused card (epi_glass: white 26 %, a 12 dp corner, a light rim)
            Box(
                Modifier.offset(y = 130.dp).size(EP_W, 103.dp).graphicsLayer { alpha = raised }
                    .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.26f))
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f))), RoundedCornerShape(12.dp)),
            )
        }
        Box(
            Modifier.size(EP_W, EP_H)
                .wobble(w)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (3f + 22f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    translationY = -3.dp.toPx() * lift
                    shape = EP_ROUND
                    clip = false
                }
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), EP_ROUND) else Modifier)
                .clip(EP_ROUND)
                .background(Color(0xFF1A2233))
                .drawWithContent {
                    drawContent()
                    if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                },
        ) {
            if (picture != null) Canvas(if (blur) Modifier.fillMaxSize().blur(12.dp) else Modifier.fillMaxSize()) { drawCover(picture, this.size) }
            if (mins.isNotEmpty()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
                Row(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PIcon(Icons.Rounded.PlayArrow, Color.White.copy(alpha = if (focused) 1f else 0.95f), 12.dp)
                    PText(mins, 11.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.95f), Modifier.padding(start = 4.dp), shadow = true)
                }
            }
            // watched: the skin's tick top right (44 px at 394, 32 on the 420 px still)
            if (watched) PIcon(Icons.Rounded.Check, Color.White.copy(alpha = 0.9f), 22.dp, Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp))
            // stopped part-way: the skin's bar along the foot (380 x 6 px at 50, 240)
            if (part > 0) {
                Canvas(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 5.dp).size(EP_W - 20.dp, 3.dp)) {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(Color.White.copy(alpha = 0.33f), cornerRadius = r)
                    drawRoundRect(Color.White, size = Size(size.width * part / 100f, size.height), cornerRadius = r)
                }
            }
        }
        // EPISODE n, the name, the plot and the line (the skin's 268 px, 6 dp under the still; 135 dp on the plate, so
        // the line ends inside it): 2 dp in and 11 dp lower on the plate while focused
        Column(
            Modifier.offset { IntOffset((7.dp + 2.dp * raised).roundToPx(), (124.dp + 11.dp * raised).roundToPx()) }.width(EP_W - 18.dp)
                .graphicsLayer { alpha = if (chosen) 0.72f + 0.28f * raised else 1f },
        ) {
            val number = e.episode?.let { (if ((e.season ?: 1) == 0) "Special $it" else "Episode $it") } ?: ""
            PText(number.uppercase(), 10.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = if (focused) 0.65f else 0.55f), letterSpacing = 0.4.sp, shadow = !focused)
            PText(e.title, 11.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = if (focused) 1f else 0.9f), Modifier.padding(top = 2.dp), shadow = !focused, raw = true)
            PText(e.plot, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 0.85f else 0.55f), Modifier.padding(top = 3.dp).height(46.dp), maxLines = 3, lineHeight = 15.sp, shadow = !focused, raw = true)
            PText(Titles.episodeLine(e), 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 0.65f else 0.45f), Modifier.padding(top = 2.dp), shadow = !focused)
        }
    }
}

/** A row of cards with its name (Home's cards, at Home's sizes). */
@Composable
private fun CardRow(name: String, titles: List<Title>, shape: Shape, at: Int, first: Int, lit: Boolean) {
    if (titles.isEmpty()) return
    val size = cardSize(shape)
    val scroll by animateDpAsState(-(size.step * first), tween(260, easing = Ease), label = "cardRow")
    Box(Modifier.fillMaxWidth()) {
        if (name.isNotEmpty()) PText(name, 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), Modifier.padding(start = X), shadow = true)
        Box(Modifier.offset { IntOffset((X + scroll).roundToPx(), (if (name.isEmpty()) 6.dp else 30.dp).roundToPx()) }) {
            val range = (first - 1).coerceAtLeast(0)..minOf(titles.size - 1, first + 11)
            // the focused card's glow first, under the row (as Home's)
            for (i in range) key("glow", i) { CardGlowUnder(titles[i], shape, lit && i == at, size, Modifier.offset(x = size.step * i)) }
            for (i in range) {
                // keyed by place in the row, so a card keeps its own grow and tilt as the row scrolls
                key(i) { Card(titles[i], shape, 0, lit && i == at, lit, Modifier.offset(x = size.step * i)) }
            }
        }
    }
}

// Trailers & Extras (prismtv-title.xml list 450, 0.99.141): 384 x 216 px pictures 414 px apart, the video's name and
// "Trailer · 2:27" under each; the one in focus at 106 %, its words 8 px lower
private val EXTRA_W = 192.dp
private val EXTRA_H = 108.dp
private val EXTRA_STEP = 207.dp
private const val EXTRA_GROW = 1.06f
private val EXTRA_GLOW by lazy { glowKind(EXTRA_W, EXTRA_H, 8.dp, EXTRA_GROW) }

/** Every trailer, featurette and clip of the title; one with no picture of its own shows the title's ([stand]). */
@Composable
private fun ExtrasRow(extras: List<Extra>, stand: String, at: Int, first: Int, lit: Boolean) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val scroll by animateDpAsState(-(EXTRA_STEP * first), tween(260, easing = Ease), label = "extras")
    Box(Modifier.fillMaxWidth()) {
        PText("Trailers & Extras", 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), Modifier.padding(start = X), shadow = true)
        Box(Modifier.offset { IntOffset((X + scroll).roundToPx(), 32.dp.roundToPx()) }) {
            val range = (first - 1).coerceAtLeast(0)..minOf(extras.size - 1, first + 5)
            for (i in range) key("glow", i) {
                GlowUnder(extras[i].picture.ifEmpty { stand }, EXTRA_GLOW, 400, lit && i == at, EXTRA_W, EXTRA_H, EXTRA_GROW, Modifier.offset(x = EXTRA_STEP * i))
            }
            for (i in range) key(i) {
                val focused = lit && i == at
                val url = extras[i].picture.ifEmpty { stand }
                val grow by animateFloatAsState(if (focused) EXTRA_GROW else 1f, growSpec(focused, sway), label = "extra")
                val lift = ((grow - 1f) / (EXTRA_GROW - 1f)).coerceIn(0f, 1f)
                val w = rememberWobble(focused, sway)
                val shade = glowShade(focused, url, EXTRA_GLOW)
                val picture = rememberPicture(url, 400)
                val round = RoundedCornerShape(8.dp)
                Box(Modifier.offset(x = EXTRA_STEP * i).width(EXTRA_W)) {
                    Box(
                        Modifier.size(EXTRA_W, EXTRA_H).wobble(w)
                            .graphicsLayer {
                                scaleX = grow
                                scaleY = grow
                                shadowElevation = (3f + 22f * lift).dp.toPx()
                                ambientShadowColor = Color.Black.copy(alpha = shade)
                                spotShadowColor = Color.Black.copy(alpha = shade)
                                translationY = -3.dp.toPx() * lift
                                shape = round
                                clip = false
                            }
                            .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), round) else Modifier)
                            .clip(round)
                            .background(Color(0xFF1A2233))
                            .drawWithContent {
                                drawContent()
                                if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                            },
                    ) {
                        if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, this.size) }
                    }
                    Column(Modifier.offset { IntOffset(0, (113.dp + 4.dp * lift).roundToPx()) }.width(EXTRA_W)) {
                        PText(extras[i].name, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.7f), maxLines = 1, shadow = true, raw = true)
                        PText(extras[i].line, 12.sp, FontWeight.Normal, Color.White.copy(alpha = if (focused) 0.7f else 0.5f), Modifier.padding(top = 1.dp), maxLines = 1, shadow = true)
                    }
                }
            }
        }
    }
}

private val CAST_FACE = 66.dp
private const val CAST_GROW = 1.12f

/** Cast and crew: a round picture (or the initials) with the name and the part under it. */
@Composable
private fun People(people: List<Credit>, at: Int, first: Int, lit: Boolean) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val step = 93.dp
    val scroll by animateDpAsState(-(step * first), tween(260, easing = Ease), label = "people")
    Box(Modifier.fillMaxWidth()) {
        PText("Cast & Crew", 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), Modifier.padding(start = X), shadow = true)
        Box(Modifier.offset { IntOffset((X + scroll).roundToPx(), 32.dp.roundToPx()) }) {
            val range = (first - 1).coerceAtLeast(0)..minOf(people.size - 1, first + 11)
            // the focused face's glow first, under the row (the skin's person glow)
            for (i in range) key("glow", i) { FaceGlow(people[i].thumb, 240, lit && i == at, CAST_FACE, CAST_GROW, Modifier.offset(x = step * i + (80.dp - CAST_FACE) / 2)) }
            for (i in range) key(i) {
                val c = people[i]
                val focused = lit && i == at
                val grow by animateFloatAsState(if (focused) CAST_GROW else 1f, growSpec(focused, sway), label = "face")
                val lift = ((grow - 1f) / (CAST_GROW - 1f)).coerceIn(0f, 1f)
                val w = rememberWobble(focused, sway)
                val shade = glowShade(focused, c.thumb, glowKind(CAST_FACE, CAST_FACE, CAST_FACE / 2, CAST_GROW))
                val face = rememberPicture(c.thumb.takeIf { it.isNotEmpty() }, 240)
                Column(Modifier.offset(x = step * i).width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.wobble(w).graphicsLayer {
                            scaleX = grow
                            scaleY = grow
                            shadowElevation = (16f * lift).dp.toPx()
                            ambientShadowColor = Color.Black.copy(alpha = shade)
                            spotShadowColor = Color.Black.copy(alpha = shade)
                            translationY = -3.dp.toPx() * lift
                            shape = CircleShape
                            clip = true
                        }
                            .size(CAST_FACE).background(Color(0xFF3A3F4B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (face != null) {
                            Canvas(Modifier.fillMaxSize()) { drawCover(face, size) }
                        } else {
                            PText(c.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), 20.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.85f))
                        }
                    }
                    PText(c.name, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.85f), Modifier.padding(top = 8.dp), align = TextAlign.Center, shadow = true, raw = true)
                    PText(c.role, 11.sp, FontWeight.Normal, Color.White.copy(alpha = 0.6f), align = TextAlign.Center, shadow = true, raw = !com.prismtv.core.browse.Titles.isJob(c.role))
                }
            }
        }
    }
}

/** The facts, three to a line: what each is, and its value. */
@Composable
private fun Facts(facts: List<Pair<String, String>>, lit: Boolean) {
    // the add-on's Information (prismtv-title.xml group 601): up to eight, four across 215 dp apart in two lines,
    // 41 and 87 dp down, each 200 dp wide on one line (three across ran into Cast & Crew with seven facts)
    val look = LocalLook.current
    Box(Modifier.fillMaxWidth().padding(start = X)) {
        // in focus the facts lie on the skin's module plate (button 600: 1760x210 px from 15 dp left of the heading,
        // 24 dp down, 30 px corners), the look's own smoky glass, Light too (his ask: focus not obvious enough)
        val shown by animateFloatAsState(if (lit) 1f else 0f, tween(if (lit) 160 else 120), label = "facts")
        if (shown > 0f) ModulePlate(Modifier.offset(x = (-15).dp, y = 24.dp).size(880.dp, 105.dp).graphicsLayer { alpha = shown })
        PText("Information", 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), shadow = true)
        facts.take(8).forEachIndexed { i, (what, value) ->
            Column(Modifier.offset(x = 5.dp + 215.dp * (i % 4), y = 41.dp + 46.dp * (i / 4)).width(200.dp)) {
                PText(what, 11.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f), maxLines = 1, shadow = true)
                // a studio's or a network's name is drawn as it is; countries one by one; the status word apart from
                // the Released label, which a language may word otherwise ("Sortie" / "Sorti": the Kodi add-on's 0.99.162)
                val shownValue = when (what) {
                    "Studio", "Network" -> value
                    "Country" -> value.split(", ").let { parts -> val w = com.prismtv.design.theme.LocalWords.current; parts.joinToString(", ") { w.of(it) } }
                    else -> ownWords(value, sense = if (what == "Status") "status" else null)
                }
                PText(shownValue, 12.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), maxLines = 1, shadow = true, raw = true)
            }
        }
    }
}

/** The skin's module plate: the look's 'float' glass with its lighter top and a thin rim (core ModuleFocus). */
@Composable
private fun ModulePlate(modifier: Modifier) {
    val look = LocalLook.current
    val fill = ModuleFocus.fill(look.glassLook, look.material).color()
    val sheen = ModuleFocus.sheen(look.glassLook)
    Canvas(modifier) {
        val r = CornerRadius(ModuleFocus.CORNER_DP.dp.toPx())
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(
            Brush.verticalGradient(0f to Color.White.copy(alpha = sheen), 0.55f to Color.Transparent),
            cornerRadius = r,
        )
        val w = 1.dp.toPx()
        drawRoundRect(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = ModuleFocus.RIM_TOP), Color.White.copy(alpha = ModuleFocus.RIM_BOTTOM))),
            topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(r.x - w / 2),
            style = androidx.compose.ui.graphics.drawscope.Stroke(w),
        )
    }
}

