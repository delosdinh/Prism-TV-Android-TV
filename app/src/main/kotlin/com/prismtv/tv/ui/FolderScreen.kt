package com.prismtv.tv.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.motion.focusLean
import com.prismtv.design.motion.growSpec
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.folder.FolderModel
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

/**
 * A browse page (the skin's prismtv-rows.xml): its name and line at the top left, the focused title's picture and words
 * (10 dp lower than Home's), the tabs, one row of posters at the page's size. A person's page is the same.
 */
@Composable
fun FolderScreen(model: FolderModel) {
    val tile = model.tile ?: return
    val look = LocalLook.current
    val env = LocalEnv.current
    LaunchedEffect(model.wanted) { model.fill() }
    // the logos of the cards round the focus, looked up as it moves (0.99.120)
    LaunchedEffect(model.tabAt, model.at, model.onTabs, model.shown.size) {
        delay(120)
        model.logosNear()
        // the logos beside the focus fetched too, so a turn's words come with their logo (Home's are warm already)
        val list = model.shown
        val pos = if (model.onTabs) 0 else model.at
        for (i in listOf(pos + 1, pos - 1, pos + 2)) {
            list.getOrNull(i)?.logo?.takeIf { it.isNotEmpty() }?.let { runCatching { env.pictures.load(it, 640) } }
        }
    }
    val backdrop = rememberBackdrop(look.blurLevel)
    val wanted = rememberPicture(model.focused?.fanart, 1920)
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (wanted != null) picture = wanted
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1015))) {
        // Left and Right from title to title: the new picture sweeps in from that side, as on Home
        PicturePage(backdrop, picture, moving = look.backdropMotion && !look.lite, way = model.turnWay)
        // Spread out: the page veiled near-black (pageglass.ROWS_VEIL D9050608) under the grid
        val veil by animateFloatAsState(if (model.grid) 1f else 0f, tween(320), label = "spreadVeil")
        if (veil > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil }.background(Color(0xD9050608)))
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            // the page's name (pt_small, 70 % white) and its line (pt_tiny, 50 %), at 112, 84 and 120 px
            PText(tile.title, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.padding(start = 56.dp, top = 42.dp).widthIn(max = 440.dp), shadow = true)
            if (model.line.isNotEmpty()) {
                PText(model.line, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.5f), Modifier.padding(start = 56.dp, top = 60.dp).widthIn(max = 440.dp), shadow = true)
            }
            if (!model.grid) model.focused?.let { Hero(it, Modifier.offset(y = 10.dp), turning = model.turnWay != 0) }
            val words = model.empty.ifEmpty { model.tabEmpty }
            if (words.isNotEmpty()) {
                PText(words, 15.sp, FontWeight.Medium, Color.White.copy(alpha = 0.8f), Modifier.padding(start = HERO_X).offset(y = 240.dp), shadow = true)
            }
            val f = glassFocus(look.glassLook)
            // a collection's folder can have many tabs: the row slides to keep the focused one in sight
            val tabRow = rememberLazyListState()
            LaunchedEffect(model.tabAt, model.tabs.size) {
                if (model.tabs.size > 1) tabRow.animateScrollToItem((model.tabAt - 2).coerceAtLeast(0))
            }
            // in Spread out the tabs rise 240 dp (gen_rows_xml.GRID_UP) and the grid fills the screen under them
            val tabsY by animateDpAsState(if (model.grid) 85.dp else 325.dp, tween(320, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "tabsRise")
            LazyRow(Modifier.offset { IntOffset(0, tabsY.roundToPx()) }, state = tabRow, contentPadding = PaddingValues(start = HERO_X, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(model.tabs) { i, tab ->
                    val focused = model.onTabs && i == model.tabAt
                    val active = i == model.tabAt
                    Box(
                        Modifier.height(32.dp).widthIn(min = 66.dp)
                            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(50)) else if (active) Modifier.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50)) else Modifier)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PText(tab.name, 13.5.sp, FontWeight.SemiBold, if (focused) f.text else if (active) AppleBlue.Dark else Color.White.copy(alpha = 0.75f), shadow = !focused)
                    }
                }
            }
            if (model.viewLabel.isNotEmpty()) ViewButton(model.viewLabel, model.onView)
            if (model.grid && model.shown.isNotEmpty()) {
                SpreadGrid(model, people = model.tabs.getOrNull(model.tabAt)?.people == true)
            } else if (model.shown.isNotEmpty() && model.tabs.getOrNull(model.tabAt)?.people == true) {
                PeopleRow(model.shown, model.at, model.first, lit = !model.onTabs && !model.onView)
            } else if (model.shown.isNotEmpty()) {
                // the posters' tops at 774 px, where a Home poster's are (the row puts its cards 33 dp under its own top)
                HomeRow(
                    FilledRow(RowSpec("folder", Shape.POSTER), model.shown), model.at, model.first, lit = !model.onTabs && !model.onView,
                    Modifier.offset(y = 354.dp), name = "", size = PAGE_POSTER, captions = false,
                )
            }
        }
    }
}

/**
 * A row of people (gen_rows_xml.person): round pictures 180 px across, 230 px apart, their tops at 744 px; the name
 * (pt_small, 70 % white, white in focus) and what they do (pt_tiny, 50 %) under each. In focus a circle grows to
 * 1.10 with the cards' rim and shadow.
 */
