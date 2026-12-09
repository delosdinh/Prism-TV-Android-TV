package com.prismtv.tv.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassLook
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.GlassButton
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.motion.FocusMotion
import com.prismtv.design.motion.rememberWobble
import com.prismtv.design.motion.wobble
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.home.HomeArea
import com.prismtv.tv.home.HomeModel
import kotlinx.coroutines.delay

// The Kodi skin's Home at 1080p, halved into dp (gen_skin.py): the bar 86 px down, 64 high, its tabs 50 high and
// 4 apart, centred 96 px left of the middle; the right capsule ends 60 px from the right; the Spotlight's words
// 110 px in, its buttons 766 px down, 60 high, 16 apart.
private val BAR_TOP = 43.dp
private val BAR_H = 32.dp
private val BAR_PAD = 3.5.dp
private val TAB_H = 25.dp
private val TAB_GAP = 2.dp
private val BAR_SHIFT = (-48).dp
private val CAPSULE_RIGHT = 30.dp
private val HERO_X = 55.dp
private val BUTTONS_TOP = 383.dp
private val BUTTON_H = 30.dp

/** Home (build step 1): the picture with its shades, the hub bar, the right capsule and the Spotlight. */
@Composable
fun HomeScreen(model: HomeModel, active: Boolean, backdrop: Backdrop, ccOpen: Boolean = false) {
    val env = LocalEnv.current
    val look = LocalLook.current
    // the Spotlight turns every 9 s while Home is in front; any move restarts the wait
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var since = FocusMotion.now()
        while (true) {
            delay(500)
            if (model.turn(FocusMotion.now(), since)) since = FocusMotion.now()
        }
    }
    val spot = model.spotlight[model.spotAt]
    Box(Modifier.fillMaxSize()) {
        PicturePage(backdrop, env.backdrops.getOrNull(model.pinnedPicture ?: spot.picture), moving = active && look.backdropMotion && !look.lite)
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            // the skin fades the whole bar (tabs and capsule, group 9100) out in 200 ms while the Control Centre is
            // open: its own line (time, date, Settings, profile) takes the capsule's place
            val shown by animateFloatAsState(if (ccOpen) 0f else 1f, tween(200), label = "barShown")
            if (shown > 0.01f) Box(Modifier.alpha(shown)) {
                HubBar(model, ccOpen)
                RightCapsule(focused = !ccOpen && model.area == HomeArea.CAPSULE, clock = env.clock)
            }
            Spotlight(model)
        }
    }
}

@Composable
private fun HubBar(model: HomeModel, ccOpen: Boolean) {
    val hubs = model.hubs
    val onBar = model.area == HomeArea.BAR && !ccOpen
    Box(Modifier.fillMaxWidth().padding(top = BAR_TOP), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .offset(x = BAR_SHIFT)
                .height(BAR_H)
                .glass(RoundedCornerShape(BAR_H / 2), role = GlassRole.BAR, shadow = true)
                .padding(BAR_PAD),
            horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            hubs.forEachIndexed { i, hub ->
                val focused = onBar && i == model.barAt
                val active = !onBar && i == model.barAt
                if (hub.id == HomeModel.SEARCH) {
                    Box(Modifier.width(1.dp).height(13.dp).background(glassText(GlassRole.BAR).copy(alpha = 0.35f)))
                    Spacer(Modifier.width(6.dp))
                    Tab(null, focused, active)
                } else {
                    Tab(hub.title, focused, active)
                }
            }
        }
    }
}

