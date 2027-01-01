package com.prismtv.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.core.net.InternetState
import com.prismtv.core.net.NetDetails
import com.prismtv.core.net.NetMath
import com.prismtv.core.net.SpeedResult
import com.prismtv.core.net.SpeedState
import com.prismtv.core.net.SpeedTest
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassFocus
import com.prismtv.design.glass.glass
import com.prismtv.design.components.glassPaleNow
import com.prismtv.design.components.glassText
import com.prismtv.design.theme.AppleBlue
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.cc.NetPanel

/*
 * The Control Centre's network panel: the launcher's Connection panel (ui/controlcentre/ConnectionPanel.kt), its sizes
 * and words, on the app's pop-up glass. It unfolds out of the Network pill (its top-right corner the pill's).
 */
private const val PANEL_W = 340f

/** Status colours: the bright system ones on dark glass, deeper ones that stay legible on light glass (the launcher's). */
private fun green(dark: Boolean) = if (dark) Color(0xFF30D158) else Color(0xFF1E8A3A)
private fun orange(dark: Boolean) = if (dark) Color(0xFFFF9F0A) else Color(0xFFC25400)

/**
 * The panel, its top-right corner at ([right], [top]): the network (signal, band, link speed, addresses), whether the
 * internet answers and how fast, and a download speed test. [button]: Test Speed (0) or Network Settings (1) in focus.
 */
