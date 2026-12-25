package com.prismtv.core.play

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetSocketAddress
import kotlin.random.Random

/** A Matroska film's index read before the player asks for it. */
class MatroskaIndexTest {
    private val cues = byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B, 0x01, 0, 0, 0, 0, 0, 0x4E, 0x20) + Random(5).nextBytes(20_000)
    private val file = Random(4).nextBytes(500_000) + cues + Random(6).nextBytes(3_000)
    private val cuesAt = 500_000L

    private fun serve(): HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/film.mkv") { ex ->
            val m = Regex("""bytes=(\d+)-(\d+)""").find(ex.requestHeaders.getFirst("Range").orEmpty())!!
            val from = m.groupValues[1].toInt()
            val to = minOf(m.groupValues[2].toInt(), file.size - 1)
            ex.responseHeaders.add("Content-Range", "bytes $from-$to/${file.size}")
            ex.sendResponseHeaders(206, (to - from + 1).toLong())
            try {
                ex.responseBody.use { it.write(file, from, to - from + 1) }
            } catch (_: java.io.IOException) {
                // the reader took what it needed and closed
            }
        }
        start()
    }

    @Test
    fun theIndexIsReadWholeAndNoMore() {
        val server = serve()
        try {
            val url = "http://127.0.0.1:${server.address.port}/film.mkv"
            val part = MatroskaIndex.read(url, emptyMap(), cuesAt, file.size.toLong(), "test", 2_000, 2_000)!!
            assertEquals(cuesAt, part.from)
            assertEquals(cues.size, part.length)
            assertEquals(file.size.toLong(), part.total)
            assertArrayEquals(cues, part.bytes.copyOf(part.length))
            // not the index's start: nothing
            assertNull(MatroskaIndex.read(url, emptyMap(), cuesAt + 1, file.size.toLong(), "test", 2_000, 2_000))
        } finally {
            server.stop(0)
        }
    }
}
