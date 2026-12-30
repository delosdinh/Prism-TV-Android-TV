package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.graphics.drawscope.clipRect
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
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.title.BarTab
import com.prismtv.tv.title.SeasonsBar
import kotlinx.coroutines.delay

private val CubicOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val CubicIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
// the pop-up panel's corners (design.part_panel: 64 px), as the side bar's mask in Kodi (popglass.bar_pictures)
private val BarShape = RoundedCornerShape(32.dp)
private val BarRow = RoundedCornerShape(14.dp)
private val INK = Color(0xFF1C1C1E)

// prismtv-seasons.xml (gen_dialogs.seasons_bar, 0.99.118), 1080p px / 2: the panel 592 x 492 dp at 344, 24; both
// lists from 81 dp, 397 dp tall. The seasons' column 188 dp wide at 16 dp, its pills 180 dp wide and 42 dp high (two
// lines) or 56 (three: a season of the show has a name of its own), 49 or 63 dp apart; the episodes' column 362 dp wide
// at 214 dp, rows 354 x 60 dp, 67 dp apart, each with its picture (92.5 x 52 dp, 4 dp corners) at its left. A row lies
// 4 dp in and 2.5 dp down in its place (design.ROW_PAD: room for the focused shadow).
private val SEASON_STEP = 49.dp
private val SEASON_STEP3 = 63.dp
private val EPISODE_STEP = 67.dp
private val LIST_H = 397.dp
private val SEASONS_X = 16.dp
private val SEASONS_W = 188.dp
private val EPISODES_X = 214.dp
private val EPISODES_W = 362.dp
private val PILL_W = 180.dp
private val ROW_IN = 4.dp
private val ROW_DOWN = 2.5.dp
private val PIC = RoundedCornerShape(4.dp)
// (0.99.120) the chapters' list: from the seasons' left to the episodes' right (SB_CW 1104 px), its rows as wide
private val CHAPTERS_W = 560.dp
private val CHAPTER_ROW_W = 552.dp
private val TAB = RoundedCornerShape(50)
/** The pills' row under the title's name (29 Dec 2026): how far down it puts the lists. */
private val PILLS_H = 36.dp

/**
 * The seasons side bar (the add-on's prismtv-seasons.xml): the screen dims, the panel slides in 48 dp from the right
 * (260 ms); the show's name and its count of seasons and episodes, then SEASONS and the focused season's episodes side
 * by side. The row in focus is the focus colour and a little larger; while the episodes have the focus, their season
 * stays bright at 70 % with dark words (0.99.117, his "Focus season should be bolder").
 *
 * [menuGlass]: the panel stands on the long-press menu's own glass, which sees what is under it blurred: over a show's
 * page, the page, words and all (0.99.119, his "With the information page version, possible to follow the context
 * menu blurring of what's behind it?"; 0.99.121, his "are you sure it's doing the same blur or background effects as
 * the context menu?"); over the video (the player's Episodes / Chapters button), the video's copy (his ask of 16 Dec
 * 2026, "including the episode/chapter panels": [VideoGlass]; [follow] then reads its brightness again as the film
 * moves). The Menu colour's tint and the menu's dimming ([rememberMenuGlass]), the screen round it dimmed as under the
 * menu (38 %), its words in the text colours of the menu's row (the bright rows keep theirs). Otherwise (over a video
 * the box gives no copy of) it is the flat panel, as Kodi has it over a film, filled [fill] (Kodi's film fill: 95 %,
 * 98 % over HDR and Dolby Vision video), in the System colour.
 */
@Composable
fun SeasonsBarView(bar: SeasonsBar, menuGlass: Boolean = false, follow: Boolean = false, fill: Float = FILM_FILL) {
    val p = LocalPalette.current
    // the episodes of the season the focus rests on, fetched after a moment (not every season passed)
    LaunchedEffect(bar.open, bar.wanted) {
        val n = bar.wanted ?: return@LaunchedEffect
        if (!bar.open) return@LaunchedEffect
        if (bar.shown != null) delay(SeasonsBar.WAIT)
        bar.load(n)
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(bar.open, enter = fadeIn(tween(260, easing = CubicOut)), exit = fadeOut(tween(180, easing = CubicIn))) {
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = if (menuGlass) MENU_SCREEN_DIM else p.dim)) }
        }
        AnimatedVisibility(
            bar.open,
            enter = slideInHorizontally(tween(260, easing = CubicOut)) { (48 * it / 592f).toInt().coerceAtLeast(1) } + fadeIn(tween(173, easing = CubicOut)),
            exit = slideOutHorizontally(tween(180, easing = CubicIn)) { (48 * it / 592f).toInt().coerceAtLeast(1) } + fadeOut(tween(180, easing = CubicIn)),
            modifier = Modifier.offset(344.dp, 24.dp),
        ) {
            Panel(bar, menuGlass, follow, fill)
        }
    }
}

