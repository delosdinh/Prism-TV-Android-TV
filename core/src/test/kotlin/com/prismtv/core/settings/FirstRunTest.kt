package com.prismtv.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunTest {
    @Test
    fun theWelcomeIsDueWithoutATmdbKeyAndSaysWhatWasSaved() {
        val s = mutableMapOf<String, String>()
        val read = { k: String -> s[k].orEmpty() }
        assertTrue(FirstRun.due(read))
        val before = FirstRun.snapshot(read)
        s["omdb_api_key"] = "o"
        s["tmdb_token"] = "eyJ..."
        s["tmdb_api_key"] = "k"
        // TMDb once, in the page's order
        assertEquals(listOf("TMDb", "OMDb"), FirstRun.saved(before, read))
        assertFalse(FirstRun.due(read))
        // then the question about the watch history, until a source is picked
        assertTrue(FirstRun.askMain(read))
        s["sync_main"] = "trakt"
        assertFalse(FirstRun.askMain(read))
    }

    @Test
    fun aTypedTmdbKeyFindsItsSettingAndAnAddOnLinkJoinsTheOthers() {
        val s = mutableMapOf("addon_links" to "https://a.example/manifest.json")
        val read = { k: String -> s[k].orEmpty() }
        assertEquals(mapOf("tmdb_api_key" to "0123456789abcdef0123456789abcdef", "tmdb_token" to ""), FirstRun.store("tmdb", " 0123456789abcdef0123456789abcdef ", read))
        assertEquals(mapOf("tmdb_token" to "eyJhbGciOiJIUzI1NiJ9.e30.x", "tmdb_api_key" to ""), FirstRun.store("tmdb", "eyJhbGciOiJIUzI1NiJ9.e30.x", read))
        assertEquals(mapOf("addon_links" to "https://a.example/manifest.json\nhttps://b.example/manifest.json"), FirstRun.store("addon_links", "https://b.example/manifest.json", read))
        assertEquals(emptyMap<String, String>(), FirstRun.store("addon_links", "https://a.example/manifest.json", read))
        assertEquals(emptyMap<String, String>(), FirstRun.store("omdb_api_key", "  ", read))
    }
}
