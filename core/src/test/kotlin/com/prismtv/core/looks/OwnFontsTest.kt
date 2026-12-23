package com.prismtv.core.looks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class OwnFontsTest {
    private fun otf(size: Int = 64) = ByteArray(size).also { "OTTO".toByteArray().copyInto(it) }
    private fun ttf(size: Int = 64) = ByteArray(size).also { it[1] = 1 }

    @Test
    fun namesFindTheirSlotAsTheFontPackAndTheFamiliesNameThem() {
        assertEquals("text_regular", OwnFonts.slotOf("prismtv_text_regular.otf"))
        assertEquals("display_bold", OwnFonts.slotOf("SF-Pro-Display-Bold.otf"))
        assertEquals("display_semibold", OwnFonts.slotOf("SF-Pro-Display-Semibold.otf"))
        assertEquals("text_medium", OwnFonts.slotOf("/storage/Download/SF-Pro-Text-Medium.ttf"))
        assertEquals("mono_medium", OwnFonts.slotOf("SF-Mono-Medium.otf"))
        // not one of the eight: an italic, a weight the set has no place for, no family named
        assertNull(OwnFonts.slotOf("SF-Pro-Text-RegularItalic.otf"))
        assertNull(OwnFonts.slotOf("SF-Pro-Text-Bold.otf"))
        assertNull(OwnFonts.slotOf("SF-Pro-Heavy.otf"))
        assertNull(OwnFonts.slotOf("holiday.jpg"))
    }

    @Test
    fun filesAreKeptBySlotOnlyWhenTheyAreFonts() {
        val dir = Files.createTempDirectory("fonts").toFile()
        try {
            val f = OwnFonts(dir)
            assertFalse(f.ready)
            assertEquals("display_bold", f.save("SF-Pro-Display-Bold.otf", otf()).slot)
            assertFalse(f.ready)      // the regular text font is the one it needs
            assertEquals("text_regular", f.save("SF-Pro-Text-Regular.otf", otf()).slot)
            assertTrue(f.ready)
            // sent again as TrueType: the slot holds one file
            f.save("prismtv_text_regular.ttf", ttf())
            assertEquals(listOf("text_regular.ttf"), dir.list()!!.filter { it.startsWith("text_regular") })
            assertEquals(setOf("display_bold", "text_regular"), f.present().keys)
            // refused: not a font, a collection, too large, not one of the eight
            assertTrue(f.save("SF-Pro-Text-Medium.otf", "<html>".toByteArray() + ByteArray(20)).error!!.contains("not a font file"))
            assertTrue(f.save("SF-Pro-Text-Medium.otf", "ttcf".toByteArray() + ByteArray(20)).error!!.contains(".ttc"))
            assertTrue(f.save("SF-Pro-Text-Medium.otf", otf(OwnFonts.MAX_BYTES + 1)).error!!.contains("larger"))
            assertTrue(f.save("../../evil-Bold.otf", otf()).error!!.contains("not one of the eight"))
            assertEquals(setOf("display_bold", "text_regular"), f.present().keys)
            f.clear()
            assertFalse(f.ready)
            assertTrue(f.present().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theSettingDrawsYourOwnSetOnlyWhenItIsHere() {
        assertEquals(OwnFonts.OWN, OwnFonts.drawWith(OwnFonts.OWN, ownReady = true))
        assertEquals(OwnFonts.INTER, OwnFonts.drawWith(OwnFonts.OWN, ownReady = false))
        assertEquals(OwnFonts.SYSTEM, OwnFonts.drawWith(OwnFonts.SYSTEM, ownReady = false))
        assertEquals(OwnFonts.INTER, OwnFonts.drawWith("", ownReady = true))
    }
}
