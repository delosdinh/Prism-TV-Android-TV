package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.ROW_GAP_DP
import com.prismtv.design.components.RowLook
import com.prismtv.design.components.SettingsRowView
import com.prismtv.tv.accounts.AccountsPage
import com.prismtv.tv.accounts.SignInPage
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.accounts.AccountsModel
import com.prismtv.tv.accounts.CardAction
import com.prismtv.tv.accounts.Service

// The add-on's Accounts page halved into dp (gen_accounts.py): the title 20 down; the Sync row 56 down, 34 high, three
// cards wide, All Accounts beside it; the cards 180 x 113, 10 apart, four to a row, centred, from 108 down; on a
// card its tile (36) at 13,12, its name 52 down, its line 73, what it is for 90; the tick at the top right.
private val CARD_W = 180.dp
private val CARD_H = 113.dp
private val GAP = 10.dp
private val GRID_W = CARD_W * 4 + GAP * 3
private val SYNC_TOP = 56.dp
private val SYNC_H = 34.dp
private val GRID_TOP = 108.dp

@Composable
fun AccountsScreen(model: AccountsModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    // the menu sees the page behind it
    GlassOver(
        open = model.menu != null,
        page = {
            SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
            Crossfade(model.page, animationSpec = tween(220), label = "accountsPage") { page ->
                when (page) {
                    AccountsPage.CARDS -> Cards(model)
                    AccountsPage.SYNC -> SyncPage(model)
                    AccountsPage.SIGN_IN -> model.signIn?.let { SignInView(it, model.signInAt) }
                }
            }
        },
        over = {
            AnimatedVisibility(model.menu != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                model.menu?.let { CardMenu(model.menuTitle, model.menuNote, it, model.menuAt) }
            }
        },
    )
}

@Composable
private fun Cards(model: AccountsModel) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.TopCenter) {
            PText("Accounts", 22.sp, FontWeight.Bold, p.text)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.width(GRID_W)) {
                Spacer(Modifier.height(SYNC_TOP))
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    WideRow("Sync", model.syncLine, model.at == AccountsModel.SYNC && model.menu == null, CARD_W * 3 + GAP * 2)
                    WideRow("All Accounts", "", model.at == AccountsModel.ALL && model.menu == null, CARD_W)
                }
                Spacer(Modifier.height(GRID_TOP - SYNC_TOP - SYNC_H))
                AccountsModel.SERVICES.chunked(AccountsModel.COLS).forEachIndexed { r, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        line.forEachIndexed { c, s ->
                            val i = r * AccountsModel.COLS + c
                            val (on, words) = model.state(s)
                            AccountCard(s, on, words, model.at == i && model.menu == null)
                        }
                    }
                    Spacer(Modifier.height(GAP))
                }
                Spacer(Modifier.height(4.dp))
                PText(
                    "Every account and key here belongs to this profile. Keys are your own: Prism TV has none built in.",
                    12.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth(), align = TextAlign.Center, maxLines = 2,
                )
            }
        }
    }
}

// The add-on's Sync page halved into dp (gen_accounts.py, prismtv-sync.xml): the title 20 down, its line 56; the rows
// 548 wide from 108 down (43 high, 1 over each other: here the Settings rows' 40 and 6); the note under them.
@Composable
private fun SyncPage(model: AccountsModel) {
    val p = LocalPalette.current
    val rows = model.syncRows()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.width(548.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(20.dp))
            PText("Sync", 22.sp, FontWeight.Bold, p.text)
            Spacer(Modifier.height(8.dp))
            PText(model.syncLine, 13.sp, FontWeight.Normal, p.textSecondary, maxLines = 2, align = TextAlign.Center)
            Spacer(Modifier.height(30.dp))
            val lit = model.menu == null
            SettingsRowView(RowLook("main", "Main source", value = model.mainLabel(), chevron = true), lit && model.syncAt == 0)
            rows.forEachIndexed { i, r ->
                Spacer(Modifier.height(ROW_GAP_DP.dp))
                val label = when {
                    !r.on -> "${r.name}: not signed in"
                    r.main -> "Send my progress to ${r.name} (main source: always)"
                    else -> "Send my progress to ${r.name}"
                }
                Box(Modifier.alpha(if (r.on && !r.main) 1f else 0.45f)) {
                    SettingsRowView(RowLook(r.id, label, toggle = r.send), lit && model.syncAt == i + 1)
                }
            }
            Spacer(Modifier.height(18.dp))
            PText(
                "Continue Watching, watched marks and the watchlist are read from the main source. “All accounts, combined” reads every signed-in account and keeps each title once, with its latest position. What you watch here is sent to every account switched on.",
                11.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth(), maxLines = 4,
            )
        }
    }
}

