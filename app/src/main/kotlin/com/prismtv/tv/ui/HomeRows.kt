package com.prismtv.tv.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.FilledRow
import com.prismtv.core.browse.Rows
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.looks.CardGlow
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.RankNumber
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.menu.CardSpot
import com.prismtv.tv.pictures.rememberPicture

/**
 * A Home row's cards at the Kodi skin's sizes (gen_pages.CARDS, halved into dp): the picture, the step to the next
 * card, how much the focused one grows (gen_skin.FOCUS_GROW) and the room its neighbours make (ROOM).
 */
internal data class CardSize(val w: Dp, val h: Dp, val step: Dp, val grow: Float, val room: Dp, val corner: Dp)

internal fun cardSize(shape: Shape): CardSize = when (shape) {
    Shape.POSTER -> CardSize(80.dp, 120.dp, 93.dp, 1.15f, 0.dp, 7.dp)
    Shape.LANDSCAPE -> CardSize(150.dp, 84.5.dp, 163.dp, 1.20f, 9.dp, 8.dp)
    Shape.BIG -> CardSize(258.dp, 330.dp, 271.dp, 1.06f, 0.dp, 12.dp)
}

/** The picture a title's card shows in [shape]: a wide card's landscape picture (else its backdrop), else the poster. */
internal fun cardUrl(t: Title, shape: Shape): String = when (shape) {
    Shape.LANDSCAPE -> t.landscape.ifEmpty { t.fanart }
    else -> t.poster
}

/** How wide a card's picture is asked for (its glow is made from the same one). */
internal fun cardPictureWidth(shape: Shape, size: CardSize): Int =
    if (shape == Shape.LANDSCAPE || size.w > 90.dp) 400 else if (shape == Shape.BIG) 640 else 240

/**
 * A browse page's posters (a genre's, a service's, a collection's, a person's): Home's poster, 160 x 240 px, 186 px apart
 * (gen_rows_xml 0.99.116, his "Collections height should follow the same height rule as wide card or poster"; they
 * were 200 x 300 px, 226 apart).
 */
internal val PAGE_POSTER = cardSize(Shape.POSTER)

/** How long the cards beside a focused one take to make room for it, and to close up again. */
private const val GROW_MS = 345
private const val SHRINK_MS = 250

/** The row list's left edge (80 px) and the first card's place in it (30 px). */
private val LIST_X = 40.dp
private val CARD_X = 15.dp

/**
 * A row's left edge (Trung's list of 27 Dec 2026, from his Kodi project: "no thin sliver of the previous card" at a
 * row's left edge while moving along it). Every card is cut at the place where the card before the row's first one
 * rests, its right edge ([CUT_SPARE] to its right): a card leaving on the left slides out under that edge and none of
 * it is left once the row stops, and a card coming in from the left slides out from under it. [FOCUS_SPARE]: room left
 * of a focused card for its shadow and lean.
 */
private val CUT_SPARE = 2.dp
private val FOCUS_SPARE = 12.dp

/** Draws nothing left of [at] px (from the left of this place; at or below 0 cuts nothing). */
private fun Modifier.cutLeft(at: androidx.compose.ui.unit.Density.() -> Float): Modifier = drawWithContent {
    val x = at()
    if (x <= 0f) drawContent()
    else if (x < size.width + 4000f) clipRect(left = x, top = -4000f, right = size.width + 4000f, bottom = size.height + 4000f) { this@drawWithContent.drawContent() }
}

/**
 * One row: its name (only the focused row shows it while the rows have the focus) and its cards, scrolled so the
 * focused card stays on the screen as a Kodi list does (260 ms, cubic out). [lit]: the row has the focus.
 */
