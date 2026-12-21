package com.prismtv.core.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/**
 * What a web request answered: its status and its body (empty when it failed before any answer; then [failure] names
 * the kind of trouble, such as UnknownHostException, for the log: never the link).
 */
data class HttpAnswer(val status: Int, val body: String, val failure: String = "") {
    val ok: Boolean get() = status in 200..299
}

/**
 * Web requests, as the add-on's http.py makes them. Blocking: call from an IO thread. A link, a header or a body can
 * hold a key or a sign-in: none of them is ever logged.
 */
interface Http {
    fun get(url: String, headers: Map<String, String> = emptyMap()): HttpAnswer

    /**
     * A GET whose answer may take up to [readMs] to come (an Eclipse add-on that first fetches the song into a debrid
     * account: half a minute, as the add-on's stream_id waits). By default the usual [get].
     */
    fun get(url: String, headers: Map<String, String>, readMs: Int): HttpAnswer = get(url, headers)

    /** A POST of [body] (JSON unless [headers] name another Content-Type). */
    fun post(url: String, body: String, headers: Map<String, String> = emptyMap()): HttpAnswer = HttpAnswer(0, "")

    /**
     * A big file read as it arrives (a programme guide, a playlist), its bytes as they are: null when nothing (or no
     * success) answered. The caller closes it. By default the whole answer of [get].
     */
    fun open(url: String, headers: Map<String, String> = emptyMap()): java.io.InputStream? =
        get(url, headers).takeIf { it.ok }?.body?.byteInputStream()
}

/** [Http] on the JVM's own connection (Android's too): gzip, a short connect time, no cookies. */
class UrlHttp(private val connectMs: Int = 8_000, private val readMs: Int = 15_000) : Http {
    override fun get(url: String, headers: Map<String, String>): HttpAnswer = send("GET", url, null, headers)

    override fun get(url: String, headers: Map<String, String>, readMs: Int): HttpAnswer = send("GET", url, null, headers, readMs)

    override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer = send("POST", url, body, headers)

    override fun open(url: String, headers: Map<String, String>): java.io.InputStream? {
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return null
        }
        return try {
            c.connectTimeout = connectMs
            c.readTimeout = BIG_READ_MS
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (c.responseCode !in 200..299) {
                c.disconnect()
                return null
            }
            val stream = c.inputStream
            val body = if (c.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
            object : java.io.FilterInputStream(body) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        c.disconnect()
                    }
                }
            }
        } catch (e: IOException) {
            c.disconnect()
            null
        }
    }

    private fun send(method: String, url: String, body: String?, headers: Map<String, String>, readMs: Int = this.readMs): HttpAnswer {
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return HttpAnswer(0, "")
        }
        return try {
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.requestMethod = method
            if (!body.isNullOrEmpty()) c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            val stream = (if (status >= 400) c.errorStream else c.inputStream) ?: return HttpAnswer(status, "")
            val body = (if (c.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            HttpAnswer(status, body)
        } catch (e: IOException) {
            HttpAnswer(0, "", e.javaClass.simpleName)
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val USER_AGENT = "PrismTV-Android"

        /** A big file may pause between parts longer than an answer would. */
        const val BIG_READ_MS = 60_000
    }
}

/** `a=1&b=x%20y` from a map, leaving out empty values; keys in the order given. */
fun query(params: Map<String, Any?>): String = params.entries
    .filter { it.value != null && it.value.toString().isNotEmpty() }
    .joinToString("&") { (k, v) -> enc(k) + "=" + enc(v.toString()) }

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** [base] with [params] added as its query. */
fun withQuery(base: String, params: Map<String, Any?>): String {
    val q = query(params)
    return when {
        q.isEmpty() -> base
        '?' in base -> "$base&$q"
        else -> "$base?$q"
    }
}
