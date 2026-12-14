package com.prismtv.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** His 14 Dec 2026: "Can it do the filling of text lyrics as it plays like Apple Music?" */
class LyricsFillTest {
    @Test
    fun `a line lights from the left over its time, done just before the next`() {
        val lines = Lrc.parse("[00:10.00]I've been waiting for you so long\n[00:14.00]Next line")
        assertEquals(0.0, Lrc.sung(lines, 0, 9.0), 1e-9)
        assertEquals(0.5, Lrc.sung(lines, 0, 10.0 + 4.0 * 0.95 / 2), 1e-6)
        assertEquals(1.0, Lrc.sung(lines, 0, 13.9), 1e-9)
    }

    @Test
    fun `a short line before a long pause lights at a singer's pace, not over the pause`() {
        val lines = Lrc.parse("[00:10.00]Oh\n[00:20.00]Later")
        assertEquals(1.0, Lrc.sung(lines, 0, 10.0 + Lrc.SING_START + 2 * Lrc.SING_PER_LETTER + 0.01), 1e-9)
    }

    @Test
    fun `a line that times its words lights word by word`() {
        val lines = Lrc.parse("[00:10.00]<00:10.00>Hello <00:11.00>world\n[00:13.00]Next")
        val l = lines[0]
        assertEquals("Hello world", l.words)
        assertEquals(listOf(LyricMark(0, 10.0), LyricMark(6, 11.0)), l.marks)
        assertEquals(3.0 / 11, Lrc.sung(lines, 0, 10.5), 1e-6)
        assertEquals(6.0 / 11, Lrc.sung(lines, 0, 11.0), 1e-6)
        assertTrue(Lrc.sung(lines, 0, 11.5) > 6.0 / 11)
        assertEquals(1.0, Lrc.sung(lines, 0, 12.99), 1e-9)
    }
}
