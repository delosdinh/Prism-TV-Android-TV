package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.party.PartyModel
import com.prismtv.tv.party.PartyPage

/**
 * Watch Party's pages: the party's own (the code in letters and as a QR code to share, who is watching, the party's
 * buttons), the page that says a relay is needed (a QR code to the steps for making one), and Settings' Watch Party
 * menu. The skin's prismtv-link.xml layout, as the sign-in pages; over the Settings background.
 */
@Composable
fun PartyScreen(model: PartyModel, home: Backdrop?) {
    val look = LocalLook.current
    val p = LocalPalette.current
    val setup = model.which == PartyPage.SETUP
    GlassOver(
        open = setup,
        page = {
            SettingsBackdrop(p, look.settingsBackground, home, Modifier.fillMaxSize())
            model.page?.let { SignInView(it, model.at) }
        },
        over = {
            AnimatedVisibility(setup, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                Box(Modifier.fillMaxSize()) {
                    CardMenu(
                        "Watch Party",
                        "Watch a title together with friends, each on your own TV. A party meets at a small relay of your own.",
                        model.menu,
                        model.at,
                    )
                }
            }
        },
    )
}
