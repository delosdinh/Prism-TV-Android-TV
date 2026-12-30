package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Glyph
import com.prismtv.core.settings.SubMenuItem
import com.prismtv.core.settings.key
import com.prismtv.design.components.GlyphTile
import com.prismtv.design.components.PText
import com.prismtv.design.components.ROW_GAP_DP
import com.prismtv.design.components.ROW_HEIGHT_DP
import com.prismtv.design.components.RowLook
import com.prismtv.design.components.SectionHeader
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.SettingsRowView
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.settings.Page
import com.prismtv.tv.settings.SettingsModel
import com.prismtv.tv.settings.StepsKind
import kotlinx.coroutines.delay

// The launcher's Settings frame (its SettingsScreen.kt, main of 9 Dec 2026; Trung's answer of 9 Dec 2026, item 14 A):
// the title centred 30 dp down, the focused row's tile 228 dp at (126, 156), what that row does under it at
// (80, 404), 320 wide, and the rows in a list 456 x 404 dp at (458, 96), 12 dp in from its sides.
private val TITLE_TOP = 30.dp
private val ART_X = 126.dp
private val ART_Y = 156.dp
private val ART = 228.dp
private val HELP_X = 80.dp
private val HELP_Y = 404.dp
private val HELP_W = 320.dp
private val LIST_X = 458.dp
private val LIST_Y = 96.dp
private val LIST_W = 456.dp
private val LIST_H = 404.dp
private val LIST_PAD = 12.dp
private val LIST_LEAD = 6.dp
private val HEADER_H = 28.dp

/** A focused row sits this far below the list's top once the list scrolls (the launcher's rule). */
private val FOCUS_FROM_TOP = 150.dp

/** One line of a list on the right: a heading, or a row. */
private sealed interface Line {
    data class Head(val title: String) : Line
    data class Item(val look: RowLook, val index: Int) : Line
}

/** What one page shows; [key] names the page, [depth] says which way a change between two pages slides. */
private sealed interface View {
    val key: String
    val depth: Int
}

private data class ListView(
    override val key: String,
    override val depth: Int,
    val title: String,
    val lines: List<Line>,
    val focus: Int,
    val glyph: Glyph?,
    val help: String?,
) : View

private data class StepsView(override val key: String, override val depth: Int, val kind: StepsKind, val step: Int) : View

/**
 * Settings over its background (Plain, or Home's picture blurred at the level Settings › Appearance › Settings
 * background sets). A page change slides as the launcher's does: the new page fades in over 260 ms and moves a tenth
 * of the width over 320 ms; the old one fades out over 180 ms and moves over 260 ms, in the direction of travel.
 */
@Composable
fun SettingsScreen(model: SettingsModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    // every page reads the store, which is not Compose state: watching its values here builds the page again whenever
    // one changes, so OK on a switch shows its new state at once (seen on his boxes 21 Dec 2026, once Home's backdrop
    // stopped recomposing everything every frame)
    val stored by model.stored.collectAsState()
    val view = stored.let { viewOf(model) }
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        AnimatedContent(
            targetState = view,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = targetState.depth >= initialState.depth
                (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { w -> if (forward) w / 10 else -w / 10 })
                    .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { w -> if (forward) -w / 10 else w / 10 })
            },
            contentKey = { it.key },
            label = "settingsPage",
        ) { v ->
            when (v) {
                is StepsView -> StepsPage(v.kind, v.step, home)
                is ListView -> ListPage(v, live = v.key == view.key)
            }
        }
    }
}