@Composable
internal fun HomeRow(
    row: FilledRow, cardAt: Int, firstAt: Int, lit: Boolean, modifier: Modifier = Modifier, name: String = row.spec.title,
    size: CardSize = cardSize(row.spec.shape), captions: Boolean = true,
    /** Settings › Home › Card titles: below, on (the picture) or none. */
    titles: String = "below",
    /** Words on the right of the heading line (Rows only: the focused card's name and facts). */
    facts: String = "",
) {
    val scroll by animateDpAsState(-(size.step * firstAt), tween(260, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)), label = "rowScroll")
    Box(modifier.fillMaxWidth()) {
        PText(name, 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), Modifier.padding(start = HERO_X), shadow = true)
        if (facts.isNotEmpty()) {
            PText(
                facts, 13.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f),
                Modifier.align(Alignment.TopEnd).padding(end = HERO_X, top = 1.dp).widthIn(max = 560.dp), maxLines = 1, shadow = true,
            )
        }
        Box(Modifier.offset { IntOffset((LIST_X + CARD_X + scroll).roundToPx(), 33.dp.roundToPx()) }) {
            val from = (firstAt - 1).coerceAtLeast(0)
            val to = minOf(row.titles.size - 1, firstAt + HOME_FULL_MAX + 1)
            // the focused card's glow first, under every card of the row (the skin draws it under the rows)
            for (i in from..to) key("glow", i) {
                CardGlowUnder(row.titles[i], row.spec.shape, lit && i == cardAt, size, Modifier.offset(x = size.step * i))
            }
            // keyed by place in the row: each card keeps its own grow, shrink and tilt as the row scrolls (unkeyed, the
            // same slot stayed focused while the row moved under it, so the card that came in never grew or leaned)
            for (i in from..to) key(i) {
                val t = row.titles[i]
                val focused = lit && i == cardAt
                // the cards beside a grown wide card stand aside for it (gen_skin.ROOM)
                val aside = if (lit && size.room > 0.dp && i != cardAt) (if (i < cardAt) -size.room else size.room) else 0.dp
                val shift by animateDpAsState(aside, tween(if (lit) GROW_MS else SHRINK_MS), label = "room")
                // the focused card's cut lies further left by its grow and its shadow, so it is never cut
                val spare by animateDpAsState(if (focused) size.w * (size.grow - 1f) / 2f + FOCUS_SPARE else 0.dp, tween(if (lit) GROW_MS else SHRINK_MS), label = "spare")
                Card(
                    t, row.spec.shape, if (row.spec.top10 && !Rows.isViewAll(t)) i + 1 else 0, focused, lit,
                    Modifier.offset { IntOffset((size.step * i + shift).roundToPx(), 0) }
                        .cutLeft { (CUT_SPARE - (size.step - size.w) - scroll - size.step * i - shift - spare).toPx() },
                    size, captions, titles,
                )
            }
        }
    }
}

/** Where the focused card is, for its long-press menu to open by it ([CardSpot]); Root provides it. */
internal val LocalCardSpot = staticCompositionLocalOf<CardSpot?> { null }

/** The focused card tells [LocalCardSpot] where its picture is (its size at rest: [high] dp tall, its words left out). */
@Composable
internal fun spotOf(focused: Boolean, high: Dp, picture: String? = null, pictureWidth: Int = 0): Modifier {
    val spot = LocalCardSpot.current ?: return Modifier
    if (!focused) return Modifier
    val d = LocalDensity.current.density
    return Modifier.onGloballyPositioned { c ->
        val p = c.positionInRoot()
        spot.set(p.x / d, p.y / d, c.size.width / d, high.value, picture, pictureWidth)
    }
}

/** Never more cards drawn on the screen than a row of posters holds (the rest are composed only when near). */
private const val HOME_FULL_MAX = 10

