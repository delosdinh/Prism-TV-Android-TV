package com.prismtv.core.net

import com.prismtv.core.play.BoxCaps
import com.prismtv.core.play.DiskCache
import com.prismtv.core.play.PlayerSetup
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Several connections for one video (Settings › Playback › Network): the bytes come out whole and in order. */
class ParallelReaderTest {
    private val file = Random(7).nextBytes(1_000_003)

    private fun slice(from: Long, to: Long): InputStream = ByteArrayInputStream(file, from.toInt(), (to - from + 1).toInt())

    private fun readAll(r: ParallelReader, step: Int = 10_000): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(step)
        while (true) {
            val n = r.read(buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    @Test
    fun theOtherConnectionsWaitUntilTheReadHasEarnedThem() {
        // Matroska's header is read and the file opened again elsewhere: no chunk asked for in between
        val opened = mutableListOf<Long>()
        val r = ParallelReader(0, file.size.toLong(), 3, chunk = 200_000, first = ByteArrayInputStream(file)) { from, to ->
            synchronized(opened) { opened += from }
            slice(from, to)
        }
        val buf = ByteArray(4_096)
        var read = 0
        while (read < 50_000) read += r.read(buf, 0, buf.size).also { assertTrue(it > 0) }
        Thread.sleep(100)
        assertTrue("asked for $opened", synchronized(opened) { opened.isEmpty() })
        // half a chunk read: the next chunks are asked for
        while (read < 100_000) read += r.read(buf, 0, buf.size)
        val deadline = System.currentTimeMillis() + 2_000
        while (synchronized(opened) { opened.size } < 3 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(listOf(200_000L, 400_000L, 600_000L), synchronized(opened) { opened.sorted() })
        r.close()
    }

    @Test
    fun theWholeStretchComesOutInOrder() {
        val asked = AtomicInteger()
        val r = ParallelReader(0, file.size.toLong(), 3, chunk = 64 * 1024) { from, to ->
            asked.incrementAndGet()
            slice(from, to)
        }
        assertArrayEquals(file, readAll(r))
        r.close()
        // 1,000,003 bytes in 64 KB chunks: 16 requests
        assertEquals(16, asked.get())
    }

    @Test
    fun aStretchInTheMiddleAndAFirstRequestAlreadyOpen() {
        val start = 123_457L
        val end = 900_001L
        val opened = mutableListOf<Long>()
        val r = ParallelReader(start, end, 4, chunk = 100_000, first = ByteArrayInputStream(file, start.toInt(), file.size - start.toInt())) { from, to ->
            synchronized(opened) { opened += from }
            slice(from, to)
        }
        assertArrayEquals(file.copyOfRange(start.toInt(), end.toInt()), readAll(r, step = 7_777))
        r.close()
        // the first chunk came from the request already open
        assertFalse(start in opened)
    }

    @Test
    fun aChunkThatBreaksIsAskedForAgainFromWhereItStopped() {
        val tries = AtomicInteger()
        val asked = mutableListOf<Long>()
        val r = ParallelReader(0, file.size.toLong(), 2, chunk = 200_000) { from, to ->
            synchronized(asked) { asked += from }
            val s = slice(from, to)
            // the third chunk's first request breaks after 1,000 bytes
            if (from == 400_000L && tries.getAndIncrement() == 0) {
                object : InputStream() {
                    var left = 1_000
                    override fun read(): Int = throw IOException("unused")
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (left == 0) throw IOException("connection reset")
                        val n = s.read(b, off, minOf(len, left))
                        left -= n
                        return n
                    }
                }
            } else {
                s
            }
        }
        assertArrayEquals(file, readAll(r))
        r.close()
        // asked for again from byte 401,000, not from the chunk's start
        assertEquals(1, tries.get())
        assertTrue(401_000L in asked)
    }

    @Test
    fun aChunkThatKeepsFailingFailsTheRead() {
        val r = ParallelReader(0, file.size.toLong(), 2, chunk = 300_000) { from, to ->
            if (from >= 300_000L) throw IOException("429 too many connections") else slice(from, to)
        }
        try {
            readAll(r)
            fail("the read should fail")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("429"))
        } finally {
            r.close()
        }
    }

    @Test
    fun oneChunkMoreThanTheConnectionsIsAskedForAhead() {
        val asked = AtomicInteger()
        val r = ParallelReader(0, file.size.toLong(), 2, chunk = 100_000) { from, to ->
            asked.incrementAndGet()
            slice(from, to)
        }
        // half the first chunk read: the others are earned
        val buf = ByteArray(1_000)
        var read = 0
        while (read < 50_000) read += r.read(buf, 0, buf.size)
        Thread.sleep(200)
        // two connections busy and the next chunk waiting for the first free one (Nuvio's depth), no further
        assertEquals(3, asked.get())
        r.close()
    }

    @Test
    fun aRangeIsReadOnlyWhenTheServerAnswersThatRange() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/film.mkv") { ex ->
            val range = ex.requestHeaders.getFirst("Range").orEmpty()
            val m = Regex("""bytes=(\d+)-(\d+)""").find(range)
            if (m == null || ex.requestHeaders.getFirst("X-Key") != "k") {
                ex.sendResponseHeaders(200, file.size.toLong())
                ex.responseBody.use { it.write(file) }
            } else {
                val from = m.groupValues[1].toInt()
                val to = m.groupValues[2].toInt()
                ex.responseHeaders.add("Content-Range", "bytes $from-$to/${file.size}")
                ex.sendResponseHeaders(206, (to - from + 1).toLong())
                ex.responseBody.use { it.write(file, from, to - from + 1) }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/film.mkv"
            val got = RangeRequest.open(url, mapOf("X-Key" to "k"), 5_000, 9_999, "test").use { it.readBytes() }
            assertArrayEquals(file.copyOfRange(5_000, 10_000), got)
            // the whole file sent for a range: refused before it is read
            try {
                RangeRequest.open(url, emptyMap(), 5_000, 9_999, "test")
                fail("a whole-file answer should be refused")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("200"))
            }
            // the reader over real requests
            val r = ParallelReader(10L, file.size.toLong(), 3, chunk = 150_000) { from, to -> RangeRequest.open(url, mapOf("X-Key" to "k"), from, to, "test") }
            assertArrayEquals(file.copyOfRange(10, file.size), readAll(r))
            r.close()
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun theNetworkSettings() {
        val gb = 1024L * 1024 * 1024
        val mb = 1024L * 1024
        assertEquals(0L, DiskCache.OFF.bytes(100 * gb))
        // Auto: a tenth of the free space, 256 MB to 8 GB
        assertEquals(2 * gb, DiskCache.AUTO.bytes(20 * gb))
        assertEquals(256 * mb, DiskCache.AUTO.bytes(gb))
        assertEquals(8 * gb, DiskCache.AUTO.bytes(500 * gb))
        // a size chosen: at most half the free space
        assertEquals(2 * gb, DiskCache.TWO.bytes(50 * gb))
        assertEquals(gb + gb / 2, DiskCache.FOUR.bytes(3 * gb))

        val values = mapOf("net_cache" to "auto", "net_connections" to "3")
        val film = PlayerSetup.from({ values[it].orEmpty() }, BoxCaps())
        assertEquals(DiskCache.AUTO, film.network.cache)
        assertEquals(3, film.network.connectionsNow)
        assertTrue(film.network.cacheNow)
        // live TV: one connection, nothing kept, and the player isn't made again for it
        val live = PlayerSetup.from({ values[it].orEmpty() }, BoxCaps(), live = true)
        assertEquals(1, live.network.connectionsNow)
        assertFalse(live.network.cacheNow)
        assertEquals(film.buildKey(), live.buildKey())
        // nothing set: off and one
        val plain = PlayerSetup.from({ "" }, BoxCaps())
        assertEquals(DiskCache.OFF, plain.network.cache)
        assertEquals(1, plain.network.connectionsNow)
    }
}
