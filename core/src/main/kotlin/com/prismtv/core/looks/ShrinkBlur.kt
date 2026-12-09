package com.prismtv.core.looks

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Android 11 and older have no live blur of their own (Android 12 added it), yet their graphics chips can blur live
 * all the same: the page is drawn at half its size, half that, and so on ([Steps.count] times; each step smooths
 * it, as the chip blends neighbouring pixels), then larger again step by step to its own size. One more half
 * step is blended in at the smallest size ([Steps.mix] of the shallower one, the rest of the deeper one), so the
 * blur can spread as far as the Kodi skin's Gaussian of any sigma, not only of the sigmas halving gives.
 *
 * How far a pixel spreads is worked out by following one bright pixel through the very same steps along a line, as
 * the chip blends them (linearly), over every place the pixel can take against the smallest copy.
 */
object ShrinkBlur {
    /** Halve [count] times, then blend that ([mix]) with one more half step's (1 - [mix]). */
    data class Steps(val count: Int, val mix: Float) {
        /** A side of [full] pixels after [k] halvings. */
        fun size(full: Int, k: Int): Int = max(1, Math.round(full / (1 shl k).toDouble()).toInt())
    }

    private const val MAX_STEPS = 8
    private const val PHASES = 16
    private val made = HashMap<Pair<Float, Int>, Steps>()
    private val spreads = HashMap<Pair<Int, Int>, Double>()

    /** The steps for a blur of [sigmaPx] pixels (a Gaussian's sigma) on a page [width] pixels wide. */
    fun stepsFor(sigmaPx: Float, width: Int): Steps = synchronized(made) {
        made.getOrPut(sigmaPx to width) {
            val want = sigmaPx.toDouble() * sigmaPx
            var n = 1
            while (n < MAX_STEPS - 1 && variance(n + 1, width) < want) n++
            // more of the shallower spreads less: the blend that spreads as far as the Gaussian
            var lo = 0f
            var hi = 1f
            repeat(14) {
                val mid = (lo + hi) / 2f
                if (spread(Steps(n, mid), width) > sigmaPx) lo = mid else hi = mid
            }
            Steps(n, (lo + hi) / 2f)
        }
    }

    /** How far one pixel spreads through [steps] (pure halvings at [Steps.mix] 1) on a line [width] pixels long. */
    fun spread(steps: Steps, width: Int): Float {
        val n = steps.count
        val sizes = (0..n + 1).map { steps.size(width, it) }
        val span = (1 shl (n + 1)).toDouble()
        var total = 0.0
        for (p in 0 until PHASES) {
            var line = start(width, span, p)
            for (k in 1..n) line = resample(line, sizes[k])
            val deeper = resample(resample(line, sizes[n + 1]), sizes[n])
            line = DoubleArray(sizes[n]) { line[it] * steps.mix + deeper[it] * (1 - steps.mix) }
            for (k in n - 1 downTo 0) line = resample(line, sizes[k])
            total += varianceOf(line)
        }
        return sqrt(total / PHASES).toFloat()
    }

    /** The spread's square through [count] halvings and back. */
    private fun variance(count: Int, width: Int): Double = synchronized(spreads) {
        spreads.getOrPut(count to width) {
            val sizes = (0..count).map { Steps(count, 1f).size(width, it) }
            val span = (1 shl count).toDouble()
            var total = 0.0
            for (p in 0 until PHASES) {
                var line = start(width, span, p)
                for (k in 1..count) line = resample(line, sizes[k])
                for (k in count - 1 downTo 0) line = resample(line, sizes[k])
                total += varianceOf(line)
            }
            total / PHASES
        }
    }

    /** One bright pixel, at the [p]th of [PHASES] places across [span] pixels about the middle. */
    private fun start(width: Int, span: Double, p: Int): DoubleArray {
        val line = DoubleArray(width)
        line[(width / 2 - span / 2 + p * span / PHASES).toInt().coerceIn(0, width - 1)] = 1.0
        return line
    }

    /** [src] drawn [m] pixels long, each pixel blended from the two nearest (as the chip draws a scaled layer). */
    private fun resample(src: DoubleArray, m: Int): DoubleArray {
        val s = src.size
        val f = s.toDouble() / m
        val out = DoubleArray(m)
        for (j in 0 until m) {
            val u = (j + 0.5) * f - 0.5
            val i0 = floor(u).toInt()
            val t = u - i0
            out[j] = src[i0.coerceIn(0, s - 1)] * (1 - t) + src[(i0 + 1).coerceIn(0, s - 1)] * t
        }
        return out
    }

    private fun varianceOf(line: DoubleArray): Double {
        val sum = line.sum()
        if (sum <= 0.0) return 0.0
        var mean = 0.0
        for (i in line.indices) mean += i * line[i]
        mean /= sum
        var v = 0.0
        for (i in line.indices) v += (i - mean) * (i - mean) * line[i]
        return v / sum
    }
}
