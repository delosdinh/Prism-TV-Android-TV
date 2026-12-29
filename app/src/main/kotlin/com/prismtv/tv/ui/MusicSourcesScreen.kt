package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.Appearance
import com.prismtv.design.components.PText
import com.prismtv.design.components.RowShape
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.music.MusicSourcesModel
import com.prismtv.tv.pictures.rememberPicture

/**
 * The music's "Play from…" page as the Kodi skin draws it (prismtv-musicsources.xml, 1080p px / 2 = dp): on the
 * Settings background, the song's name at the top and "N of M" at the right; the cover at the left with the artist and
 * album, the focused source's lines and how many sources have the song; the sources on the right as the films' rows,
 * each with its add-on's name, Playing for the one heard now, its quality tags and what it sends.
 */
@Composable
fun MusicSourcesScreen(model: MusicSourcesModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val song = model.shown ?: return
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        // the song's name (pt_tvtitle at 120, 40, 1680 x 60 px) and "2 of 5" (pt_small, 50 %, right at 1820)
        PText(song.title, 19.sp, FontWeight.SemiBold, p.text.copy(alpha = 0.9f), Modifier.offset(x = 60.dp, y = 20.dp).width(840.dp).height(30.dp).padding(top = 4.dp), align = TextAlign.Center, raw = true)
        PText(model.counter, 13.5.sp, FontWeight.Medium, p.text.copy(alpha = 0.5f), Modifier.offset(x = 750.dp, y = 20.dp).width(160.dp).height(30.dp).padding(top = 7.dp), align = TextAlign.End)
        // left: the cover (380 px, centred on 460), the artist and album, the focused source, the count
        CoverPicture(rememberPicture(song.art.takeIf { it.isNotEmpty() }, 400), 135.dp, 103.dp, 190.dp)
        PText(model.line, 15.5.sp, FontWeight.SemiBold, p.text, Modifier.offset(x = 65.dp, y = 306.dp).width(330.dp), maxLines = 1, align = TextAlign.Center)
        val r = model.focused
        val lines = if (r == null) "" else listOf(r.name, r.details).filter { it.isNotEmpty() }.joinToString("\n")
        PText(lines, 12.sp, FontWeight.Medium, p.text.copy(alpha = 0.65f), Modifier.offset(x = 75.dp, y = 334.dp).width(310.dp).height(115.dp), maxLines = 7, align = TextAlign.Center, lineHeight = 16.sp)
        PText(model.summary, 12.sp, FontWeight.Medium, p.text.copy(alpha = 0.55f), Modifier.offset(x = 65.dp, y = 465.dp).width(330.dp), align = TextAlign.Center)
        // right: the sources, 440 x 52 dp rows every 57 dp from 460, 100
        Box(Modifier.offset(x = 460.dp, y = 100.dp).size(450.dp, 435.dp)) {
            model.rows.drop(model.first).take(MusicSourcesModel.ROWS).forEachIndexed { j, row ->
                MusicSourceRow(row, focused = model.first + j == model.at, Modifier.offset(y = (57 * j).dp))
            }
        }
    }
}

/** A source's row: line 1 the add-on and Playing; line 2 its tags (two at most) and its codec, bits and rate. */
@Composable
private fun MusicSourceRow(row: MusicSourcesModel.Row, focused: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val light = p.appearance == Appearance.LIGHT
    val grow by animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "musicSourceGrow")
    val ink = if (focused) Color(0xFF1C1C1E) else p.text.copy(alpha = 0.95f)
    val sub = if (focused) Color(0xFF6E6E73) else p.text.copy(alpha = 0.6f)
    Box(
        modifier.size(440.dp, 52.dp)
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
        PText(row.name, 14.5.sp, if (focused) FontWeight.SemiBold else FontWeight.Normal, ink, Modifier.offset(x = 13.dp, y = 6.dp).width(320.dp), maxLines = 1, raw = true)
        if (row.playing) {
            val ok = if (focused || light) Color(0xFF248A3D) else Color(0xFF8FE3A5)
            PText("Playing", 14.5.sp, FontWeight.Normal, ok, Modifier.offset(x = 340.dp, y = 6.dp).width(85.dp), align = TextAlign.End)
        }
        Row(Modifier.offset(x = 13.dp, y = 29.dp)) {
            row.tags.forEach { (label, colour) ->
                Box(Modifier.padding(end = 4.dp).size(118.dp, 15.dp).background(Color(colour), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    PText(label, 9.sp, FontWeight.SemiBold, Color(0xFFFEFEFE), scaled = false)
                }
            }
        }
        PText(row.stream.detail, 12.sp, FontWeight.Medium, sub, Modifier.offset(x = 260.dp, y = 29.dp).width(165.dp), maxLines = 1, align = TextAlign.End)
    }
}
