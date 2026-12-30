package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.Appearance
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.sources.Source
import com.prismtv.design.components.PText
import com.prismtv.design.components.RowShape
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.sources.SourcesModel
import com.prismtv.tv.sources.SourcesZone

/** The four resolution pills' colours (prismtv-sources.xml): 4K amber, 1080p blue, 720p green, SD grey. */
private fun pillColour(pill: String) = Color(
    when (pill) {
        "4K" -> 0xFFF5A524
        "1080p" -> 0xFF4B8DF2
        "720p" -> 0xFF34C759
        else -> 0xFF8E8E93
    },
)

/** Apple's system orange (Kodi's note); in Light the darker one "Not cached" has, which reads on a pale page. */
private val WARNING = Color(0xFFFF9F0A)
private val WARNING_LIGHT = Color(0xFFB25000)

/**
 * The source list as the Kodi skin draws it (prismtv-sources.xml, 1080p px / 2 = dp): on the Settings background,
 * the title at the top and the add-on tabs under it in a glass capsule; the poster at the left with the episode or
 * the film's line, the focused source's details, the line of counts and the Filters button; the sources on the right
 * as rows of Settings glass, the focused one white and a little larger.
 */
@Composable
fun SourcesScreen(model: SourcesModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val item = model.item ?: return
    Box(Modifier.fillMaxSize()) {
    GlassOver(
        open = model.menu != null,
        page = {
            SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize()) {
                // the heading: the film's or the show's name (pt_tvtitle at 120, 40, 1680 x 60 px)
                PText(item.heading, 19.sp, FontWeight.SemiBold, p.text.copy(alpha = 0.9f), Modifier.offset(x = 60.dp, y = 20.dp).width(840.dp).height(30.dp).padding(top = 4.dp), align = TextAlign.Center, raw = true)
                Tabs(model)
                Left(model)
                SourceList(model)
            }
        },
        over = {
            AnimatedVisibility(model.menu != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                model.menu?.let { CardMenu("Filters", "", it, model.menuAt) }
            }
        },
    )
    // the skin's loading page while the add-ons are asked; the list shows through as it fades
    AnimatedVisibility(model.searching, enter = fadeIn(tween(1)), exit = fadeOut(tween(350))) {
        LoadingPage(item, "Finding sources…")
    }
    }
}

