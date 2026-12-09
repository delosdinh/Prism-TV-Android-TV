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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
fun MiniHome(inside: LiquidInside = LiquidInside.BLURRED, picture: Int = PREVIEW_PICTURE) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val b = rememberBackdrop(look.blurLevel)
    Box(Modifier.fillMaxSize()) {
        PicturePage(b, env.backdrops.getOrNull(picture), moving = false)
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
    rowStyle: RowStyle = RowStyle.SKIN,
    switchStyle: SwitchStyle = SwitchStyle.SKIN,
    rowWidth: Dp = 330.dp,
    tile: Dp = 104.dp,
) {
    Row(modifier.fillMaxSize().padding(horizontal = 30.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphTile(SAMPLE_ROWS[1].glyph!!, Modifier.size(tile), corner = tile * 0.22f, iconSize = tile * 0.56f)
        Spacer(Modifier.width(40.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SAMPLE_ROWS.forEachIndexed { i, r ->
                SettingsRowView(r, focused = i == 1, modifier = Modifier.width(rowWidth), style = rowStyle, switchStyle = switchStyle)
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
fun BackdropPreview(level: SettingsBackground = LocalLook.current.settingsBackground, picture: Int = PREVIEW_PICTURE) {
    val env = LocalEnv.current
    val look = LocalLook.current
    val p = LocalPalette.current
    val b = rememberBackdrop(level.blurLevel ?: look.blurLevel)
    Box(Modifier.fillMaxSize()) {
        PicturePage(b, env.backdrops.getOrNull(picture), moving = false)
        SettingsBackdrop(p, level, b, Modifier.fillMaxSize())
        MiniSettings()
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
