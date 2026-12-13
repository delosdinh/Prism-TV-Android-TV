package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.Credit
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.Titles
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.title.TitleButton
import com.prismtv.tv.title.TitleModel
import com.prismtv.tv.title.TitlePart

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
    TitlePart.CAST -> 150.dp
    TitlePart.MORE -> 200.dp
    TitlePart.FACTS -> 130.dp
}

@Composable
fun TitleScreen(model: TitleModel) {
    val t = model.title ?: return
    val look = LocalLook.current
    LaunchedEffect(model.opened) { model.load() }
    LaunchedEffect(model.wantedSeason) { model.wantedSeason?.let { model.loadSeason(it) } }
    val backdrop = rememberBackdrop(look.blurLevel)
    val picture = rememberPicture(t.fanart.ifEmpty { t.landscape }, 1920)
    // the seasons' side bar sees the page really behind it
    GlassOver(
        open = model.seasonMenu || model.rateMenu,
        page = {
            Box(Modifier.fillMaxSize().background(Color(0xFF0E1015))) {
                PicturePage(backdrop, picture, moving = look.backdropMotion && !look.lite)
                CompositionLocalProvider(LocalBackdrop provides backdrop) {
                    val parts = model.parts.drop(1)
                    // where each row starts, and how far the page has gone up to bring the focused one to its place
                    val tops = parts.runningFold(0.dp) { y, p -> y + heightOf(p) }
                    val at = parts.indexOf(if (model.part == TitlePart.EPISODES) TitlePart.SEASONS else model.part)
                    val lift by animateDpAsState(if (at < 0) 0.dp else PARTS_TOP + tops[at] - PART_AT, tween(380, easing = Ease), label = "lift")
                    Box(Modifier.fillMaxSize().offset(y = -lift)) {
                        TitleWords(t, model)
                        parts.forEachIndexed { i, p ->
                            Box(Modifier.offset(y = PARTS_TOP + tops[i])) { Part(model, t, p) }
                        }
                    }
                }
            }
        },
        over = {
            AnimatedVisibility(
                model.seasonMenu,
                enter = fadeIn(tween(200)) + slideInHorizontally(tween(320, easing = Ease)) { it / 4 },
                exit = fadeOut(tween(160)) + slideOutHorizontally(tween(240)) { it / 4 },
            ) { SeasonMenu(model, t) }
            AnimatedVisibility(model.rateMenu, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                CardMenu("Rate ${t.title}", "", model.rateRows.map { CardAction(it) {} }, model.rateAt)
            }
        },
    )
}

