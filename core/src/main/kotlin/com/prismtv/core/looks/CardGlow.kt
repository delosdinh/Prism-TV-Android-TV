package com.prismtv.core.looks

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The focused card's glow in its own picture's colours (the Kodi skin's, 0.99.18 to 0.99.35): a pool of the card's
 * colours lying under it, strongest right under its bottom edge, gone about 48 dp below it and beside its bottom
 * corners, and nearly nothing above it. Home's rows, the browse pages and Search have it.
 *
 * Made as the skin makes it, in two parts that are put together here:
 *  - the picture: the card's own picture cut to [Kind.smallW] x [Kind.smallH], blurred ([RADIUS] at 64 across) and
 *    its colours strengthened by [SATURATE] (the add-on's blur.glow_picture);
 *  - the mask: the shape of the shadow the launcher's focused tile casts, three soft rounded blocks under the card
 *    (the skin's gen_textures.glow_mask; px of a 1080p screen on the grown card, divided by the growth).
 * The picture is stretched over the whole mask, as the skin's image is ("stretch"), and the mask gives the alpha.
 *
 * Everything here is in px of a 1080p screen; the mask is worked out in [STEP] px cells (it is all soft), so a wide
 * card's glow is 115 x 82 cells. The app draws it [Kind.pad] beyond the card's edges all round, scaled with the card's
 * growth, fading in over [RISE_MS] and out over [FALL_MS]; the card's black shadow falls back to [SHADOW_WITH_GLOW]
 * while it shows. Never in Lite mode.
 */
object CardGlow {
    /** A card's shape as the skin's glow sees it: its size at rest (px), corner, growth and the picture's small size. */
    class Kind(val name: String, val w: Int, val h: Int, val radius: Int, val grow: Float, val smallW: Int, val smallH: Int) {
        val maskW: Int get() = (w + 2 * PAD) / STEP
        val maskH: Int get() = (h + 2 * PAD) / STEP
    }

    val LANDSCAPE = Kind("landscape", 300, 169, 15, 1.20f, 64, 36)
    val POSTER = Kind("poster", 160, 240, 15, 1.15f, 40, 60)
    val BIG = Kind("big", 516, 660, 22, 1.06f, 40, 60)

    /**
     * A card of another shape (Trung, 28 Dec 2026: the same focus on every page, the glow "adapt to the size of the art
     * card"): [w] x [h] px at rest at 1080p, [radius] its corner (half its shorter side: round, an artist's or a
     * face), [grow] as much as it grows. The glow is made at a base size and drawn scaled to the card, as the skin's
     * pages draw theirs (cardfx.page_glow: the pad is GLOW x the card's width over the base), so it reaches as far
     * for its size as Home's: a round card at the skin's person base (180 px across), any other with its shorter side
     * [BASE_SHORT] px (between the poster's 160 and the wide card's 169). Its small picture keeps the card's shape, 64
     * across a wide or square card and 60 high a tall one, as the skin's landscape and poster pictures are.
     */
    fun kind(w: Int, h: Int, radius: Float, grow: Float): Kind {
        val short = min(w, h).coerceAtLeast(1)
        val round = radius * 2 >= short
        val scale = (if (round) PERSON_BASE else BASE_SHORT).toFloat() / short
        val bw = (w * scale).roundToInt()
        val bh = (h * scale).roundToInt()
        val br = if (round) min(bw, bh) / 2 else (radius * scale).roundToInt()
        val sw = if (bw >= bh) 64 else (60f * bw / bh).roundToInt().coerceAtLeast(16)
        val sh = if (bw >= bh) (64f * bh / bw).roundToInt().coerceAtLeast(16) else 60
        return Kind("card-${bw}x$bh-r$br-g${(grow * 100).roundToInt()}", bw, bh, br, grow, sw, sh)
    }

    /** The base sizes of [kind]: a round card's width (the skin's person glow), any other card's shorter side. */
    const val PERSON_BASE = 180
    const val BASE_SHORT = 168

    /** The mask's room round the card (gen_skin.GLOW, gen_textures.GLOW_PAD): 40 dp. */
    const val PAD = 80
    const val STEP = 4

    /** The picture's blur at 64 px across (blur.py GLOW_RADIUS), and how much its colours are strengthened. */
    const val RADIUS = 8f
    const val SATURATE = 1.4f

    /** The launcher's shadow: up in 220 ms, down in 140 (gen_skin.GLOW_RISE / GLOW_FALL). */
    const val RISE_MS = 220
    const val FALL_MS = 140

    /** The card's black shadow while its glow shows (gen_skin.SHADOW_WITH_GLOW: 20 per cent). */
    const val SHADOW_WITH_GLOW = 0.20f

    /** The three blocks: down, blur, inset (px on the grown card) and strength (gen_textures.glow_mask). */
    private val LAYERS = arrayOf(
        floatArrayOf(32f, 40f, 8f, 0.45f),
        floatArrayOf(4f, 8f, 0f, 0.25f),
        floatArrayOf(60f, 36f, 30f, 0.30f),
    )

    /** Nothing at the mask's own rim (its last 12 px). */
    private const val RIM = 12f

    private val masks = HashMap<String, FloatArray>()

    /** The mask of [k]: alpha 0..1 in [Kind.maskW] x [Kind.maskH] cells, rows top to bottom. Worked out once. */
    fun mask(k: Kind): FloatArray = synchronized(masks) { masks[k.name] } ?: makeMask(k).also { m -> synchronized(masks) { masks[k.name] = m } }

    private fun makeMask(k: Kind): FloatArray {
        val mw = k.maskW
        val mh = k.maskH
        // room beyond the mask so the blur never meets an edge (the skin draws with 160 px to spare, then cuts)
        val most = LAYERS.maxOf { it[1] } / k.grow
        val room = ((most * 3f) / STEP).toInt() + 2
        val gw = mw + 2 * room
        val gh = mh + 2 * room
        val total = FloatArray(mw * mh)
        val layer = FloatArray(gw * gh)
        for (l in LAYERS) {
            val down = l[0] / k.grow
            val blur = l[1] / k.grow
            val inset = l[2] / k.grow
            val strength = l[3]
            // the block, in px from the mask's top left (the card sits PAD in)
            val x0 = PAD + inset
            val y0 = PAD + inset + down
            val x1 = PAD + k.w - inset
            val y1 = PAD + k.h - inset + down
            // a round card's blocks stay round where the inset makes them smaller than the card
            val r = min(k.radius.toFloat(), min(x1 - x0, y1 - y0) / 2f)
            for (gy in 0 until gh) for (gx in 0 until gw) {
                layer[gy * gw + gx] = coverage((gx - room) * STEP.toFloat(), (gy - room) * STEP.toFloat(), x0, y0, x1, y1, r)
            }
            val soft = gaussian(layer, gw, gh, blur / STEP)
            for (y in 0 until mh) for (x in 0 until mw) total[y * mw + x] += soft[(y + room) * gw + x + room] * strength
        }
        for (y in 0 until mh) for (x in 0 until mw) {
            val cx = x * STEP + STEP / 2f
            val cy = y * STEP + STEP / 2f
            val rim = min(min(cx, mw * STEP - cx), min(cy, mh * STEP - cy))
            total[y * mw + x] = (total[y * mw + x] * (rim / RIM).coerceIn(0f, 1f)).coerceIn(0f, 1f)
        }
        return total
    }

    /** How much of the cell at ([px], [py]) (STEP px square) the rounded block covers: 4 x 4 samples. */
    private fun coverage(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float, r: Float): Float {
        var inside = 0
        for (sy in 0 until 4) for (sx in 0 until 4) {
            val x = px + (sx + 0.5f) * STEP / 4f
            val y = py + (sy + 0.5f) * STEP / 4f
            if (x < x0 || x > x1 || y < y0 || y > y1) continue
            val cx = x.coerceIn(x0 + r, x1 - r)
            val cy = y.coerceIn(y0 + r, y1 - r)
            val dx = x - cx
            val dy = y - cy
            if (dx * dx + dy * dy <= r * r) inside++
        }
        return inside / 16f
    }

    /** A Gaussian blur of deviation [sigma] (cells), edges held (as Pillow's). */
    private fun gaussian(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
        if (sigma <= 0.01f) return src.copyOf()
        val reach = (sigma * 3f).toInt().coerceAtLeast(1)
        val kernel = FloatArray(2 * reach + 1) { i -> val d = (i - reach).toFloat(); exp(-d * d / (2f * sigma * sigma)) }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum
        val across = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var v = 0f
            for (i in kernel.indices) v += src[y * w + (x + i - reach).coerceIn(0, w - 1)] * kernel[i]
            across[y * w + x] = v
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var v = 0f
            for (i in kernel.indices) v += across[(y + i - reach).coerceIn(0, h - 1) * w + x] * kernel[i]
            out[y * w + x] = v
        }
        return out
    }

    /**
     * The glow's small picture from a card's picture ([argb], [w] x [h], 0xAARRGGBB): cut to the small size's shape
     * from the middle, shrunk, blurred and strengthened. [Kind.smallW] x [Kind.smallH] colours, 0xFFRRGGBB.
     */
    fun picture(argb: IntArray, w: Int, h: Int, k: Kind): IntArray {
        val sw = k.smallW
        val sh = k.smallH
        if (w <= 0 || h <= 0 || argb.size < w * h) return IntArray(sw * sh) { 0xFF1A2233.toInt() }
        // ImageOps.fit: the largest middle part of the picture with the small size's shape
        val want = sw.toFloat() / sh
        var cw = w.toFloat()
        var ch = h.toFloat()
        if (cw / ch > want) cw = ch * want else ch = cw / want
        val left = (w - cw) / 2f
        val top = (h - ch) / 2f
        val r = FloatArray(sw * sh)
        val g = FloatArray(sw * sh)
        val b = FloatArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            // the average of the source pixels this small pixel covers
            val fx0 = left + cw * x / sw
            val fx1 = left + cw * (x + 1) / sw
            val fy0 = top + ch * y / sh
            val fy1 = top + ch * (y + 1) / sh
            val ix0 = fx0.toInt().coerceIn(0, w - 1)
            val ix1 = max(ix0 + 1, fx1.roundToInt()).coerceAtMost(w)
            val iy0 = fy0.toInt().coerceIn(0, h - 1)
            val iy1 = max(iy0 + 1, fy1.roundToInt()).coerceAtMost(h)
            var sr = 0f
            var sg = 0f
            var sb = 0f
            var n = 0
            // at most 8 x 8 samples a small pixel: plenty before a blur this wide
            val stepX = max(1, (ix1 - ix0) / 8)
            val stepY = max(1, (iy1 - iy0) / 8)
            var yy = iy0
            while (yy < iy1) {
                var xx = ix0
                while (xx < ix1) {
                    val c = argb[yy * w + xx]
                    sr += (c shr 16) and 0xFF
                    sg += (c shr 8) and 0xFF
                    sb += c and 0xFF
                    n++
                    xx += stepX
                }
                yy += stepY
            }
            val i = y * sw + x
            r[i] = sr / n
            g[i] = sg / n
            b[i] = sb / n
        }
        // the blur is the add-on's at 64 across; a poster's 40 across has the same radius (blur.py)
        val br = gaussian(r, sw, sh, RADIUS)
        val bg = gaussian(g, sw, sh, RADIUS)
        val bb = gaussian(b, sw, sh, RADIUS)
        return IntArray(sw * sh) { i ->
            // Pillow's ImageEnhance.Color: away from the grey of the same lightness (L = 299 R + 587 G + 114 B)
            val grey = br[i] * 0.299f + bg[i] * 0.587f + bb[i] * 0.114f
            val rr = (grey + (br[i] - grey) * SATURATE).roundToInt().coerceIn(0, 255)
            val gg = (grey + (bg[i] - grey) * SATURATE).roundToInt().coerceIn(0, 255)
            val bl = (grey + (bb[i] - grey) * SATURATE).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bl
        }
    }

    /**
     * The glow itself: the small [picture] stretched over the mask of [k] (smoothly), the mask its alpha.
     * [Kind.maskW] x [Kind.maskH] colours, 0xAARRGGBB (not premultiplied).
     */
    fun glow(picture: IntArray, k: Kind): IntArray {
        val m = mask(k)
        val mw = k.maskW
        val mh = k.maskH
        val sw = k.smallW
        val sh = k.smallH
        return IntArray(mw * mh) { i ->
            val a = (m[i] * 255f).roundToInt()
            if (a <= 0) return@IntArray 0
            val x = i % mw
            val y = i / mw
            val u = ((x + 0.5f) * sw / mw - 0.5f).coerceIn(0f, sw - 1f)
            val v = ((y + 0.5f) * sh / mh - 0.5f).coerceIn(0f, sh - 1f)
            val x0 = u.toInt()
            val y0 = v.toInt()
            val x1 = min(x0 + 1, sw - 1)
            val y1 = min(y0 + 1, sh - 1)
            val fx = u - x0
            val fy = v - y0
            fun ch(shift: Int): Int {
                fun at(xx: Int, yy: Int) = ((picture[yy * sw + xx] shr shift) and 0xFF).toFloat()
                val top = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * fx
                val bottom = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * fx
                return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
            }
            (a shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }

    /** How strong the mask is at its strongest (for tests and pictures): about 0.6 right under the card. */
    fun peak(k: Kind): Float = mask(k).max()

    /** The mask's alpha at a point given in px from the card's top left (the card at rest), or 0 outside the mask. */
    fun at(k: Kind, x: Float, y: Float): Float {
        val cx = ((x + PAD) / STEP).toInt()
        val cy = ((y + PAD) / STEP).toInt()
        if (cx !in 0 until k.maskW || cy !in 0 until k.maskH) return 0f
        return mask(k)[cy * k.maskW + cx]
    }
}
