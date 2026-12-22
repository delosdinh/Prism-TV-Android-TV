package com.prismtv.core.phone

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

/** A request the phone page sent: GET for the page and its answers, POST for changes (a JSON body). */
class PhoneRequest(
    val method: String,
    /** The path after the address's key, without slashes at the ends ("" is the page, "api/hubs"). */
    val route: String,
    /** The query's values, decoded (the first of a repeated name). */
    val query: Map<String, String>,
    /** Header names in lower case. */
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun header(name: String): String? = headers[name.lowercase()]
    fun q(name: String): String = query[name].orEmpty()
}

/**
 * An answer: a status, its type and the bytes; [fileName] makes the browser offer to keep it as a file. [streamed]
 * (a film passed on by the box) is written as it comes instead of [body].
 */
class PhoneAnswer(val status: Int, val type: String, val body: ByteArray, val fileName: String = "", val streamed: Streamed? = null) {
    /** [length] bytes written by [write] (the length goes in the header first). */
    class Streamed(val length: Long, val write: (java.io.OutputStream) -> Unit)

    companion object {
        fun json(text: String) = PhoneAnswer(200, "application/json; charset=utf-8", text.toByteArray())
        fun html(text: String) = PhoneAnswer(200, "text/html; charset=utf-8", text.toByteArray())
        fun text(status: Int, text: String) = PhoneAnswer(status, "text/plain; charset=utf-8", text.toByteArray())
        val NOT_FOUND = text(404, "Not found")
    }
}

/** A request refused before it reaches the phone app: answered with [status] and closed. */
class PhoneHttpError(val status: Int, message: String) : Exception(message)

/**
 * Just enough HTTP/1.1 for the phone page (the launcher's Phone Companion's reader): GET and POST, a Content-Length
 * body, one request per connection, hard limits on the header and body sizes so a stray client can't make the TV
 * hold a lot of memory.
 */
object PhoneHttp {
    const val MAX_HEADER_BYTES = 16 * 1024

    /** Reads one request; [maxBody] gives the largest body allowed for a method and the raw path. */
    fun read(input: InputStream, maxBody: (method: String, path: String) -> Int): RawRequest {
        val head = readHead(input)
        val lines = head.split("\r\n").let { if (it.size == 1) head.split("\n") else it }
        val start = lines.first().split(' ')
        if (start.size != 3 || !start[2].startsWith("HTTP/1.")) throw PhoneHttpError(400, "bad request line")
        val method = start[0]
        if (method != "GET" && method != "POST") throw PhoneHttpError(405, "method")
        val target = start[1]
        if (!target.startsWith("/") || target.length > 2048) throw PhoneHttpError(400, "target")
        val path = target.substringBefore('?').substringBefore('#')
        val query = if ('?' in target) target.substringAfter('?').substringBefore('#') else ""
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) throw PhoneHttpError(400, "header")
            val name = line.substring(0, colon).trim().lowercase()
            if (name !in headers) headers[name] = line.substring(colon + 1).trim()
        }
        if (headers.containsKey("transfer-encoding")) throw PhoneHttpError(411, "chunked bodies aren't accepted")
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: throw PhoneHttpError(400, "content-length") } ?: 0L
        if (length < 0) throw PhoneHttpError(400, "content-length")
        if (length > maxBody(method, path)) throw PhoneHttpError(413, "body too large")
        if (method == "POST" && !headers.containsKey("content-length")) throw PhoneHttpError(411, "length required")
        val body = ByteArray(length.toInt())
        var got = 0
        while (got < body.size) {
            val n = input.read(body, got, body.size - got)
            if (n < 0) throw PhoneHttpError(400, "body ended early")
            got += n
        }
        return RawRequest(method, path, parseQuery(query), headers, body)
    }

    /** A request as read: the whole path, before the address's key is checked. */
    class RawRequest(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    fun parseQuery(q: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (pair in q.split('&')) {
            if (pair.isEmpty()) continue
            val k = decode(pair.substringBefore('='))
            if (k !in out) out[k] = decode(pair.substringAfter('=', ""))
        }
        return out
    }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    /** The bytes up to the blank line after the headers (which isn't included). */
    private fun readHead(input: InputStream): String {
        val buf = ByteArrayOutputStream(1024)
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw PhoneHttpError(400, if (buf.size() == 0) "empty" else "headers ended early")
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0d0a0d0a) return buf.toString(Charsets.ISO_8859_1.name()).dropLast(4)
            if (last4 and 0xffff == 0x0a0a) return buf.toString(Charsets.ISO_8859_1.name()).dropLast(2)
            if (buf.size() > MAX_HEADER_BYTES) throw PhoneHttpError(431, "headers too large")
        }
    }

    private val REASONS = mapOf(
        200 to "OK", 206 to "Partial Content", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed",
        409 to "Conflict", 411 to "Length Required", 413 to "Payload Too Large", 421 to "Misdirected Request", 431 to "Request Header Fields Too Large",
        416 to "Range Not Satisfiable", 500 to "Internal Server Error", 502 to "Bad Gateway",
    )

    fun write(out: OutputStream, a: PhoneAnswer, extra: List<Pair<String, String>> = emptyList()) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(a.status).append(' ').append(REASONS[a.status] ?: "Status").append("\r\n")
        sb.append("Content-Type: ").append(a.type).append("\r\n")
        sb.append("Content-Length: ").append(a.streamed?.length ?: a.body.size.toLong()).append("\r\n")
        // pictures may be kept a day; nothing else is kept, framed, sniffed or sent on as a referrer
        sb.append("Cache-Control: ").append(if (a.type.startsWith("image/")) "max-age=86400" else "no-store").append("\r\n")
        if (a.fileName.isNotEmpty()) sb.append("Content-Disposition: attachment; filename=\"").append(a.fileName.filter { it.isLetterOrDigit() || it in "-_." }).append("\"\r\n")
        for ((k, v) in COMMON + extra) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        val streamed = a.streamed
        if (streamed != null) streamed.write(out) else out.write(a.body)
        out.flush()
    }

    private val COMMON = listOf(
        "X-Content-Type-Options" to "nosniff",
        "Referrer-Policy" to "no-referrer",
        "X-Frame-Options" to "DENY",
        "Connection" to "close",
    )
}
