package com.prismtv.core.music

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Kept
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The translation under each line of the lyrics (the Kodi add-on's tests/test_v099141_lyrics.py). */
class LyricsTranslationTest {
    private class Kept30 : Cache {
        val all = HashMap<String, Kept>()
        override fun read(key: String) = all[key]
        override fun write(key: String, kept: Kept) { all[key] = kept }
    }

    private class Asked(private val from: String = "en", private val answer: (List<String>) -> List<String>?) : Translator {
        val asked = ArrayList<List<String>>()
        override val most = 1500
        override fun translate(lines: List<String>, to: String): Translator.Said? {
            asked += lines
            return answer(lines)?.let { Translator.Said(it, from) }
        }
    }

    @Test
    fun eachLineGetsItsOwnAndIsAskedForOnce() {
        val by = Asked { l -> l.map { if (it == "Oh, oh") "oh, oh" else "vi:$it" } }
        val cache = Kept30()
        val t = LyricsTranslation(by, cache) { 1000L }
        val lines = listOf("", "Hello", "♪", "Oh, oh", " Goodbye ")
        val want = listOf("", "vi:Hello", "", "", "vi:Goodbye")
        assertEquals(want, t.of(lines, "vi"))
        assertEquals(want, t.of(lines, "vi"))
        assertEquals(listOf(listOf("Hello", "Oh, oh", "Goodbye")), by.asked)
        assertEquals(1000L + 30L * 24 * 3600 * 1000, cache.all.values.single().until)
        // another language is another answer
        t.of(lines, "de")
        assertEquals(2, by.asked.size)
    }

    @Test
    fun aSongInThatLanguageShowsNoneAndIsRemembered() {
        val by = Asked("zh-TW") { l -> l.map { "x$it" } }
        val t = LyricsTranslation(by, Kept30())
        assertEquals(emptyList<String>(), t.of(listOf("你好"), "zh-CN"))
        assertEquals(emptyList<String>(), t.of(listOf("你好"), "zh-CN"))
        assertEquals(1, by.asked.size)
        assertEquals(listOf("x你好"), t.of(listOf("你好"), "vi"))
        assertEquals(emptyList<String>(), t.of(listOf("你好"), "off"))
        assertEquals(emptyList<String>(), t.of(listOf("♪", ""), "vi"))
        assertEquals(2, by.asked.size)
    }

    @Test
    fun noAnswerIsNotKept() {
        var down = true
        val by = Asked { l -> if (down) null else l.map { "vi:$it" } }
        val cache = Kept30()
        val t = LyricsTranslation(by, cache)
        assertNull(t.of(listOf("Hello"), "vi"))
        assertTrue(cache.all.isEmpty())
        down = false
        assertEquals(listOf("vi:Hello"), t.of(listOf("Hello"), "vi"))
    }

    @Test
    fun aLongSongGoesInPartsAndAPartThatLostALineShowsNone() {
        val line = "a".repeat(700)
        val lines = listOf(line, line + "b", line + "c", line + "d", line + "e")
        val by = Asked { l -> if (l.any { it.endsWith("c") }) l.drop(1) else l.map { "vi" } }
        assertEquals(listOf("vi", "vi", "", "", "vi"), LyricsTranslation(by, Kept30()).of(lines, "vi"))
        assertEquals(listOf(2, 2, 1), by.asked.map { it.size })
    }
}