/** The add-on tabs (All, then each add-on that answered) in a glass capsule centred under the heading. */
@Composable
private fun Tabs(model: SourcesModel) {
    val p = LocalPalette.current
    val n = model.tabs.size
    Box(Modifier.fillMaxWidth().offset(y = 55.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.width((140 * n + 4).dp).height(32.dp).glass(RoundedCornerShape(50), role = GlassRole.BAR).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            model.tabs.forEachIndexed { i, (key, name) ->
                val active = i == model.tabAt
                val focused = active && model.zone == SourcesZone.TABS
                val count = model.count(key)
                Box(
                    Modifier.width(140.dp).height(32.dp).padding(2.dp)
                        .then(
                            when {
                                focused -> Modifier.background(Color.White, RoundedCornerShape(50))
                                active -> Modifier.background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                else -> Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PText(name, 13.5.sp, FontWeight.Medium, if (focused) Color(0xFF1C1C1E) else p.text.copy(alpha = if (active) 1f else 0.75f))
                        PText("  $count", 13.5.sp, FontWeight.Medium, if (focused) Color(0x996E6E73) else p.text.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

/** The left side: the poster, the episode or the film's line, the focused source's details, the counts, Filters. */
@Composable
private fun Left(model: SourcesModel) {
    val p = LocalPalette.current
    val item = model.item ?: return
    val poster = rememberPicture(item.title.poster.ifEmpty { item.title.landscape }, 240)
    Box(Modifier.offset(x = 162.5.dp, y = 103.dp).size(135.dp, 202.5.dp).shadow(10.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A2233))) {
        if (poster != null) Canvas(Modifier.fillMaxSize()) { drawCover(poster, size) }
    }
    val w = Modifier.offset(x = 65.dp, y = 317.dp).width(330.dp)
    if (item.isEpisode) {
        PText(item.line, 15.5.sp, FontWeight.SemiBold, p.text, w, align = TextAlign.Center)
    } else {
        PText(item.line, 13.5.sp, FontWeight.Medium, p.text.copy(alpha = 0.7f), w, align = TextAlign.Center)
    }
    val s = model.focused
    val details = when {
        model.searching -> "Asking your add-ons…"
        model.empty.isNotEmpty() -> model.empty
        s != null -> detailsOf(s)
        else -> ""
    }
    // why the last pick didn't play stands in the line of counts' place, up to three lines above the Filters button
    val note = model.note
    PText(details, 12.sp, FontWeight.Medium, p.text.copy(alpha = 0.65f), Modifier.offset(x = 75.dp, y = 345.dp).width(310.dp).height(if (note.isEmpty()) 115.dp else 83.dp), maxLines = if (note.isEmpty()) 7 else 5, align = TextAlign.Center, lineHeight = 16.sp)
    if (note.isEmpty()) {
        PText(model.summary, 12.sp, FontWeight.Medium, p.text.copy(alpha = 0.55f), Modifier.offset(x = 65.dp, y = 465.dp).width(330.dp), align = TextAlign.Center)
    } else {
        Box(Modifier.offset(x = 65.dp, y = 431.dp).size(330.dp, 50.dp), contentAlignment = Alignment.BottomCenter) {
            PText(note, 12.sp, FontWeight.Medium, if (p.appearance == Appearance.LIGHT) WARNING_LIGHT else WARNING, Modifier.fillMaxWidth(), maxLines = 3, align = TextAlign.Center, lineHeight = 16.sp)
        }
    }
    val focused = model.zone == SourcesZone.FILTER
    Box(
        Modifier.offset(x = 165.dp, y = 486.dp).size(130.dp, 28.dp)
            .then(if (focused) Modifier.background(Color.White, RoundedCornerShape(50)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PText(model.filterLabel, 13.5.sp, FontWeight.Medium, if (focused) Color(0xFF1C1C1E) else p.text.copy(alpha = 0.85f))
    }
}

/** The add-on's name in capitals, then the description's lines and the file's name (release names broken at dots). */
private fun detailsOf(s: Source): String {
    val clean = com.prismtv.core.sources.Sources::clean
    val lines = clean(s.stream.description).split('\n').filter { it.isNotBlank() }.toMutableList()
    val file = clean(s.stream.filename)
    if (file.isNotEmpty() && file !in lines) lines.add(file)
    val spaced = lines.map { it.replace(Regex("(?<=[A-Za-z])[._](?=[A-Za-z0-9])|(?<=[0-9])[._](?=[A-Za-z])"), " ") }
    val addon = clean(s.stream.addon).ifEmpty { s.service }.uppercase()
    return (listOf(addon).filter { it.isNotEmpty() } + spaced.take(6)).joinToString("\n")
}

/** The sources: rows 440 x 57 dp from 460, 100; seven on the screen. */
@Composable
private fun SourceList(model: SourcesModel) {
    val shown = model.shown
    Box(Modifier.offset(x = 460.dp, y = 100.dp).size(450.dp, 435.dp)) {
        shown.drop(model.first).take(SourcesModel.ROWS + 1).forEachIndexed { j, s ->
            val i = model.first + j
            SourceRow(s, focused = model.zone == SourcesZone.LIST && i == model.at, Modifier.offset(y = (57 * j).dp))
        }
    }
}

/** A source's row (also the player's Sources panel's, where [playing] marks the one on screen). */
@Composable
internal fun SourceRow(s: Source, focused: Boolean, modifier: Modifier, playing: Boolean = false) {
    val p = LocalPalette.current
    val light = p.appearance == Appearance.LIGHT
    val grow by animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "sourceGrow")
    val ink = if (focused) Color(0xFF1C1C1E) else p.text.copy(alpha = 0.95f)
    Box(
        modifier.size(440.dp, 54.dp)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(
                if (focused) {
                    Modifier.shadow(16.dp, RowShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.32f))
                        .background(Brush.verticalGradient(listOf(p.focusTop, p.focusBottom)), RowShape)
                } else {
                    Modifier.background(p.rowIdle, RowShape)
                },
            ),
    ) {
        // the resolution's pill
        Box(Modifier.offset(x = 13.dp, y = 5.dp).size(41.dp, 20.dp).background(pillColour(s.pill), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            PText(s.pill, if (s.pill == "4K" || s.pill == "SD") 13.5.sp else 11.sp, FontWeight.SemiBold, Color(0xFF111111), scaled = false)
        }
        PText(s.qualityName, 14.5.sp, if (focused) FontWeight.SemiBold else FontWeight.Normal, ink, Modifier.offset(x = 64.dp, y = 5.dp).width(240.dp))
        PText(s.size, 14.5.sp, FontWeight.Normal, ink, Modifier.offset(x = 305.dp, y = 5.dp).width(120.dp), align = TextAlign.End)
        // the coloured tags (five at most); the one playing leads with a blue Playing tag
        Row(Modifier.offset(x = 64.dp, y = 29.dp)) {
            if (playing) {
                Box(Modifier.padding(end = 4.dp).size(50.dp, 15.dp).background(p.selection, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    PText("PLAYING", 8.sp, FontWeight.Bold, Color.White, scaled = false)
                }
            }
            s.chips.take(if (playing) 4 else 5).forEach { c ->
                Box(Modifier.padding(end = 4.dp).size(42.dp, 15.dp).background(Color(c.colour), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    PText(c.label, 8.sp, FontWeight.SemiBold, if (c.dark) Color(0xFF111111) else Color(0xFFFEFEFE), scaled = false)
                }
            }
        }
        val status = when {
            s.warns -> if (focused || light) Color(0xFFB25000) else Color(0xFFE8C07A)
            s.cached == true -> if (focused || light) Color(0xFF248A3D) else Color(0xFF8FE3A5)
            else -> if (focused) Color(0xFF6E6E73) else p.text.copy(alpha = 0.6f)
        }
        PText(s.status, 12.sp, FontWeight.Medium, status, Modifier.offset(x = 300.dp, y = 29.dp).width(125.dp), align = TextAlign.End)
    }
}
