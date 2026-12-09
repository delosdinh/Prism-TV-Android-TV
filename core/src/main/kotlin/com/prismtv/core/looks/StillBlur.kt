package com.prismtv.core.looks

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The blurred still that glass stands on where nothing can blur live (Android 11 and older, such as the Shield):
 * made once per picture, the way the Kodi add-on makes it (prismtv/blur.py `blurred`): the picture fitted to
 * [WIDTH] x [HEIGHT], a Gaussian blur of the blur level's sigma, then its colour lifted as Pillow's
 * `ImageEnhance.Color` does. The caller scales and crops the picture; this works on its pixels.
 */
object StillBlur {
    const val WIDTH = 480
    const val HEIGHT = 270

    /** Pillow's grey (ITU-R 601-2 luma), which `ImageEnhance.Color` blends away from. */
    private fun grey(r: Float, g: Float, b: Float): Float = r * 0.299f + g * 0.587f + b * 0.114f

    /**
     * [pixels] (0xAARRGGBB, [w] x [h], row by row) blurred with a Gaussian of [sigma] pixels, edges repeated, and
     * their colour lifted by [saturation] (1 = as it was). Alpha is kept. Returns a new array.
     */
    fun blur(pixels: IntArray, w: Int, h: Int, sigma: Float, saturation: Float): IntArray {
        require(pixels.size == w * h) { "pixels are not $w x $h" }
        val r = FloatArray(w * h)
        val g = FloatArray(w * h)
        val b = FloatArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            r[i] = ((p shr 16) and 0xFF).toFloat()
            g[i] = ((p shr 8) and 0xFF).toFloat()
            b[i] = (p and 0xFF).toFloat()
        }
        if (sigma > 0f) {
            val kernel = kernel(sigma)
            for (channel in arrayOf(r, g, b)) {
                pass(channel, w, h, kernel, horizontal = true)
                pass(channel, w, h, kernel, horizontal = false)
            }
        }
        val out = IntArray(w * h)
        for (i in out.indices) {
            var rr = r[i]
            var gg = g[i]
            var bb = b[i]
            if (saturation != 1f) {
                val l = grey(rr, gg, bb)
                rr = l + (rr - l) * saturation
                gg = l + (gg - l) * saturation
                bb = l + (bb - l) * saturation
            }
            out[i] = (pixels[i] and 0xFF000000.toInt()) or
                (clamp(rr) shl 16) or (clamp(gg) shl 8) or clamp(bb)
        }
        return out
    }

    private fun clamp(v: Float): Int = v.roundToInt().coerceIn(0, 255)

    /** A normalised Gaussian kernel reaching three sigmas each side. */
    fun kernel(sigma: Float): FloatArray {
        val radius = ceil(sigma * 3f).toInt().coerceAtLeast(1)
        val k = FloatArray(radius * 2 + 1) { i ->
            val x = (i - radius).toFloat()
            exp(-(x * x) / (2f * sigma * sigma))
        }
        val sum = k.sum()
        for (i in k.indices) k[i] /= sum
        return k
    }

    private fun pass(c: FloatArray, w: Int, h: Int, k: FloatArray, horizontal: Boolean) {
        val radius = k.size / 2
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val line = FloatArray(length)
        for (l in 0 until lines) {
            for (i in 0 until length) line[i] = c[if (horizontal) l * w + i else i * w + l]
            for (i in 0 until length) {
                var s = 0f
                for (j in k.indices) {
                    val at = (i + j - radius).coerceIn(0, length - 1)
                    s += line[at] * k[j]
                }
                c[if (horizontal) l * w + i else i * w + l] = s
            }
        }
    }
}
