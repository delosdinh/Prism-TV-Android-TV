package com.prismtv.core.music

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Sound check (the add-on's even volume, music.level_of): each song's loudness from Deezer ("gain", about LUFS:
 * nearer 0 for a louder master) sets its level before it plays. The level a song needs is [REFERENCE] minus its
 * loudness (about -18.4 LUFS, ReplayGain 2's -18 and what Dolby Atmos music is made at): "Even between songs" stops
 * [SOFTEN] dB short of it, "Match Dolby Atmos" goes [ATMOS_SOFTEN] dB further down. Never louder than the song itself
 * and never more than 15 dB down (Kodi's range). Dolby Atmos goes to the amplifier untouched.
 */
object SoundCheck {
    const val ID = "sound_check"
    const val OFF = "off"
    const val EVEN = "even"
    const val ATMOS = "atmos"

    const val REFERENCE = -18.4
    const val SOFTEN = 4.0
    const val ATMOS_SOFTEN = -5.0

    /** A song Deezer has no value for is taken to be this loud (the middle of 57 of his songs). */
    const val TYPICAL_LOUDNESS = -9.5

    /** The level for a song [gain] loud (null: as a typical one), in dB between -15 and 0, in steps of 0.2. */
    fun levelDb(gain: Double?, mode: String): Double {
        val soften = if (mode == ATMOS) ATMOS_SOFTEN else SOFTEN
        val value = (REFERENCE - (gain ?: TYPICAL_LOUDNESS) + soften).coerceIn(-15.0, 0.0)
        return (value / 0.2).roundToInt() * 0.2
    }

    /** The player's volume (0..1) for a level in dB. */
    fun volume(db: Double): Float = 10.0.pow(db / 20.0).toFloat()

    /** The song's volume, or null when Sound check is off or the song is Dolby Atmos (it goes to the amplifier as it is). */
    fun volumeFor(mode: String, quality: List<String>, gain: Double?): Float? =
        if (mode != EVEN && mode != ATMOS || "Dolby Atmos" in quality) null else volume(levelDb(gain, mode))
}
