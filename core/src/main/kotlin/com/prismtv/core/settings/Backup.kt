package com.prismtv.core.settings

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.net.long
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Backup and restore (the add-on's backup.py): one file, prismtv-backup-<date>.json, with everything that is the
 * person's own: every setting, the keys and the sign-ins the Accounts page keeps, Home's rows and the bar, Live TV's
 * sources, the look. Not in it, because they belong to the box: the phone app's address key, the version last seen,
 * an update put off, connection checks; nor the words the side keyboard learnt (kept apart, never copied about).
 *
 * THE FILE HOLDS SIGN-INS: whoever has it can use those accounts. Its values are never logged.
 *
 * It is the add-on's format 2 with "app": "android", and the add-on's own backups can be put back here too: their
 * settings that Prism TV for Android TV has (checked against each row's kind and choices), its keys and links, and
 * Home's rows. Their sign-ins are not taken (a sign-in shared by two devices breaks when one renews it): sign in again.
 */
object Backup {
    const val MARK = "prismtv-backup"
    const val FORMAT = 2
    const val APP = "android"

    /** The largest file taken back (the phone app's limit too). */
    const val MAX_BYTES = 4 * 1024 * 1024

    /** The box's own settings: never in a backup, never replaced by one. */
    val DEVICE_ONLY = setOf("phone_key", AndroidCatalogue.VERSION_SEEN, AndroidCatalogue.UPDATE_SKIPPED)
    private val DEVICE_PREFIXES = listOf("status_")

    fun deviceOnly(id: String) = id in DEVICE_ONLY || DEVICE_PREFIXES.any { id.startsWith(it) }

    /** The add-on's sign-in files, for the words after putting one of its backups back. */
    private val KODI_SIGN_INS = listOf(
        "trakt_token.json" to "Trakt", "simkl_token.json" to "Simkl", "nuvio_token.json" to "Nuvio",
        "stremio_token.json" to "Stremio", "plex_token.json" to "Plex",
    )

    fun fileName(nowMs: Long, zone: ZoneId): String =
        "prismtv-backup-" + DateTimeFormatter.ofPattern("yyyy-MM-dd").format(Instant.ofEpochMilli(nowMs).atZone(zone)) + ".json"

    /** The backup of [stored] (the settings as kept, not their defaults). */
    fun make(stored: Map<String, String>, version: String, nowMs: Long, zone: ZoneId): JsonObject = JsonObject(
        mapOf(
            MARK to JsonPrimitive(FORMAT),
            "app" to JsonPrimitive(APP),
            "made" to JsonPrimitive(nowMs / 1000),
            "made_text" to JsonPrimitive(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH).format(Instant.ofEpochMilli(nowMs).atZone(zone))),
            "version" to JsonPrimitive(version),
            "settings" to JsonObject(stored.filterKeys { !deviceOnly(it) }.toSortedMap().mapValues { JsonPrimitive(it.value) }),
            "files" to JsonObject(emptyMap()),
            "skin" to JsonObject(emptyMap()),
        ),
    )

    /** A backup read back: its settings, whether the add-on made it, and what it held that is not taken here. */
    data class Parts(val settings: Map<String, String>, val fromKodi: Boolean, val layout: String?, val signIns: List<String>)

    /** A backup of this app or of the add-on (format 2), or null when [data] is not a Prism TV backup. */
    fun unpack(data: JsonElement?): Parts? {
        val o = data as? JsonObject ?: return null
        if (o[MARK].long?.toInt() != FORMAT) return null
        val settings = o["settings"] as? JsonObject ?: return null
        val raw = settings.mapNotNull { (k, v) ->
            if (deviceOnly(k)) null else k to (if (v is JsonNull) "" else (v as? JsonPrimitive)?.content ?: return@mapNotNull null)
        }.toMap()
        val kodi = o["app"].str != APP
        // the add-on keeps Home layout as "home_layout", where the app keeps Edit Home's rows: it goes to the app's key
        val values = if (!kodi) raw else raw.mapKeys { (k, _) -> if (k == HomeLayout.ID) AndroidCatalogue.HOME_LAYOUT else k }
        val files = o["files"] as? JsonObject
        // the add-on keeps Home's rows in a file of their own, in the shape the app keeps in a setting
        val layout = (files?.get("layout.json") as? JsonObject)?.takeIf { kodi && it.keys.any { k -> k in HomeLayout.HUBS } }?.let {
            HomeLayout.write(HomeLayout.read(it.toString()))
        }
        val signIns = if (!kodi) emptyList() else KODI_SIGN_INS.filter { (name, _) -> files?.get(name).let { it != null && it !is JsonNull } }.map { it.second }
        return Parts(values, kodi, layout, signIns)
    }

    /** What a backup holds, in a line before it is put back. Never a value. */
    fun summary(data: JsonElement?): String {
        val p = unpack(data) ?: return ""
        val o = data as JsonObject
        val made = o["made_text"].str
        val from = if (p.fromKodi) "the Kodi add-on" else "Prism TV"
        val head = (if (made.isNotEmpty()) "Backup of $made" else "A backup") + (o["version"].str.takeIf { it.isNotEmpty() }?.let { " ($from $it)" } ?: " ($from)")
        return "$head: ${p.settings.size} settings."
    }

    /**
     * Puts [p] back through [write] (a value, or null for the default). This app's backup replaces every setting
     * (those it doesn't hold go back to their defaults, the box's own stay); the add-on's sets only what [accept]
     * takes (a setting this app has, checked, or a key: it returns the text to keep, or null). [stored] is what is
     * kept now. The answer is said to the person.
     */
    fun apply(p: Parts, stored: Map<String, String>, accept: (String, String) -> String?, write: (String, String?) -> Unit): String {
        if (!p.fromKodi) {
            for (id in stored.keys) if (!deviceOnly(id) && id !in p.settings) write(id, null)
            for ((id, v) in p.settings) if (stored[id] != v) write(id, v)
            return "Restored your settings, sign-ins and lists."
        }
        var n = 0
        for ((id, v) in p.settings.toSortedMap()) {
            val keep = accept(id, v) ?: continue
            if (stored[id] != keep) write(id, keep)
            n++
        }
        if (p.layout != null) write(HomeLayout.ID, p.layout)
        val again = if (p.signIns.isEmpty()) "" else " Sign in again here to ${p.signIns.joinToString(", ")}: sign-ins stay with the device that made them."
        return "Restored $n settings from the Kodi add-on${if (p.layout != null) " and Home’s rows" else ""}.$again"
    }
}
