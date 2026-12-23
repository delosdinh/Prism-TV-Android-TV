package com.prismtv.core.diag

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class BusyTest {
    @Test
    fun busySaysWhatRunsAndWhatWasSlow() {
        val lines = ArrayList<String>()
        Busy.log = { lines += it }
        try {
            assertEquals("nothing", Busy.now())
            Busy.run("home: refresh") {
                Busy.run("history: trakt") {
                    Busy.run("history: trakt") { assertEquals("history: trakt x2, home: refresh", Busy.now()) }
                }
                assertEquals("home: refresh", Busy.now())
            }
            assertEquals("nothing", Busy.now())
            // a job that throws still leaves
            runCatching { Busy.run("broken") { error("no") } }
            assertEquals("nothing", Busy.now())
            assertTrue(lines.isEmpty())                        // none slow
        } finally {
            Busy.log = {}
        }
    }

    @Test
    fun aJobThatMadeALotSaysSoSlowOrNot() {
        val mb = 1024L * 1024
        assertNull(Busy.line("home: load a hub", 900, 10 * mb))
        assertNull(Busy.line("home: load a hub", 900, -1))
        assertEquals("Busy: history: refresh took 0.9 s, 120 MB made meanwhile", Busy.line("history: refresh", 900, 120 * mb))
        assertEquals("Busy: history: refresh took 4.7 s", Busy.line("history: refresh", 4_700, -1))
        assertEquals("Busy: history: refresh took 4.7 s, 260 MB made meanwhile", Busy.line("history: refresh", 4_700, 260 * mb))
        var made = 0L
        val lines = ArrayList<String>()
        Busy.allocated = { made }
        Busy.log = { lines += it }
        try {
            Busy.run("history: nuvio playback") { made += 200 * mb }
            assertEquals(1, lines.size)
            assertTrue(lines[0], lines[0].startsWith("Busy: history: nuvio playback took 0.") && lines[0].endsWith(" s, 200 MB made meanwhile"))
        } finally {
            Busy.allocated = { -1L }
            Busy.log = {}
        }
    }

    @Test
    fun memoryWatchSpeaksOnAJumpOrAHighHeapOnlyNowAndThen() {
        var now = 0L
        val w = MemoryWatch { now }
        val mb = 1024L * 1024
        assertNull(w.sample(100 * mb, "home", "nothing"))             // the first sample only sets the mark
        now += 2_000
        assertNull(w.sample(140 * mb, "home", "nothing"))             // +40 MB: quiet
        now += 2_000
        assertEquals("Memory: Java heap 240 MB (was 140 MB) on home; busy: home: refresh", w.sample(240 * mb, "home", "home: refresh"))
        now += 2_000
        assertNull(w.sample(320 * mb, "home", "home: refresh"))       // high, but said 2 s ago
        now += 4_000
        assertEquals("Memory: Java heap 300 MB (was 320 MB) on title; busy: nothing", w.sample(300 * mb, "title", "nothing"))
        now += 6_000
        assertNull(w.sample(90 * mb, "title", "nothing"))             // back down
    }
}
