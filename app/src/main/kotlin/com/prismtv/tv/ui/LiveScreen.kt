package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ViewTimeline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.live.Channel
import com.prismtv.core.live.LiveGrid
import com.prismtv.core.live.Programme
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.live.LiveModel
import com.prismtv.tv.live.LivePreview
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

// The skin's prismtv-guide.xml (the add-on's Live TV page), 1080p px halved into dp.
private val FOLD_CATS = (-230).dp
private val FOLD_PAGE = (-210).dp
private val RAIL_X = 14.dp
private val RAIL_W = 42.dp
private val RAIL_BTN = 36.dp
private val RAIL_STEP = 42.dp
private val RAIL_MIDDLE = 291.dp
private val CATS_X = 64.dp
private val CATS_Y = 24.dp
private val CAT_ROW = 29.dp
private val LIST_X = 280.dp
private val LIST_Y = 215.dp
private val ROW = 38.dp
private val GRID_X = 535.dp
private val SCHED_ROW = 41.dp
private val LIVE_RED = Color(0xFFFF453A)
private val NOW_BLUE = Color(0xFF3088FF)
private val FOCUS_BLUE = Color(0xFF4A9EFF)
private val CELL_INK = Color(0xFF1C1C1E)
private const val FOLD_MS = 320

/** The skin's px as dp. */
private fun px(v: Int): Dp = (v / 2f).dp

/** The Live TV page: the rail, the categories, the focused channel, and the channel list under the time ruler. */
@Composable
fun LiveScreen(model: LiveModel, home: Backdrop?, preview: LivePreview? = null) {
    val look = LocalLook.current
    val p = LocalPalette.current
    // the "now" line moves on, and the half hour rolls over, while the page is shown
    LaunchedEffect(model) {
        while (true) {
            delay(15_000)
            model.tick()
        }
    }
    val fold by animateFloatAsState(if (model.wide) 1f else 0f, tween(FOLD_MS, easing = FastOutSlowInEasing), label = "liveFold")
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        // the categories fold away to the left while a channel of the grid has the focus
        Categories(model, Modifier.offset { IntOffset((FOLD_CATS * fold).roundToPx(), 0) }.alpha(1f - fold))
        // the page moves over into their place
        Box(Modifier.offset { IntOffset((FOLD_PAGE * fold).roundToPx(), 0) }) {
            if (model.listShown) {
                Preview(model, fold, preview)
                ListHead(model)
                if (model.mode == LiveModel.Mode.LIVE) Channels(model) else SeriesList(model)
            }
        }
        Rail(model)
        val words = if (model.loading) "Finding your channels…" else model.empty
        if (words.isNotEmpty()) PText(
            words, 16.sp, FontWeight.Medium, p.text, Modifier.offset(300.dp, 230.dp).width(560.dp), maxLines = 9, align = TextAlign.Center,
        )
        Schedule(model)
    }
}

// ---- the rail ----------------------------------------------------------------------------------------------------