@Composable
private fun TitleWords(t: Title, model: TitleModel) {
    val logo = rememberPicture(t.logo.takeIf { it.isNotEmpty() }, 640)
    Box(Modifier.fillMaxSize().padding(start = X)) {
        if (logo != null) {
            Canvas(Modifier.offset(y = LOGO_TOP).size(300.dp, 85.dp)) { drawLogo(logo, size) }
        } else {
            PText(t.title, 48.sp, FontWeight.Bold, Color.White, Modifier.offset(y = NAME_TOP).widthIn(max = 650.dp), shadow = true, letterSpacing = (-0.5).sp)
        }
        Row(Modifier.offset(y = FACTS_TOP).height(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.meta.isNotEmpty()) PText(t.meta, 11.sp, FontWeight.Medium, Color(0xF0E6EBF5), shadow = true)
            t.state?.let { TagPill(it.label, Color(it.colour), Color.White) }
            if (t.tag.isNotEmpty()) {
                val (bg, ink) = Titles.tagPill(t.tag)
                TagPill(t.tag, Color(bg), Color(ink))
            }
        }
        if (t.plot.isNotEmpty()) {
            PText(t.plot, 11.5.sp, FontWeight.Normal, Color(0xE6E1E7F0), Modifier.offset(y = PLOT_TOP).width(400.dp), maxLines = 4, lineHeight = 16.5.sp, shadow = true)
        }
        val crew = crewLine(t)
        if (crew.isNotEmpty()) PText(crew, 12.sp, FontWeight.Normal, Color(0xCCD2D9E6), Modifier.offset(y = CREW_TOP), shadow = true)
        Row(Modifier.offset(y = BUTTONS_TOP), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            model.buttons.forEachIndexed { i, b ->
                val on = model.part == TitlePart.BUTTONS && i == model.buttonAt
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

/** The crew line: a film's director, a show's creators. */
private fun crewLine(t: Title): String {
    if (t.directors.isNotEmpty()) return "Directed by " + t.directors.take(2).joinToString(", ")
    val made = t.crew.filter { it.role == "Creator" }.map { it.name }
    return if (made.isNotEmpty()) "Created by " + made.take(2).joinToString(", ") else ""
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
        TitlePart.CAST -> People(t.cast + t.crew, model.at(p), model.first(p), lit)
        TitlePart.MORE -> CardRow("More Like This", t.recommendations, Shape.POSTER, model.at(p), model.first(p), lit)
        TitlePart.FACTS -> Facts(t.facts)
        TitlePart.BUTTONS -> Unit
    }
}

/** The seasons as tabs: the one on show in blue, the focused one white. */
@Composable
private fun Seasons(model: TitleModel, t: Title, lit: Boolean) {
    val f = glassFocus(LocalLook.current.glassLook)
    val step = 110.dp
    val scroll by animateDpAsState(-(step * model.first(TitlePart.SEASONS)), tween(260, easing = Ease), label = "seasons")
    Box(Modifier.fillMaxWidth().padding(start = X).offset(x = scroll)) {
        t.seasonList.forEachIndexed { i, s ->
            val focused = lit && i == model.at(TitlePart.SEASONS)
            val shown = s.number == model.season
            Box(
                Modifier.offset(x = step * i).size(102.dp, 28.dp).clip(RoundedCornerShape(50))
                    .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom))) else if (shown) Modifier.background(Color.White.copy(alpha = 0.14f)) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                PText(
                    "Season ${s.number}", 13.5.sp, FontWeight.SemiBold,
                    when {
                        focused -> f.text
                        shown -> AppleBlue.Dark
                        else -> Color.White.copy(alpha = 0.7f)
                    },
                    shadow = !focused,
                )
            }
        }
    }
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
    Box(Modifier.fillMaxWidth().offset(x = X + scroll, y = 10.dp)) {
        for (i in (first - 1).coerceAtLeast(0)..minOf(eps.size - 1, first + 5)) key(i) {
            val mark = (eps[i].season ?: 0) to (eps[i].episode ?: 0)
            val watched = mark in model.marks.watched
            val part = model.marks.part[mark] ?: 0
            // spoilers (windows.py): an episode not watched nor begun shows a blurred picture, and with Hide no name or plot
            val spoil = if (watched || part > 0) "show" else model.spoilers
            EpisodeCard(
                if (spoil == "hide") eps[i].copy(title = "", plot = "") else eps[i], focused = lit && i == at, chosen = i == at, Modifier.offset(x = EP_STEP * i),
                watched = watched, part = part, blur = spoil == "blur" || spoil == "hide",
            )
        }
    }
}

@Composable
private fun EpisodeCard(e: Title, focused: Boolean, chosen: Boolean, modifier: Modifier, watched: Boolean = false, part: Int = 0, blur: Boolean = false) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) 1.10f else 1f, growSpec(focused, sway), label = "epGrow")
    val lift = ((grow - 1f) / 0.10f).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    // the chosen episode's words: on their plate while the episodes have the focus, else in line (0.46.0)
    val raised by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "epWords")
    // a blurred still is TMDb's smallest one, stretched (the add-on's w92), softened further where Android can blur
    val still = e.still.ifEmpty { e.landscape }
    val picture = rememberPicture(if (blur) still.replace(Regex("/t/p/[a-z0-9]+/"), "/t/p/w92/") else still, if (blur) 92 else 400)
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
                    translationY = -3.dp.toPx() * lift
                    shape = EP_ROUND
                    clip = false
                }
                .then(if (focused && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), EP_ROUND) else Modifier)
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
        // EPISODE n, the name, the plot and the line: 4 dp in and 11 dp lower on the plate while focused
        Column(
            Modifier.offset(x = 7.dp + 2.dp * raised, y = 134.dp + 11.dp * raised).width(EP_W - 18.dp)
                .graphicsLayer { alpha = if (chosen) 0.72f + 0.28f * raised else 1f },
        ) {
            val number = e.episode?.let { (if ((e.season ?: 1) == 0) "Special $it" else "Episode $it") } ?: ""
            PText(number.uppercase(), 10.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = if (focused) 0.65f else 0.55f), letterSpacing = 0.4.sp, shadow = !focused)
            PText(e.title, 11.5.sp, FontWeight.SemiBold, Color.White.copy(alpha = if (focused) 1f else 0.9f), Modifier.padding(top = 2.dp), shadow = !focused)
            PText(e.plot, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 0.85f else 0.55f), Modifier.padding(top = 3.dp).height(46.dp), maxLines = 3, lineHeight = 15.sp, shadow = !focused)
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
        Box(Modifier.offset(x = X + scroll, y = if (name.isEmpty()) 6.dp else 30.dp)) {
            for (i in (first - 1).coerceAtLeast(0)..minOf(titles.size - 1, first + 11)) {
                // keyed by place in the row, so a card keeps its own grow and tilt as the row scrolls
                key(i) { Card(titles[i], shape, 0, lit && i == at, lit, Modifier.offset(x = size.step * i)) }
            }
        }
    }
}

