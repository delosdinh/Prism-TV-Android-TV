package com.prismtv.core.diag

import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.net.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The app's log with its private parts masked (the add-on's sharelog.mask), for Settings › System › Help and
 * diagnostics › Share the log: the phone opens it from the phone app's own server; nothing leaves the box by itself.
 * Masked: every link (its scheme stays), key-like values in a link's query or a line, long strings of letters and
 * digits, e-mail addresses, places and coordinates, time zone lines, hardware addresses, and every key, token, link
 * and sign-in kept in Prism TV's settings.
 */
object LogMask {
    /** The newest part of a very long log. */
    const val MOST = 8 * 1024 * 1024

    /** Settings that hold something private (the add-on's SECRETS, and the app's own sign-ins). */
    val SECRETS = setOf(
        "tmdb_token", "tmdb_api_key", "fanart_api_key", "omdb_api_key", "mdblist_api_key", "simkl_client_id",
        "trakt_client_id", "trakt_client_secret", "addon_links", "eclipse_links", "collections_url", "aiometa_config",
        "m3u_url", "xmltv_url", "xtream_server", "xtream_user", "xtream_pass", "nuvio_url", "nuvio_anon", "party_relay",
        "weather_place", "phone_key",
    )
    private val ENDS = listOf("_token", "_key", "_secret", "_client_id", "_login", "_pass", "_password", "_user", "_url", "_links", "_server")

    fun isSecret(id: String): Boolean = id in SECRETS || ENDS.any { id.endsWith(it) }

    /** Every private value in [stored] (the settings as kept): whole, word by word, and each string inside JSON. */
    fun secrets(stored: Map<String, String>): List<String> {
        val out = ArrayList<String>()
        for ((id, value) in stored) {
            if (!isSecret(id) || value.isBlank()) continue
            out += value.trim()
            out += value.split(Regex("\\s+")).filter { it.isNotEmpty() }
            parseJson(value)?.let { leaves(it, out) }
        }
        return out
    }

    private fun leaves(e: JsonElement, out: MutableList<String>) {
        when (e) {
            is JsonObject -> e.values.forEach { leaves(it, out) }
            is JsonArray -> e.forEach { leaves(it, out) }
            is JsonPrimitive -> if (e.isString) out += e.content
        }
    }

    private val LINK = Regex("[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s\"'<>|\\])]+")
    private val KEYED = Regex("(?i)\\b(token|apikey|api_key|key|auth|password|passwd|secret|sig|signature|username|user)=[^&\\s\"']+")
    private val MAIL = Regex("\\b[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+\\b")
    private val LONG = Regex("\\b[A-Za-z0-9_-]{32,}\\b")
    private val PLACE = Regex("(?i)\\b(lat(?:itude)?|lon(?:gitude)?|location|weather[a-z.]*)\\s*[:=]\\s*[^\\s,]+")
    private val COORDS = Regex("-?\\d{1,3}\\.\\d{3,},\\s*-?\\d{1,3}\\.\\d{3,}")
    private val ZONE = Regex("(?im)(time ?zone[^:\\n]*:).*$")
    private val HARDWARE = Regex("\\b[0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}\\b")

    /** [text] with its private parts taken out. */
    fun mask(text: String, secrets: Collection<String> = emptyList()): String {
        var t = text
        for (value in secrets.filter { it.length >= 6 }.toSet().sortedByDescending { it.length }) t = t.replace(value, "<masked>")
        t = LINK.replace(t) { it.value.substringBefore("://") + "://<link>" }
        t = KEYED.replace(t) { "${it.groupValues[1]}=<masked>" }
        t = MAIL.replace(t, "<e-mail>")
        t = LONG.replace(t, "<long>")
        t = PLACE.replace(t) { "${it.groupValues[1]}=<masked>" }
        t = COORDS.replace(t, "<coords>")
        t = ZONE.replace(t) { "${it.groupValues[1]} <masked>" }
        t = HARDWARE.replace(t, "<address>")
        return t
    }

    /** The page the phone opens: a line on what was masked, then the newest [MOST] of [log], masked. */
    fun page(log: String, secrets: Collection<String>): String {
        val cut = log.length > MOST
        val head = "Prism TV: the app's log with private parts masked (links, keys, places)." +
            (if (cut) " Only its newest ${MOST / (1024 * 1024)} MB." else "") + "\n\n"
        return head + mask(if (cut) log.takeLast(MOST) else log, secrets)
    }
}

/**
 * Settings › System › Help and diagnostics › Diagnostics (the add-on's diagnostics): TMDb, each account that keeps
 * what you watch (connected or not, and whether it is the main source), and the add-on links typed in, each named
 * when it answers and shown by its host when it doesn't (never the whole link).
 */
object Diagnostics {
    data class Tracker(val name: String, val on: Boolean, val main: Boolean, val send: Boolean)

    /**
     * TMDb's line: [check] is the key's check ([com.prismtv.core.browse.Tmdb.check], null = it works); null when
     * there is no web at all. (Before 21 Dec 2026 a working key read "no answer (network)": its null was taken
     * for no answer.)
     */
    fun tmdbState(check: (() -> TmdbTrouble?)?): String {
        if (check == null) return "no answer (network)"
        val trouble = try {
            check()
        } catch (e: Exception) {
            TmdbTrouble.OFFLINE
        }
        return when (trouble) {
            null -> "OK"
            TmdbTrouble.KEY_REFUSED -> "key refused"
            TmdbTrouble.NO_KEY -> "no key yet"
            TmdbTrouble.OFFLINE -> "no answer (network)"
        }
    }

    /**
     * [links] are the add-on links typed in (each asked for its name); [fromAccounts] how many add-ons the signed-in
     * accounts bring (Nuvio, Stremio), shown when there are any: "Add-on links: 0" alone read as no add-ons at all.
     */
    fun lines(tmdb: String, trackers: List<Tracker>, links: List<String>, fromAccounts: Int = 0, named: (String) -> String?): List<String> {
        val out = arrayListOf("TMDb: $tmdb")
        for (t in trackers) {
            val role = when {
                t.main -> "main source"
                t.send -> "also sent"
                else -> "off"
            }
            out += "${t.name}: ${if (t.on) "connected" else "not set up"} ($role)"
        }
        if (fromAccounts > 0) out += "Add-ons from accounts: $fromAccounts"
        out += "Add-on links: ${links.size}"
        for (link in links) {
            val name = runCatching { named(link) }.getOrNull()
            out += "  " + (name?.let { "$it: OK" } ?: "${host(link)}: no answer")
        }
        return out
    }

    /** A link shown by its host only. */
    fun host(link: String): String = link.substringAfter("://").substringBefore('/').substringAfter('@').substringBefore('?')
}