@Composable
private fun Rail(model: LiveModel) {
    val buttons = model.rail
    val high = RAIL_STEP * buttons.size + 18.dp
    val top = RAIL_MIDDLE - high / 2
    Box(Modifier.offset(RAIL_X, top).size(RAIL_W, high).glass(RoundedCornerShape(21.dp)))
    val inRail = model.area == LiveModel.Area.RAIL
    buttons.forEachIndexed { i, b ->
        val y = top + 12.dp + RAIL_STEP * i
        val focused = inRail && model.railAt == i
        Box(
            Modifier.offset(RAIL_X + (RAIL_W - RAIL_BTN) / 2, y).size(RAIL_BTN).clip(CircleShape)
                .background(if (focused) Color.White else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            PIcon(railIcon(b, model.split), if (focused) CELL_INK else glassText().copy(alpha = 0.9f), 20.dp)
        }
        val label = if (b == LiveModel.RailButton.ALL && model.split) "With guide" else b.label
        AnimatedVisibility(focused, Modifier.offset(62.dp, y + 5.dp), enter = fadeIn(tween(140)), exit = fadeOut(tween(100))) {
            Box(Modifier.height(26.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                PText(label, 13.5.sp, FontWeight.Medium, Color(0xFF111111))
            }
        }
    }
}

private fun railIcon(b: LiveModel.RailButton, split: Boolean): ImageVector = when (b) {
    // the skin's hub_home, icon_search, hub_guide (with guide) or hub_live, hub_live, icon_clock, hub_trophy, icon_plus
    LiveModel.RailButton.HOME -> Icons.Rounded.Home
    LiveModel.RailButton.SEARCH -> Icons.Rounded.Search
    LiveModel.RailButton.ALL -> if (split) Icons.Rounded.ViewTimeline else Icons.Rounded.LiveTv
    LiveModel.RailButton.NOGUIDE -> Icons.Rounded.LiveTv
    LiveModel.RailButton.RECENT -> Icons.Rounded.Schedule
    // the skin's hub_tv
    LiveModel.RailButton.SERIES -> Icons.Rounded.Tv
    // the skin's hub_trophy
    LiveModel.RailButton.SPORT -> Icons.Rounded.EmojiEvents
    LiveModel.RailButton.ADD -> Icons.Rounded.Add
}

// ---- the categories ------------------------------------------------------------------------------------------------

@Composable
private fun Categories(model: LiveModel, modifier: Modifier) {
    if (model.categories.isEmpty()) return
    val p = LocalPalette.current
    Box(modifier) {
        Box(Modifier.offset(CATS_X, CATS_Y).size(200.dp, 492.dp).glass(RoundedCornerShape(24.dp)))
        val ink = glassText()
        PText(model.heading, 23.sp, FontWeight.Bold, ink, Modifier.offset(83.dp, 38.dp).width(170.dp))
        PText(model.categoriesLine, 12.sp, FontWeight.Normal, ink.copy(alpha = 0.55f), Modifier.offset(84.dp, 72.dp).width(170.dp))
        val lit = model.area == LiveModel.Area.CATS
        val scroll by animateDpAsState(-CAT_ROW * model.catFirst, tween(200, easing = FastOutSlowInEasing), label = "liveCats")
        Box(Modifier.offset(75.dp, 94.dp).size(178.dp, 415.dp).clip(RoundedCornerShape(0.dp))) {
            model.categories.forEachIndexed { i, c ->
                if (i < model.catFirst - 1 || i > model.catFirst + LiveModel.CAT_ROWS) return@forEachIndexed
                val focused = lit && i == model.catAt
                val open = !lit && i == model.open
                val row = RoundedCornerShape(50)
                Box(Modifier.offset { IntOffset(0, (CAT_ROW * i + scroll).roundToPx()) }.size(178.dp, CAT_ROW)) {
                    when {
                        focused -> Box(Modifier.offset(y = 1.dp).size(178.dp, 27.dp).clip(row).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom))))
                        open -> Box(Modifier.offset(y = 1.dp).size(178.dp, 27.dp).clip(row).background(p.selected))
                    }
                    val words = when {
                        focused -> p.focusText
                        open -> p.selectedText
                        else -> ink.copy(alpha = 0.9f)
                    }
                    PText(c.name, 12.5.sp, FontWeight.Medium, words, Modifier.offset(10.dp, 6.dp).width(if (c.count < 0) 158.dp else 128.dp))
                    if (c.count >= 0) PText(
                        c.count.toString(), 11.sp, FontWeight.Normal, words.copy(alpha = if (focused || open) 0.7f else 0.4f),
                        Modifier.offset(133.dp, 7.dp).width(35.dp), align = TextAlign.End,
                    )
                }
            }
        }
    }
}

// ---- the focused channel ---------------------------------------------------------------------------------------------

