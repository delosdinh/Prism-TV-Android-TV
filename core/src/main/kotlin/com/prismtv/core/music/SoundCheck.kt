package com.prismtv.core.music

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Sound check (the add-on's even volume, music.level_of and atmos_level): each song's loudness from Deezer ("gain",
 * about LUFS: nearer 0 for a louder master) sets its level before it plays. "Even between songs" brings a song to
 * [REFERENCE] (about -18.4 LUFS, ReplayGain 2's -18), stopping [SOFTEN] dB short of it, never more than 15 dB down
 * (Kodi's range). "Match Dolby Atmos" brings it to [ATMOS_TARGET], the level Dolby Atmos songs play at. Never louder
 * than the song itself. Dolby Atmos goes to the amplifier untouched.
 *
 * (Kodi 0.99.139; Trung, 28 Dec 2026: "Match to Atmos still not quite there, lossless tracks still louder".) Measured
 * on his box: his Atmos songs carry a dialogue level of -17 to -19, and a Dolby decoder (his TV or amplifier) plays a
 * Dolby stream with its dialogue at -31 (line mode), 12 to 14 dB down; the -18 the files are made at is not how loud
 * they play. So lossless songs aimed at -23 (the old -18.4 less 5) played 8 to 10 dB above them. Kodi reaches -31 with
 * its preamp (-15 dB at most) plus its own volume 12 dB lower while the music plays, so a song can come down 27 dB
 * there. The player's volume here goes as low as it is asked to, so no second step is needed: the song is brought to
 * -31 directly, at most [ATMOS_FLOOR] dB down as in Kodi. (Kodi also stops 12 dB down at the top, where its preamp
 * reaches 0 under the lowered volume; only songs quieter than -19 LUFS meet that, and here they keep their level.)
 * Assumed, as in Kodi: the TV or amplifier plays Dolby in line mode.
 */
object SoundCheck {
    const val ID = "sound_check"
    const val OFF = "off"
    const val EVEN = "even"
    const val ATMOS = "atmos"

    const val REFERENCE = -18.4
    const val SOFTEN = 4.0

    /** Where "Match Dolby Atmos" aims (LUFS): Dolby's line-mode dialogue level, how loud Atmos songs play. */
    const val ATMOS_TARGET = -31.0

    /** The most "Match Dolby Atmos" brings a song down, dB (Kodi's 15 dB preamp and 12 dB lower volume). */
    const val ATMOS_FLOOR = -27.0

    /** A song Deezer has no value for is taken to be this loud (the middle of 57 of his songs). */
    const val TYPICAL_LOUDNESS = -9.5

    /** The level for a song [gain] loud (null: as a typical one), in dB between -15 and 0, in steps of 0.2. */
    fun levelDb(gain: Double?, mode: String): Double {
        val loud = gain ?: TYPICAL_LOUDNESS
        val value = if (mode == ATMOS) (ATMOS_TARGET - loud).coerceIn(ATMOS_FLOOR, 0.0) else (REFERENCE - loud + SOFTEN).coerceIn(-15.0, 0.0)
        return (value / 0.2).roundToInt() * 0.2
    }

    /** The player's volume (0..1) for a level in dB. */
    fun volume(db: Double): Float = 10.0.pow(db / 20.0).toFloat()

    /** The song's volume, or null when Sound check is off or the song is Dolby Atmos (it goes to the amplifier as it is). */
    fun volumeFor(mode: String, quality: List<String>, gain: Double?): Float? =
        if (mode != EVEN && mode != ATMOS || "Dolby Atmos" in quality) null else volume(levelDb(gain, mode))
}
