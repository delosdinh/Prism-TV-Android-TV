package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lyrics translated on the box: which models a song needs, and how each gets there once. */
class BoxTranslatorTest {
    private val folder = File.createTempFile("lyrics", "").let { it.delete(); File(it.path) }

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    /** Knows a language by a word of it, and puts the model's pair before each line. */
    private class Pretend : LyricsEngine {
        val ran = ArrayList<String>()
        override fun languageOf(text: String) = when {
            "안녕" in text -> "ko"
            "你" in text -> "zh-Hans"
            "Hola" in text -> "es"
            "Chào" in text -> "vi"
            "Salve" in text -> "la"
            "Konya" in text -> ""
            text.any { it.isLetter() } -> "en"
            else -> ""
        }
        override fun isEnglish(text: String) = "Konya" !in text
        override fun translate(model: File, lines: List<String>): List<String>? {
            ran += model.name
            assertTrue(File(model, "model").isFile)
            return lines.map { "${model.name.substringBeforeLast('-')}:$it" }
        }
    }

    private fun sum(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun model(pair: String) = BoxTranslator.Model(pair, "3.0", 24, mapOf("model" to sum("m$pair"), "vocab" to sum("v$pair")))

    private val models = listOf("en-vi", "ko-en", "es-en", "en-ko", "vi-en", "en-de", "en-fr", "en-it", "en-zh-Hans").associateWith(::model)

    private inner class Shelf(var broken: Boolean = false) : Http {
        val asked = ArrayList<String>()
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")
        override fun open(url: String, headers: Map<String, String>): InputStream? {
            asked += url
            assertTrue(headers.isEmpty())
            val pair = url.substringAfterLast('/').removeSuffix("-3.0.zip")
            if (pair !in models) return null
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { z ->
                for ((n, words) in listOf("../../out" to "x", "model" to if (broken) "other" else "m$pair", "vocab" to "v$pair")) {
                    z.putNextEntry(ZipEntry(n))
                    z.write(words.toByteArray())
                }
            }
            return out.toByteArray().inputStream()
        }
    }

    private var now = 1_000_000L
    private val told = ArrayList<Int>()

    private fun translator(shelf: Shelf, engine: Pretend) =
        BoxTranslator(shelf, { engine }, folder, "https://example.com/m", models, { told += it }, clock = { now.also { now += 1000 } })

    @Test
    fun oneModelFromEnglishFetchedOnce() {
        val shelf = Shelf()
        val engine = Pretend()
        val t = translator(shelf, engine)
        assertEquals(Translator.Said(listOf("en-vi:Hello", "en-vi:Bye"), "en"), t.translate(listOf("Hello", "Bye"), "vi"))
        assertEquals(listOf("en-vi:Again"), t.translate(listOf("Again"), "vi")!!.lines)
        // only the model's address is asked for, never with a word of the song
        assertEquals(listOf("https://example.com/m/en-vi-3.0.zip"), shelf.asked)
        assertEquals(listOf(24), told)
        assertEquals(setOf("model", "vocab"), File(folder, "en-vi-3.0").list()!!.toSet())
        assertEquals(listOf("en-vi-3.0"), folder.list()!!.toList())
        assertFalse(File(folder.parentFile, "out").exists())
        // another start of the app finds it there
        translator(shelf, engine).translate(listOf("Hello"), "vi")
        assertEquals(1, shelf.asked.size)
    }

    @Test
    fun throughEnglishAndTheEnglishLinesOfAKoreanSongStraight() {
        val engine = Pretend()
        val t = translator(Shelf(), engine)
        val said = t.translate(listOf("안녕 내 사랑", "Baby hello", "안녕 안녕 안녕"), "vi")!!
        assertEquals(listOf("en-vi:ko-en:안녕 내 사랑", "en-vi:Baby hello", "en-vi:ko-en:안녕 안녕 안녕"), said.lines)
        assertEquals("ko", said.from)
        assertEquals(listOf(48), told)
        // to English: the English lines stay as they are
        assertEquals(listOf("ko-en:안녕 내 사랑", "Baby hello"), t.translate(listOf("안녕 내 사랑", "Baby hello"), "en")!!.lines)
        // to Korean: a Korean song is one already
        assertEquals(Translator.Said(listOf("안녕 내 사랑", "Hi"), "ko"), t.translate(listOf("안녕 내 사랑", "Hi"), "ko"))
        assertEquals(1, told.size)
    }

    /** Japanese in Roman letters was taken for Slovenian, and nonsense stood under each line (both his boxes, 2 Jan 2027). */
    @Test
    fun aSongWhoseLanguageIsNotCertainIsLeftAlone() {
        val shelf = Shelf()
        val engine = Pretend()
        val t = translator(shelf, engine)
        val song = listOf("Konya wa hanasanaide", "", "Asa made hashirou")
        assertEquals(Translator.Said(song, ""), t.translate(song, "vi"))
        assertEquals(emptyList<String>(), LyricsTranslation(t, MemoryCache()).of(song, "vi"))
        assertEquals(0, shelf.asked.size)
        // the same words under each line of its own script: only those of the script are translated
        assertEquals(listOf("en-vi:ko-en:안녕 내 사랑", "Konya wa"), t.translate(listOf("안녕 내 사랑", "Konya wa"), "vi")!!.lines)
        assertEquals(listOf("ko-en-3.0", "en-vi-3.0"), engine.ran)
    }

    @Test
    fun aLanguageItCannotDoFetchesNothing() {
        val shelf = Shelf()
        val t = translator(shelf, Pretend())
        assertEquals(listOf("Salve"), t.translate(listOf("Salve"), "vi")!!.lines)
        assertEquals("zh-CN", t.translate(listOf("你好"), "zh-CN")!!.from)
        assertEquals(listOf("en-zh-Hans:Hello"), t.translate(listOf("Hello"), "zh-CN")!!.lines)
        assertEquals(1, shelf.asked.size)
    }

    @Test
    fun aWrongFileIsNotKept() {
        val shelf = Shelf(broken = true)
        val t = translator(shelf, Pretend())
        assertNull(t.translate(listOf("Hello"), "vi"))
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        shelf.broken = false
        assertEquals(listOf("en-vi:Hello"), t.translate(listOf("Hello"), "vi")!!.lines)
        // no such file on the shelf, and a build without the library
        assertNull(BoxTranslator(shelf, { null }, folder, "https://example.com/m", models).translate(listOf("Hello"), "vi"))
        assertNull(BoxTranslator(shelf, { Pretend() }, folder, "https://example.com/m", mapOf("en-ru" to model("en-ru"))).translate(listOf("Hello"), "ru"))
    }

    @Test
    fun theModelsUsedLastStay() {
        val t = translator(Shelf(), Pretend())
        File(folder, "en-vi-2.0").mkdirs()
        File(folder, "en-de-3.0.part").mkdirs()
        for (to in listOf("vi", "de", "fr", "it", "ko")) t.translate(listOf("Hello"), to)
        t.translate(listOf("Hello"), "vi")
        t.translate(listOf("Hola"), "vi")
        assertEquals(setOf("en-vi-3.0", "es-en-3.0", "en-ko-3.0", "en-it-3.0", "en-fr-3.0"), folder.list()!!.toSet())
    }

    @Test
    fun theListHasEveryLanguageOfTheSetting() {
        val listed = BoxTranslator.LISTED
        for (c in LyricsTranslation.CHOICES.map { it.value }.filter { it != "off" && it != "en" }) {
            val name = if (c == "zh-CN") "zh-Hans" else c
            assertTrue(name, "en-$name" in listed && "$name-en" in listed)
        }
        assertEquals("en-vi-3.0", listed.getValue("en-vi").file)
        for (m in listed.values) {
            assertTrue(m.pair, m.megabytes in 8..60 && "model" in m.files && ("vocab" in m.files || m.files.keys.containsAll(setOf("srcvocab", "trgvocab"))))
            assertTrue(m.pair, m.files.values.all { it.matches(Regex("[0-9a-f]{64}")) })
        }
    }
}
