package com.prismtv.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

/** A film's header and index kept in memory for the player's own opens. */
class KeptBytesTest {
    private fun part(from: Long, length: Int, total: Long = 1_000_000) = KeptBytes.Part(from, ByteArray(length), length, total)

    @Test
    fun anOpenInsideAKeptPartFindsIt() {
        val kept = KeptBytes()
        val head = part(0, 256)
        val index = part(900_000, 1000)
        kept.keep("a", head)
        kept.keep("a", index)
        assertSame(head, kept.find("a", 0))
        assertSame(head, kept.find("a", 255))
        assertNull(kept.find("a", 256))
        assertSame(index, kept.find("a", 900_500))
        assertNull(kept.find("b", 0))
    }

    @Test
    fun anOpenWaitsForThePartComingFromThere() {
        val kept = KeptBytes()
        assertTrue(kept.coming("a", 900_000))
        // asked for again while it comes: nothing more to read
        assertFalse(kept.coming("a", 900_000))
        val index = part(900_000, 1000)
        thread {
            Thread.sleep(150)
            kept.keep("a", index)
            kept.came("a", 900_000)
        }
        assertSame(index, kept.find("a", 900_000, waitMs = 5_000))
        // kept now: nothing to read
        assertFalse(kept.coming("a", 900_000))
    }

    @Test
    fun aPartThatFailsLetsTheOpenGoOn() {
        val kept = KeptBytes()
        kept.coming("a", 900_000)
        thread {
            Thread.sleep(100)
            kept.came("a", 900_000)
        }
        val started = System.nanoTime()
        assertNull(kept.find("a", 900_000, waitMs = 5_000))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000)
    }

    @Test
    fun onlyTheLastFilmsAreKept() {
        val kept = KeptBytes(films = 2)
        kept.keep("a", part(0, 10))
        kept.keep("b", part(0, 10))
        kept.keep("c", part(0, 10))
        assertNull(kept.find("a", 0))
        assertEquals(10, kept.find("c", 0)?.length)
        // a size that isn't known is not kept
        kept.keep("d", part(0, 10, total = -1))
        assertNull(kept.find("d", 0))
    }
}