/** A title's card: its picture with the skin's rounded corners, and while focused the grow, shadow, rim and sheen. */
@Composable
internal fun Card(
    t: Title, shape: Shape, rank: Int, focused: Boolean, rowLit: Boolean, modifier: Modifier = Modifier,
    size: CardSize = cardSize(shape), caption: Boolean = true,
    /** Where the title is written (the skin's pt.cardtitles): below the card, on its picture, or none. */
    titles: String = "below",
) {
    if (Rows.isViewAll(t)) return ViewAllButton(t, focused, modifier, size)
    val look = LocalLook.current
    // the launcher's grow and shrink (springs), at the skin's sizes
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) size.grow else 1f, growSpec(focused, sway), label = "cardGrow")
    val lift = ((grow - 1f) / (size.grow - 1f)).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    val url = cardUrl(t, shape)
    val pictureWidth = cardPictureWidth(shape, size)
    val picture = rememberPicture(url, pictureWidth)
    // (the skin's) the black shadow falls back to a fifth while the card's coloured glow shows under it (CardGlowUnder)
    val glowing = focused && hasGlow(t, shape)
    val shade by animateFloatAsState(
        if (glowing) CardGlow.SHADOW_WITH_GLOW else 1f, tween(if (glowing) CardGlow.RISE_MS else CardGlow.FALL_MS), label = "cardShade",
    )
    val logo = if (shape == Shape.LANDSCAPE || rank > 0) rememberPicture(t.logo.takeIf { it.isNotEmpty() }, 400) else null
    val round = RoundedCornerShape(size.corner)
    Box(modifier.size(size.w, size.h + 30.dp).then(spotOf(focused, size.h, url, pictureWidth))) {
    // the card and its name lean together (the skin's sway group holds both: gen_skin.card)
    Box(Modifier.matchParentSize().wobble(w)) {
        Box(
            Modifier
                .size(size.w, size.h)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (3f + 22f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    // the launcher's lift: the focused card rises a little as it grows
                    translationY = -3.dp.toPx() * lift
                    this.shape = round
                    clip = false
                }
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), round) else Modifier)
                .clip(round)
                .background(Color(0xFF1A2233))
                .drawWithContent {
                    drawContent()
                    if (lift > 0.01f && !look.lite) {
                        // light catches the top of the focused card (the skin's sheen; the launcher's lift)
                        drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                    }
                },
        ) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, this.size) }
            if (rank > 0 && shape == Shape.POSTER) {
                TopTenPoster(t, rank, logo)
            } else if (t.channel.isNotEmpty() && picture == null && logo != null) {
                // a channel with no picture of its own: its logo kept whole in the middle of the card (the Live TV
                // page's tiles), its name under the card
                Canvas(Modifier.fillMaxSize().padding(horizontal = size.w * 0.2f, vertical = size.h * 0.2f)) { drawFit(logo, this.size) }
            } else if (picture == null || shape == Shape.LANDSCAPE) {
                // a wide card's logo or name over a shade at its foot (the poster carries its own words)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.33f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f))))
                if (logo != null) {
                    Canvas(Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 10.dp).size(95.dp, 35.dp)) { drawLogo(logo, this.size) }
                } else {
                    PText(t.title, 11.5.sp, FontWeight.SemiBold, Color.White, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 8.dp), maxLines = 2, shadow = true, raw = !t.ownName)
                }
            }
            if (rank > 0 && shape == Shape.LANDSCAPE) {
                // a wide Top 10 (gen_skin.top10_wide_marks): a soft shade at the top and the rank at the top right
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))))
                RankNumber(rank, 23.dp, end = true, Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 7.dp).size(80.dp, 23.dp))
            }
            if (caption && titles == "on" && shape == Shape.POSTER && rank == 0) {
                // the title on the poster, over a shade at its foot (the skin's card_titles "on")
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                PText(t.title, 12.sp, FontWeight.SemiBold, Color.White, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 8.dp), maxLines = 3, shadow = true, raw = !t.ownName)
            }
            if (t.progress > 0) WatchedLine(t.progress, poster = shape != Shape.LANDSCAPE)
            if (t.seen) {
                // a watched film with Watched movies set to Faded (the skin: 60 % black over the card, a tick at its corner)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
                Box(Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 7.dp)) {
                    com.prismtv.design.components.PIcon(androidx.compose.material.icons.Icons.Rounded.Check, Color.White, 20.dp)
                }
            }
        }
        // the poster's name under it (a Top 10 poster carries its number instead); it rides down as the card grows
        if (!caption || titles == "none") {
            // a browse page's posters have no names under them (the page's top shows the focused one's); nor any card
            // with Card titles set to None
        } else if (shape == Shape.POSTER && rank == 0) {
            if (titles != "on") {
            val ride = size.h * (grow - 1f) / 2f
            PText(
                t.title, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else if (rowLit) 0.7f else 0.6f),
                Modifier.width(size.w).offset(y = size.h + 4.dp + ride), shadow = true,
            )
            }
        } else if (shape == Shape.LANDSCAPE && rank == 0 && t.subtitle.isNotEmpty()) {
            val ride = size.h * (grow - 1f) / 2f
            PText(
                t.subtitle, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.7f),
                Modifier.width(size.w).offset(y = size.h + 4.dp + ride), shadow = true,
            )
        }
    }
    }
}

/**
 * "View All" at a row's end (gen_skin's link item, 1080p px / 2): not a card but a round button, 42 dp, glass at rest
 * and white in focus (growing to 112 %), a chevron in it, and its words under it.
 */