@Composable
private fun Tab(title: String?, focused: Boolean, active: Boolean) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "tab")
    val w = rememberWobble(focused, look.focusSway)
    // The skin (PTNavCol): focused, the appearance's focused text on the bright pill; the open hub, Apple's blue
    // (light on light glass, dark on the rest; Trung, 9 Dec 2026: "the text of the selected tab" blue, as in Kodi)
    val ink = when {
        focused -> f.text
        active -> if (look.glassLook == GlassLook.LIGHT) AppleBlue.Light else AppleBlue.Dark
        else -> glassText(GlassRole.BAR)
    }
    val shape = RoundedCornerShape(TAB_H / 2)
    Box(
        Modifier
            .wobble(w, shift = 4f, tilt = 0f, bump = 5f)
            .height(TAB_H)
            .widthIn(min = TAB_H)
            .clip(shape)
            .then(if (active) Modifier.background(glassText(GlassRole.BAR).copy(alpha = 0.14f)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (lit > 0.01f) {
            Box(Modifier.matchParentSize().alpha(lit).background(Brush.verticalGradient(listOf(f.top, f.bottom))))
        }
        if (title == null) {
            PIcon(Icons.Rounded.Search, ink, 16.dp)
        } else {
            PText(title, 13.5.sp, FontWeight.Medium, ink, Modifier.padding(horizontal = 14.dp))
        }
    }
}

/** The right capsule: the time, the alerts bell and the profile picture. On Kodi it is where the Control Centre opens. */
@Composable
private fun RightCapsule(focused: Boolean, clock: () -> String) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val f = glassFocus(look.glassLook)
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "capsule")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "capsuleLit")
    val ink = if (focused) f.text else glassText(GlassRole.BAR)
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(5_000)
        }
    }
    val shape = RoundedCornerShape(BAR_H / 2)
    Box(Modifier.fillMaxWidth().padding(top = BAR_TOP, end = CAPSULE_RIGHT), contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .graphicsLayer { scaleX = grow; scaleY = grow }
                .height(BAR_H)
                .glass(shape, role = GlassRole.BAR, shadow = true),
            contentAlignment = Alignment.Center,
        ) {
            if (lit > 0.01f) {
                Box(Modifier.matchParentSize().alpha(lit).background(Brush.verticalGradient(listOf(f.top, f.bottom)), shape))
            }
            Row(Modifier.padding(start = 10.dp, end = 4.5.dp), verticalAlignment = Alignment.CenterVertically) {
                PText(time, 13.5.sp, FontWeight.Medium, ink, Modifier.widthIn(min = 52.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.width(9.dp))
                PIcon(Icons.Rounded.Notifications, ink, 15.dp)
                Spacer(Modifier.width(9.dp))
                Box(
                    Modifier
                        .size(23.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.95f), p.accent.copy(alpha = 0.7f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    PIcon(Icons.Rounded.Person, Color.White, 16.dp)
                }
            }
        }
    }
}

@Composable
private fun Spotlight(model: HomeModel) {
    val spot = model.spotlight[model.spotAt]
    val on = model.area == HomeArea.SPOTLIGHT
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .padding(start = HERO_X)
                .align(Alignment.TopStart)
                .offset(y = BUTTONS_TOP - 118.dp)
                .widthIn(max = 520.dp),
        ) {
            PText(spot.title, 48.sp, FontWeight.Bold, Color.White, shadow = true, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(6.dp))
            PText(spot.line, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.82f), shadow = true)
        }
        Row(
            Modifier.padding(start = HERO_X, top = BUTTONS_TOP),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton("Play", Icons.Rounded.PlayArrow, on && model.buttonAt == 0, Modifier.widthIn(min = 85.dp), height = BUTTON_H, textSize = 13.5.sp)
            GlassButton("More Info", Icons.Rounded.Info, on && model.buttonAt == 1, Modifier.widthIn(min = 93.dp), height = BUTTON_H, textSize = 13.5.sp)
        }
        if (model.spotlight.size > 1) {
            PageDots(model.spotlight.size, model.spotAt, Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp))
        }
    }
}

/**
 * The Spotlight's page dots, the launcher's (its HomeScreen PageDots; Trung, 9 Dec 2026: "the spotlight on the
 * launcher is better"): centred 28 dp above the foot, 7 dp dots 7 dp apart, white at 42 %; the title on show is a
 * capsule 18 dp wide at 95 %, which grows out of its dot and draws back into it as the Spotlight turns.
 */
@Composable
private fun PageDots(count: Int, index: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == index) 18.dp else 7.dp, label = "dot")
            Box(Modifier.size(w, 7.dp).background(Color.White.copy(alpha = if (i == index) 0.95f else 0.42f), CircleShape))
        }
    }
}
