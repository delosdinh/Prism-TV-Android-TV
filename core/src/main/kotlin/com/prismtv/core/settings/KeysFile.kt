package com.prismtv.core.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Settings › Accounts › Import keys from a file (the Kodi add-on's actions.parse_keys): the keys in a text or JSON file,
 * by the names written beside them. "Name: value", "Name = value", a JSON object, or a name on one line and its value
 * on the next. What is found is kept as if typed; nothing in the file is ever logged.
 */
object KeysFile {
    /** The setting each name goes to, the first whose pattern the name matches (actions.KEY_PATTERNS). */
    private val PATTERNS: List<Pair<String, Regex>> = listOf(
        "tmdb_token" to Regex("tmdb.*(token|read)"), "tmdb_api_key" to Regex("tmdb"), "fanart_api_key" to Regex("fanart"),
        "mdblist_api_key" to Regex("mdb ?list"), "simkl_client_id" to Regex("simkl"), "trakt_client_secret" to Regex("trakt.*secret"),
        "trakt_client_id" to Regex("trakt"),
    )

    /** What each setting is called when it is said ("Imported: TMDb key, Trakt Client ID"). */
    val NAMES: Map<String, String> = mapOf(
        "tmdb_token" to "TMDb Read Access Token", "tmdb_api_key" to "TMDb key", "fanart_api_key" to "Fanart.tv key",
        "mdblist_api_key" to "MDBList key", "simkl_client_id" to "Simkl Client ID", "trakt_client_secret" to "Trakt Client Secret",
        "trakt_client_id" to "Trakt Client ID",
    )

    /** The most of a file read: a list of keys is a few hundred bytes. */
    const val MAX = 64 * 1024

    private val LINE = Regex("""^([^:=]{2,40})\s*[:=]\s*(\S+)$""")

    /** The keys in [text]: setting -> value, in the order found, each setting once. */
    fun parse(text: String): Map<String, String> {
        val body = text.take(MAX)
        val pairs = json(body) ?: lines(body)
        val found = LinkedHashMap<String, String>()
        for ((name, raw) in pairs) {
            val label = name.lowercase()
            val value = raw.trim()
            if (value.isEmpty()) continue
            for ((setting, pattern) in PATTERNS) {
                if (!pattern.containsMatchIn(label) || setting in found) continue
                // a TMDb "key" that is a Read Access Token (they start eyJ) goes where a token goes
                val where = if (setting == "tmdb_api_key" && value.startsWith("eyJ")) "tmdb_token" else setting
                found.putIfAbsent(where, value)
                break
            }
        }
        return found
    }

    /** What was imported, said by name. */
    fun said(found: Map<String, String>): String = found.keys.map { NAMES[it] ?: it }.joinToString(", ")

    private fun json(text: String): List<Pair<String, String>>? {
        val o = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return null
        // JSON that is not an object holds no names: nothing (as the add-on)
        return (o as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it.content } } ?: emptyList()
    }

    private fun lines(text: String): List<Pair<String, String>> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<Pair<String, String>>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val m = LINE.matchEntire(line)
            if (m != null) {
                out += m.groupValues[1] to m.groupValues[2]
            } else if (i + 1 < lines.size && ' ' !in lines[i + 1] && lines[i + 1].length >= 16) {
                out += line to lines[i + 1]
                i++
            }
            i++
        }
        return out
    }
}
