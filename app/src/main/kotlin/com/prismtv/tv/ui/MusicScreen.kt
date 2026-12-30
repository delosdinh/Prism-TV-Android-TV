package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.CardGlow
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicRow
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.glassText
import com.prismtv.design.components.glyphIcon
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.music.MusicModel
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

// The skin's prismtv-music.xml (tools/gen_music.py), 1080p px halved into dp.
private val LEFT = 82.dp
private val SEARCH_X = 92.dp
private val TOP = 88.dp

/** How far above the rows' top a row scrolled past it still shows (the focused card's glow stays whole). */
private val ROWS_CUT_ABOVE = 8.dp
private val ROW_H = MusicModel.ROW_H.dp
private val SLOT = 155.dp
private val CARD = 135.dp
private val CARD_PAD = 10.dp
private val GRID_ITEM = 145.dp
private val GRID_H = 191.dp
private val GRID_CARD = 120.dp
private val RAIL_X = 22.dp
private val RAIL_W = 38.dp
private val RAIL_BTN = 32.dp
private val RAIL_STEP = 34.dp
private const val ZOOM = 1.12f

/** The Music page: the rail, Search Music, and rows of square cards or a grid of five across. */
@Composable
fun MusicScreen(model: MusicModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        SearchPill(model.area == MusicModel.Area.SEARCH)
        // shorter while the folded side bar's pill stands right of it (gen_music: the header's other width by PILL_ON)
        PText(
            model.sub, 13.5.sp, FontWeight.Normal, p.textSecondary,
            Modifier.offset(410.dp, 26.dp).width(if (model.pill) PILL_X - 410.dp - 10.dp else 320.dp).height(32.dp).wrapContentHeightCentre(),
            maxLines = 1,
        )
        FoldedPill(model)
        Clock(Modifier.offset(750.dp, 26.dp).width(100.dp))
        PText("Music", 15.5.sp, FontWeight.Medium, p.text, Modifier.offset(850.dp, 26.dp).width(80.dp).wrapContentHeightCentre(), align = TextAlign.End)

        // beside Now Playing's side bar the rows and the grid end at its edge (Kodi cuts a list off at its own width); and
        // the rows end under the header: a row scrolled up past the top is cut off there (as Kodi's grouplist cuts its own),
        // not drawn under the search (seen on an artist's page once its Music Videos row made it scroll, 30 Dec 2026)
        val edge = SIDE_EDGE
        Box(
            Modifier.fillMaxSize().drawWithContent {
                clipRect(top = if (model.isGrid) 0f else (TOP - ROWS_CUT_ABOVE).toPx(), right = if (model.side) edge.toPx() else size.width) { this@drawWithContent.drawContent() }
            },
        ) {
            if (model.isGrid) Grid(model) else Rows(model)
        }

        RailDim(model.area == MusicModel.Area.RAIL)
        Rail(model)
        MusicSideView(model)

        if (model.loading) MusicSpinner(Modifier.offset(462.dp, 252.dp))
        else if (model.empty.isNotEmpty()) PText(
            model.empty, 13.5.sp, FontWeight.Normal, p.textSecondary,
            Modifier.offset(230.dp, 240.dp).width(500.dp), maxLines = 4, align = TextAlign.Center,
        )
    }
}

private fun Modifier.wrapContentHeightCentre(): Modifier = this.then(Modifier.padding(top = 7.dp))

/** The box's time, in the clock's words. */
@Composable
private fun Clock(modifier: Modifier) {
    val env = LocalEnv.current
    val p = LocalPalette.current
    var time by remember { mutableStateOf(env.clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            time = env.clock()
        }
    }
    PText(time, 13.5.sp, FontWeight.Normal, p.textSecondary, modifier.padding(top = 7.dp), align = TextAlign.End)
}

/** Search Music: a glass pill; focused, white with dark words. */
@Composable
private fun SearchPill(focused: Boolean) {
    val pill = RoundedCornerShape(50)
    Box(
        Modifier.offset(SEARCH_X, 26.dp).size(310.dp, 32.dp)
            .then(if (focused) Modifier.clip(pill).background(Color.White) else Modifier.glass(pill)),
    ) {
        val ink = if (focused) Color(0xFF1C1C1E) else glassText()
        PIcon(glyphIcon("search"), ink, 16.dp, Modifier.offset(14.dp, 8.dp))
        PText("Search Music", 13.5.sp, FontWeight.Normal, ink, Modifier.offset(40.dp, 7.dp))
    }
}

// (Kodi 0.99.139) the folded side bar's pill in the top line, right of Search (gen_music PILL_X, PILL_W: 1040, 430 px)
private val PILL_X = 520.dp
private val PILL_W = 215.dp

