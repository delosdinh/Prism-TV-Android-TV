package com.prismtv.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.Appearance
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.settings.Glyph
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.GlyphTile
import com.prismtv.design.components.PText
import com.prismtv.design.components.RowLook
import com.prismtv.design.components.RowStyle
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.SettingsRowView
import com.prismtv.design.components.SwitchStyle
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.components.plainBackground
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.glass.LiquidInside
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.Palettes
import com.prismtv.design.theme.color

/** The made-up picture the previews stand on (the aurora: colour and light to show the glass on). */
const val PREVIEW_PICTURE = 2

/**
 * A strip of Home for the Material design and Material colour pages: the picture with its shades, the hub bar and
 * Play and More Info, in glass made the way Home's is ([inside]: the sample sheet's sharp-inside Liquid Glass).
 */
@Composable
fun MiniHome(inside: LiquidInside? = null, picture: Int = PREVIEW_PICTURE, posters: Boolean = false) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val b = rememberBackdrop(look.blurLevel)
    Box(Modifier.fillMaxSize()) {
        PicturePage(b, env.backdrops.getOrNull(picture), moving = false, over = if (posters) { page -> posterStrip(page) } else null)
        CompositionLocalProvider(LocalBackdrop provides b) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp)
                    .height(26.dp)
                    .glass(RoundedCornerShape(13.dp), role = GlassRole.BAR, shadow = true, inside = inside)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("Watch Now", "Movies", "TV Shows", "Discover", "Music").forEachIndexed { i, t -> MiniTab(t, focused = i == 0) }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 20.dp)) {
                PText("Northern Lights", 26.sp, FontWeight.Bold, Color.White, shadow = true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("Play", Icons.Rounded.PlayArrow, focused = false, height = 26.dp, textSize = 12.sp)
                    GlassButton("More Info", null, focused = false, height = 26.dp, textSize = 12.sp)
                }
            }
        }
    }
}

/**
 * A row of made-up posters across the top of a preview, under the hub bar: detail for Liquid Glass to show what it
 * does inside (sharp or blurred). Colours and lines only; no pictures.
 */
private fun DrawScope.posterStrip(page: Size) {
    val w = 58.dp.toPx()
    val h = 84.dp.toPx()
    val gap = 9.dp.toPx()
    val top = 4.dp.toPx()
    val corner = CornerRadius(6.dp.toPx())
    val line = CornerRadius(1.5.dp.toPx())
    val colours = listOf(
        0xFFE8505B to 0xFF6E1A36, 0xFFF9A826 to 0xFFA4470A, 0xFF3FC1C9 to 0xFF174F7A,
        0xFF9B5DE5 to 0xFF32156A, 0xFF1FC98A to 0xFF0A4F3C, 0xFFF15BB5 to 0xFF6E1A50, 0xFFFFD166 to 0xFF8A5A00,
    )
    var x = gap
    var i = 0
    while (x < page.width) {
        val (a, b) = colours[i % colours.size]
        drawRoundRect(Brush.verticalGradient(listOf(Color(a), Color(b)), startY = top, endY = top + h), Offset(x, top), Size(w, h), corner)
        // a bright stripe and two lines of "title": fine detail for the glass to keep or soften
        drawRect(Color.White.copy(alpha = 0.55f), Offset(x, top + h * 0.30f), Size(w, 1.5.dp.toPx()))
        drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(x + 6.dp.toPx(), top + h - 19.dp.toPx()), Size(w * 0.72f, 3.5.dp.toPx()), line)
        drawRoundRect(Color.White.copy(alpha = 0.62f), Offset(x + 6.dp.toPx(), top + h - 11.dp.toPx()), Size(w * 0.46f, 3.dp.toPx()), line)
        x += w + gap
        i++
    }
}

@Composable
private fun MiniTab(title: String, focused: Boolean) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .height(20.dp)
            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PText(title, 11.sp, FontWeight.Medium, if (focused) f.text else glassText(GlassRole.BAR), Modifier.padding(horizontal = 10.dp))
    }
}

private val SAMPLE_ROWS = listOf(
    RowLook("a", "Material design", value = "Liquid Glass", glyph = Glyph("opacity", 0x64D2FF, 0x1A8CFF)),
    RowLook("b", "Material colour", value = "Clear Glass", glyph = Glyph("format_color_fill", 0xBF5AF2, 0x8E2DC4)),
    RowLook("c", "Backdrop motion", toggle = true, glyph = Glyph("slideshow", 0x4CD0DF, 0x1C8AA6)),
)

