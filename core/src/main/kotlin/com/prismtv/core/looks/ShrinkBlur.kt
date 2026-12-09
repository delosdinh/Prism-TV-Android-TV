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
    private val traces = HashMap<Pair<Int, Int>, Array<DoubleArray>>()

    /** The steps for a blur of [sigmaPx] pixels (a Gaussian's sigma) on a page [width] pixels wide. */
    fun stepsFor(sigmaPx: Float, width: Int): Steps = synchronized(made) {
        made.getOrPut(sigmaPx to width) {
            var n = 1
            while (n < MAX_STEPS - 1 && spread(Steps(n + 1, 1f), width) < sigmaPx) n++
            // more of the shallower spreads less: the blend that spreads as far as the Gaussian
            var lo = 0f
            var hi = 1f
            repeat(24) {
                val mid = (lo + hi) / 2f
                if (spread(Steps(n, mid), width) > sigmaPx) lo = mid else hi = mid
            }
            Steps(n, (lo + hi) / 2f)
        }
    }

    /** How far one pixel spreads through [steps] on a line [width] pixels long (a standard deviation, in pixels). */
    fun spread(steps: Steps, width: Int): Float {
        // what the pixel becomes is the blend of the two ways (the shallower and the deeper), so its weights and
        // their first two moments are too: followed once each way, any blend is worked out from them
        val m = steps.mix.toDouble()
        var total = 0.0
        for (t in traced(steps.count, width)) {
            val s = m * t[0] + (1 - m) * t[3]
            val m1 = (m * t[1] + (1 - m) * t[4]) / s
            val m2 = (m * t[2] + (1 - m) * t[5]) / s
            total += m2 - m1 * m1
        }
        return sqrt(total / PHASES).toFloat()
    }

    /**
     * One bright pixel followed through [count] halvings and back, as the chip draws them, at each of [PHASES]
     * places: the sum, first and second moments of what it becomes the shallower way, then the deeper way.
     */
    private fun traced(count: Int, width: Int): Array<DoubleArray> = synchronized(traces) {
        traces.getOrPut(count to width) {
            val steps = Steps(count, 1f)
            val sizes = (0..count + 1).map { steps.size(width, it) }
            val span = (1 shl (count + 1)).toDouble()
            Array(PHASES) { p ->
                var line = start(width, span, p)
                for (k in 1..count) line = resample(line, sizes[k])
                var deeper = resample(resample(line, sizes[count + 1]), sizes[count])
                for (k in count - 1 downTo 0) {
                    line = resample(line, sizes[k])
                    deeper = resample(deeper, sizes[k])
                }
                moments(line) + moments(deeper)
            }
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

    private fun moments(line: DoubleArray): DoubleArray {
        var s = 0.0
        var m1 = 0.0
        var m2 = 0.0
        for (i in line.indices) {
            s += line[i]
            m1 += i * line[i]
            m2 += i.toDouble() * i * line[i]
        }
        return doubleArrayOf(s, m1, m2)
    }
}
