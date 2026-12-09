package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

// The skin's Settings page at 1080p, halved (gen_dialogs.category, gen_kodi_windows): the title centred at the
// top, the tabs under it (106 px down, 70 high), the large tile 400 px at (260, 236), the rows 900 px wide from
// x 922, the first 200 px down.
private val TITLE_TOP = 16.dp
private val TABS_TOP = 53.dp
private val TABS_H = 35.dp
private val TAB_W = 120.dp
private val TILE_X = 130.dp
private val TILE_Y = 118.dp
private val TILE = 200.dp
private val ROWS_X = 461.dp
private val ROWS_W = 450.dp
private val ROWS_TOP = 100.dp
private val ROWS_BOTTOM = 515.dp
private val HEADER_H = 28.dp

/** One line of a list on the right: a heading, or a row. */
private sealed interface Line {
    data class Head(val title: String) : Line
    data class Item(val look: RowLook, val index: Int) : Line
}

/**
 * Settings (tvOS 27's layout, as the Kodi skin has it) over its background: Plain, or Home's picture blurred at
 * the level Settings › Appearance › Settings background sets.
 */
@Composable
fun SettingsScreen(model: SettingsModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        when (val page = model.page) {
            is Page.Steps -> StepsPage(page.kind, model.stepAt, home)
            else -> ListPage(model, page)
        }
    }
}

@Composable
private fun ListPage(model: SettingsModel, page: Page) {
    val p = LocalPalette.current
    val title: String
    val lines: List<Line>
    val focus: Int
    val glyph: Glyph?
    val help: String?
    when (page) {
        Page.Main -> {
            title = "Settings"
            val entries = model.entries()
            val at = if (model.onTabs) -1 else model.rowFocus()
            lines = buildList {
                entries.forEachIndexed { i, e ->
                    if (e.headed && e.group.label.isNotBlank()) add(Line.Head(e.group.label))
                    add(Line.Item(RowLook(e.row.key ?: "row$i", e.row.label, model.valueOf(e.row), model.toggleOf(e.row), model.opensPage(e.row), glyph = model.glyphOf(e)), i))
                }
            }
            focus = at
            val shown = entries.getOrNull(if (at >= 0) at else 0)
            glyph = shown?.let { model.glyphOf(it) }
            help = if (at >= 0) shown?.row?.help else null
        }
        is Page.Choices -> {
            title = page.title
            val now = model.storeValue(page.id)
            lines = page.choices.mapIndexed { i, c -> Line.Item(RowLook(c.value, c.name, checked = c.value == now), i) }
            focus = model.listAt
            glyph = model.focusedEntry()?.let { model.glyphOf(it) }
            help = null
        }
        is Page.Switches -> {
            val list = model.switchesOf(page)
            title = model.switchTitle(page)
            lines = list.mapIndexed { i, s -> Line.Item(RowLook(s.id, s.label, toggle = model.storeValue(s.id) == "true"), i) }
            focus = model.listAt
            glyph = model.focusedEntry()?.let { model.glyphOf(it) }
            help = model.focusedEntry()?.row?.help
        }
        is Page.Sub -> {
            val items = model.itemsOf(page)
            title = model.subTitle(page)
            lines = items.mapIndexed { i, item ->
                Line.Item(
                    when (item) {
                        is SubMenuItem.Pick -> RowLook(item.id, item.label, value = item.choices.firstOrNull { it.value == model.storeValue(item.id) }?.name)
                        is SubMenuItem.Switch -> RowLook(item.id, item.label, toggle = model.storeValue(item.id) == "true")
                        is SubMenuItem.Action -> RowLook(item.action, item.label, chevron = item.label.endsWith("…"))
                    },
                    i,
                )
            }
            focus = model.listAt
            glyph = model.focusedEntry()?.let { model.glyphOf(it) }
            help = model.focusedEntry()?.row?.help
        }
        is Page.Steps -> return
    }

    Box(Modifier.fillMaxSize()) {
        PText(title, 23.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = TITLE_TOP), align = TextAlign.Center)
        if (page == Page.Main) Tabs(model)
        if (glyph != null) {
            GlyphTile(glyph, Modifier.offset(TILE_X, TILE_Y).size(TILE), corner = 44.dp, iconSize = 112.dp)
        }
        if (help != null) {
            PText(
                help, 13.sp, FontWeight.Normal, p.textSecondary,
                Modifier.offset(x = TILE_X - 60.dp, y = TILE_Y + TILE + 22.dp).width(TILE + 120.dp),
                maxLines = 7, align = TextAlign.Center, lineHeight = 18.sp,
            )
        }
        RowList(lines, focus)
    }
}

