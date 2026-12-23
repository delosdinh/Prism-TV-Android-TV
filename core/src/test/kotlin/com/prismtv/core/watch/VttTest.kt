package com.prismtv.core.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VttTest {
    @Test
    fun srtBecomesWebVttWithItsWordsAndTimes() {
        val srt = "\uFEFF1\r\n00:00:01,500 --> 00:00:03,250\r\n<i>Hello</i> <font color=\"#ffff00\">there</font>\r\n\r\n" +
            "2\r\n0:00:04,0 --> 00:00:06,000 X1:10\r\n{\\an8}Up top\r\nand --> on\r\n\r\n3\r\n00:00:07,000 --> 00:00:08,000\r\n\r\n"
        assertEquals(
            "WEBVTT\n\n00:00:01.500 --> 00:00:03.250\n<i>Hello</i> there\n\n00:00:04.000 --> 00:00:06.000\nUp top\nand -> on\n",
            Vtt.of(srt, "srt"),
        )
        assertNull(Vtt.fromSrt("not a subtitle"))
    }

    @Test
    fun assKeepsTheWordsInTheOrderOfItsFormatLine() {
        val ass = """
            [Script Info]
            Title: x

            [V4+ Styles]
            Format: Name, Fontname
            Style: Default,Arial

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:05.10,0:00:07.00,Default,,0,0,0,,Second, with a comma
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\i1}First{\i0}\Nline two\hend
            Comment: 0,0:00:03.00,0:00:04.00,Default,,0,0,0,,not shown
            Dialogue: 0,0:00:09.00,0:00:10.00,Default,,0,0,0,,{\p1}
        """.trimIndent()
        assertEquals(
            "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nFirst\nline two end\n\n00:00:05.100 --> 00:00:07.000\nSecond, with a comma\n",
            Vtt.of(ass, "ass"),
        )
    }

    @Test
    fun webVttStaysAsItIs() {
        assertEquals("WEBVTT\n\n00:01.000 --> 00:02.000\nHi\n", Vtt.of("\uFEFFWEBVTT\n\n00:01.000 --> 00:02.000\nHi\n", "vtt"))
    }
}
