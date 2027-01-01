package com.prismtv.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Control Centre's network panel (the launcher's Connection panel): bands, signal words, verdicts, the arithmetic. */
class NetMathTest {

    @Test
    fun wifiFrequenciesBecomeBandAndChannel() {
        assertEquals("2.4 GHz · Channel 1", NetMath.band(2412))
        assertEquals("2.4 GHz · Channel 6", NetMath.band(2437))
        assertEquals("2.4 GHz · Channel 14", NetMath.band(2484))
        assertEquals("5 GHz · Channel 36", NetMath.band(5180))
        assertEquals("5 GHz · Channel 149", NetMath.band(5745))
        assertEquals("6 GHz · Channel 1", NetMath.band(5955))
        assertNull(NetMath.band(-1))
        assertNull(NetMath.band(60480))
        assertEquals("Wi-Fi 6E", NetMath.wifiStandard(6, 5955))
        assertEquals("Wi-Fi 6", NetMath.wifiStandard(6, 5180))
        assertNull(NetMath.wifiStandard(1, 2412))
    }

    @Test
    fun signalWordsFollowTheLaunchersThresholds() {
        assertEquals("Excellent" to 4, NetMath.signal(-48))
        assertEquals("Good" to 3, NetMath.signal(-62))
        assertEquals("Fair" to 2, NetMath.signal(-72))
        assertEquals("Weak" to 1, NetMath.signal(-80))
    }

    @Test
    fun verdictsAndHintsSayWhatTheSpeedIsGoodFor() {
        assertTrue(NetMath.verdict(243.0).startsWith("Plenty for 4K"))
        assertEquals("Fast enough for 4K HDR streaming.", NetMath.verdict(25.0))
        assertTrue(NetMath.verdict(16.0).contains("most apps"))
        assertTrue(NetMath.verdict(8.0).startsWith("Fine for HD"))
        assertEquals("Too slow for smooth streaming.", NetMath.verdict(1.2))
        val wifi = NetDetails(connected = true, ethernet = false, name = "Wi-Fi", rssi = -52, band = "2.4 GHz · Channel 6")
        val r = SpeedResult(18.6, 31, 9, 16_400_000, 1)
        assertTrue(NetMath.hint(wifi, r)!!.startsWith("On 2.4 GHz"))
        assertTrue(NetMath.hint(wifi.copy(rssi = -76), r)!!.startsWith("The Wi-Fi signal is weak"))
        assertNull(NetMath.hint(wifi.copy(band = "5 GHz · Channel 44"), r))
        assertEquals("1 Gbps", NetMath.linkText(1000))
        assertEquals("866 Mbps", NetMath.linkText(866))
    }

    @Test
    fun speedLeavesOutTheFirstSecond() {
        // a slow first second, then 100 Mbit/s (12.5 MB a second)
        val samples = listOf(
            longArrayOf(500, 1_000_000),
            longArrayOf(1000, 2_000_000),
            longArrayOf(2000, 14_500_000),
            longArrayOf(3000, 27_000_000),
            longArrayOf(4000, 39_500_000),
        )
        assertEquals(100.0, NetMath.mbps(samples)!!, 0.01)
    }

    @Test
    fun aShortTestLeavesOutItsFirst30Percent() {
        // a gigabit line finishes 50 MB in 0.5 s: the first 0.1 s (TLS, slow start) is left out
        val samples = listOf(
            longArrayOf(100, 2_000_000),
            longArrayOf(200, 14_000_000),
            longArrayOf(300, 26_000_000),
            longArrayOf(400, 38_000_000),
            longArrayOf(500, 50_000_000),
        )
        assertEquals(960.0, NetMath.mbps(samples)!!, 0.01)
    }

    @Test
    fun noBytesMeansNoSpeed() {
        assertNull(NetMath.mbps(emptyList()))
        assertNull(NetMath.mbps(listOf(longArrayOf(7000, 0))))
    }

    @Test
    fun pingIsTheMedianAndJitterTheAverageChange() {
        assertEquals(12 to 2, NetMath.pingAndJitter(listOf(10.0, 14.0, 12.0, 13.0, 11.0)))
        assertEquals(20 to 0, NetMath.pingAndJitter(listOf(20.0)))
        assertNull(NetMath.pingAndJitter(emptyList()))
    }

    @Test
    fun speedsUnderTenKeepADecimalAndTheLastTestIsKept() {
        assertEquals("8.4", NetMath.mbpsText(8.43).replace(',', '.'))
        assertEquals("244", NetMath.mbpsText(243.6))
        val r = SpeedResult(243.6, 14, null, 50_000_000, 1_767_225_600_000)
        assertEquals(r, SpeedResult.fromKept(r.kept()))
        assertNull(SpeedResult.fromKept(""))
        assertNull(SpeedResult.fromKept("1|2|3"))
    }
}
