package com.prismtv.core.net

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.random.Random

/** A film's first bytes read before it plays (its header, for its frame rate), and where its link led. */
class RangeRequestHeadTest {
    private val file = Random(3).nextBytes(300_000)

    private fun serve(ranges: Boolean): HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/link") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:${address.port}/film.mkv?k=1")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        createContext("/film.mkv") { ex ->
            val m = Regex("""bytes=(\d+)-(\d+)""").find(ex.requestHeaders.getFirst("Range").orEmpty())
            if (m == null || !ranges) {
                ex.sendResponseHeaders(200, file.size.toLong())
                ex.responseBody.use { it.write(file) }
            } else {
                val from = m.groupValues[1].toInt()
                val to = minOf(m.groupValues[2].toInt(), file.size - 1)
                ex.responseHeaders.add("Content-Range", "bytes $from-$to/${file.size}")
                ex.sendResponseHeaders(206, (to - from + 1).toLong())
                ex.responseBody.use { it.write(file, from, to - from + 1) }
            }
        }
        start()
    }

    @Test
    fun theFirstBytesAndWhereTheLinkLed() {
        val server = serve(ranges = true)
        try {
            val h = RangeRequest.head("http://127.0.0.1:${server.address.port}/link", emptyMap(), 65_536, "test", 2_000, 2_000)
            assertEquals(65_536, h.length)
            assertArrayEquals(file.copyOfRange(0, 65_536), h.bytes.copyOfRange(0, h.length))
            assertTrue(h.landed, h.landed.endsWith("/film.mkv?k=1"))
            assertEquals(file.size.toLong(), h.total)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aServerWithoutRangesGivesNothing() {
        val server = serve(ranges = false)
        try {
            RangeRequest.head("http://127.0.0.1:${server.address.port}/film.mkv", emptyMap(), 65_536, "test", 2_000, 2_000)
            fail("a whole-file answer was read")
        } catch (_: IOException) {
        } finally {
            server.stop(0)
        }
    }
}
