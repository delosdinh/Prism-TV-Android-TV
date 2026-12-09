package com.prismtv.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Glyph
import com.prismtv.design.components.GlyphTile
import com.prismtv.design.components.PText
import com.prismtv.design.components.RowLook
import com.prismtv.design.components.RowStyle
import com.prismtv.design.components.SettingsRowView
import com.prismtv.design.components.StepSlider
import com.prismtv.design.components.SwitchStyle
import com.prismtv.design.components.plainBackground
import com.prismtv.design.glass.LiquidInside
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.PrismPalette
import com.prismtv.tv.samples.Sample
import com.prismtv.tv.samples.SamplesModel

private val PANEL_W = 420.dp
private val PANEL_H = 236.dp
private val PANEL_TOP = 128.dp
private val PanelShape = RoundedCornerShape(14.dp)

/**
 * The design samples: where Prism TV Launcher and the Kodi skin differ, A (the launcher's) beside B (the skin's),
 * each drawn by the app in the look in use, with a line on what it does.
 */
@Composable
fun SamplesScreen(model: SamplesModel) {
    val p = LocalPalette.current
    val sample = SamplesModel.SAMPLES[model.page]
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) { plainBackground(p) }
        PText("Design samples  ·  ${model.page + 1} of ${SamplesModel.SAMPLES.size}", 12.sp, FontWeight.SemiBold, p.textSecondary, Modifier.fillMaxWidth().padding(top = 26.dp), align = TextAlign.Center)
        PText(sample.title, 23.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 44.dp), align = TextAlign.Center)
        PText(
            "Prism TV Launcher and the Kodi skin differ here. Prism TV uses B until you choose.", 13.5.sp, FontWeight.Normal, p.textSecondary,
            Modifier.fillMaxWidth().padding(top = 80.dp), align = TextAlign.Center,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = PANEL_TOP - 22.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally),
        ) {
            Side("A  ·  Prism TV Launcher", sample.launcher, model.side == 0) { Panel(sample, launcher = true) }
            Side("B  ·  Kodi skin", sample.skin, model.side == 1) { Panel(sample, launcher = false) }
        }
        PText("Up and down for the next difference  ·  Back to close", 12.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 505.dp), align = TextAlign.Center)
    }
}

@Composable
private fun Side(label: String, line: String, focused: Boolean, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(PANEL_W)) {
        PText(label, 13.5.sp, FontWeight.SemiBold, p.text, Modifier.height(22.dp))
        Box(
            Modifier
                .size(PANEL_W, PANEL_H)
                .then(if (focused) Modifier.border(2.dp, p.text.copy(alpha = 0.9f), PanelShape) else Modifier.border(1.dp, p.text.copy(alpha = 0.15f), PanelShape))
                .padding(if (focused) 2.dp else 1.dp)
                .clip(PanelShape),
        ) { content() }
        Spacer(Modifier.height(10.dp))
        PText(line, 12.5.sp, FontWeight.Normal, p.textSecondary, maxLines = 4, lineHeight = 17.sp)
    }
}

@Composable
private fun Panel(sample: Sample, launcher: Boolean) {
    val p = LocalPalette.current
    val look = LocalLook.current
    when (sample.id) {
        "switch" -> Plain(p) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val style = if (launcher) SwitchStyle.LAUNCHER else SwitchStyle.SKIN
                SettingsRowView(RowLook("a", "Backdrop motion", toggle = true, glyph = Glyph("slideshow", 0x4CD0DF, 0x1C8AA6)), true, Modifier.width(370.dp), switchStyle = style)
                SettingsRowView(RowLook("b", "Lite mode", toggle = false, glyph = Glyph("speed", 0x34C759, 0x248A3D)), false, Modifier.width(370.dp), switchStyle = style)
                SettingsRowView(RowLook("c", "Card ring", toggle = true, glyph = Glyph("crop_square", 0x9C9CA3, 0x5E5E64)), false, Modifier.width(370.dp), switchStyle = style)
            }
        }
        "row" -> Plain(p) {
            MiniSettings(rowStyle = if (launcher) RowStyle.LAUNCHER else RowStyle.SKIN, rowWidth = 300.dp, tile = 64.dp, gap = 18.dp, side = 18.dp)
        }
        "liquid" -> CompositionLocalProvider(LocalLook provides look.copy(material = MaterialDesign.LIQUID)) {
            MiniHome(inside = if (launcher) LiquidInside.SHARP else LiquidInside.BLURRED, posters = true)
        }
        "background" -> BackdropPreview(level = if (launcher) SettingsBackground.HIGH else SettingsBackground.PLAIN, small = true)
        "textsize" -> Plain(p) {
            Column(Modifier.fillMaxSize().padding(top = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (launcher) StepSlider(1, 9, "90 %", "140 %", track = 200.dp, ends = 70.dp)
                else StepSlider(2, 5, "84 %", "116 %", track = 200.dp, ends = 70.dp)
                Spacer(Modifier.height(30.dp))
                PText(if (launcher) "9 steps: 90, 100, 105, 110, 115, 120, 127, 133, 140 %" else "5 steps: 84, 92, 100, 108, 116 %", 12.5.sp, FontWeight.Medium, p.text)
            }
        }
        "names" -> Plain(p) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val lines = if (launcher) LAUNCHER_NAMES else SKIN_NAMES
                lines.forEach { (head, names) ->
                    PText(head, 11.sp, FontWeight.SemiBold, p.textSecondary)
                    PText(names, 12.5.sp, FontWeight.Medium, p.text, maxLines = 2, lineHeight = 16.sp)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        "slider" -> Scaled { if (launcher) LauncherSliderPage() else SkinSliderPage() }
        "structure" -> Scaled { if (launcher) LauncherStructure() else SkinStructure() }
    }
}

