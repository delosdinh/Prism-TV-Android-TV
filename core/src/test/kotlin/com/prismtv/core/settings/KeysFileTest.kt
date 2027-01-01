package com.prismtv.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysFileTest {
    @Test
    fun keysAreFoundByTheNamesBesideThem() {
        val text = """
            TMDb API key: abcdef0123456789abcdef0123456789
            Trakt client secret = 0000secret0000secret0000
            Trakt Client ID: 1111id1111id1111id
            MDBList
            mdblistvalue0123456789
            a line with nothing
        """.trimIndent()
        val found = KeysFile.parse(text)
        assertEquals("abcdef0123456789abcdef0123456789", found["tmdb_api_key"])
        assertEquals("0000secret0000secret0000", found["trakt_client_secret"])
        assertEquals("1111id1111id1111id", found["trakt_client_id"])
        assertEquals("mdblistvalue0123456789", found["mdblist_api_key"])
        assertEquals(4, found.size)
        assertEquals("TMDb key, Trakt Client Secret, Trakt Client ID, MDBList key", KeysFile.said(found))
    }

    @Test
    fun jsonAndATokenGivenAsAKey() {
        val found = KeysFile.parse("""{"tmdb": "eyJhbGciOiJIUzI1NiJ9.token", "fanart": "fan123", "simkl": "sim123", "other": "x"}""")
        assertEquals(mapOf("tmdb_token" to "eyJhbGciOiJIUzI1NiJ9.token", "fanart_api_key" to "fan123", "simkl_client_id" to "sim123"), found)
        assertTrue(KeysFile.parse("nothing here at all").isEmpty())
        assertTrue(KeysFile.parse("").isEmpty())
    }
}
