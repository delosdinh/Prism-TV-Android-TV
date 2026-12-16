package com.prismtv.core.phone

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The phone app's requests and answers, sealed as the launcher's Phone Companion seals its own (the page is plain http
 * on the home network, where browsers give no WebCrypto, so it seals with TweetNaCl and the box with [SecretBox]).
 *
 * The code on the TV holds the address's secret after a "#" ("http://192.168.1.20:47140/#k=…"), a part of the address
 * a browser never sends: the secret never crosses the network. The box's key is the first 32 bytes of SHA-512 of it
 * (TweetNaCl's nacl.hash). A request is nonce (24 bytes) and secretbox(head, "\n", body), its head JSON:
 * {"m": "GET" or "POST", "p": "api/row?hub=watch&index=2", "t": the phone's time in ms}. An answer is sealed the same
 * way, its head {"s": status, "type": content type, "file": a file's name}. Anyone else on the Wi-Fi sees only sizes.
 */
object PhoneSeal {
    const val NONCE = SecretBox.NonceBytes

    /** A request's time may be this far from the box's clock (the page learns the box's time when it is further). */
    const val SKEW_MS = 5 * 60_000L

    /** The box's key for the address's secret. */
    fun keyOf(secret: String): ByteArray = MessageDigest.getInstance("SHA-512").digest(secret.toByteArray(Charsets.UTF_8)).copyOf(32)

    /** A request as opened. */
    class Inner(val method: String, val route: String, val query: Map<String, String>, val time: Long, val nonce: ByteArray, val body: ByteArray)

    /** The request in [sealed], or null when it does not open with [key] (another key, changed on the way, cut short). */
    fun open(sealed: ByteArray, key: ByteArray): Inner? {
        if (sealed.size < NONCE + SecretBox.TagBytes) return null
        val nonce = sealed.copyOfRange(0, NONCE)
        val plain = SecretBox.open(sealed.copyOfRange(NONCE, sealed.size), nonce, key) ?: return null
        val nl = plain.indexOf(10.toByte()).let { if (it < 0) plain.size else it }
        val head = runCatching { com.prismtv.core.net.parseJson(String(plain, 0, nl, Charsets.UTF_8)) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        fun s(k: String) = (head[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val method = s("m").uppercase()
        if (method != "GET" && method != "POST") return null
        val p = s("p")
        val time = s("t").toDoubleOrNull()?.toLong() ?: return null
        val body = if (nl + 1 <= plain.size) plain.copyOfRange(minOf(nl + 1, plain.size), plain.size) else ByteArray(0)
        return Inner(
            method, p.substringBefore('?').substringBefore('#').trim('/'),
            if ('?' in p) PhoneHttp.parseQuery(p.substringAfter('?')) else emptyMap(), time, nonce, body,
        )
    }

    /** [a] sealed for the phone. */
    fun answer(a: PhoneAnswer, key: ByteArray, rng: SecureRandom): ByteArray {
        val head = buildString {
            append("{\"s\":").append(a.status).append(",\"type\":").append(quote(a.type))
            if (a.fileName.isNotEmpty()) append(",\"file\":").append(quote(a.fileName))
            append('}')
        }
        return seal(head, a.body, key, rng)
    }

    /** A request sealed as the page seals it (the tests' phone). */
    fun request(method: String, path: String, time: Long, body: ByteArray, key: ByteArray, rng: SecureRandom = SecureRandom()): ByteArray =
        seal("{\"m\":${quote(method)},\"p\":${quote(path)},\"t\":$time}", body, key, rng)

    /** An answer as the page opens it: its head's JSON and its body (the tests' phone). */
    fun openAnswer(sealed: ByteArray, key: ByteArray): Pair<String, ByteArray>? {
        if (sealed.size < NONCE + SecretBox.TagBytes) return null
        val plain = SecretBox.open(sealed.copyOfRange(NONCE, sealed.size), sealed.copyOfRange(0, NONCE), key) ?: return null
        val nl = plain.indexOf(10.toByte()).let { if (it < 0) plain.size else it }
        return String(plain, 0, nl, Charsets.UTF_8) to plain.copyOfRange(minOf(nl + 1, plain.size), plain.size)
    }

    private fun seal(head: String, body: ByteArray, key: ByteArray, rng: SecureRandom): ByteArray {
        val plain = ByteArrayOutputStream(head.length + 1 + body.size).apply {
            write(head.toByteArray(Charsets.UTF_8))
            write(10)
            write(body)
        }.toByteArray()
        val nonce = ByteArray(NONCE).also(rng::nextBytes)
        return nonce + SecretBox.seal(plain, nonce, key)
    }

    private fun quote(s: String): String = kotlinx.serialization.json.JsonPrimitive(s).toString()
}

/** The nonces of the requests taken lately: one copied off the Wi-Fi and sent again is refused. */
class SeenNonces(private val keepMs: Long = 2 * PhoneSeal.SKEW_MS, private val most: Int = 20_000) {
    private val seen = LinkedHashMap<String, Long>()

    /** True the first time [nonce] comes; false when it came in the last [keepMs]. */
    @Synchronized
    fun first(nonce: ByteArray, now: Long): Boolean {
        val it = seen.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (now - e.value <= keepMs && seen.size <= most) break
            it.remove()
        }
        val k = java.util.Base64.getEncoder().encodeToString(nonce)
        if (k in seen) return false
        seen[k] = now
        return true
    }
}
