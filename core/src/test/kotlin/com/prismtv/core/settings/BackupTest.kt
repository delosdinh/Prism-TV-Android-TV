package com.prismtv.core.settings

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.net.parseJson
import com.prismtv.core.phone.PhoneSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class BackupTest {
    private val zone = ZoneId.of("Australia/Brisbane")
    private val now = 1_765_600_000_000L

    @Test
    fun aBackupHoldsTheSettingsButNotTheBoxsOwn() {
        val b = Backup.make(mapOf("tmdb_api_key" to "k", "phone_key" to "abc", "status_trakt" to "x", "appearance" to "dark"), "0.2.0", now, zone)
        val p = Backup.unpack(parseJson(b.toString()))!!
        assertFalse(p.fromKodi)
        assertEquals(mapOf("appearance" to "dark", "tmdb_api_key" to "k"), p.settings)
        assertTrue(Backup.fileName(now, zone).matches(Regex("prismtv-backup-\\d{4}-\\d{2}-\\d{2}\\.json")))
        assertTrue(Backup.summary(b).startsWith("Backup of "))
        assertTrue(Backup.summary(b).endsWith("(Prism TV 0.2.0): 2 settings."))
    }

    @Test
    fun puttingBackThisAppsBackupReplacesEverythingButTheBoxsOwn() {
        val p = Backup.unpack(Backup.make(mapOf("appearance" to "dark", "tmdb_api_key" to "k"), "0.2.0", now, zone))!!
        val stored = mapOf("appearance" to "light", "mdblist_api_key" to "old", "phone_key" to "mine")
        val writes = LinkedHashMap<String, String?>()
        val text = Backup.apply(p, stored, accept = { _, _ -> null }, write = { id, v -> writes[id] = v })
        assertEquals(mapOf("mdblist_api_key" to null, "appearance" to "dark", "tmdb_api_key" to "k"), writes)
        assertEquals("Restored your settings, sign-ins and lists.", text)
    }

    @Test
    fun theKodiAddOnsBackupGivesItsCheckedSettingsAndRowsButNotItsSignIns() {
        val kodi = """{"prismtv-backup": 2, "made_text": "01 Dec 2026, 20:00", "version": "0.99.90",
            "settings": {"appearance": "dark", "lang_second": "klingon", "tmdb_api_key": " key ", "status_x": "1", "nothing": "x"},
            "files": {"trakt_token.json": {"access_token": "a"}, "layout.json": {"watch": [{"id": "trending_movies", "shape": "poster"}, {"id": "nope"}]}},
            "skin": {}}"""
        val p = Backup.unpack(parseJson(kodi))!!
        assertTrue(p.fromKodi)
        assertEquals(listOf("Trakt"), p.signIns)
        val rows = HomeLayout.read(p.layout!!)["watch"]!!
        assertEquals(listOf("trending_movies"), rows.map { it.id })
        val spec = PhoneSettings.spec(all = true)
        val writes = LinkedHashMap<String, String?>()
        val text = Backup.apply(
            p, emptyMap(),
            accept = { id, v -> if (id == "tmdb_api_key") v.trim() else PhoneSettings.accept(id, v, spec) },
            write = { id, v -> writes[id] = v },
        )
        assertEquals("dark", writes["appearance"])
        assertEquals("key", writes["tmdb_api_key"])
        assertFalse("lang_second" in writes)       // not one of its choices
        assertFalse("nothing" in writes)
        assertTrue(HomeLayout.ID in writes)
        assertTrue(text, text.startsWith("Restored 2 settings from the Kodi add-on and Home’s rows."))
        assertTrue(text, text.contains("Sign in again here to Trakt"))
    }

    @Test
    fun aKodiBackupsHomeLayoutGoesToTheAppsKeyNeverOverTheRows() {
        // Kodi keeps Home layout as "home_layout", where the app keeps Edit Home's rows (Kodi 0.99.160's list)
        val kodi = """{"prismtv-backup": 2, "version": "0.99.160", "settings": {"home_layout": "peek", "bar_hide_peek": "true", "row_guide": "true"}, "files": {}, "skin": {}}"""
        val p = Backup.unpack(parseJson(kodi))!!
        val spec = PhoneSettings.spec(all = true)
        val writes = LinkedHashMap<String, String?>()
        Backup.apply(p, emptyMap(), accept = { id, v -> PhoneSettings.accept(id, v, spec) }, write = { id, v -> writes[id] = v })
        assertEquals("peek", writes[AndroidCatalogue.HOME_LAYOUT])
        assertFalse(HomeLayout.ID in writes)
        assertEquals("true", writes["bar_hide_peek"])
        assertEquals("true", writes["row_guide"])
        // the app's own backup keeps its rows under that key, as they are
        val own = Backup.unpack(Backup.make(mapOf(HomeLayout.ID to "{}"), "1.0.4", 0L, java.time.ZoneOffset.UTC))!!
        assertEquals("{}", own.settings[HomeLayout.ID])
    }

    @Test
    fun otherFilesAreNotBackups() {
        assertNull(Backup.unpack(parseJson("""{"settings": {}}""")))
        assertNull(Backup.unpack(parseJson("""{"prismtv-backup": 3, "settings": {}}""")))
        assertNull(Backup.unpack(parseJson("[1, 2]")))
        assertEquals("", Backup.summary(parseJson("{}")))
    }
}
