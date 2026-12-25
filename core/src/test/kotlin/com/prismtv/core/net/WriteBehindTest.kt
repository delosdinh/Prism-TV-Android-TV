package com.prismtv.core.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

/** The disk cache's writes made on their own thread: in order, whole, and the reader never waits on each one. */
class WriteBehindTest {
    @Test
    fun everyByteIsWrittenInOrderRoundTheRing() {
        val data = Random(5).nextBytes(1_000_003)
        val out = ByteArrayOutputStream()
        val w = WriteBehind(ByteArray(10_000)) { b, o, n -> synchronized(out) { out.write(b, o, n) } }
        var at = 0
        val r = Random(9)
        while (at < data.size) {
            val n = minOf(r.nextInt(1, 7_000), data.size - at)
            w.put(data, at, n)
            at += n
        }
        w.finish()
        w.close()
        assertArrayEquals(data, out.toByteArray())
    }

    @Test
    fun theReaderDoesNotWaitForASlowDiskUntilTheRingIsFull() {
        val w = WriteBehind(ByteArray(1_000_000)) { _, _, _ -> Thread.sleep(200) }
        val started = System.nanoTime()
        repeat(10) { w.put(ByteArray(50_000), 0, 50_000) }
        val ms = (System.nanoTime() - started) / 1_000_000
        // half the ring handed over at once, though each write takes 200 ms
        assertTrue("took $ms ms", ms < 150)
        w.finish()
        w.close()
    }

    @Test
    fun aFailedWriteDropsTheRestQuietly() {
        var calls = 0
        val w = WriteBehind(ByteArray(1_000)) { _, _, _ ->
            calls++
            throw IOException("disk full")
        }
        repeat(20) { w.put(ByteArray(500), 0, 500) }
        w.finish()
        assertNotNull(w.failed)
        w.close()
        assertTrue(calls >= 1)
        assertEquals("disk full", w.failed?.message)
    }
}