@Composable
internal fun NetPanelView(panel: NetPanel, button: Int, right: Dp, top: Dp, dim: Color) {
    // the Control Centre's words on its glass (dark only on pale glass: Light's smoky glass over a picture takes white)
    val fg = glassText()
    val soft = fg.copy(alpha = 0.66f)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 380f)) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(160)) }
    val d = panel.details
    val internet = panel.internet
    val speed = panel.speed
    Box(
        Modifier
            .offset(right - PANEL_W.dp, top)
            .width(PANEL_W.dp)
            .graphicsLayer {
                alpha = shown.value
                val s = 0.55f + 0.45f * grow.value
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(1f, 0f)
            }
            .glass(RoundedCornerShape(28.dp), material = MaterialDesign.FROSTED, shadow = true, veil = dim)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Header(d, internet, fg, soft)
            Gap(12.dp)
            Divider(fg)
            Gap(8.dp)
            Details(d, internet, fg, soft)
            Gap(8.dp)
            Divider(fg)
            Gap(10.dp)
            SpeedSection(panel, d, internet, speed, fg, soft)
            Gap(14.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelButton(panel.testLabel, button == 0, fg, Modifier.weight(1f))
                PanelButton("Network Settings", button == 1, fg, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Gap(h: Dp) = Box(Modifier.height(h))

@Composable
private fun Header(d: NetDetails?, internet: InternetState, fg: Color, soft: Color) {
    val dark = !glassPaleNow()
    Row(verticalAlignment = Alignment.CenterVertically) {
        val connected = d?.connected != false
        Box(
            Modifier.size(36.dp).background(if (connected) blue() else fg.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                d?.ethernet == true -> Icons.Rounded.SettingsEthernet
                connected -> Icons.Rounded.Wifi
                else -> Icons.Rounded.WifiOff
            }
            PIcon(icon, Color.White, 21.dp)
        }
        Box(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // the network's own name is the person's: drawn as it is, never translated
            PText(d?.name ?: "Network", 15.sp, FontWeight.SemiBold, fg, lineHeight = 18.sp, raw = d != null && d.connected && !d.ethernet && d.name != "Wi-Fi")
            val (status, color) = when (internet) {
                is InternetState.Online -> "Connected to the Internet" to green(dark)
                is InternetState.Problem -> internet.title to orange(dark)
                InternetState.Checking -> "Checking the Internet…" to soft
                InternetState.Idle -> (if (d == null) "Reading the Network…" else "") to soft
            }
            PText(status, 12.sp, FontWeight.Medium, color, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun Details(d: NetDetails?, internet: InternetState, fg: Color, soft: Color) {
    // each row: its name, its value, whether the value is words to translate, its signal bars (0: none)
    val rows = buildList {
        if (d != null && d.connected) {
            val rssi = d.rssi
            val standard = d.standard
            if (!d.ethernet && rssi != null) {
                val (word, bars) = NetMath.signal(rssi)
                add(Row4("Signal", "$word  ·  $rssi dBm", true, bars))
            }
            if (!d.ethernet && d.band != null) add(Row4("Band", listOfNotNull(d.band, standard).joinToString("  ·  "), true, 0))
            else if (!d.ethernet && standard != null) add(Row4("Standard", standard, true, 0))
            d.linkMbps?.let { add(Row4("Link Speed", NetMath.linkText(it), true, 0)) }
            d.ip?.let { add(Row4("IP Address", it, false, 0)) }
            d.router?.let { add(Row4("Router", it, false, 0)) }
            d.dns?.let { add(Row4("DNS", it, false, 0)) }
        }
        val ping = when (internet) {
            is InternetState.Online -> internet.pingMs?.let { ms -> "$ms ms" + (internet.jitterMs?.let { "  ·  Jitter $it ms" } ?: "") } ?: "Test server unreachable"
            InternetState.Checking -> "Checking…"
            else -> null
        }
        ping?.let { add(Row4("Ping", it, true, 0)) }
    }
    if (rows.isEmpty()) {
        PText((internet as? InternetState.Problem)?.hint ?: "Reading the network…", 12.sp, FontWeight.Normal, soft, maxLines = 3, lineHeight = 16.sp)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                PText(r.label, 12.sp, FontWeight.Normal, soft, Modifier.width(92.dp))
                PText(r.value, 12.sp, FontWeight.Medium, fg, Modifier.weight(1f), align = TextAlign.End, raw = !r.words)
                if (r.bars > 0) {
                    Box(Modifier.width(8.dp))
                    SignalBars(r.bars, fg)
                }
            }
        }
    }
}

private data class Row4(val label: String, val value: String, val words: Boolean, val bars: Int)

@Composable
private fun SpeedSection(panel: NetPanel, d: NetDetails?, internet: InternetState, speed: SpeedState, fg: Color, soft: Color) {
    val dark = !glassPaleNow()
    val shown: SpeedResult? = (speed as? SpeedState.Done)?.result ?: panel.last?.takeIf { speed is SpeedState.Idle }
    PText("Download Speed", 11.sp, FontWeight.Medium, soft)
    Gap(2.dp)
    Row(verticalAlignment = Alignment.Bottom) {
        val number = when (speed) {
            is SpeedState.Running -> speed.mbps?.let(NetMath::mbpsText) ?: "–"
            else -> shown?.mbps?.let(NetMath::mbpsText) ?: "–"
        }
        PText(number, 34.sp, FontWeight.SemiBold, fg, lineHeight = 38.sp, raw = true)
        Box(Modifier.width(6.dp))
        PText("Mbps", 14.sp, FontWeight.Medium, soft, Modifier.padding(bottom = 6.dp))
    }
    Gap(4.dp)
    when {
        speed is SpeedState.Running -> {
            ProgressBar(speed.fraction, fg)
            Gap(6.dp)
            PText(if (speed.pinging) "Measuring ping…" else "Downloading… ${speed.bytes / 1_000_000} MB", 12.sp, FontWeight.Normal, soft)
        }
        speed is SpeedState.Failed -> PText(speed.message, 12.sp, FontWeight.Medium, orange(dark), maxLines = 2, lineHeight = 16.sp)
        shown != null -> {
            PText(NetMath.verdict(shown.mbps), 12.5.sp, FontWeight.Medium, fg, maxLines = 2, lineHeight = 16.sp)
            NetMath.hint(d, shown)?.let {
                Gap(2.dp)
                PText(it, 11.5.sp, FontWeight.Normal, soft, maxLines = 2, lineHeight = 15.sp)
            }
            Gap(4.dp)
            // the ping is in the rows above; this line is about the test itself
            PText(panel.testedLine(shown), 11.sp, FontWeight.Normal, soft)
        }
        internet is InternetState.Problem && d?.connected != false ->
            PText(internet.hint, 12.sp, FontWeight.Normal, soft, maxLines = 3, lineHeight = 16.sp)
        else -> PText(
            "How fast the internet is here, for streaming. A test uses up to ${SpeedTest.MAX_BYTES / 1_000_000} MB.",
            12.sp, FontWeight.Normal, soft, maxLines = 2, lineHeight = 16.sp,
        )
    }
}

@Composable
private fun blue(): Color = if (!glassPaleNow()) AppleBlue.Dark else AppleBlue.Light

@Composable
private fun Divider(fg: Color) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(fg.copy(alpha = 0.14f)))
}

@Composable
private fun ProgressBar(fraction: Float, fg: Color) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 1f, stiffness = 200f), label = "netProgress")
    Box(Modifier.fillMaxWidth().height(4.dp).background(fg.copy(alpha = 0.16f), CircleShape)) {
        Box(Modifier.fillMaxWidth(shown.coerceAtLeast(0.02f)).height(4.dp).background(blue(), CircleShape))
    }
}

@Composable
private fun SignalBars(bars: Int, fg: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 1..4) {
            Box(Modifier.size(3.dp, (3 + i * 3).dp).background(if (i <= bars) fg else fg.copy(alpha = 0.25f), RoundedCornerShape(1.dp)))
        }
    }
}

/** A button of the panel: the words' colour at 13 % at rest; in focus the bright neutral surface, a little larger. */
@Composable
private fun PanelButton(label: String, focused: Boolean, fg: Color, modifier: Modifier) {
    val f = glassFocus(LocalLook.current.glassLook)
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.62f, stiffness = 420f), label = "netButton")
    Box(
        modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (focused) Modifier.shadow(14.dp, CircleShape).background(Brush.verticalGradient(listOf(f.top, f.bottom)), CircleShape)
                else Modifier.background(fg.copy(alpha = 0.13f), CircleShape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        PText(label, 13.sp, FontWeight.SemiBold, if (focused) f.text else fg)
    }
}