/** A little Settings page: its tile on the left and three rows, the middle one focused. */
@Composable
fun MiniSettings(
    modifier: Modifier = Modifier,
    rowStyle: RowStyle? = null,
    switchStyle: SwitchStyle? = null,
    rowWidth: Dp = 330.dp,
    tile: Dp = 104.dp,
    gap: Dp = 40.dp,
    side: Dp = 30.dp,
) {
    Row(modifier.fillMaxSize().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
        GlyphTile(SAMPLE_ROWS[1].glyph!!, Modifier.size(tile), corner = tile * 0.22f, iconSize = tile * 0.56f)
        Spacer(Modifier.width(gap))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SAMPLE_ROWS.forEachIndexed { i, r ->
                SettingsRowView(r, focused = i == 1, modifier = Modifier.width(rowWidth), rowStyle = rowStyle, switchStyle = switchStyle)
            }
        }
    }
}

/** System colour: a little Settings page in the colour chosen; Automatic shows day (Light) beside night (Dark). */
@Composable
fun ColourPreview(auto: Boolean) {
    if (!auto) {
        val p = LocalPalette.current
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) { plainBackground(p) }
            MiniSettings()
        }
        return
    }
    Row(Modifier.fillMaxSize()) {
        for ((a, label) in listOf(Appearance.LIGHT to "By day", Appearance.DARK to "At night")) {
            val p = Palettes.of(a)
            CompositionLocalProvider(LocalPalette provides p) {
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    Canvas(Modifier.fillMaxSize()) { plainBackground(p) }
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PText(label, 12.sp, FontWeight.SemiBold, p.textSecondary)
                        SAMPLE_ROWS.forEachIndexed { i, r -> SettingsRowView(r, focused = i == 1, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
}

/** Settings background: a little Settings page standing on Home's picture blurred at the step's level, or Plain. */
@Composable
fun BackdropPreview(level: SettingsBackground = LocalLook.current.settingsBackground, picture: Int = PREVIEW_PICTURE, small: Boolean = false) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val p = LocalPalette.current
    val b = rememberBackdrop(level.blurLevel ?: look.blurLevel)
    // the launcher's side blurs the picture as its Settings would (the step's own radius), not the live Home behind
    val scene = rememberBackdrop(level.blurLevel ?: look.blurLevel, launcher = true)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().backdropSource(scene)) { PicturePage(b, env.backdrops.getOrNull(picture), moving = false) }
        SideEffect { scene.hasPicture = b.hasPicture }
        CompositionLocalProvider(com.prismtv.design.glass.LocalHomeScene provides scene) {
            SettingsBackdrop(p, level, b, Modifier.fillMaxSize())
        }
        if (small) MiniSettings(rowWidth = 300.dp, tile = 64.dp, gap = 18.dp, side = 18.dp) else MiniSettings()
    }
}

/** Menu colour: the long-press menu over a title's picture. */
@Composable
fun MenuPreview(picture: Int = PREVIEW_PICTURE) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val b = rememberBackdrop(look.blurLevel)
    val cell = look.menuCell(blurredUnder = true)
    val ink = com.prismtv.design.theme.tint(cell.ink, 1f)
    Box(Modifier.fillMaxSize()) {
        PicturePage(b, env.backdrops.getOrNull(picture), moving = false)
        CompositionLocalProvider(LocalBackdrop provides b) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 40.dp)
                    .width(220.dp)
                    .glass(RoundedCornerShape(16.dp), material = MaterialDesign.FROSTED, shadow = true, tint = cell.glass.color())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf("Play", "Add to Up Next", "Mark as watched", "Go to show").forEachIndexed { i, t ->
                    val focused = i == 0
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .then(if (focused) Modifier.background(Color(cell.focus), RoundedCornerShape(11.dp)) else Modifier),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        PText(t, 13.sp, FontWeight.Medium, if (focused) Color(cell.focusInk) else ink, Modifier.padding(horizontal = 12.dp))
                    }
                }
            }
        }
    }
}

/**
 * Home layout's preview (Trung, 23 Dec 2026: "make the setting like a preview similar to the appearance sub menus"):
 * Spotlight, the hub bar, the title with Play and More Info, one row peeking at the foot; Peek, the bar kept, the
 * title and two lines of synopsis under it, a row of cards with the first lit and the next row peeking in at the foot;
 * More rows, the bar stepped away, the title at the top and rows of cards under it, the first card lit; Rows only, the bar kept and three rows
 * under it over the picture blurred and darkened, the lit card's name and facts by its row's name. Made-up cards
 * over the test picture.
 */
