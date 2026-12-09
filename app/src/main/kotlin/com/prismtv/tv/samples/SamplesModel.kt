package com.prismtv.tv.samples

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.prismtv.tv.Nav

/**
 * One place where Prism TV Launcher and the Kodi skin differ (Trung, 9 Dec 2026: "if there is any disparity,
 * prompt me with sample and let me chose which one to go ahead"). [launcher] and [skin] say in a line what each does;
 * [chosen] is his answer of 9 Dec 2026 (or Claude's, where he left it to "whichever is closest to tvOS 27").
 */
data class Sample(val id: String, val title: String, val launcher: String, val skin: String, val chosen: String)

/**
 * The design samples: one page per difference, the launcher's version on the left (A) and the skin's on the right
 * (B), both drawn by the app in the look in use, and his pick. Up and Down turn the pages, Left and Right pick a side
 * to look at, Back closes.
 */
class SamplesModel(private val close: () -> Unit) {
    var page by mutableIntStateOf(0)
        private set

    /** 0: the launcher's (A), 1: the skin's (B). */
    var side by mutableIntStateOf(1)
        private set

    fun open(at: Int) {
        page = at.coerceIn(0, SAMPLES.size - 1)
        side = 1
    }

    fun onKey(k: Nav): Boolean {
        when (k) {
            Nav.UP -> page = (page - 1 + SAMPLES.size) % SAMPLES.size
            Nav.DOWN -> page = (page + 1) % SAMPLES.size
            Nav.LEFT -> side = 0
            Nav.RIGHT -> side = 1
            Nav.BACK, Nav.MENU -> close()
            else -> Unit
        }
        return true
    }

    companion object {
        val SAMPLES = listOf(
            Sample(
                "switch", "Switches",
                "Larger switch (46 x 28), blue when on (violet in Balanced).",
                "Small switch (34 x 16), green when on, as on Apple TV.",
                "B",
            ),
            Sample(
                "row", "Settings rows at rest",
                "A fuller fill (62 % in Light, 46 % in Balanced and Dark) with a white rim.",
                "A lighter fill (50 % Light, 42 % Balanced, 50 % Dark), a faint rim in Dark only.",
                "B",
            ),
            Sample(
                "liquid", "Inside Liquid Glass",
                "Sharp inside: what is behind the bar stays clear, bent at the rim like a lens.",
                "Blurred inside: what is behind the bar is softened, bent at the rim.",
                "A in Clear Liquid Glass, B in Liquid Glass",
            ),
            Sample(
                "background", "Settings background",
                "Always the Home picture blurred: High (shown, its default), Medium or Low.",
                "Plain by default, or the Home picture blurred in three strengths.",
                "B, Blurred to start",
            ),
            Sample(
                "textsize", "Text size steps",
                "Nine steps, from 90 % to 140 % (Default is the second).",
                "Five steps, from 84 % to 116 % (Default is the middle one).",
                "B",
            ),
            Sample(
                "names", "Step names",
                "More Solid Liquid Glass, More Solid Frosted Glass; Material colour: System, Clear; Settings transparency: High, Medium, Low.",
                "Liquid Glass, Frosted Glass; Material colour: Same as System Colour, Clear Glass; Settings background: Plain, Blurred…",
                "B",
            ),
            Sample(
                "slider", "Slider pages",
                "Large title, taller preview, every step named under its dot.",
                "Smaller title, one name and a line under the preview, the two ends named.",
                "A",
            ),
            Sample(
                "structure", "How Settings is laid out",
                "One list of sections; each opens a page of its own.",
                "Tabs along the top, the focused row's tile and help on the left, its rows on the right.",
                "A",
            ),
        )
    }
}
