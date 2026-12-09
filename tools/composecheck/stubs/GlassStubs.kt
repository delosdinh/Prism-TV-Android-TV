package com.prismtv.design.glass

import androidx.compose.ui.graphics.RenderEffect

object GlassPlatform {
    val liveBlur: Boolean = true
    val lensShader: Boolean = true
    fun lensEffect(width: Float, height: Float, margin: Float, radius: Float, bevel: Float, strength: Float, dark: Boolean): RenderEffect? = null
}
