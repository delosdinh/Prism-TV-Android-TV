package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.MenuOpen
import androidx.compose.material.icons.rounded.MicExternalOn
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.browse.MenuPlace
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.menu.MenuFace
import com.prismtv.tv.menu.PopMenuModel

/**
 * Prism TV's own menu (the skin's DialogContextMenu.xml, 1080p px / 2): a glass panel 276 dp wide of the bar's glass,
 * 6 dp of padding, rows 31 dp high with a symbol then the words, the focused row a pill of the menu's focus colour
 * a little larger, a removing row in red, one marking something watched in green: FF7B7D and 70DF8C on Dark's and Balanced's glass, pastel pink FFB8BE and mint A8F3C4 on Clear Glass, C23D3B and 207C38 on Light's pale glass (Kodi 0.99.152, his picks). The screen behind dims by 38 %. Under, over or beside the card that
 * opened it ([MenuPlace]), else in the middle. It fades in and out in place (160 ms).
 */
@Composable
fun PopMenuView(model: PopMenuModel) {
    // a sub-menu opened over a list that stays (the Kodi skin's 0.99.139): the list as it was, under it; the sub-menu
    // fades in over it as a menu does (160 ms) and its dim lies over the list
    val under = model.beneath
    if (under != null) {
        if (under.sheet) SheetPanel(under.heading, under.note, under.rows.map { it.words }, under.at) else MenuPanel(under)
    }
    val come = remember(under) { Animatable(if (under != null) 0f else 1f) }
    LaunchedEffect(under) { come.animateTo(1f, tween(160)) }
    Box(Modifier.fillMaxSize().then(if (under != null) Modifier.graphicsLayer { alpha = come.value } else Modifier)) {
        if (model.sheet) ActionSheet(model) else MenuPanel(model.face)
    }
}

