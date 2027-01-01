package com.prismtv.tv

import com.prismtv.tv.ui.PlotCut
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a synopsis may be cut before "… MORE": after words, and between the letters of Japanese and Chinese. */
class PlotCutTest {
    private fun pieces(text: String): List<String> {
        val points = PlotCut.points(text)
        return (1..points.size).map { PlotCut.upTo(text, points, it) }
    }

    @Test
    fun wordsWhereThereAreSpacesLettersWhereThereAreNone() {
        assertEquals(listOf("Cobb,", "Cobb, a", "Cobb, a thief."), pieces("Cobb, a thief."))
        assertEquals("", PlotCut.upTo("Cobb", PlotCut.points("Cobb"), 0))
        // a Japanese synopsis has no spaces: cut after any letter (it was cut to nothing but "… MORE")
        val ja = "夢の中に入り込む。"
        assertEquals(ja.length, PlotCut.points(ja).size)
        assertEquals("夢の中", PlotCut.upTo(ja, PlotCut.points(ja), 3))
        assertEquals(listOf("盗", "盗み", "盗み Cobb"), pieces("盗み Cobb"))
        // Korean and Vietnamese are written with spaces: by words
        assertEquals(listOf("코브는", "코브는 도둑이다"), pieces("코브는 도둑이다"))
        // two spaces are one cut
        assertEquals(listOf("Cobb", "Cobb  là", "Cobb  là tên"), pieces("Cobb  là tên"))
    }
}
