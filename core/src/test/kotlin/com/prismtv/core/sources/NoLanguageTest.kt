package com.prismtv.core.sources

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** (Kodi 0.99.146) Audio tagged with no language is no foreign language: automatic subtitles stay off for it. */
class NoLanguageTest {
    @Test
    fun tagsThatNameNoLanguage() {
        for (t in listOf(null, "", " ", "und", "UND", "mul", "zxx", "mis", "unknown", "qaa", "qtz", "und-Latn")) assertTrue(t ?: "null", Languages.noLanguage(t))
        for (t in listOf("en", "eng", "vie", "ja", "pt-BR", "qua", "zh-Hans")) assertFalse(t, Languages.noLanguage(t))
    }
}
