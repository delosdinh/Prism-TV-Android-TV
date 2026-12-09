package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.NetworkWifi1Bar
import androidx.compose.material.icons.rounded.NetworkWifi3Bar
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.cc.NetState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The Kodi skin's Control Centre (gen_skin.control_centre; 1080p px / 2 = dp): a column 430 px wide at x 1430, its
// right edge the capsule's; the line above on the bar's own line (the profile picture 60 px); then, 20 px apart,
// Power (205 x 204) beside the network pill over Do Not Disturb (205 x 92), Phone beside Sleep Timer, four circles
// of 92 px with their caption under them.
private val CC_X = 715.dp
private val CC_W = 215.dp
private val GAP = 10.dp
private val ROW = 46.dp
private val COL = 102.5.dp
private val BIG = 102.dp
private val CIRCLE = 46.dp
private val BANNER_TOP = 44.dp
private val FACE = 30.dp
private val CC_TOP = BANNER_TOP + FACE + GAP
private val SECOND_TOP = CC_TOP + BIG + GAP
private val CIRCLES_TOP = SECOND_TOP + ROW + GAP

/** Watch Party's wide pill under the circles and their caption (the skin's circles block, 126 px, then 20 px). */
private val PARTY_TOP = CIRCLES_TOP + 63.dp + GAP

/** The skin's colours for a thing that is on: blue; Do Not Disturb purple, Sleep Timer orange (0.99.19). */
private val BLUE = Color(0xFF3088FF)
private val PURPLE = Color(0xFF7D7AFF)
private val ORANGE = Color(0xFFFF9F0A)
private val RED = Color(0xFFFF453A)

/** The skin's ds_ccdim: near-black at 45 % (Balanced, Dark), 30 % in Light (the launcher's, measured, 0.99.25). */
private fun ccDim(dark: Boolean) = Color(0xFF1B1C21).copy(alpha = if (dark) 0x73 / 255f else 0x4D / 255f)

/** Its slide in: from 30 dp right and 10 dp up, 240 ms, cubic out (the skin's 60,-20 px). */
private val CUBIC_OUT = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

@Composable
fun ControlCentreScreen(model: ControlCentreModel, clock: () -> String) {
    val p = LocalPalette.current
    val dim = ccDim(p.isDark)
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(240, easing = CUBIC_OUT)) }
    // the network and the Sleep Timer's minutes, looked at again while it is open
    var minute by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            model.refreshNetwork()
            minute++
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(dim))
        // its glass sees the page behind it (GlassOver in PrismRoot)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = (1f - t.value) * 30.dp.toPx()
                    translationY = (1f - t.value) * (-10).dp.toPx()
                },
        ) {
            Banner(model, clock, dim)
            Grid(model, dim, minute)
        }
    }
}

