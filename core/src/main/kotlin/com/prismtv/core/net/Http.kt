package com.prismtv.core.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/** What a web request answered: its status and its body (empty when it failed before any answer). */
data class HttpAnswer(val status: Int, val body: String) {
    val ok: Boolean get() = status in 200..299
}

/**
 * Plain GET requests, as the add-on's http.py makes them. Blocking: call from an IO thread. A link or a header can
 * hold a key: neither is ever logged.
 */
interface Http {
    fun get(url: String, headers: Map<String, String> = emptyMap()): HttpAnswer
}

/** [Http] on the JVM's own connection (Android's too): gzip, a short connect time, no cookies. */
class UrlHttp(private val connectMs: Int = 8_000, private val readMs: Int = 15_000) : Http {
    override fun get(url: String, headers: Map<String, String>): HttpAnswer {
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
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val status = c.responseCode
            val stream = (if (status >= 400) c.errorStream else c.inputStream) ?: return HttpAnswer(status, "")
            val body = (if (c.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream)
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            HttpAnswer(status, body)
        } catch (e: IOException) {
            HttpAnswer(0, "")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val USER_AGENT = "PrismTV-Android"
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