@Composable
private fun PeopleRow(people: List<Title>, at: Int, first: Int, lit: Boolean) {
    val step = 115.dp
    val scroll by animateDpAsState(-(step * first), tween(260, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "people")
    Box(Modifier.fillMaxWidth().offset { IntOffset((HERO_X - 10.dp + scroll).roundToPx(), 372.dp.roundToPx()) }) {
        val range = (first - 1).coerceAtLeast(0)..minOf(people.size - 1, first + 9)
        // the focused face's glow first, under the row
        for (i in range) key("glow", i) { PersonGlow(people[i], lit && i == at, Modifier.offset(x = step * i)) }
        for (i in range) key(i) {
            PersonCard(people[i], lit && i == at, Modifier.offset(x = step * i))
        }
    }
}

/** A person's face's glow (the skin's person glow, cardfx.page_glow), placed where [PersonCard] puts the face. */
@Composable
private fun PersonGlow(p: Title, focused: Boolean, modifier: Modifier) =
    FaceGlow(p.poster, 240, focused, FACE, FACE_GROW, modifier.offset(x = (110.dp - FACE) / 2))

private val FACE = 90.dp
private const val FACE_GROW = 1.10f

/**
 * A person's round picture (180 px), name and what they do; in focus it grows to 1.10, leans with the move and rises
 * a little, with Home's cards' shine and white ring, its shadow stepping back for its glow ([PersonGlow]).
 */
@Composable
private fun PersonCard(p: Title, focused: Boolean, modifier: Modifier) {
    val look = LocalLook.current
    val grow by animateFloatAsState(if (focused) FACE_GROW else 1f, growSpec(focused, look.focusSway), label = "face")
    val lift = ((grow - 1f) / (FACE_GROW - 1f)).coerceIn(0f, 1f)
    val shade = glowShade(focused, p.poster, glowKind(FACE, FACE, FACE / 2, FACE_GROW))
    val face = rememberPicture(p.poster.takeIf { it.isNotEmpty() }, 240)
    Column(modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.focusLean(focused, shift = 9f, tilt = 9f, bump = 11f)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (18f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    translationY = -3.dp.toPx() * lift
                    shape = CircleShape
                    clip = true
                }
                .size(FACE).background(Color(0xFF1A2233))
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), CircleShape) else Modifier)
                .drawWithContent {
                    drawContent()
                    // Home's cards' shine
                    if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                },
            contentAlignment = Alignment.Center,
        ) {
            if (face != null) {
                Canvas(Modifier.fillMaxSize()) { drawCover(face, size) }
            } else {
                PText(p.title.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), 26.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.85f))
            }
        }
        PText(p.title, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.7f), Modifier.padding(top = 11.dp), align = TextAlign.Center, maxLines = 1, shadow = true, raw = true)
        PText(p.role, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.5f), align = TextAlign.Center, maxLines = 1, shadow = true, raw = !com.prismtv.core.browse.Titles.isJob(p.role))
    }
}

/**
 * The Spread out / Single row button top right (prismtv-rows.xml button 960: 1560, 66, 250 x 64 px): glass at rest,
 * white with dark words in focus (pill_white), growing and leaning as the launcher's.
 */
@Composable
private fun ViewButton(label: String, focused: Boolean) {
    Box(Modifier.offset(780.dp, 33.dp)) {
        com.prismtv.design.components.GlassButton(label, null, focused, Modifier.width(125.dp), height = 32.dp, textSize = 13.5.sp)
    }
}

/**
 * Spread out (prismtv-rows.xml panels 1010 and 1015): the open tab as rows of nine posters (eight people), two rows
 * and a part in sight under the risen tabs, moving a row at a time. Posters Home's 160 x 240 px, 192 px apart from
 * 110 px, rows 336 px apart from 262 px, the focused one's name 28 px under it; people 180 px circles, 230 px apart
 * from 110 px, rows 380 px apart from 266 px. The grid is cut at its top (196 px), as Kodi's panel.
 */
@Composable
private fun SpreadGrid(model: FolderModel, people: Boolean) {
    val across = model.across
    val rowH = if (people) 190.dp else 168.dp
    val scroll by animateDpAsState(-(rowH * model.gridFirst), tween(260, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "spreadScroll")
    val lit = !model.onTabs && !model.onView
    val shown = model.shown
    Box(Modifier.fillMaxSize().padding(top = 98.dp).clipToBounds()) {
        val from = (model.gridFirst - 1).coerceAtLeast(0) * across
        val to = minOf(shown.size, (model.gridFirst + 4) * across)
        // the focused card's glow first, under the whole grid (the skin's page glow, gen_rows_xml: posters and people)
        for (i in from until to) key("glow", i) {
            val focused = lit && i == model.at
            val col = i % across
            val row = i / across
            if (people) {
                PersonGlow(shown[i], focused, Modifier.offset { IntOffset((55.dp - 10.dp + 115.dp * col).roundToPx(), (35.dp + rowH * row + scroll).roundToPx()) })
            } else {
                CardGlowUnder(shown[i], Shape.POSTER, focused, PAGE_POSTER, Modifier.offset(55.dp + 96.dp * col, 33.dp + rowH * row + scroll))
            }
        }
        for (i in from until to) key(i) {
            val t = shown[i]
            val focused = lit && i == model.at
            val col = i % across
            val row = i / across
            if (people) {
                PersonCard(t, focused, Modifier.offset { IntOffset((55.dp - 10.dp + 115.dp * col).roundToPx(), (35.dp + rowH * row + scroll).roundToPx()) })
            } else {
                val x = 55.dp + 96.dp * col
                val y = 33.dp + rowH * row + scroll
                Card(t, Shape.POSTER, 0, focused, rowLit = lit, Modifier.offset(x, y), size = PAGE_POSTER, caption = false)
                if (focused) {
                    PText(
                        t.title, 13.5.sp, FontWeight.Medium, Color.White, Modifier.offset(x - 5.dp, y + 120.dp + 14.dp).width(90.dp),
                        align = TextAlign.Center, maxLines = 1, shadow = true,
                    )
                }
            }
        }
    }
}
