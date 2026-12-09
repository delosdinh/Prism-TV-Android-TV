package com.prismtv.core.accounts

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What one look at a waiting sign-in answered (the add-on's 'ok', 'pending', 'slow_down', 'expired', 'failed'). */
enum class Poll { OK, WAIT, SLOW_DOWN, EXPIRED, FAILED }

/**
 * A sign-in waiting for a yes on a phone (the add-on's link.wait): the code to show, the page to open (the QR code's
 * link), how long the code lasts and how often to ask.
 */
class SignIn(
    val code: String,
    /** The page to open on a phone, for the QR code; empty when there is none (Jellyfin's Quick Connect). */
    val url: String,
    val expiresInS: Int,
    val intervalS: Int,
    /** What to do, in words, under the heading. */
    val steps: String,
    /** Asks once whether the sign-in went through (network: call off the main thread). */
    val poll: () -> Poll,
)

/** A sign-in that could not start, in words for the person. */
class SignInTrouble(message: String) : Exception(message)

/** An account check's answer: working or not, and the card's words for it (the add-on's status.check_one). */
data class Check(val ok: Boolean, val text: String)

/**
 * Where an account's sign-in is kept: settings of the profile in use, read and written by id. A sign-in is kept as
 * JSON text in one setting; it never leaves the box and is never logged.
 */
class Keep(private val read: (String) -> String, private val write: (String, String) -> Unit) {
    operator fun get(id: String): String = read(id)
    operator fun set(id: String, value: String) = write(id, value)

    fun json(id: String): JsonObject = parseJson(read(id)) as? JsonObject ?: JsonObject(emptyMap())

    fun putJson(id: String, values: Map<String, Any?>) = write(id, if (values.isEmpty()) "" else body(values))

    fun bool(id: String, default: Boolean = false): Boolean = read(id).let { if (it.isEmpty()) default else it == "true" }
}

/** A JSON object's text from plain values (strings, numbers, booleans, nested maps). */
fun body(values: Map<String, Any?>): String = JsonObject(values.filterValues { it != null }.mapValues { (_, v) -> element(v) }).toString()

private fun element(v: Any?): JsonElement = when (v) {
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.filter { it.value != null }.associate { (k, x) -> k.toString() to element(x) })
    is Iterable<*> -> kotlinx.serialization.json.JsonArray(v.map { if (it == null) kotlinx.serialization.json.JsonNull else element(it) })
    else -> JsonPrimitive(v.toString())
}

/** The first object of an answer that is an object or a list of them (Supabase's RPCs answer with either). */
internal fun firstObject(answer: HttpAnswer): JsonObject? = when (val e = parseJson(answer.body)) {
    is JsonObject -> e
    is kotlinx.serialization.json.JsonArray -> e.firstOrNull() as? JsonObject
    else -> null
}

/** A failed check in words (status._err): a refused sign-in, a refused key, no answer, or the status. */
fun troubleWords(status: Int, signIn: Boolean): String = when {
    status in setOf(401, 403) && signIn -> "Sign-in refused (HTTP $status): sign in again"
    status in setOf(401, 403) -> "Not accepted (HTTP $status): check the key"
    status == 0 -> "No answer (network)"
    else -> "Error (HTTP $status)"
}

/** An error field of a JSON answer ("error": "authorization_pending"), or "". */
internal fun errorCode(answer: HttpAnswer): String = (parseJson(answer.body) as? JsonObject)?.get("error").str
