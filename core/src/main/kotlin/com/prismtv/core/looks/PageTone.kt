package com.prismtv.core.looks

/**
 * (Kodi 0.99.146, the add-on's pagetone.py and the skin's ds_veil_more) A second veil over Home's blurred picture behind
 * Settings-type pages (Settings, Search, Music, the lists), where the picture needs it. His box's look check of 30 Dec
 * 2026 (Light and Balanced, page by page, over his own Home pictures): over a bright picture Balanced's navy veil left
 * white words at 1.6 : 1, over a dark one Light's white veil left a mid-tone on which Light's grey words read 1.7 : 1.
 * The launcher's veils stay as they are; the second one comes on only where the picture needs it: white in Light when a
 * part of the picture is dark, the look's backdrop colour in Balanced when a part of it is bright. Dark is left as it is.
 */
object PageTone {
    /** The picture is looked at in a grid of this many parts across and down (each part's mean brightness). */
    const val COLS = 4
    const val ROWS = 3

    /**
     * Balanced's veil (its navy at 50 to 80 %) leaves white words 4.5 : 1 up to about 118 bright: a part over this can
     * pass it. Light's (white at 42 to 72 %) needs about 195 under its grey words: a part under [DARK_LUMA] can fall short.
     */
    const val BRIGHT_LUMA = 140f
    const val DARK_LUMA = 150f

    /** The second veil's strength: white in Light, the backdrop colour in Balanced, none in Dark (design.py VEIL_MORE). */
    const val LIGHT_MORE = 0.45f
    const val BALANCED_MORE = 0.50f

    /** The second veil's alpha for a picture whose parts are [cells] bright (0..255; null or empty: not read, none). */
    fun moreVeil(appearance: Appearance, cells: FloatArray?): Float {
        if (cells == null || cells.isEmpty()) return 0f
        return when (appearance) {
            Appearance.LIGHT -> if (cells.min() < DARK_LUMA) LIGHT_MORE else 0f
            Appearance.BALANCED -> if (cells.max() > BRIGHT_LUMA) BALANCED_MORE else 0f
            Appearance.DARK -> 0f
        }
    }
}