private val LAUNCHER_NAMES = listOf(
    "Material" to "Clear Liquid Glass, More Solid Liquid Glass, Clear Frosted Glass, More Solid Frosted Glass, Opaque",
    "Material colour" to "System, Light, Balanced, Dark, Clear",
    "Settings transparency" to "High, Medium, Low",
    "Colour" to "Light, Balanced, Dark, Automatic",
)

private val SKIN_NAMES = listOf(
    "Material design" to "Clear Liquid Glass, Liquid Glass, Clear Frosted Glass, Frosted Glass, Opaque",
    "Material colour" to "Same as System Colour, Light, Balanced, Dark, Clear Glass",
    "Settings background" to "Plain, Blurred Less See-Through, Blurred, Blurred More See-Through",
    "System colour" to "Light, Balanced, Dark, Automatic",
)

@Composable
private fun Plain(p: PrismPalette, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) { plainBackground(p) }
        content()
    }
}

/** A whole page (960 x 540 dp) drawn small inside a panel. Only for pages without glass (glass reads the screen). */
@Composable
private fun Scaled(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val k = (PANEL_W - 4.dp) / 960.dp
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .size(960.dp, 540.dp)
                .graphicsLayer {
                    scaleX = k
                    scaleY = k
                    transformOrigin = TransformOrigin(0f, 0f)
                },
        ) {
            Canvas(Modifier.fillMaxSize()) { plainBackground(p) }
            content()
        }
    }
}

/** A picture with Home's shades, for the slider pages' previews in the samples (no glass: the page is drawn small). */
@Composable
private fun PicturePreview(modifier: Modifier, corner: Dp) {
    val env = LocalEnv.current
    val pic = env.backdrops.getOrNull(PREVIEW_PICTURE)
    Canvas(modifier.clip(RoundedCornerShape(corner))) {
        if (pic != null) drawPicture(pic, coverRect(androidx.compose.ui.unit.IntSize(pic.width, pic.height), size)) else drawRect(Color(0xFF2A2F45))
        homeShades(size)
    }
}

/** The launcher's slider page (its LookSliderPage): a large title, a taller preview, every step named under its dot. */
@Composable
private fun LauncherSliderPage() {
    val p = LocalPalette.current
    val names = listOf("Clear Liquid Glass", "More Solid Liquid Glass", "Clear Frosted Glass", "More Solid Frosted Glass", "Opaque")
    val step = 1
    val track = 520.dp
    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PText("Material", 30.sp, FontWeight.Bold, p.text)
        Spacer(Modifier.height(6.dp))
        PText("What the Home Screen's glass is made of, from clear Liquid Glass to opaque.", 14.sp, FontWeight.Normal, p.textSecondary, Modifier.width(600.dp), align = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        PicturePreview(Modifier.size(600.dp, 232.dp), 24.dp)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.size(track, 56.dp)) {
            Box(Modifier.offset(0.dp, 25.dp).size(track, 6.dp).background(p.textSecondary.copy(alpha = 0.32f), RoundedCornerShape(3.dp)))
            Box(Modifier.offset(0.dp, 25.dp).size(track / 4, 6.dp).background(p.text.copy(alpha = 0.85f), RoundedCornerShape(3.dp)))
            for (i in 0 until 5) Box(Modifier.offset(track * (i / 4f) - 2.dp, 44.dp).size(4.dp).background(p.textSecondary.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
            Box(Modifier.offset(track / 4 - 24.dp, 13.dp).size(48.dp, 30.dp).background(Color.White, RoundedCornerShape(15.dp)))
        }
        Box(Modifier.size(track + 120.dp, 40.dp)) {
            names.forEachIndexed { i, n ->
                PText(
                    n, 13.sp, if (i == step) FontWeight.SemiBold else FontWeight.Normal,
                    if (i == step) p.text else p.textSecondary.copy(alpha = 0.8f),
                    Modifier.offset(track * (i / 4f), 0.dp).width(120.dp), maxLines = 2, align = TextAlign.Center, lineHeight = 16.sp,
                )
            }
        }
    }
}

/** The skin's slider page (gen_pages.steps_page), as [StepsPage] draws it. */
@Composable
private fun SkinSliderPage() {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        PText("Material design", 19.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 37.dp), align = TextAlign.Center)
        PText("How see-through the bar, the buttons and the pills are.", 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 73.dp), align = TextAlign.Center)
        PicturePreview(Modifier.offset(180.dp, 113.dp).size(600.dp, 190.dp), 14.dp)
        PText("Liquid Glass", 23.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 316.dp), align = TextAlign.Center)
        PText("Clear glass with more tint. On Home the bar softens the picture behind it.", 13.5.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 351.dp), align = TextAlign.Center)
        Box(Modifier.fillMaxWidth().padding(top = 399.dp), contentAlignment = Alignment.TopCenter) {
            StepSlider(1, 5, "Clear", "Opaque")
        }
        PText("Left and right to change, OK to keep", 12.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(top = 458.dp), align = TextAlign.Center)
    }
}

