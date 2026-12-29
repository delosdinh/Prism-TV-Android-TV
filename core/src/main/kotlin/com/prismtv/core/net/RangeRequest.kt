package com.prismtv.core.net

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * One chunk of a file over HTTP: the bytes from [from] to [to] (both included) of [url], with [headers] (an add-on's,
 * which can hold a key: never logged). For [ParallelReader]'s extra connections.
 *
 * Only an answer of that very range is read (206, its Content-Range starting at [from]): a server that answers with the
 * whole file instead is closed at once, before a byte of it is read, and the request fails.
 */
object RangeRequest {
    const val CONNECT_MS = 15_000
    const val READ_MS = 30_000

    /**
     * The first bytes of a file ([bytes] of it at most), the address its link led to after any redirects, and the
     * file's whole size ([total], from the answer's Content-Range; -1 when it didn't say). [disposition]: the answer's
     * Content-Disposition (the name the server gives the file), "" when there was none.
     */
    class Head(val bytes: ByteArray, val length: Int, val landed: String, val total: Long = -1, val disposition: String = "")

    /**
     * Up to [size] bytes from the start of [url] (a range request: a server that answers with anything else gives
     * nothing), with shorter waits than a film's own reads: for a look at a film's header before it plays.
     */
    fun head(url: String, headers: Map<String, String>, size: Int, agent: String, connectMs: Int, readMs: Int): Head {
        var landed = url
        var total = -1L
        var named = ""
        val stream = open(url, headers, 0, size - 1L, agent, connectMs, readMs, landed = { landed = it }, sized = { total = it }, named = { named = it })
        stream.use { s ->
            val out = ByteArray(size)
            var n = 0
            while (n < size) {
                val got = s.read(out, n, size - n)
                if (got < 0) break
                n += got
            }
            return Head(out, n, landed, total, named)
        }
    }

    fun open(
        url: String, headers: Map<String, String>, from: Long, to: Long, agent: String,
        connectMs: Int = CONNECT_MS, readMs: Int = READ_MS, landed: (String) -> Unit = {}, sized: (Long) -> Unit = {},
        named: (String) -> Unit = {},
    ): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", agent)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("Range", "bytes=$from-$to")
        // the bytes as they are (a compressed answer would not match the range)
        c.setRequestProperty("Accept-Encoding", "identity")
        val code = try {
            c.responseCode
        } catch (e: IOException) {
            c.disconnect()
            throw e
        }
        val range = c.getHeaderField("Content-Range").orEmpty()
        val starts = Regex("""bytes\s+(\d+)-""").find(range)?.groupValues?.get(1)?.toLongOrNull()
        if (code != HttpURLConnection.HTTP_PARTIAL || starts != from) {
            c.disconnect()
            throw IOException(if (code == HttpURLConnection.HTTP_PARTIAL) "the server sent another range" else "the server answered $code to a range")
        }
        landed(c.url.toString())
        c.getHeaderField("Content-Disposition")?.let(named)
        Regex("""/(\d+)\s*$""").find(range)?.groupValues?.get(1)?.toLongOrNull()?.let(sized)
        val length = to - from + 1
        return object : FilterInputStream(c.inputStream) {
            private var got = 0L

            override fun read(): Int = super.read().also { if (it >= 0) got++ }

            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) got += it }

            override fun close() {
                // read to its end: the connection is kept open for the next chunk's request (no new handshake);
                // given up part way: dropped at once
                val whole = got >= length
                try {
                    super.close()
                } finally {
                    if (!whole) c.disconnect()
                }
            }
        }
    }
}