/** Cast and crew: a round picture (or the initials) with the name and the part under it. */
@Composable
private fun People(people: List<Credit>, at: Int, first: Int, lit: Boolean) {
    val look = LocalLook.current
    val sway = look.focusSway && !look.lite
    val step = 93.dp
    val scroll by animateDpAsState(-(step * first), tween(260, easing = Ease), label = "people")
    Box(Modifier.fillMaxWidth()) {
        PText("Cast & Crew", 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), Modifier.padding(start = X), shadow = true)
        Box(Modifier.offset(x = X + scroll, y = 32.dp)) {
            for (i in (first - 1).coerceAtLeast(0)..minOf(people.size - 1, first + 11)) key(i) {
                val c = people[i]
                val focused = lit && i == at
                val grow by animateFloatAsState(if (focused) 1.12f else 1f, growSpec(focused, sway), label = "face")
                val w = rememberWobble(focused, sway)
                val face = rememberPicture(c.thumb.takeIf { it.isNotEmpty() }, 240)
                Column(Modifier.offset(x = step * i).width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.wobble(w).graphicsLayer { scaleX = grow; scaleY = grow; shadowElevation = if (focused) 16.dp.toPx() else 0f; shape = CircleShape; clip = true }
                            .size(66.dp).background(Color(0xFF3A3F4B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (face != null) {
                            Canvas(Modifier.fillMaxSize()) { drawCover(face, size) }
                        } else {
                            PText(c.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), 20.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.85f))
                        }
                    }
                    PText(c.name, 12.sp, FontWeight.Medium, Color.White.copy(alpha = if (focused) 1f else 0.85f), Modifier.padding(top = 8.dp), align = TextAlign.Center, shadow = true)
                    PText(c.role, 11.sp, FontWeight.Normal, Color.White.copy(alpha = 0.6f), align = TextAlign.Center, shadow = true)
                }
            }
        }
    }
}

/** The facts, three to a line: what each is, and its value. */
@Composable
private fun Facts(facts: List<Pair<String, String>>) {
    Column(Modifier.padding(start = X, end = X)) {
        PText("Information", 15.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.95f), shadow = true)
        facts.chunked(3).forEach { line ->
            Row(Modifier.padding(top = 10.dp)) {
                line.forEach { (what, value) ->
                    Column(Modifier.width(280.dp)) {
                        PText(what, 11.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.6f), shadow = true)
                        PText(value, 12.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), maxLines = 2, shadow = true)
                    }
                }
            }
        }
    }
}

/** Every season in a glass side bar at the right, each with its number of episodes; the one on show ticked. */
@Composable
private fun SeasonMenu(model: TitleModel, t: Title) {
    val p = LocalPalette.current
    val f = glassFocus(LocalLook.current.glassLook)
    val seasons = t.seasonList
    val shown = 9
    val first = (model.seasonMenuAt - shown / 2).coerceIn(0, (seasons.size - shown).coerceAtLeast(0))
    Box(Modifier.fillMaxSize().padding(top = 24.dp, bottom = 24.dp, end = 24.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.width(420.dp).glass(RoundedCornerShape(26.dp), material = MaterialDesign.FROSTED, shadow = true).padding(12.dp),
        ) {
            PText("Seasons", 17.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), align = TextAlign.Center)
            seasons.drop(first).take(shown).forEachIndexed { j, s ->
                val on = first + j == model.seasonMenuAt
                val ink = if (on) f.text else p.text
                Row(
                    Modifier.fillMaxWidth().height(44.dp)
                        .then(if (on) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(12.dp)) else Modifier)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PText(s.name.ifEmpty { "Season ${s.number}" }, 15.sp, if (on) FontWeight.SemiBold else FontWeight.Medium, ink, Modifier.weight(1f).padding(end = 12.dp))
                    // the count in the skin's small capitals (pt_caps), apart from the season's name (his ask)
                    val count = if (s.episodes == 1) "1 EPISODE" else "${s.episodes} EPISODES"
                    if (s.episodes > 0) PText(count, 10.5.sp, FontWeight.SemiBold, if (on) f.text.copy(alpha = 0.55f) else p.textSecondary, letterSpacing = 0.6.sp)
                    if (s.number == model.season) {
                        Box(Modifier.width(8.dp))
                        PIcon(Icons.Rounded.Check, ink, 16.dp)
                    }
                }
            }
        }
    }
}