/** The launcher's Settings: one list of sections, each a page of its own. */
@Composable
private fun LauncherStructure() {
    val p = LocalPalette.current
    Row(Modifier.fillMaxSize().padding(horizontal = 80.dp, vertical = 40.dp)) {
        Column(Modifier.width(300.dp).padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            GlyphTile(Glyph("settings", 0x9C9CA3, 0x5E5E64), Modifier.size(228.dp), corner = 50.dp, iconSize = 128.dp)
        }
        Spacer(Modifier.width(60.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PText("Settings", 30.sp, FontWeight.Bold, p.text, Modifier.padding(bottom = 14.dp))
            AndroidCatalogue.tabs.forEachIndexed { i, t ->
                SettingsRowView(RowLook(t.name, t.name, chevron = true, glyph = TAB_GLYPHS[i % TAB_GLYPHS.size]), i == 1, Modifier.width(420.dp), rowStyle = RowStyle.LAUNCHER, switchStyle = SwitchStyle.LAUNCHER)
            }
        }
    }
}

/** The skin's Settings (tvOS 27): the tabs along the top, the tile and its help on the left, the rows on the right. */
@Composable
private fun SkinStructure() {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        PText("Settings", 23.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 16.dp), align = TextAlign.Center)
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 53.dp).height(35.dp).background(p.rowIdle, RoundedCornerShape(50)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AndroidCatalogue.tabs.forEachIndexed { i, t ->
                Box(
                    Modifier.height(27.dp).then(if (i == 1) Modifier.background(p.selected, RoundedCornerShape(50)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) { PText(t.name, 13.5.sp, FontWeight.Medium, if (i == 1) p.selectedText else p.text, Modifier.padding(horizontal = 16.dp)) }
            }
        }
        GlyphTile(Glyph("opacity", 0x64D2FF, 0x1A8CFF), Modifier.offset(130.dp, 118.dp).size(200.dp), corner = 44.dp, iconSize = 112.dp)
        PText(
            "How see-through the bar, the buttons and the pills are.", 13.sp, FontWeight.Normal, p.textSecondary,
            Modifier.offset(70.dp, 340.dp).width(320.dp), maxLines = 4, align = TextAlign.Center,
        )
        Column(Modifier.offset(461.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("System colour" to "Balanced", "Material design" to "Liquid Glass", "Material colour" to "Clear Glass", "Menu colour" to "Same as Material", "Settings background" to "Plain", "Text size" to "Default")
                .forEachIndexed { i, (t, v) ->
                    SettingsRowView(RowLook(t, t, value = v, chevron = true, glyph = TAB_GLYPHS[(i + 2) % TAB_GLYPHS.size]), i == 1, Modifier.width(450.dp))
                }
        }
    }
}

private val TAB_GLYPHS = listOf(
    Glyph("dashboard", 0x3D9BFF, 0x0A5FE0),
    Glyph("palette", 0x7D7AFF, 0x4B48D6),
    Glyph("opacity", 0x64D2FF, 0x1A8CFF),
    Glyph("format_color_fill", 0xBF5AF2, 0x8E2DC4),
    Glyph("live_tv", 0xFF6B5E, 0xD93A2B),
    Glyph("movie", 0xFF9F0A, 0xE0700A),
    Glyph("vpn_key", 0x9C9CA3, 0x5E5E64),
)
