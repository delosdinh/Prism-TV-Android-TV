package com.prismtv.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.prismtv.core.looks.LookState
import com.prismtv.core.words.Words

/** Every look choice, resolved (System colour as it is now, Material design and colour, text size...). */
val LocalLook = staticCompositionLocalOf { LookState() }

/** The System colour's palette: Settings, pop-ups, keyboards. */
val LocalPalette = staticCompositionLocalOf { Palettes.Balanced }

/**
 * A Settings-type page (Settings, Accounts, Edit Home, the phone's link page): its page is pale in Light, so glass on it
 * keeps dark words in Light even where the look's glass has white ones (Kodi 0.99.155: Light's Clear Frosted grey,
 * [com.prismtv.core.looks.LookState.lightClearGrey]; the skin's glassify settings_ink).
 */
val LocalPalePage = staticCompositionLocalOf { false }

/** Prism TV's own words in the language chosen (Settings › Appearance › Language); English as they are. */
val LocalWords = staticCompositionLocalOf { Words.NONE }

/** Provides the look to everything inside. Looks change rarely (Automatic waits for a quiet moment). */
@Composable
fun PrismTheme(look: LookState, words: Words = Words.NONE, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLook provides look,
        LocalWords provides words,
        LocalPalette provides Palettes.of(look.appearance),
        content = content,
    )
}