/**
 * The section's tabs under the title, as the skin draws them (SettingsCategory.xml, DS_seg_240x70): no bar behind
 * them, each 240 x 70 px with its words at 85 %; the focused one a white pill 230 x 55 px with a soft shadow, the
 * words 5 px above the middle. The tab the rows belong to keeps a faint pill while the rows have focus.
 */
@Composable
private fun Tabs(model: SettingsModel) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(top = TABS_TOP), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.height(TABS_H)) {
            model.tabs.forEachIndexed { i, tab ->
                val focused = model.onTabs && i == model.tab
                val chosen = !model.onTabs && i == model.tab
                val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "settingsTab")
                val shape = RoundedCornerShape(50)
                Box(Modifier.width(TAB_W).height(TABS_H)) {
                    val pill = Modifier.padding(start = 2.5.dp, end = 2.5.dp, top = 2.5.dp, bottom = 5.dp).fillMaxSize()
                    if (chosen) Box(pill.background(p.selected, shape))
                    if (lit > 0.01f) {
                        Box(
                            pill.alpha(lit)
                                .shadow(4.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                                .background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), shape),
                        )
                    }
                    Box(pill, contentAlignment = Alignment.Center) {
                        PText(
                            tab.name, 13.5.sp, FontWeight.Medium,
                            when {
                                focused -> p.focusText
                                chosen -> p.selectedText
                                else -> p.text.copy(alpha = 0.85f)
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** The rows on the right, scrolled so the focused one stays in view. */
@Composable
private fun RowList(lines: List<Line>, focus: Int) {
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
    val room = ROWS_BOTTOM - ROWS_TOP
    val wanted = scrollFor(focusY, row, y, room)
    val scroll by animateFloatAsState(with(density) { wanted.toPx() }, spring(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = 0.5f), label = "settingsScroll")
    Box(
        Modifier
            .offset(x = ROWS_X - 20.dp, y = ROWS_TOP - 14.dp)
            .size(ROWS_W + 40.dp, room + 28.dp)
            .clipToBounds(),
    ) {
        // unbounded: a Column gives each row only the height left in its parent, so the rows past the first
        // screenful were measured 0 high and stayed empty when scrolled into view (only the big tile showed)
        Column(
            Modifier
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .graphicsLayer { translationY = -scroll },
        ) {
            lines.forEachIndexed { i, line ->
                when (line) {
                    is Line.Head -> SectionHeader(line.title)
                    is Line.Item -> SettingsRowView(
                        line.look, focused = line.index == focus,
                        modifier = Modifier.padding(bottom = ROW_GAP_DP.dp).width(ROWS_W),
                    )
                }
                if (tops[i] > wanted + room + 80.dp) return@Column
            }
        }
    }
}

/** Keeps a focused row (at [top], [row] high) a row's height away from the window's ends, as tvOS does. */
private fun scrollFor(top: Dp, row: Dp, total: Dp, room: Dp): Dp {
    if (total <= room) return 0.dp
    val lead = row
    val max = total - room
    val want = (top - room / 2f + row / 2f).coerceIn(0.dp, max)
    // keep at least a row of room above and below the focus
    return want.coerceIn((top + row + lead - room).coerceAtLeast(0.dp), (top - lead).coerceAtLeast(0.dp)).coerceIn(0.dp, max)
}