/** The line above: the time and the full date, Prism TV's Settings (a small round button), the profile picture. */
@Composable
private fun Banner(model: ControlCentreModel, clock: () -> String, dim: Color) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    var time by remember { mutableStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = clock()
            delay(5_000)
        }
    }
    val date = remember(time) { SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date()) }
    val faceX = CC_X + CC_W - FACE
    val setX = faceX - 6.dp - 24.dp
    // the words end beside the button; a long date grows to the left
    Row(
        Modifier.offset(x = setX - 7.dp - 230.dp, y = BANNER_TOP).width(230.dp).height(FACE),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PText(time, 15.sp, FontWeight.SemiBold, Color.White, shadow = true)
        PText(date, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.70f), shadow = true)
    }
    val setFocused = model.focus == CcItem.SETTINGS
    Lit(setFocused, Modifier.offset(x = setX, y = BANNER_TOP + 3.dp).size(24.dp), CircleShape, dim) {
        PIcon(Icons.Rounded.Tune, if (setFocused) f.text else glassText(), 13.dp)
    }
    val faceFocused = model.focus == CcItem.PROFILE
    val grow by animateFloatAsState(if (faceFocused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "face")
    Box(
        Modifier
            .offset(x = faceX, y = BANNER_TOP)
            .size(FACE)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(if (faceFocused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .padding(if (faceFocused) 3.dp else 0.dp)
            .glass(CircleShape, veil = dim),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(Icons.Rounded.Person, glassText(), 20.dp)
    }
}

@Composable
private fun Grid(model: ControlCentreModel, dim: Color, minute: Int) {
    val net = model.net
    val right = CC_X + COL + GAP

    // Power: two pills tall, its symbol over its name
    Lit(model.focus == CcItem.POWER, Modifier.offset(CC_X, CC_TOP).size(COL, BIG), RoundedCornerShape(26.dp), dim) { focused ->
        val ink = inkOf(focused)
        Box(Modifier.fillMaxSize()) {
            PIcon(Icons.Rounded.PowerSettingsNew, ink, 46.dp, Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
            PText("Power", 12.sp, FontWeight.Medium, ink, Modifier.align(Alignment.TopCenter).padding(top = 77.dp))
        }
    }
    Pill(
        model.focus == CcItem.NETWORK, right, CC_TOP, dim,
        icon = when {
            net.kind == NetState.Kind.ETHERNET -> Icons.Rounded.SettingsEthernet
            net.kind == NetState.Kind.NONE -> Icons.Rounded.WifiOff
            net.bars >= 3 -> Icons.Rounded.Wifi
            net.bars == 2 -> Icons.Rounded.NetworkWifi3Bar
            else -> Icons.Rounded.NetworkWifi1Bar
        },
        on = net.connected, tint = BLUE, line1 = net.title, line2 = net.subtitle,
    )
    Pill(model.focus == CcItem.DND, right, CC_TOP + ROW + GAP, dim, Icons.Rounded.DarkMode, model.dnd, PURPLE, "Do Not", "Disturb", both = true)
    Pill(model.focus == CcItem.PHONE, CC_X, SECOND_TOP, dim, Icons.Rounded.PhoneIphone, false, BLUE, "Phone", "Off")
    val left = remember(minute, model.sleepEnds) { model.sleepLeft() }
    Pill(
        model.focus == CcItem.SLEEP, right, SECOND_TOP, dim, Icons.Rounded.Timer, left > 0, ORANGE,
        "Sleep", if (left > 0) "$left min" else "Off",
    )

    val circles = listOf(
        CcItem.REFRESH to Icons.Rounded.Refresh,
        CcItem.SOUNDS to (if (model.sounds) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff),
        CcItem.SAVER to Icons.Rounded.Landscape,
        CcItem.ANDROID to Icons.Rounded.Settings,
    )
    circles.forEachIndexed { i, (item, icon) ->
        val focused = model.focus == item
        val mute = item == CcItem.SOUNDS && !model.sounds
        Lit(
            focused, Modifier.offset(CC_X + 0.5.dp + (CIRCLE + GAP) * i, CIRCLES_TOP).size(CIRCLE), CircleShape, dim,
            fill = if (focused && mute) RED else null,
        ) { f ->
            val ink = when {
                mute && f -> Color.White
                mute -> RED
                else -> inkOf(f)
            }
            PIcon(icon, ink, 20.dp)
        }
    }
    val hint = model.hint
    PText(
        hint.orEmpty(), 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.70f),
        Modifier.offset(CC_X, CIRCLES_TOP + CIRCLE + 4.dp).width(CC_W).alpha(if (hint != null) 1f else 0f),
        align = TextAlign.Center, shadow = true,
    )
    // Watch Party: its symbol blue and its second line the code and how many watch while a party is on
    val party = model.party
    Pill(
        model.focus == CcItem.PARTY, CC_X, PARTY_TOP, dim, Icons.Rounded.Groups, party != null, BLUE,
        "Watch Party", party ?: "Join with a code", width = CC_W,
    )
}

/** Dark words on the bright focus, the glass's ink at rest. */
@Composable
private fun inkOf(focused: Boolean): Color = if (focused) glassFocus(LocalLook.current.glassLook).text else glassText()

/**
 * A pill of the grid (gen_skin._cc_pill): its symbol at the left, its words beside it (one line in the middle, or a
 * name over its state). While its thing is on the symbol is in [tint]; in focus, white on a disc of [tint].
 */
@Composable
private fun Pill(
    focused: Boolean,
    x: Dp,
    y: Dp,
    dim: Color,
    icon: ImageVector,
    on: Boolean,
    tint: Color,
    line1: String,
    line2: String,
    both: Boolean = false,
    width: Dp = COL,
) {
    Lit(focused, Modifier.offset(x, y).size(width, ROW), RoundedCornerShape(18.dp), dim) { f ->
        val ink = inkOf(f)
        Box(Modifier.fillMaxSize()) {
            if (f && on) Box(Modifier.offset(7.dp, 10.dp).size(26.dp).clip(CircleShape).background(tint))
            PIcon(
                icon,
                when {
                    f && on -> Color.White
                    on -> tint
                    else -> ink
                },
                20.dp, Modifier.offset(10.dp, 13.dp),
            )
            val soft = if (both) ink else ink.copy(alpha = if (f) 0.60f else 0.70f)
            PText(line1, 12.sp, FontWeight.Medium, ink, Modifier.offset(38.dp, 7.5.dp).width(width - 43.dp).height(16.dp))
            PText(line2, if (both) 12.sp else 11.sp, FontWeight.Medium, soft, Modifier.offset(38.dp, 23.dp).width(width - 43.dp).height(16.dp))
        }
    }
}

/**
 * A control of the Control Centre: the glass of the Material design at rest (seeing Home's picture under the dim);
 * in focus the bright neutral surface, a little larger (the skin's 1.06).
 */
@Composable
private fun Lit(
    focused: Boolean,
    modifier: Modifier,
    shape: Shape,
    dim: Color,
    fill: Color? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val look = LocalLook.current
    val f = glassFocus(look.glassLook)
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "ccGrow")
    val lit by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 620f), label = "ccLit")
    Box(
        modifier
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .glass(shape, role = GlassRole.CONTROL, shadow = focused, veil = dim),
        contentAlignment = Alignment.Center,
    ) {
        if (lit > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .alpha(lit)
                    .background(if (fill != null) Brush.verticalGradient(listOf(fill, fill)) else Brush.verticalGradient(listOf(f.top, f.bottom)), shape),
            )
        }
        content(focused)
    }
}
