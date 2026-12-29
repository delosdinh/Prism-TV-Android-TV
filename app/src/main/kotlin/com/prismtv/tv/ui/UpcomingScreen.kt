package com.prismtv.tv.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.sync.UpcomingCalendar
import com.prismtv.core.sync.UpcomingCard
import com.prismtv.core.sync.UpcomingDay
import com.prismtv.design.components.PText
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.motion.growSpec
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.pictures.rememberPicture
import com.prismtv.tv.upcoming.UpcomingModel

// The skin's prismtv-upcoming.xml (tools/gen_upcoming.py), 1080p px halved into dp.
private val HEAD_X = 48.dp
private val LIST_X = 37.dp
private val LIST_TOP = 75.dp
private val STEP = 175.dp
private val PAD = 11.dp
private val COL_W = 150.dp
private val PIC_H = 84.5.dp
private val HEAD_H = 48.dp
private val SLOT_H = 124.dp
private const val ZOOM = 1.08f

/** The Upcoming calendar: what is coming for the shows you watch and your watchlist, by the day it airs. */
@Composable
fun UpcomingScreen(model: UpcomingModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
        PText("Upcoming", 28.sp, FontWeight.Bold, p.text, Modifier.offset(HEAD_X, 20.dp))
        PText("The shows you watch and your watchlist, by the day they air", 14.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(HEAD_X, 58.dp).width(600.dp))
        val words = if (model.loading) "Looking up what is dated…" else model.empty
        if (words.isNotEmpty()) PText(words, 16.sp, FontWeight.Medium, p.text, Modifier.offset(HEAD_X, 210.dp).width(750.dp))
        // the row of days, scrolled as a Kodi list (260 ms, cubic out) so the focused day stays on the screen
        val scroll by animateDpAsState(-STEP * model.first, tween(260, easing = FastOutSlowInEasing), label = "upcomingScroll")
        Box(Modifier.offset { IntOffset((LIST_X + scroll).roundToPx(), LIST_TOP.roundToPx()) }) {
            // the focused title's glow first, under every day (as Home's rows)
            model.days.forEachIndexed { i, day ->
                if (i >= model.first - 1 && i <= model.first + UpcomingModel.SHOWN) {
                    day.cards.take(UpcomingCalendar.SLOTS).forEachIndexed { n, c ->
                        key("glow", i, n) {
                            GlowUnder(
                                slotPicture(c), SLOT_GLOW, 400, i == model.at && model.slot == n + 1, COL_W, PIC_H, ZOOM,
                                Modifier.offset(STEP * i + PAD, PAD + HEAD_H + SLOT_H * n),
                            )
                        }
                    }
                }
            }
            model.days.forEachIndexed { i, day ->
                if (i >= model.first - 1 && i <= model.first + UpcomingModel.SHOWN) {
                    DayColumn(day, if (i == model.at) model.slot else 0, Modifier.offset(STEP * i + PAD, PAD))
                }
            }
        }
    }
}

/** One day: the stretch it opens, the day, up to three titles and "+N more". [slot]: the focused title, 0 for none. */
@Composable
private fun DayColumn(day: UpcomingDay, slot: Int, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.width(COL_W)) {
        PText(day.stretch.uppercase(), 11.sp, FontWeight.SemiBold, p.textSecondary, Modifier.width(COL_W))
        PText(day.label, 16.sp, FontWeight.SemiBold, p.text, Modifier.offset(y = 17.dp).width(COL_W))
        day.cards.take(UpcomingCalendar.SLOTS).forEachIndexed { n, c ->
            Slot(c, slot == n + 1, Modifier.offset(y = HEAD_H + SLOT_H * n))
        }
        if (day.cards.size > UpcomingCalendar.SLOTS) {
            val more = "+${day.cards.size - UpcomingCalendar.SLOTS} more"
            val on = slot == UpcomingCalendar.SLOTS + 1
            PText(if (on) "$more  ›" else more, 14.sp, FontWeight.Medium, if (on) p.selection else p.textSecondary, Modifier.offset(y = HEAD_H + SLOT_H * UpcomingCalendar.SLOTS).width(COL_W))
        }
    }
}

/** The picture a title's card shows. */
private fun slotPicture(c: UpcomingCard): String = c.title.landscape.ifEmpty { c.title.fanart }.ifEmpty { c.title.poster }

private val SLOT_GLOW by lazy { glowKind(COL_W, PIC_H, 8.dp, ZOOM) }

/** A title: its picture (lifting with Home's shadow, shine and ring when focused), its name and what airs. */
@Composable
private fun Slot(c: UpcomingCard, focused: Boolean, modifier: Modifier) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val sway = look.focusSway && !look.lite
    val grow by animateFloatAsState(if (focused) ZOOM else 1f, growSpec(focused, sway), label = "upcomingGrow")
    val lift = ((grow - 1f) / (ZOOM - 1f)).coerceIn(0f, 1f)
    val w = rememberWobble(focused, sway)
    val t = c.title
    val picture = rememberPicture(slotPicture(c), 400)
    val shade = glowShade(focused, slotPicture(c), SLOT_GLOW)
    val round = RoundedCornerShape(8.dp)
    Box(modifier.width(COL_W)) {
        Box(
            Modifier
                .size(COL_W, PIC_H)
                .wobble(w)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (3f + 22f * lift).dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = shade)
                    spotShadowColor = Color.Black.copy(alpha = shade)
                    // the launcher's lift: the focused card rises a little as it grows
                    translationY = -3.dp.toPx() * lift
                    shape = round
                    clip = false
                }
                .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), round) else Modifier)
                .clip(round)
                .background(Color(0xFF262A35))
                .drawWithContent {
                    drawContent()
                    if (lift > 0.01f && !look.lite) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f * lift), 0.45f to Color.Transparent))
                },
        ) {
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, this.size) }
        }
        PText(t.title, 14.sp, FontWeight.Medium, p.text, Modifier.offset(y = PIC_H + 5.dp).width(COL_W), raw = true)
        PText(c.airs, 12.sp, FontWeight.Normal, p.textSecondary, Modifier.offset(y = PIC_H + 21.dp).width(COL_W))
    }
}