/** One menu: its dim over the screen and its panel, by what opened it (else in the middle). */
@Composable
private fun MenuPanel(face: MenuFace) {
    // the Menu colour's glass (Settings › Appearance › Menu colour; looks.py MENU_TABLE), its words and its focused
    // row: the skin's PTMenuFocus, a soft pill (black 22 % on pale glass, else white or the Balanced lilac at 18 %)
    val menu = rememberMenuGlass()
    val ink = menu.ink
    val focus = menu.focus
    val rows = face.rows
    val shown = minOf(rows.size, MenuPlace.MOST_ROWS)
    val first = (face.at - shown + 1).coerceAtLeast(0).coerceAtMost((rows.size - shown).coerceAtLeast(0))
    val head = if (face.heading.isNotEmpty()) HEAD_H else 0f
    val note = face.note
    val wide = if (note.isNotEmpty()) NOTE_W else if (face.wide) LIST_W else MenuPlace.MENU_W
    val tall = MenuPlace.height(rows.size) + head
    val place = face.place
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = MENU_SCREEN_DIM))) {
        val x = place?.x ?: ((MenuPlace.SCREEN_W - wide) / 2)
        val y = when (place?.mode) {
            MenuPlace.Mode.BELOW -> place.y
            MenuPlace.Mode.ABOVE -> place.y - tall
            MenuPlace.Mode.BESIDE -> place.y - tall / 2
            null -> null
        }
        Box(
            if (y != null) Modifier.offset(x = x.dp, y = y.dp) else Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(wide.dp)
                    .then(menu.place)
                    .glass(RoundedCornerShape(20.dp), role = GlassRole.BAR, shadow = true, tint = menu.tint, veil = menu.veil, pictureFilter = menu.picture, pictureFirst = menu.lift)
                    .padding(MenuPlace.PAD.dp),
            ) {
                if (head > 0f) {
                    PText(
                        face.heading, 13.sp, FontWeight.Bold, ink,
                        Modifier.fillMaxWidth().height(HEAD_H.dp).padding(horizontal = 12.dp, vertical = 7.dp), align = TextAlign.Start,
                    )
                }
                if (note.isNotEmpty()) {
                    PText(
                        note, 12.5.sp, FontWeight.Normal, ink.copy(alpha = 0.88f),
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), maxLines = 16, lineHeight = 17.sp,
                    )
                }
                rows.drop(first).take(shown).forEachIndexed { j, r ->
                    val on = first + j == face.at
                    val grow by animateFloatAsState(if (on) 1.03f else 1f, tween(160), label = "menuRow")
                    val colour = if (r.red) menu.red else if (r.green) menu.green else ink
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(MenuPlace.ROW_H.dp)
                            .graphicsLayer {
                                scaleX = grow
                                scaleY = grow
                            }
                            .then(if (on) Modifier.background(focus, RoundedCornerShape(50)) else Modifier)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = symbolOf(r.symbol)
                        val face = r.avatar
                        if (face != null) {
                            // a profile: its picture (the launcher's Prism avatar), else the plain one on the glass
                            if (hasAvatar(face)) AvatarDisc(face, 21.dp)
                            else Box(Modifier.size(21.dp).background(ink.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                                PIcon(Icons.Rounded.Person, ink, 14.dp)
                            }
                            Spacer(Modifier.width(9.dp))
                        } else if (icon != null) {
                            PIcon(icon, colour, 15.dp)
                            Spacer(Modifier.width(9.dp))
                        }
                        // a row longer than the menu (a language with longer words) scrolls while it has the focus
                        PText(
                            r.words, 12.5.sp, FontWeight.Medium, colour,
                            Modifier.weight(1f).then(if (on) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier), maxLines = 1,
                        )
                        if (r.note.isNotEmpty()) {
                            PText(r.note, 11.5.sp, FontWeight.Normal, colour.copy(alpha = 0.6f), Modifier.padding(start = 8.dp), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * A short pick list (the add-on's menus.pick, his design page's action sheet; gen_dialogs.sheet, 1080p px / 2): a
 * Frosted panel 318 dp wide with 32 dp corners, the heading in the middle (15.5 sp) and a line under it (12 sp), then
 * one full-width button per choice, 278 x 44 dp and 8 dp apart: glass at rest, the bright surface in focus. The screen
 * dims by 35 %; it opens from 90 % of its size (200 ms).
 */
@Composable
private fun ActionSheet(model: PopMenuModel) = SheetPanel(model.heading, model.note, model.rows.map { it.words }, model.at)

/**
 * The action sheet's panel (the design page's menus.pick): a heading, a few words under it and plain buttons, on frosted
 * glass in the middle over a dimmed page, growing in from 90 %. Other pop-ups that ask one thing (the update) use it too.
 */
@Composable
fun SheetPanel(heading: String, note: String, words: List<String>, at: Int, noteLines: Int = 3) {
    val p = LocalPalette.current
    val appear = remember { Animatable(0.9f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(200, easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f))) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .graphicsLayer {
                    scaleX = appear.value
                    scaleY = appear.value
                }
                .width(SHEET_W.dp)
                .glass(RoundedCornerShape(32.dp), material = MaterialDesign.FROSTED, shadow = true)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText(heading, 15.5.sp, FontWeight.Medium, p.text, Modifier.fillMaxWidth().height(22.dp), align = TextAlign.Center)
            Spacer(Modifier.height(3.dp))
            PText(
                note, 12.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().heightIn(min = 16.dp),
                align = TextAlign.Center, maxLines = noteLines, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(12.dp))
            words.forEachIndexed { i, w ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                GlassButton(w, null, focused = i == at, modifier = Modifier.width(SHEET_BTN_W.dp), height = 44.dp, textSize = 14.5.sp)
            }
        }
    }
}

private const val SHEET_W = 318f
private const val SHEET_BTN_W = 278f

private const val HEAD_H = 32f
private const val NOTE_W = 440f

/** A list of long lines (an Upcoming day's titles). */
private const val LIST_W = 360f

/** The nearest of Google's Material Symbols that Compose ships, by the add-on's symbol names. */
private fun symbolOf(name: String?): ImageVector? = when (name) {
    "play_arrow" -> Icons.Rounded.PlayArrow
    "replay" -> Icons.Rounded.Replay
    "folder_open" -> Icons.Rounded.FolderOpen
    "info" -> Icons.Rounded.Info
    "notes" -> Icons.Rounded.Subject
    "movie" -> Icons.Rounded.Movie
    "bookmark_add" -> Icons.Rounded.BookmarkAdd
    "do_not_disturb_on" -> Icons.Rounded.DoNotDisturbOn
    "star" -> Icons.Rounded.Star
    "visibility_off" -> Icons.Rounded.VisibilityOff
    "history" -> Icons.Rounded.History
    "check_circle" -> Icons.Rounded.CheckCircle
    "radio_button_unchecked" -> Icons.Rounded.RadioButtonUnchecked
    "done_all" -> Icons.Rounded.DoneAll
    "tv" -> Icons.Rounded.Tv
    "delete" -> Icons.Rounded.Delete
    "playlist_play" -> Icons.Rounded.PlaylistPlay
    "lyrics" -> Icons.Rounded.Lyrics
    "smart_display" -> Icons.Rounded.SmartDisplay
    "queue_music" -> Icons.Rounded.QueueMusic
    "playlist_add" -> Icons.Rounded.PlaylistAdd
    "add_circle" -> Icons.Rounded.AddCircle
    "favorite" -> Icons.Rounded.FavoriteBorder
    "music_video" -> Icons.Rounded.Album
    "mic_external_on" -> Icons.Rounded.MicExternalOn
    "sensors" -> Icons.Rounded.Sensors
    "live_tv" -> Icons.Rounded.LiveTv
    "link" -> Icons.Rounded.Link
    "vpn_key" -> Icons.Rounded.VpnKey
    "refresh" -> Icons.Rounded.Refresh
    "extension" -> Icons.Rounded.Extension
    "tune" -> Icons.Rounded.Tune
    "view_carousel" -> Icons.Rounded.ViewCarousel
    "person_add" -> Icons.Rounded.PersonAdd
    "manage_accounts" -> Icons.Rounded.ManageAccounts
    "edit" -> Icons.Rounded.Edit
    "face" -> Icons.Rounded.Face
    "sync" -> Icons.Rounded.Sync
    "dashboard_customize" -> Icons.Rounded.DashboardCustomize
    "grid_view" -> Icons.Rounded.GridView
    "arrow_forward" -> Icons.Rounded.ArrowForward
    "arrow_upward" -> Icons.Rounded.ArrowUpward
    "arrow_downward" -> Icons.Rounded.ArrowDownward
    "menu_open" -> Icons.Rounded.MenuOpen
    "place" -> Icons.Rounded.Place
    "search" -> Icons.Rounded.Search
    else -> null
}
