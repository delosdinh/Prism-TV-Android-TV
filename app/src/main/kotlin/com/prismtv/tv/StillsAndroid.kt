package com.prismtv.tv

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.prismtv.core.looks.StillBlur

/**
 * Android 11 and older cannot blur live (the Shield): a picture is blurred once beforehand, the Kodi skin's way, at
 * 480 x 270 ([StillBlur]); glass draws that still where the page draws its picture.
 */
object Stills {
    fun blur(picture: ImageBitmap, sigma: Float, saturation: Float): ImageBitmap {
        val w = StillBlur.WIDTH
        val h = StillBlur.HEIGHT
        val small = Bitmap.createScaledBitmap(picture.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = StillBlur.blur(pixels, w, h, sigma, saturation)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}