@Composable
private fun Preview(model: LiveModel, fold: Float, preview: LivePreview?) {
    val p = LocalPalette.current
    val env = LocalEnv.current
    val panel = model.panel ?: return
    // the small screen: the channel's picture, else its logo; the channel rested on for five seconds plays in it
    // (livepreview.py)
    Box(Modifier.offset(288.5.dp, 40.5.dp).size(195.dp, 111.dp).background(p.text.copy(alpha = 0.25f)))
    Box(Modifier.offset(290.dp, 42.dp).size(192.dp, 108.dp).background(Color.Black)) {
        val art = rememberPicture(panel.art.ifEmpty { null }, 640)
        val logo = rememberPicture(panel.logo.ifEmpty { null }, 400)
        when {
            art != null -> Canvas(Modifier.fillMaxSize()) { drawCover(art, size) }
            logo != null -> Canvas(Modifier.offset(30.dp, 15.dp).size(132.dp, 78.dp)) { drawFit(logo, size) }
            else -> PText(initials(panel.title), 30.sp, FontWeight.Bold, Color.White.copy(alpha = 0.5f), Modifier.offset(0.dp, 34.dp).width(192.dp), align = TextAlign.Center)
        }
        val state = preview?.state ?: LivePreview.State.NONE
        // the player's surface is there from the start of a preview, so its first pictures have somewhere to go;
        // it shows once they are out
        if (state == LivePreview.State.WAIT || state == LivePreview.State.LIVE) {
            val shown by animateFloatAsState(if (state == LivePreview.State.LIVE) 1f else 0f, tween(320), label = "livePreview")
            Box(Modifier.fillMaxSize().alpha(shown).background(Color.Black)) { LocalEnv.current.livePreview(Modifier.fillMaxSize()) }
        }
        // what goes on in the small screen: a preview on its way, or a channel that has none
        AnimatedVisibility(state == LivePreview.State.WAIT || state == LivePreview.State.NO_PREVIEW, Modifier.offset(0.dp, 88.dp), enter = fadeIn(tween(240)), exit = fadeOut(tween(160))) {
            Box(Modifier.size(192.dp, 20.dp).background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                if (state == LivePreview.State.WAIT) {
                    val pulse by rememberInfiniteTransition(label = "previewWait").animateFloat(
                        1f, 0.45f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "previewWaitAlpha",
                    )
                    PText("Loading preview…", 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.alpha(pulse))
                } else {
                    PText("No preview for this channel", 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f))
                }
            }
        }
    }
    Box(Modifier.offset(498.dp, 39.dp).width(280.dp)) {
        Box {
            if (panel.live) Box(Modifier.offset(0.dp, 6.dp).size(6.dp).clip(CircleShape).background(LIVE_RED))
            PText(panel.meta, 11.sp, FontWeight.Medium, p.text.copy(alpha = 0.9f), Modifier.offset(if (panel.live) 12.dp else 0.dp, 0.dp).width(268.dp))
        }
    }
    // the times keep to the screen's right edge while the page moves over
    val back = 210.dp * fold
    panel.runs?.let { r ->
        PText("${env.timeAt(r.start * 1000)} – ${env.timeAt(r.stop * 1000)}", 11.sp, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(750.dp + back, 39.dp).width(180.dp), align = TextAlign.End)
    }
    panel.progress?.let { f ->
        Box(Modifier.offset(780.dp + back, 60.dp).size(150.dp, 2.dp).clip(RoundedCornerShape(1.dp)).background(p.text.copy(alpha = 0.25f))) {
            Box(Modifier.size(150.dp * f, 2.dp).background(NOW_BLUE))
        }
    }
    PText(panel.title, 23.sp, FontWeight.Bold, p.text, Modifier.offset(497.dp, 60.dp).width(433.dp), raw = true)
    if (panel.sub.isNotEmpty()) PText(panel.sub, 11.sp, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(498.dp, 93.dp).width(432.dp))
    val info = panel.after.joinToString("\n") { e ->
        "${env.timeAt(e.start * 1000)}   ${e.title}" + if (e.line.isNotEmpty()) "  ·  ${e.line}" else ""
    }.ifEmpty { panel.description }
    if (info.isNotEmpty()) PText(info, 13.5.sp, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(498.dp, 112.dp).width(432.dp), maxLines = 3, lineHeight = 17.sp)
}

internal fun initials(name: String): String =
    name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }

/** A logo kept whole inside [box], in its middle (Kodi's aspectratio keep). */
internal fun DrawScope.drawFit(picture: ImageBitmap, box: Size) {
    val k = minOf(box.width / picture.width, box.height / picture.height)
    val w = picture.width * k
    val h = picture.height * k
    drawPicture(picture, Rect(Offset((box.width - w) / 2f, (box.height - h) / 2f), Size(w, h)))
}