private fun viewOf(model: SettingsModel): View {
    val depth = model.stack.size
    return when (val page = model.page) {
        Page.Main -> if (model.onSections) {
            val tab = model.tabs[model.tab]
            ListView(
                key = "sections", depth = 0, title = "Settings",
                lines = model.tabs.mapIndexed { i, t ->
                    Line.Item(RowLook("section:${t.name}", t.name, chevron = true, glyph = AndroidCatalogue.sectionGlyph(t)), i)
                } + Line.Item(RowLook(SettingsModel.RESET, "Reset to Defaults", glyph = AndroidCatalogue.RESET_GLYPH), model.tabs.size),
                focus = if (model.onReset) model.tabs.size else model.tab,
                glyph = if (model.onReset) AndroidCatalogue.RESET_GLYPH else AndroidCatalogue.sectionGlyph(tab),
                help = if (model.onReset) AndroidCatalogue.RESET_HELP else AndroidCatalogue.sectionHelp(tab),
            )
        } else {
            val entries = model.entries()
            val at = model.rowFocus()
            val shown = entries.getOrNull(at)
            ListView(
                key = "section:${model.tab}", depth = 1, title = model.tabs[model.tab].name,
                lines = buildList {
                    entries.forEachIndexed { i, e ->
                        if (e.headed && e.group.label.isNotBlank()) add(Line.Head(e.group.label))
                        add(Line.Item(RowLook(e.row.key ?: "row$i", e.row.label, model.valueOf(e.row), model.toggleOf(e.row), model.opensPage(e.row), glyph = model.glyphOf(e), slider = model.sliderOf(e.row)), i))
                    }
                },
                focus = at, glyph = shown?.let { model.glyphOf(it) }, help = shown?.row?.help,
            )
        }
        is Page.Choices -> {
            val now = model.storeValue(page.id)
            ListView(
                key = "choices:${page.id}:$depth", depth = depth, title = page.title,
                lines = page.choices.mapIndexed { i, c -> Line.Item(RowLook(c.value, c.name, checked = c.value == now), i) },
                focus = model.listAt, glyph = model.focusedEntry()?.let { model.glyphOf(it) }, help = null,
            )
        }
        is Page.Switches -> ListView(
            key = "switches:${page.menu}:$depth", depth = depth, title = model.switchTitle(page),
            lines = model.switchesOf(page).mapIndexed { i, s -> Line.Item(RowLook(s.id, s.label, toggle = model.storeValue(s.id) == "true"), i) },
            focus = model.listAt, glyph = model.focusedEntry()?.let { model.glyphOf(it) }, help = model.focusedEntry()?.row?.help,
        )
        is Page.Sub -> ListView(
            key = "sub:${page.menu}:$depth", depth = depth, title = model.subTitle(page),
            lines = model.itemsOf(page).mapIndexed { i, item ->
                Line.Item(
                    when (item) {
                        is SubMenuItem.Pick -> RowLook(item.id, item.label, value = item.choices.firstOrNull { it.value == model.storeValue(item.id) }?.name)
                        is SubMenuItem.Switch -> RowLook(item.id, item.label, toggle = model.storeValue(item.id) == "true")
                        is SubMenuItem.Action -> RowLook(item.action, item.label, chevron = item.label.endsWith("…"))
                    },
                    i,
                )
            },
            focus = model.listAt, glyph = model.focusedEntry()?.let { model.glyphOf(it) }, help = model.focusedEntry()?.row?.help,
        )
        is Page.Steps -> StepsView("steps:${page.kind}", depth, page.kind, model.stepAt)
    }
}

/** A page of rows: the title, the focused row's tile and what it does on the left, the rows on the right. */
@Composable
private fun ListPage(v: ListView, live: Boolean) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        PText(v.title, 26.sp, FontWeight.SemiBold, p.text, Modifier.fillMaxWidth().padding(top = TITLE_TOP), align = TextAlign.Center)
        if (v.glyph != null) TileArt(v.glyph, Modifier.offset(ART_X, ART_Y).size(ART))
        // what the focused row does, under its tile (as on tvOS)
        Crossfade(v.help, Modifier.offset(HELP_X, HELP_Y).width(HELP_W), animationSpec = tween(220), label = "settingsHelp") { text ->
            if (text != null) HelpText(text)
        }
        RowList(v.lines, v.focus, lit = live)
    }
}

/**
 * What the focused row does, six lines high (German and French run about a third longer than English). Longer words
 * scroll up slowly by themselves after a moment, rest at their end and start again, so all of them can be read (his
 * photo, 23 Dec 2026: Profile 7 as 8.1's words stopped at "as Kodi d…" with no way to read on).
 */
@Composable
private fun HelpText(text: String) {
    ScrollingWords(text, 13.sp, 18.sp, lines = 6, LocalPalette.current.textSecondary, Modifier.fillMaxWidth())
}

/**
 * Words in a box [lines] high: when they run longer they scroll up by themselves, as the Kodi skin's descriptions do
 * (0.99.144; his test of 30 Dec 2026: "Any setting description texts that's cutting off make it scrollable"): a rest
 * of [WORDS_REST_MS], then up at a line every [WORDS_LINE_MS], back to the top [WORDS_END_MS] after the end, and again.
 * Words that fit stay still. Used by Settings' descriptions and the slider pages' lines.
 */
