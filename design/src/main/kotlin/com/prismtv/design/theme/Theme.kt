package com.prismtv.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.prismtv.core.looks.LookState

/** Every look choice, resolved (System colour as it is now, Material design and colour, text size...). */
val LocalLook = staticCompositionLocalOf { LookState() }

/** The System colour's palette: Settings, pop-ups, keyboards. */
val LocalPalette = staticCompositionLocalOf { Palettes.Balanced }

/** Provides the look to everything inside. Looks change rarely (Automatic waits for a quiet moment). */
@Composable
fun PrismTheme(look: LookState, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLook provides look,
        LocalPalette provides Palettes.of(look.appearance),
        content = content,
    )
}
