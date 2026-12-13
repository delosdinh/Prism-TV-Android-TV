package com.prismtv.tv.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.prismtv.design.components.SettingsBackdrop
import com.prismtv.design.glass.Backdrop
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.phone.PhoneModel

/** "Prism TV on your phone": the sign-in page's layout (the add-on's prismtv-link.xml) over Settings' background. */
@Composable
fun PhoneScreen(model: PhoneModel, home: Backdrop?) {
    SettingsBackdrop(LocalPalette.current, LocalLook.current.settingsBackground, home, Modifier.fillMaxSize())
    model.page?.let { SignInView(it, model.at) }
}