@Composable
private fun Panel(bar: SeasonsBar, menuGlass: Boolean, follow: Boolean, fill: Float) {
    val show = bar.show ?: return
    val menu = if (menuGlass) rememberMenuGlass(follow) else null
    // on the menu's glass the words take its row's colours (looks.py PTBarInk, PTBarInk2), else the System colour's
    val page = LocalPalette.current
    val p = if (menu != null) page.copy(text = menu.text, textSecondary = menu.text2) else page
    CompositionLocalProvider(LocalPalette provides p) { PanelBody(bar, show, menu, fill) }
}

@Composable
private fun PanelBody(bar: SeasonsBar, show: com.prismtv.core.browse.Title, menu: MenuGlassLook?, fill: Float) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(592.dp, 492.dp)
            .then(
                // flat: Kodi's side bar glass is the page's piece blurred and glazed as the menu's (menus.bar_piece), with
                // no lens (a lens's rim, drawn larger, smeared the page's season pill over the show's line on Android 11:
                // CI, 15 Dec 2026); only the panel's shape and rim over it
                if (menu != null) {
                    Modifier.then(menu.place).glass(
                        BarShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true,
                        tint = menu.tint, veil = menu.veil, pictureFilter = menu.picture, pictureFirst = menu.lift,
                    )
                } else {
                    Modifier
                        .glass(BarShape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                        .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)), BarShape, alpha = fill)
                },
            ),
    ) {
        // the skin's labels, each centred in its height: the show (48, 36, 48 px high), its count (86, 32 high), the
        // two lists' headings (124, 30 high)
        val pills = bar.tabs
        Line(show.title, 24.dp, 30.dp, 544.dp, 15.5.sp, p.text, weight = FontWeight.SemiBold, raw = true)
        Line(bar.sub, 24.dp, 51.dp, 544.dp, 12.sp, p.textSecondary)
        // the pills' own row under the name (up to four of them, one as long as Continue Watching): the lists start
        // lower by it
        if (pills) {
            Row(Modifier.offset(16.dp, 63.dp).height(35.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                for (t in bar.tabList) TabPill(t.label, chosen = bar.tab == t, focused = bar.onTabs && bar.tab == t)
            }
        }
        val down = if (pills) PILLS_H else 0.dp
        val top = 81.dp + down
        val listH = LIST_H - down
        val heading = 69.5.dp + down
        if (bar.tab != BarTab.EPISODES) {
            // (0.99.120) one list the width of both columns: the chapters (the one that plays in focus), who is in it,
            // or what else to carry on with
            val words = when (bar.tab) {
                BarTab.CHAPTERS -> bar.chaptersTitle
                BarTab.CAST -> bar.castTitle
                else -> bar.goingTitle
            }
            Line(words, 30.dp, heading, 540.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
            val place = Modifier.offset(SEASONS_X, top).size(CHAPTERS_W, listH)
            when (bar.tab) {
                BarTab.CHAPTERS -> Column(bar.chapters.size, bar.chapterAt, EPISODE_STEP, listH, place) { i ->
                    ChapterRowView(bar.chapters[i], i + 1, bar.chapterPicture, focused = !bar.onTabs && i == bar.chapterAt)
                }
                BarTab.CAST -> {
                    val people = bar.people.orEmpty()
                    Column(people.size, bar.personAt, EPISODE_STEP, listH, place) { i ->
                        PersonRow(people[i].name, bar.personLine(i), people[i].thumb, focused = !bar.onTabs && i == bar.personAt)
                    }
                }
                else -> {
                    val going = bar.going.orEmpty()
                    Column(going.size, bar.goingAt, EPISODE_STEP, listH, place) { i ->
                        val t = going[i]
                        EpisodeRow(
                            bar.goingPicture(t), false, t.progress.takeIf { it > 0 }, bar.goingTop(t), bar.goingName(t), bar.goingLine(t),
                            focused = !bar.onTabs && i == bar.goingAt, playing = false, watched = false, width = CHAPTERS_W,
                        )
                    }
                }
            }
            val note = if (bar.tab == BarTab.CAST) bar.castNote else if (bar.tab == BarTab.CONTINUE) bar.goingNote else ""
            if (note.isNotEmpty()) {
                Box(Modifier.offset(SEASONS_X, top).size(CHAPTERS_W, EPISODE_STEP), contentAlignment = Alignment.Center) {
                    PText(note, 13.5.sp, FontWeight.Medium, p.textSecondary, align = TextAlign.Center)
                }
            }
            return@Box
        }
        Line("SEASONS", 30.dp, heading, 180.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
        Line(bar.episodesTitle, 228.dp, heading, 354.dp, 10.5.sp, p.textSecondary, weight = FontWeight.SemiBold, spacing = 0.6.sp)
        // the seasons
        val three = bar.names
        val seasonStep = if (three) SEASON_STEP3 else SEASON_STEP
        Column(bar.seasons.size, bar.seasonAt, seasonStep, listH, Modifier.offset(SEASONS_X, top).size(SEASONS_W, listH)) { i ->
            val s = bar.seasons[i]
            val chosen = i == bar.seasonAt
            SeasonRow(bar.seasonName(s), bar.seasonOwn(s), bar.seasonCount(s), three, seasonStep, focused = chosen && !bar.onEpisodes && !bar.onTabs, marked = chosen && (bar.onEpisodes || bar.onTabs))
        }
        // the episodes of the season shown
        if (bar.episodes.isNotEmpty()) {
            Column(bar.episodes.size, bar.episodeAt, EPISODE_STEP, listH, Modifier.offset(EPISODES_X, top).size(EPISODES_W, listH)) { i ->
                val e = bar.episodes[i]
                EpisodeRow(
                    bar.picture(e), bar.blurred(e), bar.progress(e), bar.episodeTop(e), bar.episodeName(e), bar.episodeLine(e),
                    focused = bar.onEpisodes && !bar.onTabs && i == bar.episodeAt, playing = bar.isPlaying(e), watched = bar.isWatched(e),
                )
            }
        } else if (bar.note.isNotEmpty()) {
            Box(Modifier.offset(EPISODES_X, top).size(EPISODES_W, EPISODE_STEP), contentAlignment = Alignment.Center) {
                PText(bar.note, 13.5.sp, FontWeight.Medium, p.textSecondary, align = TextAlign.Center)
            }
        }
    }
}

/** A column of rows [step] apart, scrolled (200 ms, cubic out) so the row at [at] stays in view with one after it. */
@Composable
private fun Column(n: Int, at: Int, step: Dp, height: Dp, modifier: Modifier, row: @Composable (Int) -> Unit) {
    val shown = (height / step).toInt()
    val first = (at - shown + 2).coerceAtLeast(0).coerceAtMost((n - shown).coerceAtLeast(0))
    val scroll by animateDpAsState(-(step * first), tween(200, easing = CubicOut), label = "barScroll")
    // cut off above and below only (rows scroll out there): the focused row grows past the list's sides, as on Kodi
    // (16 Dec 2026: the chapters' focused row lost its round ends at the list's edges)
    Box(
        modifier.drawWithContent {
            clipRect(left = -size.width, top = 0f, right = size.width * 2, bottom = size.height) { this@drawWithContent.drawContent() }
        },
    ) {
        for (i in (first - 1).coerceAtLeast(0)..minOf(n - 1, first + shown)) key(i) {
            Box(Modifier.offset { IntOffset(0, (step * i + scroll).roundToPx()) }) { row(i) }
        }
    }
}

/**
 * A line of words centred on [middle] (dp from its row's place, as the skin's label of that height centres its words),
 * [x] in, [width] wide; scrolling sideways while [scroll] (the skin's labels of the focused row scroll).
 */
@Composable
private fun Line(
    text: String, x: Dp, middle: Dp, width: Dp, size: TextUnit, colour: Color, scroll: Boolean = false,
    weight: FontWeight = FontWeight.Medium, spacing: TextUnit = TextUnit.Unspecified, raw: Boolean = false,
) {
    if (text.isEmpty()) return
    val tall = 24.dp
    Box(Modifier.offset(x, middle - tall / 2).size(width, tall), contentAlignment = Alignment.CenterStart) {
        PText(
            text, size, weight, colour, if (scroll) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier, maxLines = 1,
            letterSpacing = spacing, raw = raw,
        )
    }
}

/** Kodi's pop-ups over a film (filmfill.py): 95 % filled, 98 % over HDR and Dolby Vision video. */
const val FILM_FILL = 0.95f
const val FILM_FILL_HDR = 0.98f

/**
 * A season's pill (0.99.118, his "Season 4 / If it has a different name "Book 4: Balance" / 12 episodes / In a
 * condensed pill"): its words one under another. In three-line pills a season without a name of its own centres its
 * two; a name longer than the pill scrolls while it has the focus.
 */
@Composable
private fun SeasonRow(name: String, own: String, count: String, three: Boolean, step: Dp, focused: Boolean, marked: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barSeason")
    val bright = focused || marked
    val second = if (focused) Color(0xFF6E6E73) else if (marked) Color(0xFF48484A) else p.textSecondary
    Box(Modifier.size(SEASONS_W, step).graphicsLayer { scaleX = grow; scaleY = grow }) {
        if (bright) {
            Box(
                Modifier.offset(ROW_IN, ROW_DOWN).size(PILL_W, step - 7.dp)
                    .background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), BarRow, alpha = if (focused) 1f else 0.7f),
            )
        }
        val ink = if (bright) INK else p.text
        when {
            three && own.isNotEmpty() -> {
                Line(name, 14.dp, 16.5.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(own, 14.dp, 32.5.dp, 152.dp, 12.sp, second, scroll = focused, raw = true)
                Line(count, 14.dp, 46.5.dp, 152.dp, 12.sp, second)
            }
            three -> {
                Line(name, 14.dp, 23.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(count, 14.dp, 40.dp, 152.dp, 12.sp, second)
            }
            else -> {
                Line(name, 14.dp, 16.5.dp, 152.dp, 14.5.sp, ink, weight = FontWeight.Normal)
                Line(count, 14.dp, 33.5.dp, 152.dp, 12.sp, second)
            }
        }
    }
}

/** "Episode 3": an episode with no name of its own, or one kept back (Spoilers), in Prism TV's own words. */
private val UNNAMED = Regex("""(Episode|Special) \d+""")

/**
 * An episode's row (0.99.118): its picture at the left (blurred by the Spoilers setting, as on the show page; a
 * part-watched one with the cards' bar at its foot), and beside it "Episode 3 · 30 Sep 1984" over the title, under that
 * Playing now (green) or Up next and how long it is or what is left of it; ticked once watched. The title scrolls
 * while the row has the focus.
 */
@Composable
private fun EpisodeRow(
    url: String, blur: Boolean, progress: Int?, top: String, name: String, line: String,
    focused: Boolean, playing: Boolean, watched: Boolean, width: Dp = EPISODES_W,
) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barEpisode")
    val green = if (focused || p.appearance == com.prismtv.core.looks.Appearance.LIGHT) Color(0xFF248A3D) else Color(0xFF30D158)
    val second = if (focused) Color(0xFF6E6E73) else p.textSecondary
    val picture = rememberPicture(url, if (blur) 92 else 300)
    val words = width - 152.5.dp
    Box(Modifier.size(width, EPISODE_STEP).graphicsLayer { scaleX = grow; scaleY = grow }) {
        Box(
            Modifier.offset(ROW_IN, ROW_DOWN).size(width - 8.dp, 60.dp).background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                BarRow,
            ),
        )
        // the picture (a grey place for it while it comes), 8 dp in from the row's edge
        Box(Modifier.offset(8.dp, 6.5.dp).size(92.5.dp, 52.dp).clip(PIC).background(Color(0x1F808080))) {
            if (picture != null) Canvas(if (blur) Modifier.fillMaxSize().blur(6.dp) else Modifier.fillMaxSize()) { drawCover(picture, size) }
        }
        if (progress != null) {
            Canvas(Modifier.offset(12.dp, 52.5.dp).size(84.5.dp, 2.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = 0x55 / 255f), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * progress / 100f, size.height), cornerRadius = r)
            }
        }
        Line(top, 110.5.dp, 17.5.dp, words, 12.sp, second)
        Line(name, 110.5.dp, 32.5.dp, words, 14.5.sp, if (focused) INK else p.text, scroll = focused, weight = FontWeight.Normal, raw = !UNNAMED.matches(name))
        Line(line, 110.5.dp, 47.5.dp, words, 12.sp, if (playing) green else second)
        if (watched) PIcon(Icons.Rounded.Check, if (focused) INK else p.textSecondary, 18.dp, Modifier.offset(326.dp, 23.5.dp).height(18.dp))
    }
}

