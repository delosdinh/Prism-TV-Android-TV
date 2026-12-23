package com.prismtv.core.music

/**
 * The colour an album page and Now Playing take from the cover (the add-on's music_window.tint): the cover's average
 * colour, lively pixels counting more than greys, kept lively and dark enough for white words, and a darker one for
 * the shade at the foot. Colours are ARGB ints.
 */
object CoverTint {
    /** The add-on's DEFAULT_TINT: a cover with no picture. */
    const val MAIN = 0xFF33384A.toInt()
    const val DARK = 0xB3121420.toInt()

    /** (main, dark) for a cover's pixels (ARGB; a small copy of it, as the add-on's 24 x 24). */
    fun of(pixels: IntArray): Pair<Int, Int> {
        if (pixels.isEmpty()) return MAIN to DARK
        var weight = 0.0
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (px in pixels) {
            val pr = (px shr 16) and 0xFF
            val pg = (px shr 8) and 0xFF
            val pb = px and 0xFF
            val (_, s, v) = hsv(pr / 255.0, pg / 255.0, pb / 255.0)
            val w = 0.15 + s * v
            r += pr * w
            g += pg * w
            b += pb * w
            weight += w
        }
        val (h, s0, v) = hsv(r / weight / 255.0, g / weight / 255.0, b / weight / 255.0)
        val s = minOf(1.0, s0 * 1.25 + 0.08)
        val main = rgb(h, s, v.coerceIn(0.35, 0.58), 0xFF)
        val dark = rgb(h, minOf(1.0, s + 0.1), 0.16, 0xE6)
        return main to dark
    }

    /** Python's colorsys.rgb_to_hsv. */
    internal fun hsv(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max == min) return Triple(0.0, 0.0, max)
        val s = (max - min) / max
        val rc = (max - r) / (max - min)
        val gc = (max - g) / (max - min)
        val bc = (max - b) / (max - min)
        val h = when (max) {
            r -> bc - gc
            g -> 2.0 + rc - bc
            else -> 4.0 + gc - rc
        }
        return Triple(((h / 6.0) % 1.0 + 1.0) % 1.0, s, max)
    }

    /** Python's colorsys.hsv_to_rgb, as an ARGB int with [alpha]. */
    internal fun rgb(h: Double, s: Double, v: Double, alpha: Int): Int {
        val (r, g, b) = if (s == 0.0) Triple(v, v, v) else {
            val i = (h * 6.0).toInt()
            val f = h * 6.0 - i
            val p = v * (1.0 - s)
            val q = v * (1.0 - s * f)
            val t = v * (1.0 - s * (1.0 - f))
            when (i % 6) {
                0 -> Triple(v, t, p)
                1 -> Triple(q, v, p)
                2 -> Triple(p, v, t)
                3 -> Triple(p, q, v)
                4 -> Triple(t, p, v)
                else -> Triple(v, p, q)
            }
        }
        fun c(x: Double) = (x * 255).toInt().coerceIn(0, 255)
        return (alpha shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}