@Composable
fun HomeLayoutPreview(layout: String, picture: Int = PREVIEW_PICTURE) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val b = rememberBackdrop(look.blurLevel)
    val more = layout == com.prismtv.core.settings.AndroidCatalogue.HOME_MORE_ROWS
    val only = layout == com.prismtv.core.settings.AndroidCatalogue.HOME_ROWS_ONLY
    val peek = layout == com.prismtv.core.settings.AndroidCatalogue.HOME_PEEK
    val shown = env.backdrops.getOrNull(picture)
    val blurred = androidx.compose.runtime.remember(shown, only) { if (only) shown?.let { blurredSmall(it) } else null }
    Box(Modifier.fillMaxSize()) {
        PicturePage(b, if (only) blurred else shown, moving = false, shades = null, over = null)
        CompositionLocalProvider(LocalBackdrop provides b) {
            Canvas(Modifier.fillMaxSize()) {
                // the foot's shade, as Home's under its rows; Rows only darkens it all
                if (only) drawRect(Color.Black.copy(alpha = 0.5f))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (more) 0.6f else 0.45f)), startY = size.height * 0.25f))
                val w = 96.dp.toPx()
                val h = 54.dp.toPx()
                val gap = 10.dp.toPx()
                val tops = when {
                    only -> listOf(70.dp.toPx(), 144.dp.toPx(), 218.dp.toPx())
                    more -> listOf(96.dp.toPx(), 176.dp.toPx())
                    peek -> listOf(144.dp.toPx(), 222.dp.toPx())
                    else -> listOf(196.dp.toPx())
                }
                tops.forEachIndexed { r, top -> miniCards(top, w, h, gap, lit = (more || only || peek) && r == 0, shift = r * 3) }
            }
            if (!more) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 16.dp).height(26.dp)
                        .glass(RoundedCornerShape(13.dp), role = GlassRole.BAR, shadow = true).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("Watch Now", "Movies", "TV Shows", "Discover", "Music").forEachIndexed { i, t -> MiniTab(t, focused = i == 0) }
                }
            }
            if (!only) Column(Modifier.align(Alignment.TopStart).padding(start = 26.dp, top = if (more) 14.dp else if (peek) 50.dp else 72.dp)) {
                PText("Northern Lights", if (more || peek) 20.sp else 24.sp, FontWeight.Bold, Color.White, shadow = true)
                Spacer(Modifier.height(3.dp))
                PText("Documentary  ·  2026  ·  52 min", 10.sp, FontWeight.Medium, Color.White.copy(alpha = 0.8f), shadow = true)
                if (peek) {
                    Spacer(Modifier.height(3.dp))
                    PText(
                        "Ice, light and the people who wait all winter for it, from the far north to the edge of the sea.",
                        9.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.7f), Modifier.width(220.dp), maxLines = 2, lineHeight = 12.sp, shadow = true,
                    )
                } else if (more) {
                    Spacer(Modifier.height(3.dp))
                    PText("Ice, light and the people who wait all winter for it.", 10.sp, FontWeight.Normal, Color.White.copy(alpha = 0.7f), shadow = true)
                } else {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton("Play", Icons.Rounded.PlayArrow, focused = true, height = 26.dp, textSize = 12.sp)
                        GlassButton("More Info", null, focused = false, height = 26.dp, textSize = 12.sp)
                    }
                }
            }
            val heads = when {
                only -> listOf("Up Next" to 54.dp, "Trending" to 128.dp, "New Releases" to 202.dp)
                more -> listOf("Up Next" to 80.dp, "Trending" to 160.dp)
                peek -> listOf("Up Next" to 128.dp, "Trending" to 206.dp)
                else -> listOf("Up Next" to 180.dp)
            }
            for ((name, y) in heads) {
                PText(name, 10.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.9f), Modifier.padding(start = 26.dp, top = y), shadow = true)
            }
            if (only) {
                PText(
                    "Northern Lights  ·  2026  ·  52m  ·  ★ 8.1", 9.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f),
                    Modifier.align(Alignment.TopEnd).padding(end = 26.dp, top = 55.dp), shadow = true,
                )
            }
        }
    }
}

/** A row of made-up landscape cards from 26 dp in, [lit] the first one focused (a little larger, a white edge). */
private fun DrawScope.miniCards(top: Float, w: Float, h: Float, gap: Float, lit: Boolean, shift: Int) {
    val colours = listOf(0xFF3FC1C9 to 0xFF174F7A, 0xFFE8505B to 0xFF6E1A36, 0xFF9B5DE5 to 0xFF32156A, 0xFFF9A826 to 0xFFA4470A, 0xFF1FC98A to 0xFF0A4F3C, 0xFFF15BB5 to 0xFF6E1A50)
    val corner = CornerRadius(7.dp.toPx())
    var x = 26.dp.toPx()
    var i = 0
    while (x < size.width) {
        val grow = if (lit && i == 0) 1.08f else 1f
        val cw = w * grow
        val ch = h * grow
        val cx = x - (cw - w) / 2
        val cy = top - (ch - h) / 2
        val (a, b) = colours[(i + shift) % colours.size]
        drawRoundRect(Brush.linearGradient(listOf(Color(a), Color(b)), Offset(cx, cy), Offset(cx + cw, cy + ch)), Offset(cx, cy), Size(cw, ch), corner)
        drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(cx + 7.dp.toPx(), cy + ch - 12.dp.toPx()), Size(cw * 0.5f, 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        if (lit && i == 0) {
            drawRoundRect(Color.White, Offset(cx, cy), Size(cw, ch), corner, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        x += w + gap
        i++
    }
}
