package com.prismtv.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogMaskTest {
    @Test
    fun linksKeysPlacesAndKeptSecretsAreMasked() {
        val stored = mapOf(
            "tmdb_api_key" to "abc123secretvalue",
            "trakt_token" to """{"access_token":"tok-987654","refresh_token":"ref-123456"}""",
            "addon_links" to "https://one.example/a/manifest.json https://two.example/b",
            "weather_place" to """{"name":"Somewhere","lat":-27.47,"lon":153.02}""",
            "theme" to "dark",
        )
        val secrets = LogMask.secrets(stored)
        assertTrue("tok-987654" in secrets)
        assertFalse("dark" in secrets)
        val log = """
            12-13 10:00 I Prism: asked with abc123secretvalue and tok-987654
            12-13 10:01 I Prism: GET https://api.example.com/x?api_key=zzz done
            12-13 10:02 I Prism: weather for Somewhere at -27.4698, 153.0251
            12-13 10:03 I Prism: write a@b.com key=hello lat=-27.47
            12-13 10:04 I Wifi: 00:11:22:33:44:55 aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            12-13 10:05 I Clock: time zone: Australia/Brisbane
        """.trimIndent()
        val out = LogMask.mask(log, secrets)
        for (gone in listOf("abc123secretvalue", "tok-987654", "api.example.com", "Somewhere", "27.4698", "a@b.com", "hello", "00:11:22", "Brisbane", "aaaaaaaa")) {
            assertFalse("$gone in:\n$out", gone in out)
        }
        assertTrue("https://<link>" in out)
        assertTrue("<coords>" in out)
        assertTrue(LogMask.page(out, secrets).startsWith("Prism TV: the app's log"))
    }

    @Test
    fun diagnosticsNameAnAddOnOrShowOnlyItsHost() {
        val lines = Diagnostics.lines(
            "Working",
            listOf(Diagnostics.Tracker("Trakt", true, true, true), Diagnostics.Tracker("Simkl", false, false, false)),
            listOf("https://good.example/secret-path/manifest.json", "https://user@bad.example/private?k=1"),
        ) { if ("good" in it) "Good add-on" else null }
        assertEquals(
            listOf("TMDb: Working", "Trakt: connected (main source)", "Simkl: not set up (off)", "Add-on links: 2", "  Good add-on: OK", "  bad.example: no answer"),
            lines,
        )
    }

    @Test
    fun aWorkingTmdbKeyReadsOkNotNoAnswer() {
        // seen on his boxes 21 Dec 2026: TMDb answered, Diagnostics said "no answer (network)"
        assertEquals("OK", Diagnostics.tmdbState { null })
        assertEquals("key refused", Diagnostics.tmdbState { com.prismtv.core.browse.TmdbTrouble.KEY_REFUSED })
        assertEquals("no key yet", Diagnostics.tmdbState { com.prismtv.core.browse.TmdbTrouble.NO_KEY })
        assertEquals("no answer (network)", Diagnostics.tmdbState { throw java.io.IOException("down") })
        assertEquals("no answer (network)", Diagnostics.tmdbState(null))
    }

    @Test
    fun addOnsFromAccountsAreCountedBesideTheTypedLinks() {
        val lines = Diagnostics.lines("OK", emptyList(), emptyList(), fromAccounts = 9) { null }
        assertEquals(listOf("TMDb: OK", "Add-ons from accounts: 9", "Add-on links: 0"), lines)
    }
}