// ---- the list's heading and the time ruler -----------------------------------------------------------------------------

@Composable
private fun ListHead(model: LiveModel) {
    val p = LocalPalette.current
    val env = LocalEnv.current
    PText(model.listName, 15.5.sp, FontWeight.SemiBold, p.text, Modifier.offset(290.dp, 178.dp).width(240.dp))
    PText(model.listInfo, 12.sp, FontWeight.Normal, p.text.copy(alpha = 0.5f), Modifier.offset(291.dp, 199.dp).width(240.dp))
    if (!model.gridOn) return
    val slots = if (model.wide) 6 else 4
    val start = model.gridStart
    for (n in 0 until slots) {
        PText(env.timeAt((start + n * LiveGrid.HALF_HOUR) * 1000), 13.5.sp, FontWeight.Normal, p.text.copy(alpha = 0.7f), Modifier.offset(GRID_X + px(LiveGrid.SLOT) * n, 184.dp).width(100.dp))
    }
    Box(Modifier.offset(GRID_X, 206.dp).size(px(model.width), 1.dp).background(p.text.copy(alpha = 0.25f)))
}

// ---- the Series page's list ------------------------------------------------------------------------------------------

/**
 * A category's series, or a series' episodes (the skin draws them as the channels without a guide): the episode's
 * number, its picture on the plate, its name and its line on a row of its own.
 */
@Composable
private fun SeriesList(model: LiveModel) {
    val lit = model.area == LiveModel.Area.CHANNELS
    val scroll by animateDpAsState(-ROW * model.chanFirst, tween(200, easing = FastOutSlowInEasing), label = "seriesRows")
    val first = model.chanFirst
    val rows = model.seriesRows
    Box(Modifier.offset(LIST_X, LIST_Y).size(670.dp, 314.dp).clip(RoundedCornerShape(0.dp))) {
        for (i in (first - 1).coerceAtLeast(0)..(first + LiveGrid.ROWS).coerceAtMost(rows.size - 1)) {
            SeriesRowView(rows[i], lit && i == model.chanAt, Modifier.offset { IntOffset(0, (ROW * i + scroll).roundToPx()) })
        }
    }
}

@Composable
private fun SeriesRowView(r: com.prismtv.tv.live.SeriesRow, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.size(650.dp, ROW)) {
        if (r.number.isNotEmpty()) PText(r.number, 11.sp, FontWeight.Medium, p.text.copy(alpha = if (focused) 1f else 0.5f), Modifier.offset(0.dp, 12.dp).width(35.dp), align = TextAlign.End)
        Box(Modifier.offset(46.dp, 3.5.dp).size(56.dp, 31.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = if (focused) 0.2f else 0.12f))) {
            val thumb = rememberPicture(r.thumb.ifEmpty { null }, 200)
            if (thumb != null) Canvas(Modifier.fillMaxSize()) { drawFit(thumb, size) }
            else PText(initials(r.title), 11.sp, FontWeight.Bold, p.text.copy(alpha = 0.6f), Modifier.offset(0.dp, 8.dp).width(56.dp), align = TextAlign.Center)
        }
        val row = RoundedCornerShape(10.dp)
        Box(
            Modifier.offset(108.dp, 1.dp).size(537.dp, 36.dp).clip(row)
                .background(if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle))),
        )
        val ink = if (focused) p.focusText else p.text
        PText(r.title, 12.5.sp, FontWeight.Medium, ink, Modifier.offset(124.dp, 11.dp).width(240.dp), raw = true)
        PText(r.line, 11.sp, FontWeight.Normal, ink.copy(alpha = if (focused) 0.75f else 0.6f), Modifier.offset(372.dp, 12.dp).width(260.dp), align = TextAlign.End)
    }
}

// ---- the channels and their programmes -------------------------------------------------------------------------------

