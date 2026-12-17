package com.prismtv.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashNoteTest {
    private fun thrown(): Throwable = try {
        try {
            throw java.io.IOException("https://example.com/secret?key=abc123")
        } catch (e: java.io.IOException) {
            throw IllegalStateException("token=zzz", e)
        }
    } catch (e: IllegalStateException) {
        e
    }

    @Test
    fun noteHoldsTheKindsAndPlacesButNoMessages() {
        val note = CrashNote.of(thrown())
        assertTrue(note.startsWith("java.lang.IllegalStateException\n"))
        assertTrue("Caused by: java.io.IOException" in note)
        assertTrue("CrashNoteTest" in note)
        assertFalse("secret" in note)
        assertFalse("abc123" in note)
        assertFalse("zzz" in note)
    }

    @Test
    fun headlineNamesTheDeepestCauseAndOurOwnPlace() {
        val note = """
            java.lang.RuntimeException
                at android.os.Handler.dispatch(Handler.java:10)
            Caused by: java.lang.IllegalStateException
                at androidx.media3.session.MediaSession.<init>(MediaSession.java:200)
                at com.prismtv.tv.music.MusicService.onCreate(MusicPlaybackAndroid.kt:121)
        """.trimIndent()
        assertEquals("IllegalStateException (MusicPlaybackAndroid.kt:121)", CrashNote.headline(note))
        assertEquals("", CrashNote.headline(""))
        assertEquals("NullPointerException (View.java:5)", CrashNote.headline("java.lang.NullPointerException\n    at android.view.View.draw(View.java:5)\n"))
    }
}