@Composable
internal fun ScrollingWords(
    text: String, size: TextUnit, lineHeight: TextUnit, lines: Int, color: Color, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Center,
) {
    val k = LocalLook.current.textSize.scale
    val density = LocalDensity.current
    val line = with(density) { (lineHeight * k).toDp() }
    val linePx = with(density) { line.toPx() }.coerceAtLeast(1f)
    val scroll = rememberScrollState()
    LaunchedEffect(text) {
        scroll.scrollTo(0)
        while (true) {
            delay(WORDS_REST_MS)
            val far = scroll.maxValue
            if (far <= 0) break
            scroll.animateScrollTo(far, tween((far / linePx * WORDS_LINE_MS).toInt(), easing = LinearEasing))
            delay(WORDS_END_MS)
            scroll.animateScrollTo(0, tween(450))
        }
    }
    // as tall as the words, at most [lines] (a short line takes no more room than before)
    Box(modifier.heightIn(max = line * lines + 2.dp).verticalScroll(scroll, enabled = false)) {
        PText(text, size, FontWeight.Normal, color, Modifier.fillMaxWidth(), maxLines = Int.MAX_VALUE, align = align, lineHeight = lineHeight)
    }
}

/**
 * How long the words rest before they scroll, how long each line takes going up, and the rest at the end before they
 * go back to the top: the Kodi skin's (0.99.144: textbox autoscroll delay 6000, time 2500, repeat 8000). They were
 * 2.5 s, 1.4 s and 3 s here before.
 */
private const val WORDS_REST_MS = 6_000L
private const val WORDS_LINE_MS = 2_500f
private const val WORDS_END_MS = 8_000L

/**
 * The page's large tile, cross-fading when the focused row's tile changes (as on tvOS; the launcher's PageArt). Each
 * layer fades as it draws rather than in a buffer of its own, so the glow outside the tile is never cut off.
 */
@Composable
private fun TileArt(glyph: Glyph, modifier: Modifier) {
    var current by remember { mutableStateOf(glyph) }
    var previous by remember { mutableStateOf<Glyph?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(glyph) {
        if (glyph == current) return@LaunchedEffect
        previous = current
        current = glyph
        fade.snapTo(0f)
        fade.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
        previous = null
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        previous?.let { old ->
            GlyphTile(
                old,
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = 1f - fade.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
                corner = 54.dp, iconSize = 116.dp,
            )
        }
        GlyphTile(
            current,
            Modifier.fillMaxSize().graphicsLayer {
                alpha = fade.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
            corner = 54.dp, iconSize = 116.dp,
        )
    }
}

/** The rows on the right, scrolled so the focused one stays in view; [lit] false draws no focus (a page leaving). */
@Composable
private fun RowList(lines: List<Line>, focus: Int, lit: Boolean) {
    val density = LocalDensity.current
    val row = (ROW_HEIGHT_DP + ROW_GAP_DP).dp
    var y = 0.dp
    var focusY = 0.dp
    val tops = lines.map { line ->
        val top = y
        y += when (line) {
            is Line.Head -> HEADER_H
            is Line.Item -> row
        }
        if (line is Line.Item && line.index == focus) focusY = top
        top
    }
    val wanted = scrollFor(focusY, y)
    val scroll by animateFloatAsState(with(density) { wanted.toPx() }, spring(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = 0.5f), label = "settingsScroll")
    // the clip reaches 20 dp past the rows' sides and 14 dp past the list's ends, so a focused row's growth and shadow
    // are not cut off; rows start where the launcher's do
    Box(
        Modifier
            .offset(x = LIST_X + LIST_PAD - 20.dp, y = LIST_Y - 14.dp)
            .size(LIST_W - LIST_PAD * 2 + 40.dp, LIST_H + 28.dp)
            .clipToBounds(),
    ) {
        // unbounded: a Column gives each row only the height left in its parent, so the rows past the first
        // screenful were measured 0 high and stayed empty when scrolled into view (only the big tile showed)
        Column(
            Modifier
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .padding(start = 20.dp, end = 20.dp, top = 14.dp + LIST_LEAD)
                .graphicsLayer { translationY = -scroll },
        ) {
            lines.forEachIndexed { i, line ->
                when (line) {
                    is Line.Head -> SectionHeader(line.title)
                    is Line.Item -> SettingsRowView(
                        line.look, focused = lit && line.index == focus,
                        modifier = Modifier.padding(bottom = ROW_GAP_DP.dp).width(LIST_W - LIST_PAD * 2),
                    )
                }
                if (tops[i] > wanted + LIST_H + 80.dp) return@Column
            }
        }
    }
}

/** The launcher's scroll: the focused row (at [top]) 150 dp below the list's top, within the list's [total] height. */
private fun scrollFor(top: Dp, total: Dp): Dp =
    (top - FOCUS_FROM_TOP).coerceIn(0.dp, (total - LIST_H + 12.dp).coerceAtLeast(0.dp))