@Composable
private fun Channels(model: LiveModel) {
    val lit = model.area == LiveModel.Area.CHANNELS || model.area == LiveModel.Area.SCHEDULE
    val scroll by animateDpAsState(-ROW * model.chanFirst, tween(200, easing = FastOutSlowInEasing), label = "liveRows")
    val first = model.chanFirst
    Box(Modifier.offset(LIST_X, LIST_Y).size(670.dp + 210.dp, 314.dp).clip(RoundedCornerShape(0.dp))) {
        for (i in (first - 1).coerceAtLeast(0)..(first + LiveGrid.ROWS).coerceAtMost(model.rows.size - 1)) {
            ChannelRow(model, model.rows[i], i, lit && i == model.chanAt, Modifier.offset { IntOffset(0, (ROW * i + scroll).roundToPx()) })
        }
    }
    // the line for now, from the ruler down (none in a grid moved on in time)
    if (model.gridOn && model.gridShift == 0L) {
        val x = px(LiveGrid.xOf(model.now, model.gridStart, model.width))
        val shown = (model.rows.size - first).coerceIn(1, LiveGrid.ROWS)
        Box(Modifier.offset(GRID_X + x - 2.5.dp, LIST_Y - 12.dp).size(6.dp).clip(CircleShape).background(NOW_BLUE))
        Box(Modifier.offset(GRID_X + x, LIST_Y - 9.dp).size(1.dp, ROW * shown + 7.dp).background(NOW_BLUE))
    }
}

@Composable
private fun ChannelRow(model: LiveModel, ch: Channel, index: Int, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val env = LocalEnv.current
    val grid = model.gridOn
    Box(modifier.size(650.dp + 210.dp, ROW)) {
        PText(
            ch.number.ifEmpty { "${index + 1}" }, 11.sp, FontWeight.Medium,
            if (focused && grid) FOCUS_BLUE else p.text.copy(alpha = if (focused) 1f else 0.5f),
            Modifier.offset(0.dp, 12.dp).width(35.dp), align = TextAlign.End,
        )
        // the logo on its plate
        Box(Modifier.offset(46.dp, 3.5.dp).size(56.dp, 31.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = if (focused) 0.2f else 0.12f))) {
            val logo = rememberPicture(ch.logo.ifEmpty { null }, 200)
            if (logo != null) Canvas(Modifier.offset(4.dp, 3.dp).size(48.dp, 25.dp)) { drawFit(logo, size) }
            else PText(initials(ch.name), 11.sp, FontWeight.Bold, p.text.copy(alpha = 0.6f), Modifier.offset(0.dp, 8.dp).width(56.dp), align = TextAlign.Center)
        }
        val (now, _) = model.nowNext(ch)
        if (grid) {
            PText(ch.name, 12.5.sp, FontWeight.Medium, if (focused) FOCUS_BLUE else p.text, Modifier.offset(124.dp, 11.dp).width(125.dp), raw = true)
            GridRow(model, ch, focused, Modifier.offset(GRID_X - LIST_X, 0.dp))
            return@Box
        }
        // without a guide for these channels: a row of its own, the programme on now and when it ends
        val row = RoundedCornerShape(10.dp)
        Box(
            Modifier.offset(108.dp, 1.dp).size(537.dp, 36.dp).clip(row)
                .background(if (focused) Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)) else Brush.verticalGradient(listOf(p.rowIdle, p.rowIdle))),
        )
        val ink = if (focused) p.focusText else p.text
        PText(ch.name, 12.5.sp, FontWeight.Medium, ink, Modifier.offset(124.dp, 11.dp).width(190.dp), raw = true)
        val words = now?.let { it.title + if (it.line.isNotEmpty()) "  ·  ${it.line}" else "" } ?: ch.description.lineSequence().firstOrNull().orEmpty().take(90).ifEmpty { "Live" }
        PText(words, 11.sp, FontWeight.Normal, ink.copy(alpha = if (focused) 0.75f else 0.6f), Modifier.offset(320.dp, 12.dp).width(200.dp))
        now?.let { e ->
            PText("until ${env.timeAt(e.stop * 1000)}", 12.sp, FontWeight.Normal, ink.copy(alpha = if (focused) 0.75f else 0.5f), Modifier.offset(525.dp, 11.dp).width(105.dp), align = TextAlign.End)
            val f = ((model.now - e.start).toFloat() / maxOf(1L, e.stop - e.start)).coerceIn(0f, 1f)
            Box(Modifier.offset(124.dp, 31.dp).size(500.dp * f, 2.dp).clip(RoundedCornerShape(1.dp)).background(if (focused) NOW_BLUE else p.text.copy(alpha = 0.6f)))
        }
    }
}