/**
 * (0.99.120; under the name since 29 Dec 2026, when Cast and Continue Watching joined Episodes and Chapters) A pill of
 * the side bar (the Settings pages' pills, 70 px high, pt_small; as wide as its words, 184 px at least): the one shown
 * rests on glass, the focused one is the bright pill with dark words.
 */
@Composable
private fun TabPill(words: String, chosen: Boolean, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.05f else 1f, tween(180, easing = CubicOut), label = "barTab")
    Box(
        Modifier.height(27.dp).graphicsLayer { scaleX = grow; scaleY = grow }
            .then(
                when {
                    focused -> Modifier.clip(TAB).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)))
                    chosen -> Modifier.glass(TAB, role = GlassRole.CONTROL, material = MaterialDesign.FROSTED)
                    else -> Modifier
                },
            )
            .widthIn(min = 92.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        PText(words, 13.5.sp, FontWeight.Medium, if (focused) INK else p.text.copy(alpha = 0.85f), align = TextAlign.Center, maxLines = 1)
    }
}

/**
 * Who is in it (his ask of 29 Dec 2026): an episode row's shape the width of both columns, the person's picture in a
 * circle (a plain figure when TMDb has none), their name (scrolling while in focus) over who they play.
 */
@Composable
private fun PersonRow(name: String, line: String, url: String, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barPerson")
    val second = if (focused) Color(0xFF6E6E73) else p.textSecondary
    val picture = rememberPicture(url.ifEmpty { null }, 185)
    Box(Modifier.size(CHAPTERS_W, EPISODE_STEP).graphicsLayer { scaleX = grow; scaleY = grow }) {
        Box(
            Modifier.offset(ROW_IN, ROW_DOWN).size(CHAPTER_ROW_W, 60.dp).background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                BarRow,
            ),
        )
        Box(Modifier.offset(14.dp, 8.5.dp).size(48.dp).clip(TAB).background(Color(0x33808080)), contentAlignment = Alignment.Center) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
            else PIcon(Icons.Rounded.Person, second, 26.dp, Modifier.size(26.dp))
        }
        val alone = line.isEmpty()
        Line(name, 76.dp, if (alone) 32.5.dp else 24.5.dp, 466.dp, 14.5.sp, if (focused) INK else p.text, scroll = focused, weight = FontWeight.Normal, raw = true)
        Line(line, 76.dp, 42.5.dp, 466.dp, 12.sp, second)
    }
}