@Composable
private fun ViewAllButton(t: Title, focused: Boolean, modifier: Modifier, size: CardSize) {
    val grow by animateFloatAsState(if (focused) 1.12f else 1f, spring(dampingRatio = 0.55f, stiffness = 420f), label = "viewAll")
    val top = (size.h - 42.dp - 20.dp) / 2
    Box(modifier.size(size.w, size.h + 30.dp)) {
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = top).size(42.dp)
                .graphicsLayer { scaleX = grow; scaleY = grow }
                .then(if (focused) Modifier.clip(CircleShape).background(Color.White) else Modifier.glass(CircleShape, role = GlassRole.CONTROL)),
            contentAlignment = Alignment.Center,
        ) {
            PIcon(Icons.Rounded.ChevronRight, if (focused) Color(0xFF1C1C1E) else Color.White, 20.dp)
        }
        PText(
            t.title, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.7f),
            Modifier.align(Alignment.TopCenter).offset(y = top + 46.dp).width(size.w), align = TextAlign.Center, shadow = true,
        )
    }
}

/**
 * What a Top 10 poster carries on its picture (gen_skin.top10_marks, after his photos of the Apple TV app): a soft
 * shade at the top and the foot, the rank at the top left, and the title's logo low in the middle (its name when it
 * has none). Nothing stands beside or under the poster.
 */
@Composable
private fun TopTenPoster(t: Title, rank: Int, logo: ImageBitmap?) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        RankNumber(rank, 28.dp, end = false, Modifier.padding(start = 6.dp, top = 5.dp).size(70.dp, 28.dp))
        if (logo != null) {
            Canvas(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 8.dp).fillMaxWidth().height(25.dp)) { drawLogoCentred(logo, this.size) }
        } else {
            PText(
                t.title, 11.5.sp, FontWeight.SemiBold, Color.White,
                Modifier.align(Alignment.BottomCenter).padding(start = 6.dp, end = 6.dp, bottom = 8.dp).fillMaxWidth(),
                maxLines = 3, align = TextAlign.Center, shadow = true,
            )
        }
    }
}

/**
 * How far a title was watched, along the card's foot (gen_skin.progress_line): a white line on a faint track, inset
 * 8 dp on a wide card and 6 dp on a poster, 4 dp up; a poster gets a soft shade under it.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.WatchedLine(percent: Int, poster: Boolean) {
    if (poster) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
    }
    val inset = if (poster) 6.dp else 8.dp
    val bar = RoundedCornerShape(1.5.dp)
    Box(Modifier.align(Alignment.BottomStart).padding(start = inset, end = inset, bottom = 4.dp).fillMaxWidth().height(3.dp).clip(bar).background(Color.White.copy(alpha = 0.33f))) {
        Box(Modifier.fillMaxWidth((percent / 100f).coerceIn(0.02f, 1f)).fillMaxHeight().clip(bar).background(Color.White))
    }
}

/** A logo as large as fits the box, in the middle of its foot. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLogoCentred(logo: ImageBitmap, box: Size) {
    val k = minOf(box.width / logo.width, box.height / logo.height)
    val w = logo.width * k
    val h = logo.height * k
    drawPicture(logo, androidx.compose.ui.geometry.Rect((box.width - w) / 2f, box.height - h, (box.width + w) / 2f, box.height))
}

/** A picture covering the box, cropped (Kodi's "scale"). */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCover(picture: ImageBitmap, box: Size) {
    drawPicture(picture, coverRect(IntSize(picture.width, picture.height), box))
}

/**
 * A logo kept whole inside the box, at its bottom left (Kodi's "keep", aligned left and bottom); [right]: at its right,
 * in the middle of its height (More rows with the bar kept: the title art set against a line, as the skin's 0.99.146).
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLogo(logo: ImageBitmap, box: Size, right: Boolean = false) {
    val k = minOf(box.width / logo.width, box.height / logo.height)
    val w = logo.width * k
    val h = logo.height * k
    if (right) drawPicture(logo, androidx.compose.ui.geometry.Rect(box.width - w, (box.height - h) / 2f, box.width, (box.height + h) / 2f))
    else drawPicture(logo, androidx.compose.ui.geometry.Rect(0f, box.height - h, w, box.height))
}
