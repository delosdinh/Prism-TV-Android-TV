package com.prismtv.design.glass

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.Density

object GlassPlatform {
    val liveBlur: Boolean = true
    val lensShader: Boolean = true
    fun lensEffect(width: Float, height: Float, margin: Float, radius: Float, bevel: Float, strength: Float, dark: Boolean): RenderEffect? = null
    suspend fun pagePicture(page: GraphicsLayer, width: Int, density: Density): ImageBitmap? = null
}