// The add-on's sign-in page halved into dp (prismtv-link.xml): the words 52 in from 75 down (380 wide: the heading,
// the steps, the code, the status), the buttons right under them (320 x 40, 7 apart); the code's white tile 320 dp
// at 560, 92 down, its QR code 280 inside, "Scan with your phone camera" under it.
@Composable
internal fun SignInView(page: SignInPage, at: Int) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 52.dp, top = 75.dp).width(380.dp)) {
            PText(page.heading, 26.sp, FontWeight.Bold, p.text, maxLines = 3)
            if (page.steps.isNotEmpty()) {
                Spacer(Modifier.height(15.dp))
                PText(page.steps, 14.sp, FontWeight.Normal, p.text, maxLines = 9, lineHeight = 20.sp)
            }
            if (page.code.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                PText(page.code, 44.sp, FontWeight.Bold, p.text, letterSpacing = 2.sp, scaled = false)
            }
            if (page.status.isNotEmpty()) {
                Spacer(Modifier.height(9.dp))
                PText(page.status, 14.sp, FontWeight.Medium, if (page.trouble) Color(0xFFFF453A) else Color(0xFF30D158))
            }
            Spacer(Modifier.height(22.dp))
            page.buttons.forEachIndexed { i, b ->
                GlassButton(b.label, null, i == at, Modifier.width(320.dp), height = 40.dp, textSize = 15.sp)
                Spacer(Modifier.height(7.dp))
            }
        }
        val qr = page.qr
        if (qr != null) {
            Column(Modifier.padding(start = 560.dp, top = 92.dp).width(320.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(320.dp).background(Color.White, RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(280.dp)) {
                        val cell = size.width / qr.size
                        val ink = Color(0xFF111111)
                        for (y in 0 until qr.size) {
                            for (x in 0 until qr.size) {
                                if (qr[x, y]) drawRect(ink, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                PText("Scan with your phone camera", 14.sp, FontWeight.Normal, p.textSecondary)
            }
        }
    }
}

/** The Sync row and All Accounts: a glass row with its name, a line on its right and a chevron; white in focus. */
@Composable
private fun WideRow(title: String, line: String, focused: Boolean, w: Dp) {
    val f = glassFocus(LocalLook.current.glassLook)
    val grow by animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "wide")
    val ink = if (focused) f.text else glassText()
    val shape = RoundedCornerShape(SYNC_H / 2)
    Box(
        Modifier
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .size(w, SYNC_H)
            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape) else Modifier.glass(shape)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 15.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            PText(title, 14.sp, FontWeight.SemiBold, ink)
            Spacer(Modifier.weight(1f))
            if (line.isNotEmpty()) PText(line, 12.sp, FontWeight.Medium, ink.copy(alpha = 0.8f), Modifier.padding(start = 10.dp))
            PIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, ink.copy(alpha = 0.8f), 18.dp, Modifier.padding(start = 4.dp))
        }
    }
}

/** A service's card: its tile, name, state and part; a tick once set up; white and grown in focus. */
@Composable
private fun AccountCard(s: Service, on: Boolean, words: String, focused: Boolean) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "card")
    val w = rememberWobble(focused, look.focusSway && !look.lite)
    val shape = RoundedCornerShape(16.dp)
    val name = if (focused) f.text else glassText()
    val line = if (focused) Color(0xFF3A3A3C) else glassText().copy(alpha = 0.8f)
    val part = if (focused) Color(0xFF6E6E73) else glassText().copy(alpha = 0.5f)
    Box(
        Modifier
            .wobble(w, shift = 5f, tilt = 5f, bump = 6f)
            .graphicsLayer { scaleX = grow; scaleY = grow; shadowElevation = if (focused) 18.dp.toPx() else 0f; this.shape = shape }
            .size(CARD_W, CARD_H)
            .then(if (focused) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape) else Modifier.glass(shape)),
    ) {
        LetterTile(s.letter, Color(0xFF000000 or s.colour), 36.dp, Modifier.offset(13.dp, 12.dp))
        if (on) PIcon(Icons.Rounded.Check, if (focused) Color(0xFF1C1C1E) else glassText().copy(alpha = 0.9f), 15.dp, Modifier.align(Alignment.TopEnd).offset((-14).dp, 14.dp))
        Column(Modifier.padding(start = 13.dp, end = 13.dp, top = 54.dp)) {
            PText(s.name, 15.5.sp, FontWeight.SemiBold, name)
            PText(words, 12.sp, FontWeight.Medium, line, Modifier.padding(top = 2.dp))
            PText(s.role, 12.sp, FontWeight.Normal, part, Modifier.padding(top = 1.dp))
        }
    }
}

/** A service's tile: its letter on its colour (the add-on's own tiles; no service's logo). */
@Composable
private fun LetterTile(letter: String, colour: Color, size: Dp, modifier: Modifier) {
    Box(
        modifier.size(size).background(Brush.verticalGradient(listOf(colour, colour.copy(red = colour.red * 0.8f, green = colour.green * 0.8f, blue = colour.blue * 0.8f))), RoundedCornerShape(size * 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        PText(letter, (size.value * 0.55f).sp, FontWeight.Bold, Color.White.copy(alpha = 0.96f), scaled = false)
    }
}

/** A menu in a pop-up: its name, a note when it has one, then a row for each (nine at most on the screen); Back closes it. */
@Composable
internal fun CardMenu(title: String, note: String, items: List<CardAction>, at: Int) {
    val p = LocalPalette.current
    val f = glassFocus(LocalLook.current.glassLook)
    val shown = 9
    val first = (at - shown / 2).coerceIn(0, (items.size - shown).coerceAtLeast(0))
    val wide = items.any { it.label.length > 34 }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(if (wide) 520.dp else 340.dp).glass(RoundedCornerShape(22.dp), material = MaterialDesign.FROSTED, shadow = true).padding(12.dp),
        ) {
            PText(title, 17.sp, FontWeight.Bold, p.text, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), align = TextAlign.Center)
            if (note.isNotEmpty()) {
                PText(note, 12.5.sp, FontWeight.Normal, p.textSecondary, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 10.dp), maxLines = 6, align = TextAlign.Center)
            }
            items.drop(first).take(shown).forEachIndexed { j, a ->
                val on = first + j == at
                Box(
                    Modifier.fillMaxWidth().height(38.dp)
                        .then(if (on) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(12.dp)) else Modifier)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    PText(a.label, 14.sp, FontWeight.Medium, if (on) f.text else p.text)
                }
            }
        }
    }
}