/**
 * The folded side bar (Kodi 0.99.139, MS_PILL): the song that plays as a pill right of Search, its cover, its title and
 * artist, and the chevron pointing left, the way the panel comes back; glass at rest, white with dark words in focus.
 * OK opens the side bar again. It floats in 24 dp from the right (260 ms) and fades out (180 ms), as the side bar.
 */
@Composable
private fun FoldedPill(model: MusicModel) {
    val t = model.player?.now
    AnimatedVisibility(
        model.pill,
        enter = slideInHorizontally(tween(260, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f))) { (24 * it / 215f).toInt().coerceAtLeast(1) } +
            fadeIn(tween(260)),
        exit = fadeOut(tween(180)),
        modifier = Modifier.offset(PILL_X, 26.dp),
    ) {
        val focused = model.area == MusicModel.Area.PILL
        val pill = RoundedCornerShape(50)
        val cover = rememberPicture(t?.art?.takeIf { it.isNotEmpty() }, 80)
        Box(Modifier.size(PILL_W, 32.dp).then(if (focused) Modifier.clip(pill).background(Color.White) else Modifier.glass(pill))) {
            val ink = if (focused) Color(0xFF1C1C1E) else glassText()
            Box(Modifier.offset(6.dp, 5.dp).size(22.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF262A35))) {
                if (cover != null) Canvas(Modifier.fillMaxSize()) { drawCover(cover, size) }
            }
            val words = listOfNotNull(t?.title?.takeIf { it.isNotEmpty() }, t?.artist?.takeIf { it.isNotEmpty() }).joinToString("  ·  ")
            PText(words, 13.5.sp, FontWeight.Normal, ink, Modifier.offset(38.dp, 7.dp).width(147.dp), maxLines = 1)
            PIcon(Icons.Rounded.ChevronLeft, ink, 14.dp, Modifier.offset(189.dp, 9.dp))
        }
    }
}

/**
 * (Kodi 0.99.146, his pick on two samples: "Dim the left side", then "make it very minimal") While a rail button has
 * the focus the left of the page dims a little, under the rail and its name pill and over the cards, so the name pill
 * reads over a card's title. The skin's left shade (black 92 % at the edge, 55 % at 0.55 of the way, none at its end)
 * 550 dp wide at a fifth of its strength: 18 % at the edge, about 15 % under the name pill, 11 % halfway; in Light two
 * thirds of that. In and out in 300 ms (sine), as Home's side menu dims Home. The cards stay where they are.
 */
@Composable
private fun RailDim(shown: Boolean) {
    val light = LocalPalette.current.appearance == com.prismtv.core.looks.Appearance.LIGHT
    val k by animateFloatAsState(if (shown) 1f else 0f, tween(RAIL_DIM_MS, easing = RailDimEasing), label = "railDim")
    if (k <= 0.001f) return
    val strength = RAIL_DIM * (if (light) RAIL_DIM_LIGHT else 1f) * k
    Canvas(Modifier.size(RAIL_DIM_W, 540.dp)) {
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 235 / 255f * strength),
                0.55f to Color.Black.copy(alpha = 140 / 255f * strength),
                1f to Color.Transparent,
            ),
        )
    }
}