/** A channel's programmes as blocks; on the focused row the one at the time picked lies on a white plate. */
@Composable
private fun GridRow(model: LiveModel, ch: Channel, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val cells = model.cellsOf(ch)
    val at = if (focused) LiveGrid.cellAt(cells, model.cursorX) else -1
    val now = model.now
    val shape = RoundedCornerShape(6.5.dp)
    Box(modifier) {
        cells.forEachIndexed { k, c ->
            val on = k == at
            val fill = when {
                c.prog == null -> 0.07f
                c.prog!!.start <= now && now < c.prog!!.stop -> 0.22f
                else -> 0.12f
            }
            if (on) {
                Box(Modifier.offset(px(c.x), 2.5.dp).size(px(maxOf(LiveGrid.NARROW - 4, c.w - 4)), 35.dp).clip(shape).background(Color.White.copy(alpha = 0.95f)))
            } else {
                Box(Modifier.offset(px(c.x), 3.5.dp).size(px(maxOf(1, c.w - LiveGrid.GAP)), 33.dp).clip(shape).background(p.text.copy(alpha = fill)))
            }
            if (c.title.isNotEmpty()) PText(
                c.title, 11.sp, FontWeight.Medium, if (on) CELL_INK else p.text.copy(alpha = 0.9f),
                Modifier.offset(px(c.x) + 7.dp, 11.dp).width(px(maxOf(1, c.w - LiveGrid.PAD))),
            )
        }
    }
}

// ---- What's On ---------------------------------------------------------------------------------------------------------

@Composable
private fun Schedule(model: LiveModel) {
    val p = LocalPalette.current
    val env = LocalEnv.current
    val open = model.sched != null
    AnimatedVisibility(open, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
    }
    AnimatedVisibility(
        open,
        enter = slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
        exit = slideOutHorizontally(tween(220, easing = LinearEasing)) { it } + fadeOut(tween(220)),
    ) {
        Box(Modifier.fillMaxSize()) {
            // a solid panel: the page under it has no blurred copy to show through glass, so its times and grid would read
            // through the list (CI picture live-whatson); the palette's panel colours, nearly opaque, with the edge line
            val shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            Box(
                Modifier.offset(540.dp, 3.dp).size(420.dp, 540.dp).clip(shape)
                    .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)))
                    .border(1.dp, p.edge, shape),
            )
            val ch = model.sched
            PText(ch?.name ?: "What’s On", 23.sp, FontWeight.Bold, p.text, Modifier.offset(580.dp, 33.dp).width(340.dp))
            PText("What’s On  ·  OK plays the channel", 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(581.dp, 65.dp).width(340.dp))
            val scroll by animateDpAsState(-SCHED_ROW * model.schedFirst, tween(200, easing = FastOutSlowInEasing), label = "liveSched")
            Box(Modifier.offset(570.dp, 93.dp).size(360.dp, 410.dp).clip(RoundedCornerShape(0.dp))) {
                model.schedRows.forEachIndexed { i, e ->
                    if (i < model.schedFirst - 1 || i > model.schedFirst + LiveModel.SCHED_ROWS) return@forEachIndexed
                    SchedRow(e, if (i == 0 && model.schedNow) "Now" else env.timeAt(e.start * 1000), i == model.schedAt, Modifier.offset { IntOffset(0, (SCHED_ROW * i + scroll).roundToPx()) })
                }
            }
        }
    }
}

@Composable
private fun SchedRow(e: Programme, time: String, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.size(360.dp, SCHED_ROW)) {
        if (focused) Box(Modifier.size(360.dp, SCHED_ROW).clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom))))
        val ink = if (focused) p.focusText else p.text
        PText(time, 13.5.sp, FontWeight.Normal, if (focused) ink.copy(alpha = 0.75f) else p.textSecondary, Modifier.offset(14.dp, 12.dp).width(75.dp))
        PText(e.title + if (e.line.isNotEmpty()) "  ·  ${e.line}" else "", 14.5.sp, FontWeight.Medium, ink, Modifier.offset(92.dp, 11.dp).width(253.dp))
    }
}