/**
 * (0.99.120) A chapter's row, an episode row's shape the width of both columns: the title's picture dimmed with the
 * chapter's number over it (Kodi takes no frame from a link, prismtv/chapters.py), the bar of how far into it the
 * video is on the one that plays; "Chapter 3 · 24:10" over its name (scrolling while in focus), under that how long it
 * is or "Playing now · 6 min left" in green.
 */
@Composable
private fun ChapterRowView(row: com.prismtv.core.play.ChapterRow, number: Int, url: String, focused: Boolean) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (focused) 1.035f else 1f, tween(180, easing = CubicOut), label = "barChapter")
    val green = if (focused || p.appearance == com.prismtv.core.looks.Appearance.LIGHT) Color(0xFF248A3D) else Color(0xFF30D158)
    val second = if (focused) Color(0xFF6E6E73) else p.textSecondary
    val picture = rememberPicture(url.ifEmpty { null }, 300)
    Box(Modifier.size(CHAPTERS_W, EPISODE_STEP).graphicsLayer { scaleX = grow; scaleY = grow }) {
        Box(
            Modifier.offset(ROW_IN, ROW_DOWN).size(CHAPTER_ROW_W, 60.dp).background(
                if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle)),
                BarRow,
            ),
        )
        Box(Modifier.offset(8.dp, 6.5.dp).size(92.5.dp, 52.dp).clip(PIC).background(Color(0x1F808080))) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
            Box(Modifier.fillMaxSize().background(Color(0x73000000)))
        }
        Box(Modifier.offset(8.dp, 4.5.dp).size(92.5.dp, 52.dp), contentAlignment = Alignment.Center) {
            PText("$number", 23.sp, FontWeight.Bold, Color(0xFFFEFEFE), shadow = true)
        }
        row.progress?.let { done ->
            Canvas(Modifier.offset(12.dp, 52.5.dp).size(84.5.dp, 2.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = 0x55 / 255f), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * done / 100f, size.height), cornerRadius = r)
            }
        }
        Line(row.label2, 110.5.dp, 17.5.dp, 431.5.dp, 12.sp, second)
        Line(row.label, 110.5.dp, 32.5.dp, 431.5.dp, 14.5.sp, if (focused) INK else p.text, scroll = focused, weight = FontWeight.Normal)
        Line(row.info, 110.5.dp, 47.5.dp, 431.5.dp, 12.sp, if (row.playing) green else second)
    }
}
