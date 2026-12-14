package com.prismtv.core.play

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurroundFramesTest {
    private fun pcm16(channels: Int, samples: Int, value: (Int, Int) -> Short): ByteBuffer {
        val b = ByteBuffer.allocate(channels * samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) for (c in 0 until channels) b.putShort(value(i, c))
        b.flip()
        return b
    }

    @Test
    fun sixChannelsGoAcrossInTheirOrderAsFramesOf1536WithTheirTimes() {
        val f = SurroundFrames(6, 48_000)
        val got = mutableListOf<Pair<List<Float>, Long>>()
        // 2000 samples at 1 s: one frame (1536), 464 held
        f.add(pcm16(6, 2000) { i, c -> if (i == 0) ((c + 1) * 1000).toShort() else 0 }, false, 1_000_000L) { planar, t ->
            got += (0 until 6).map { planar[it * SurroundFrames.FRAME] } to t
        }
        assertEquals(1, got.size)
        assertEquals(listOf(1000, 2000, 3000, 4000, 5000, 6000).map { it / 32768f }, got[0].first)
        assertEquals(1_000_000L, got[0].second)
        assertEquals(464, f.held)
        // the next frame starts 1536 samples (32 ms) after the first
        f.add(pcm16(6, 1072) { _, _ -> 0 }, false, 1_041_666L) { _, t -> got += emptyList<Float>() to t }
        assertEquals(2, got.size)
        assertEquals(1_032_000L, got[1].second)
        assertEquals(0, f.held)
    }

    @Test
    fun sevenPointOneFoldsEachSideIntoTheBack() {
        val f = SurroundFrames(8, 48_000)
        var back = 0f to 0f
        var centre = 0f
        f.add(pcm16(8, SurroundFrames.FRAME) { _, c -> intArrayOf(0, 0, 8000, 0, 10000, 0, 10000, 20000)[c].toShort() }, false, 0) { p, _ ->
            back = p[4 * SurroundFrames.FRAME] to p[5 * SurroundFrames.FRAME]
            centre = p[2 * SurroundFrames.FRAME]
        }
        assertEquals(20000 / 32768f * 0.70710677f, back.first, 1e-5f)
        assertEquals(20000 / 32768f * 0.70710677f, back.second, 1e-5f)
        assertEquals(8000 / 32768f, centre, 1e-6f)
    }

    @Test
    fun floatSoundIsReadAsItIsAndClearForgetsWhatWasHeld() {
        val f = SurroundFrames(6, 48_000)
        val b = ByteBuffer.allocate(6 * 10 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(60) { b.putFloat(0.5f) }
        b.flip()
        f.add(b, true, 0) { _, _ -> }
        assertEquals(10, f.held)
        f.clear()
        assertEquals(0, f.held)
    }

    @Test
    fun onlyFiveAndSevenPointOneAtDolbysRatesAreTaken() {
        assertTrue(SurroundFrames.takes(6, 48_000))
        assertTrue(SurroundFrames.takes(8, 44_100))
        assertFalse(SurroundFrames.takes(2, 48_000))
        assertFalse(SurroundFrames.takes(6, 96_000))
    }

    @Test
    fun theSettingIsOffWithStereoSoundOrWithoutDolbyOnTheHdmi() {
        val dolby = BoxCaps(passthrough = listOf("Dolby Digital"), encoder = true)
        val on = { id: String -> if (id == AudioConvert.ID) "eac3" else "" }
        assertEquals(AudioConvert.EAC3, PlayerSetup.from(on, dolby).convert)
        assertEquals(AudioConvert.OFF, PlayerSetup.from(on, BoxCaps()).convert)
        // a build without the encoder: the setting is hidden and nothing is converted
        assertEquals(AudioConvert.OFF, PlayerSetup.from(on, dolby.copy(encoder = false)).convert)
        val stereo = { id: String -> when (id) { AudioConvert.ID -> "eac3"; PlayerSetup.DOWNMIX -> "true"; else -> "" } }
        assertEquals(AudioConvert.OFF, PlayerSetup.from(stereo, dolby).convert)
    }
}
