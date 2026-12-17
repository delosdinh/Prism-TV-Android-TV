package com.prismtv.core.live

import java.security.MessageDigest

/**
 * A live channel, from an M3U playlist, an Xtream login or a Stremio add-on's live catalogue (the add-on's channel
 * dicts, iptv.py). Its [url] and [headers] can hold a sign-in: never logged, never shown (its host at most).
 */
data class Channel(
    val id: String,
    val name: String,
    val url: String = "",
    /** The id the programme guides know it by (tvg-id, epg_channel_id, the add-on's own id). */
    val tvgId: String = "",
    val logo: String = "",
    val group: String = "",
    /** Its number in the playlist (tvg-chno), "" when none. */
    val number: String = "",
    val headers: Map<String, String> = emptyMap(),
    // a Stremio add-on's channel: its streams are asked for as it plays
    val metaId: String = "",
    val metaType: String = "",
    val addon: String = "",
    /** A wide picture of its own (an add-on's channel), else "". */
    val art: String = "",
    val description: String = "",
) {
    val fromAddon: Boolean get() = metaId.isNotEmpty() && url.isEmpty()
}

/** A programme in a guide: its start and end (seconds since 1970), its name, and "S2 E5 · Its own title" when told. */
data class Programme(val start: Long, val stop: Long, val title: String, val line: String = "")

/** The channels' shared rules (iptv.py). */
object Channels {
    /** A short stable id for a channel (iptv._id: the first 16 hex of SHA-1 of its link). */
    fun idOf(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(16)

    /** A link's host, for showing (the whole link can carry a sign-in). */
    fun hostOf(link: String): String =
        link.substringAfter("//").substringBefore('/').substringAfterLast('@').ifEmpty { "link" }

    /** The links in a setting (several, separated by spaces or new lines), each once, only those that start with http. */
    fun links(text: String): List<String> = text.split(Regex("\\s+")).filter { it.startsWith("http") }.distinct()

    /** Group names in the order they first appear. */
    fun groups(chans: List<Channel>): List<String> = chans.map { it.group }.filter { it.isNotEmpty() }.distinct()

    private val QUALITY = setOf("hd", "fhd", "uhd", "sd", "4k", "hevc")

    /**
     * A channel id as guides and playlists write it, made comparable (iptv.loose_id): a playlist's "BBCOne.uk@SD"
     * and a guide's "BBC.One.HD.uk" are both "bbconeuk". Lower case, nothing after an @, no marks, no quality words.
     */
    fun looseId(text: String): String =
        text.lowercase().substringBefore('@').split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() && it !in QUALITY }.joinToString("")

    /**
     * A channel's programmes in time order, each once (iptv.one_lane): one that starts more than a minute before the
     * one before it has ended is left out (a guide that lists a programme twice drew both in one place).
     */
    fun oneLane(progs: List<Programme>): List<Programme> {
        val lane = ArrayList<Programme>()
        for (p in progs.sortedWith(compareBy({ it.start }, { it.stop }))) {
            if (lane.isNotEmpty() && p.start < lane.last().stop - 60) continue
            lane += p
        }
        return lane
    }

    private val LIVE_TYPES = setOf("tv", "channel", "channels", "live", "livetv", "events", "sports", "radio")

    /** A Stremio catalogue type that is live TV (iptv._is_live). */
    fun isLiveType(type: String): Boolean {
        val t = type.lowercase().replace(" ", "")
        return t in LIVE_TYPES || "tv" in t || "live" in t || "channel" in t
    }
}

/** M3U and M3U8 playlists (#EXTM3U with #EXTINF lines; the add-on's live/m3u.py). */
object M3u {
    private val ATTR = Regex("""([\w-]+)="([^"]*)"""")

    /** An #EXTINF line's attributes and its name: the name follows the first comma that is not inside quotes. */
    private fun splitInfo(line: String): Pair<String, String> {
        var quoted = false
        for ((at, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted else if (c == ',' && !quoted) return line.substring(0, at) to line.substring(at + 1)
        }
        return line to ""
    }

    private val OPTS = mapOf("http-user-agent" to "User-Agent", "http-referrer" to "Referer", "http-referer" to "Referer", "http-origin" to "Origin")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var pending: Channel? = null
        var headers = HashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF") -> {
                    val (head, name) = splitInfo(line)
                    val attrs = ATTR.findAll(head).associate { it.groupValues[1] to it.groupValues[2] }
                    pending = Channel(
                        id = "", name = name.trim().ifEmpty { attrs["tvg-name"].orEmpty() }, tvgId = attrs["tvg-id"].orEmpty(),
                        logo = attrs["tvg-logo"].orEmpty(), group = attrs["group-title"].orEmpty(), number = attrs["tvg-chno"].orEmpty(),
                    )
                    headers = HashMap()
                }
                line.startsWith("#EXTVLCOPT:") -> {
                    val key = line.removePrefix("#EXTVLCOPT:").substringBefore('=').trim().lowercase()
                    val value = line.substringAfter('=', "").trim()
                    OPTS[key]?.let { if (value.isNotEmpty()) headers[it] = value }
                }
                line.startsWith("#EXTGRP:") -> pending?.let { if (it.group.isEmpty()) pending = it.copy(group = line.removePrefix("#EXTGRP:").trim()) }
                line.startsWith("#") -> Unit
                pending != null -> {
                    out += pending!!.copy(id = Channels.idOf(line), url = line, headers = headers.toMap())
                    pending = null
                    headers = HashMap()
                }
            }
        }
        return out
    }

    /** The programme guides a playlist names in its first line (#EXTM3U url-tvg="..." or x-tvg-url="...", several). */
    fun guideLinks(text: String): List<String> {
        for (line in text.lineSequence().take(5)) {
            if (!line.trim().startsWith("#EXTM3U")) continue
            val attrs = ATTR.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
            return (attrs["url-tvg"] ?: attrs["x-tvg-url"]).orEmpty().replace(' ', ',').split(',').filter { it.startsWith("http") }.distinct()
        }
        return emptyList()
    }
}
