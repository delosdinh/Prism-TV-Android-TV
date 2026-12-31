package com.prismtv.core.words

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prism TV's own words in other languages: the tables, and how a line is looked up. */
class WordsTest {
    private val others = WordLanguage.entries - WordLanguage.ENGLISH
    private fun words(l: WordLanguage) = Words.load(l)
    private val german = words(WordLanguage.GERMAN)
    private val russian = words(WordLanguage.RUSSIAN)
    private val places = Regex("""\{\d\}""")

    @Test fun `every table holds the same words with the same places`() {
        val keys = Words.table(WordLanguage.GERMAN)!!.keys
        assertTrue(keys.size > 2000)
        for (l in others) {
            val t = Words.table(l)!!
            assertEquals(l.code, keys, t.keys)
            for ((k, v) in t) {
                assertTrue("${l.code}: $k", v.isNotBlank())
                val forms = v.split('|')
                assertTrue("${l.code}: $v", forms.size == 1 || (l == WordLanguage.RUSSIAN && forms.size == 3))
                val want = places.findAll(k).map { it.value }.toSet()
                for (f in forms) assertEquals("${l.code}: $k", want, places.findAll(f).map { it.value }.toSet())
            }
        }
    }

    @Test fun `the setting, or the box's own language, else English`() {
        assertEquals(WordLanguage.VIETNAMESE, WordLanguage.of("vi", "en-AU"))
        assertEquals(WordLanguage.GERMAN, WordLanguage.of("auto", "de-AT"))
        assertEquals(WordLanguage.PORTUGUESE, WordLanguage.of("", "pt_BR"))
        assertEquals(WordLanguage.CHINESE, WordLanguage.of("auto", "zh-Hans-CN"))
        assertEquals(WordLanguage.ENGLISH, WordLanguage.of("auto", "nl-NL"))
        assertEquals(WordLanguage.ENGLISH, WordLanguage.of("en", "de-DE"))
    }

    @Test fun `words, places and what stands in them`() {
        assertEquals("Einstellungen", german.of("Settings"))
        assertEquals("noch 42 Min.", german.of("42 min left"))
        assertEquals("Aus „Weiterschauen“ entfernt", german.of("Removed from Continue Watching"))
        assertEquals("Cài đặt", words(WordLanguage.VIETNAMESE).of("Settings"))
        // both apostrophes are one
        assertEquals(german.of("Couldn’t reach GitHub."), german.of("Couldn't reach GitHub."))
        // a line in capitals
        assertEquals("EINSTELLUNGEN", german.of("SETTINGS"))
        // the space round a word stays
        assertEquals(" Einstellungen ", german.of(" Settings "))
    }

    @Test fun `a line of parts, and what is not Prism TV's stays`() {
        assertEquals("Staffel 2  ·  Folge 5", german.of("Season 2  ·  Episode 5"))
        assertEquals("2021  ·  Drama  ·  Something Of Its Own", german.of("2021  ·  Drama  ·  Something Of Its Own"))
        assertEquals("The Name of the Rose", german.of("The Name of the Rose"))
        assertEquals("Lord of War", german.of("Lord of War"))
        assertEquals("3 von 8", german.of("3 of 8"))
        // a story with one known sentence in it is not half changed
        assertEquals("Nothing to play yet. He leaves town.", german.of("Nothing to play yet. He leaves town."))
        assertEquals("2160p", german.of("2160p"))
    }

    @Test fun `a paragraph, sentence by sentence`() {
        val s = german.of("Couldn’t reach GitHub. Check the box’s network and try again.")
        assertEquals("GitHub ist nicht erreichbar. Prüfe das Netzwerk der Box und versuch es noch einmal.", s)
        // no space after a Chinese full stop
        val zh = words(WordLanguage.CHINESE).of("Couldn’t reach GitHub. Check the box’s network and try again.")
        assertTrue(zh, ' ' !in zh.substringAfter("GitHub") && zh.count { it == '。' } == 2)
    }

    @Test fun `the check's Match resolution words, every sentence in every language`() {
        val help = com.prismtv.core.settings.AndroidCatalogue.rows.getValue(com.prismtv.core.play.ResolutionMatch.ID).help
        val tips = listOf(
            help, "HDR brightness: the TV doesn’t state it.", "HDR brightness the TV states: up to 812 nits.",
            "The TV states up to 812 nits in HDR, as high-end TVs do: it upscales 1080p and smaller videos better than the box. On a 2019 Shield, its AI upscaling is then left out for those videos.",
            "The TV states only 350 nits in HDR, as cheaper TVs do: a good box upscales better, without the black moment.",
            "The TV states an OLED’s deep black: it upscales 1080p and smaller videos better than the box.",
            "The TV shows no HDR, as cheaper TVs: a good box upscales better, without the black moment.",
            "The TV shows at most 1080p: there is little to upscale, and a switch only blanks the screen for a moment.",
            "The TV takes 100 or 120 Hz and Dolby Vision or HDR10+, as high-end TVs do: it upscales 1080p and smaller videos better than the box.",
            "This box and TV offer no 100 or 120 Hz, and the TV shows neither Dolby Vision nor HDR10+, as cheaper TVs: a good box upscales better, without the black moment.",
        )
        for (l in others) for (t in tips) assertTrue("${l.code}: $t", words(l).of(t) != t)
        assertTrue(german.of(tips[2]).contains("812"))
    }

    @Test fun `Russian counts in three forms`() {
        assertEquals("1 серия", russian.of("1 episode"))
        assertEquals("3 серии", russian.of("3 episodes"))
        assertEquals("5 серий", russian.of("5 episodes"))
        assertEquals("12 серий", russian.of("12 episodes"))
        assertEquals("22 серии", russian.of("22 episodes"))
    }

    @Test fun `a day as the language writes it`() {
        assertEquals("30. Sept. 1984", german.of("30 Sep 1984"))
        assertEquals("1984年9月30日", words(WordLanguage.JAPANESE).of("30 Sep 1984"))
        assertEquals("30 thg 9, 1984", words(WordLanguage.VIETNAMESE).of("30 Sep 1984"))
        assertEquals("Folge 3  ·  30. Sept. 1984", german.of("Episode 3  ·  30 Sep 1984"))
    }

    @Test fun `a named day, and a count in capitals`() {
        assertEquals("Dienstag, 5. Januar", german.of("Tuesday 5 January"))
        assertEquals("STAFFEL 2", german.of("SEASON 2"))
        assertEquals("2008  ·  12 FOLGEN", german.of("2008  ·  12 EPISODES"))
        assertEquals("3 СЕРИИ", russian.of("3 EPISODES"))
        // a name in capitals stays the name it is
        assertEquals("3 BODY PROBLEM", german.of("3 BODY PROBLEM"))
        assertEquals("THE OFFICE", german.of("THE OFFICE"))
    }

    @Test fun `a word with two meanings`() {
        assertEquals("Xóa", words(WordLanguage.VIETNAMESE).of("Clear"))
        assertEquals("Trời quang", words(WordLanguage.VIETNAMESE).of("Clear", "weather"))
        assertEquals("Trong", words(WordLanguage.VIETNAMESE).of("Clear", "glass"))
        assertEquals("Klar bei 12°.", german.of("Clear now and 12°."))
        // no second meaning kept for it: the one there is
        assertEquals("Einstellungen", german.of("Settings", "weather"))
        assertEquals("Clear", Words.NONE.of("Clear", "weather"))
    }
}
