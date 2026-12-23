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

    fun open(url: String, headers: Map<String, String>, from: Long, to: Long, agent: String): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = CONNECT_MS
        c.readTimeout = READ_MS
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
        return object : FilterInputStream(c.inputStream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    c.disconnect()
                }
            }
        }
    }
}
