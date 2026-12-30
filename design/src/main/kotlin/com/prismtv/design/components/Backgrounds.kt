package com.prismtv.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import com.prismtv.core.looks.Appearance
import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.looks.SettingsBackground
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.glass.LocalHomeScene
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.PrismPalette

/**
 * The page's own colour (Settings background › Plain): the look's colour with large soft clouds of its neighbouring
 * hues, never a flat fill (the Kodi skin's tools/design.py background(): the clouds, the lift and the sink per look).
 * Drawn rather than taken from the skin's picture, whose origin is not recorded (this repository is public).
 */
fun DrawScope.plainBackground(p: PrismPalette) {
    val lift = when (p.appearance) { Appearance.LIGHT -> 1.07f; Appearance.BALANCED -> 1.22f; Appearance.DARK -> 1.5f }
    val sink = when (p.appearance) { Appearance.LIGHT -> 0.93f; Appearance.BALANCED -> 0.62f; Appearance.DARK -> 0.45f }
    val base = p.background
    fun scaled(k: Float) = Color((base.red * k).coerceAtMost(1f), (base.green * k).coerceAtMost(1f), (base.blue * k).coerceAtMost(1f))
    val glow = scaled(lift)
    val deep = scaled(sink)
    drawRect(base)
    val w = size.width
    val h = size.height
    // (centre as parts of the screen, radius as a part of its height, colour, strength): design.py's clouds
    val clouds = listOf(
        Triple(Offset(0.84f, 0.16f), 0.50f, p.accent) to 0.62f,
        Triple(Offset(0.14f, 0.86f), 0.50f, p.accent) to 0.50f,
        Triple(Offset(0.50f, 0.46f), 0.52f, glow) to 0.55f,
        Triple(Offset(0.02f, 0.04f), 0.42f, deep) to 0.60f,
        Triple(Offset(0.98f, 0.98f), 0.42f, deep) to 0.50f,
        Triple(Offset(0.50f, 1.12f), 0.36f, deep) to 0.35f,
    )
    for ((cloud, strength) in clouds) {
        val (c, radius, colour) = cloud
        // a Gaussian of sigma 0.55 x radius (of the height), drawn as a radial gradient out to 3 sigma
        val sigma = radius * 0.55f * h
        val stops = (0..6).map { i ->
            val t = i / 6f
            val d = t * 3f
            t to colour.copy(alpha = strength * kotlin.math.exp(-d * d / 2f))
        }.toTypedArray()
        drawRect(Brush.radialGradient(*stops, center = Offset(c.x * w, c.y * h), radius = sigma * 3f))
    }
}

/**
 * The veil over Home's blurred picture behind Settings (tools/design.py colours(): ds_veil, _hi, _lo). [launcher]:
 * Prism TV Launcher's settingsVeil (its theme's: no extra step for Dark).
 */
fun settingsVeil(p: PrismPalette, level: SettingsBackground, launcher: Boolean = false): Color {
    val step = if (p.appearance == Appearance.DARK && !launcher) 0.10f else 0f
    val light = p.appearance == Appearance.LIGHT
    val a = when (level) {
        SettingsBackground.HIGH -> (if (light) 0.42f else 0.50f) + step
        SettingsBackground.LOW -> minOf(0.90f, (if (light) 0.72f else 0.80f) + step)
        else -> (if (light) 0.56f else 0.64f) + step
    }
    return (if (light) Color.White else p.background).copy(alpha = a)
}

/**
 * What Settings-type pages stand on: Plain, or the picture you were on at Home blurred (at the blur level the
 * Settings background sets) under the look's veil and a soft light of its accent colour.
 */
@Composable
fun SettingsBackdrop(p: PrismPalette, level: SettingsBackground, home: Backdrop?, modifier: Modifier) {
    // the launcher's side: the whole Home screen behind, frosted as its Settings (when something records it)
    val scene = if (LocalLook.current.choices.launcher(DesignChoice.SETTINGS_BACKDROP)) LocalHomeScene.current else null
    Canvas(modifier) {
        val b = scene ?: home
        // (a film playing under the page can't be read back to frost: the plain background then)
        if (level == SettingsBackground.PLAIN || b == null || !b.hasPicture || b.overVideo) {
            plainBackground(p)
            return@Canvas
        }
        drawLayer(b.frostedBlur)
        drawRect(settingsVeil(p, level, launcher = scene != null))
        // the soft light: centred a quarter in from the left, half-way down, half the width across (BLUR_GLOW)
        val r = size.width * 0.5f
        drawRect(
            Brush.radialGradient(
                listOf(p.accent.copy(alpha = 0.35f), p.accent.copy(alpha = 0f)),
                center = Offset(size.width * 0.24f, size.height * 0.5f),
                radius = r,
            ),
        )
    }
}

/** A colour between two (for previews that cross-fade looks). */
fun mix(a: Color, b: Color, t: Float): Color = lerp(a, b, t)