private val RAIL_DIM_W = 550.dp
private const val RAIL_DIM = 0.2f
private const val RAIL_DIM_LIGHT = 2f / 3f
private const val RAIL_DIM_MS = 300
private val RailDimEasing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/** The glass rail: the section you are in on a faint disc, the focused button white with its name beside it. */
@Composable
private fun Rail(model: MusicModel) {
    val buttons = MusicModel.RAIL
    val top = ((540.dp - (RAIL_STEP * buttons.size + 4.dp)) / 2) + 20.dp
    val high = RAIL_STEP * buttons.size - (RAIL_STEP - RAIL_BTN) + 6.dp
    Box(Modifier.offset(RAIL_X, top).size(RAIL_W, high).glass(RoundedCornerShape(50)))
    val inRail = model.area == MusicModel.Area.RAIL
    buttons.forEachIndexed { i, b ->
        val y = top + 3.dp + RAIL_STEP * i
        val focused = inRail && model.railAt == i
        val here = b.section == model.railSection
        val x = RAIL_X + (RAIL_W - RAIL_BTN) / 2
        Box(
            Modifier.offset(x, y).size(RAIL_BTN).clip(CircleShape)
                .background(if (focused) Color.White else if (here) Color.White.copy(alpha = 0.2f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            val ink = when {
                focused -> Color(0xFF111111)
                here -> glassText().copy(alpha = 1f)
                else -> glassText().copy(alpha = 0.6f)
            }
            PIcon(railIcon(b.section), ink, 16.dp)
        }
        AnimatedVisibility(focused, Modifier.offset(RAIL_X + RAIL_W + 6.dp, y + 3.dp), enter = fadeIn(tween(140)), exit = fadeOut(tween(100))) {
            Box(Modifier.height(26.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                PText(b.label, 13.5.sp, FontWeight.Medium, Color(0xFF111111))
            }
        }
    }
}

private fun railIcon(section: String): ImageVector = when (section) {
    // the skin's hub_home, icon_music, icon_person, icon_list, icon_clock, icon_play
    "home" -> Icons.Rounded.Home
    "albums" -> Icons.Rounded.MusicNote
    "artists" -> Icons.Rounded.Person
    "playlists" -> Icons.Rounded.FormatListBulleted
    "recent" -> Icons.Rounded.Schedule
    // the skin's icon_trailer (the title page's Trailer button's)
    "videos" -> Icons.Rounded.Movie
    else -> Icons.Rounded.PlayArrow
}

/** Rows of square cards, a row at a time scrolled as the skin's grouplist (320 ms, cubic out). */
@Composable
private fun Rows(model: MusicModel) {
    val p = LocalPalette.current
    val lit = model.area == MusicModel.Area.ROWS
    // (Kodi 0.99.144) a row of wide cards only stands closer to the next: each row at its own top
    val tops = remember(model.rows) { MusicModel.rowTops(model.rows) }
    val at = MusicModel.rowsScroll(tops, model.firstRow)
    val scroll by animateDpAsState(-at.dp, tween(320, easing = FastOutSlowInEasing), label = "musicRows")
    Box(Modifier.offset { IntOffset(0, (TOP + scroll).roundToPx()) }) {
        model.rows.forEachIndexed { r, row ->
            // the rows in the window, and one each side of it for the scroll
            if (tops[r + 1] < at - ROW_H.value || tops[r] > at + MusicModel.ROWS_VIEW + ROW_H.value) return@forEachIndexed
            Box(Modifier.offset(y = tops[r].dp)) {
                PText(row.title, 15.sp, FontWeight.SemiBold, p.text.copy(alpha = 0.95f), Modifier.offset(x = SEARCH_X))
                CardRow(model, r, row, lit && model.rowAt == r)
            }
        }
    }
}

@Composable
private fun CardRow(model: MusicModel, r: Int, row: MusicRow, rowLit: Boolean) {
    val first = model.rowFirst(r)
    val at = model.cardAt[r] ?: 0
    val shift by animateDpAsState(-SLOT * first, tween(260, easing = FastOutSlowInEasing), label = "musicRow")
    Box(Modifier.offset { IntOffset((LEFT + shift).roundToPx(), 23.dp.roundToPx()) }) {
        val from = (first - 1).coerceAtLeast(0)
        val to = minOf(row.items.size - 1, first + model.cardsShown + 1)
        // the focused card's glow first, under every card of the row (as Home's rows)
        for (i in from..to) key("glow", i) {
            MusicGlow(row.items[i], rowLit && at == i, CARD, Modifier.offset(x = SLOT * i + CARD_PAD, y = CARD_PAD))
        }
        for (i in from..to) key(i) {
            MusicCard(row.items[i], rowLit && at == i, CARD, Modifier.offset(x = SLOT * i + CARD_PAD, y = CARD_PAD))
        }
    }
}

/** Albums, Artists or Playlists: five across (four beside Now Playing), two rows in view. */
@Composable
private fun Grid(model: MusicModel) {
    val lit = model.area == MusicModel.Area.GRID
    val top = model.gridTop
    val cols = model.cols
    val scroll by animateDpAsState(-GRID_H * top, tween(260, easing = FastOutSlowInEasing), label = "musicGrid")
    Box(Modifier.offset { IntOffset(SEARCH_X.roundToPx(), (TOP + scroll).roundToPx()) }) {
        val from = ((top - 1).coerceAtLeast(0) * cols).coerceAtMost(model.grid.size)
        val to = minOf(model.grid.size, (top + MusicModel.GRID_ROWS_SHOWN + 1) * cols)
        // the focused card's glow first, under the whole grid
        for (i in from until to) key("glow", i) {
            MusicGlow(model.grid[i], lit && model.gridAt == i, GRID_CARD, Modifier.offset(x = GRID_ITEM * (i % cols) + CARD_PAD, y = GRID_H * (i / cols) + CARD_PAD))
        }
        for (i in from until to) key(i) {
            MusicCard(model.grid[i], lit && model.gridAt == i, GRID_CARD, Modifier.offset(x = GRID_ITEM * (i % cols) + CARD_PAD, y = GRID_H * (i / cols) + CARD_PAD))
        }
    }
}

/** A music card's picture size, height and corner (an artist's is round; a genre or mood is wide). */
private fun musicArt(m: MusicItem, size: Dp): Triple<Int, Dp, Dp> {
    val wide = m.kind == MusicKind.GENRE || m.kind == MusicKind.MOOD || m.kind == MusicKind.VIDEO
    val high = if (wide) size * 9 / 16 else size
    val corner = if (m.kind == MusicKind.ARTIST) minOf(size, high) / 2 else size * 0.045f
    return Triple(if (size > 130.dp) 400 else 300, high, corner)
}

/** The focused music card's glow in its own art's colours, shaped to the card (Home's, [GlowUnder]). */
@Composable
private fun MusicGlow(m: MusicItem, focused: Boolean, size: Dp, modifier: Modifier) {
    val (width, high, corner) = musicArt(m, size)
    GlowUnder(m.art, glowKind(size, high, corner, ZOOM), width, focused, size, high, ZOOM, modifier)
}

/** Import a Playlist's tile (the Kodi skin's music_window tint FF37BA51). */
private val ACTION_TINT = Color(0xFF37BA51)

/**
 * A square card (an album, a playlist, a song; an artist's is round; a genre or mood is wide at the top of the
 * square), its name and the artist under it. Focused, it grows, leans and rises as Home's cards do, with their
 * shadow, sheen and white ring; its glow ([MusicGlow]) is drawn under the row.
 */
@Composable
internal fun MusicCard(m: MusicItem, focused: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) ZOOM else 1f, growSpec(focused, sway), label = "musicGrow")
    val lift = ((grow - 1f) / (ZOOM - 1f)).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    val (width, high, corner) = musicArt(m, size)
    val shape: Shape = if (m.kind == MusicKind.ARTIST) CircleShape else RoundedCornerShape(corner)
    val picture = rememberPicture(m.art.takeIf { it.isNotEmpty() }, width)
    // the black shadow falls back while the card's glow shows under it (Home's Card)
    val shade = glowShade(focused, m.art, glowKind(size, high, corner, ZOOM))
    Box(modifier.width(size).then(spotOf(focused, high))) {
        Box(
            Modifier
                .size(size, high)
                .wobble(w)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (3f + 22f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    // the launcher's lift: the focused card rises a little as it grows
                    translationY = -3.dp.toPx() * lift
                    this.shape = shape
                    clip = false
                }
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), shape) else Modifier)
                .clip(shape)
                // a card of the page's own (Import a Playlist): a solid green tile in the card's own shape with a white
                // symbol (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Playlist icon looks weird")
                .background(if (m.src == MusicModel.ACTION) ACTION_TINT else Color(0xFF262A35))
                .drawWithContent {
                    drawContent()
                    if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                },
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, this.size) }
            else if (m.src == MusicModel.ACTION) PIcon(Icons.Rounded.PlaylistAdd, Color.White, size * 2 / 5)
            else PIcon(
                when {
                    m.kind == MusicKind.ARTIST -> Icons.Rounded.Person
                    m.kind == MusicKind.VIDEO -> Icons.Rounded.Movie
                    else -> Icons.Rounded.MusicNote
                },
                Color.White.copy(alpha = 0.4f), size / 3,
            )
        }
        val ride = high * (grow - 1f) / 2f
        val sub = cardLine(m)
        PText(
            m.title, 11.5.sp, FontWeight.Medium, p.text.copy(alpha = if (focused) 1f else 0.9f),
            Modifier.offset(y = high + 8.dp + ride).width(size),
        )
        if (sub.isNotEmpty()) PText(
            sub, 11.sp, FontWeight.Normal, p.text.copy(alpha = if (focused) 0.7f else 0.55f),
            Modifier.offset(y = high + 26.dp + ride).width(size),
        )
    }
}

/** The faint line under a card's name (music.py's label2): the artist, or what kind of thing it is. */
private fun cardLine(m: MusicItem): String = when (m.kind) {
    MusicKind.GENRE -> "Genre"
    MusicKind.MOOD -> "Mood"
    MusicKind.ARTIST -> "Artist"
    MusicKind.PLAYLIST -> m.creator.ifEmpty { "Playlist" }
    else -> m.artist
}

/** Loading: a ring turning once a second (the skin's orb is a picture of its own). */
@Composable
internal fun MusicSpinner(modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "musicSpin").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "musicTurn")
    Canvas(modifier.size(36.dp)) {
        val w = 3.dp.toPx()
        drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
        drawArc(Color.White, turn, 90f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}
