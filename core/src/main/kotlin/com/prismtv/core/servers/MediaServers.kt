package com.prismtv.core.servers

import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Plex
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.ServerRef
import com.prismtv.core.browse.Title
import com.prismtv.core.net.Http
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.query
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** What the player needs to play a server's file: its link, the headers to send with it, and the server's place (ms). */
data class ServerStream(val url: String, val headers: Map<String, String>, val resumeMs: Long, val durationMs: Long)

/**
 * The Servers hub (the add-on's plex.py rows and mediaserver.py): Plex's On Deck and what was added lately, and
 * Jellyfin's or Emby's Continue Watching, Next Up and lately added. A server not signed in to gives empty rows, which
 * are not shown. A card plays the server's own file as it is (no transcoding), and the place goes back to the server
 * while it plays, so its own Continue Watching and watched marks stay right on every device. Every call blocks.
 *
 * Links and tokens are never logged; a Plex picture's link carries the token, as the add-on's do.
 */
class MediaServers(
    private val http: Http,
    private val plex: Plex,
    private val jellyfin: MediaServer,
    private val emby: MediaServer,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Rows as last read, by id: (until, cards). Forgotten after something from a server played. */
    private val kept = ConcurrentHashMap<String, Pair<Long, List<Title>>>()

    /** Any of the three signed in (no network). */
    fun signedIn(): Boolean = plex.ready() || jellyfin.ready() || emby.ready()

    /** A server row's cards (40 at most); null when [id] is not one of the servers' rows. */
    fun row(id: String): List<Title>? {
        if (id !in ROWS) return null
        val now = clock()
        kept[id]?.let { (until, cards) -> if (until > now) return cards }
        val kind = id.substringBefore('_')
        val which = id.substringAfter('_')
        val cards = when (kind) {
            PLEX -> if (plex.ready()) plexRow(which) else emptyList()
            else -> server(kind).let { if (it.ready()) serverRow(it, which) else emptyList() }
        }
        kept[id] = (now + if (kind == PLEX) PLEX_KEEP_MS else SERVER_KEEP_MS) to cards
        return cards
    }

    /** Rows are read afresh next time (after playing, or a sign-in or sign-out). */
    fun forget() = kept.clear()

    private fun server(kind: String) = if (kind == MediaServer.EMBY) emby else jellyfin

    // -- Plex ------------------------------------------------------------------------------------------------------

    private fun plexHeaders(token: String) = plex.headers(token)

    /** A Plex answer's items (MediaContainer.Metadata). */
    private fun plexItems(base: String, token: String, path: String): List<JsonObject> {
        val a = http.get(base + path, plexHeaders(token))
        if (!a.ok) return emptyList()
        return (parseJson(a.body) as? JsonObject)("MediaContainer").obj("Metadata").objs
    }

    private fun plexRow(which: String): List<Title> {
        val (base, token) = plex.server() ?: return emptyList()
        val items = when (which) {
            "ondeck" -> plexItems(base, token, "/library/onDeck")
            "recent_movies" -> plexItems(base, token, "/library/recentlyAdded").filter { it("type").str == "movie" }
            "recent_shows" -> plexItems(base, token, "/library/recentlyAdded").filter { it("type").str in setOf("episode", "season") }
            else -> emptyList()
        }
        return items.take(LIMIT).filter { it("type").str in setOf("movie", "episode") && it("ratingKey").str.isNotEmpty() }
            .map { plexCard(it, base, token) }
    }

    /** plex._item: a film or an episode as a card (an episode carries its show's name, poster and backdrop). */
    fun plexCard(m: JsonObject, base: String, token: String): Title {
        val ep = m("type").str == "episode"
        val duration = m("duration").long ?: 0L
        val pct = if (duration > 0) ((m("viewOffset").long ?: 0L) * 100 / duration).toInt() else 0
        val name = m("title").str
        fun art(path: String) = if (path.isEmpty()) "" else "$base$path?" + query(mapOf("X-Plex-Token" to token))
        val sub = if (ep) "S${m("parentIndex").str} E${m("index").str} · $name" else m("year").str
        return Title(
            kind = if (ep) Kind.EPISODE else Kind.MOVIE,
            title = if (ep) m("grandparentTitle").str else name,
            showTitle = if (ep) m("grandparentTitle").str else "",
            season = if (ep) m("parentIndex").int else null,
            episode = if (ep) m("index").int else null,
            year = m("year").int,
            plot = m("summary").str,
            progress = pct.takeIf { it in 2..94 } ?: 0,
            poster = art(if (ep) m("grandparentThumb").str else m("thumb").str),
            fanart = art(if (ep) m("grandparentArt").str else m("art").str),
            landscape = art(if (ep) m("thumb").str else m("art").str),
            runtime = (duration / 60_000).toInt(),
            subtitle = sub,
            server = ServerRef(PLEX, m("ratingKey").str, if (ep) name else ""),
        )
    }

    // -- Jellyfin and Emby -----------------------------------------------------------------------------------------

    private fun serverRow(s: MediaServer, which: String): List<Title> {
        val user = "/Users/${s.userId}"
        val answer = when (which) {
            "resume" -> s.getAny("$user/Items/Resume", mapOf("Limit" to LIMIT, "MediaTypes" to "Video", "Recursive" to "true",
                "Fields" to FIELDS, "EnableImageTypes" to "Primary,Backdrop,Thumb"))
            "nextup" -> s.getAny("/Shows/NextUp", mapOf("UserId" to s.userId, "Limit" to LIMIT, "Fields" to FIELDS))
            "movies" -> s.getAny("$user/Items/Latest", mapOf("IncludeItemTypes" to "Movie", "Limit" to LIMIT, "Fields" to FIELDS, "GroupItems" to "false"))
            "episodes" -> s.getAny("$user/Items/Latest", mapOf("IncludeItemTypes" to "Episode", "Limit" to LIMIT, "Fields" to FIELDS, "GroupItems" to "false"))
            else -> null
        }
        // Latest answers with a plain list, the others with {"Items": [...]}
        val items = if (answer is JsonArray) answer.objs else (answer as? JsonObject)("Items").objs
        return items.filter { it("Type").str in setOf("Movie", "Episode") && it("Id").str.isNotEmpty() }.map { serverCard(s, it) }
    }

    /** mediaserver.Server.card: a film or an episode as a card. */
    fun serverCard(s: MediaServer, m: JsonObject): Title {
        val ep = m("Type").str == "Episode"
        val data = m("UserData") as? JsonObject
        val ticks = m("RunTimeTicks").long ?: 0L
        val place = data("PlaybackPositionTicks").long ?: 0L
        val played = data("PlayedPercentage").long?.toInt() ?: 0
        val pct = if (played > 0) played else if (ticks > 0) (place * 100 / ticks).toInt() else 0
        val name = m("Name").str
        val id = m("Id").str
        val tags = m("ImageTags") as? JsonObject
        fun image(item: String, kind: String, width: Int) =
            if (item.isEmpty()) "" else "${s.url}/Items/$item/Images/$kind?maxWidth=$width&quality=90"
        val poster: String
        val fanart: String
        val wide: String
        if (ep) {
            val show = m("SeriesId").str
            poster = image(show, "Primary", 500)
            fanart = image(m("ParentBackdropItemId").str.ifEmpty { show }, "Backdrop/0", 1920)
            wide = if (tags("Primary") != null) image(id, "Primary", 800) else fanart
        } else {
            poster = image(id, "Primary", 500)
            fanart = if ((m("BackdropImageTags") as? JsonArray)?.isNotEmpty() == true) image(id, "Backdrop/0", 1920) else ""
            wide = if (tags("Thumb") != null) image(id, "Thumb", 800) else fanart
        }
        val sub = if (ep) "S${m("ParentIndexNumber").str} E${m("IndexNumber").str} · $name" else m("ProductionYear").str
        return Title(
            kind = if (ep) Kind.EPISODE else Kind.MOVIE,
            title = if (ep) m("SeriesName").str else name,
            showTitle = if (ep) m("SeriesName").str else "",
            season = if (ep) m("ParentIndexNumber").int else null,
            episode = if (ep) m("IndexNumber").int else null,
            year = m("ProductionYear").int,
            plot = m("Overview").str,
            progress = pct.takeIf { it in 2..94 } ?: 0,
            poster = poster,
            fanart = fanart,
            landscape = wide,
            runtime = (ticks / TICKS / 60).toInt(),
            subtitle = sub,
            server = ServerRef(s.kind, id, if (ep) name else ""),
        )
    }

    // -- playing ---------------------------------------------------------------------------------------------------

    /** The file to play for [ref], with where the server says it was stopped; null when it cannot be had. */
    fun stream(ref: ServerRef): ServerStream? = when (ref.server) {
        PLEX -> plexStream(ref.key)
        MediaServer.JELLYFIN, MediaServer.EMBY -> serverStream(server(ref.server), ref.key)
        else -> null
    }

    private fun plexStream(key: String): ServerStream? {
        val (base, token) = plex.server() ?: return null
        val m = plexItems(base, token, "/library/metadata/$key").firstOrNull() ?: return null
        val part = (m("Media") as? JsonArray)?.firstOrNull()?.obj("Part").objs.firstOrNull()?.let { it("key").str }.orEmpty()
        if (part.isEmpty()) return null
        // the token goes in a header, not in the link (Plex reads X-Plex-Token from either)
        return ServerStream(base + part, playHeaders(token), m("viewOffset").long ?: 0L, m("duration").long ?: 0L)
    }

    /** What goes with every request for a Plex file: who asks, and the token. */
    private fun playHeaders(token: String) = plex.headers(token) - "Accept"

    private fun serverStream(s: MediaServer, id: String): ServerStream? {
        val m = s.getAny("/Users/${s.userId}/Items/$id") as? JsonObject ?: return null
        if (m("Id").str.isEmpty()) return null
        val source = (m("MediaSources") as? JsonArray)?.firstOrNull() as? JsonObject
        val container = source("Container").str.substringBefore(',').trim()
        val params = buildMap<String, Any?> {
            put("static", "true")
            source("Id").str.takeIf { it.isNotEmpty() }?.let { put("MediaSourceId", it) }
        }
        val link = withQuery("${s.url}/Videos/$id/stream" + (if (container.isNotEmpty()) ".$container" else ""), params)
        val place = (m("UserData") as? JsonObject)("PlaybackPositionTicks").long ?: 0L
        return ServerStream(link, s.headers(), place / TICKS_PER_MS, (m("RunTimeTicks").long ?: 0L) / TICKS_PER_MS)
    }

    /**
     * Tells the server where playback is ([event]: "start", "progress", "pause" or "stop"), so its own Continue
     * Watching stays right (mediaserver.report every ten seconds; Plex's timeline, which the add-on left out). The
     * server marks a film watched itself once it is stopped near its end. False when the server didn't take it.
     */
    fun report(ref: ServerRef, event: String, positionMs: Long, durationMs: Long, paused: Boolean): Boolean = runCatching {
        when (ref.server) {
            PLEX -> {
                val (base, token) = plex.server() ?: return false
                val state = when {
                    event == "stop" -> "stopped"
                    paused || event == "pause" -> "paused"
                    else -> "playing"
                }
                val params = mapOf(
                    "ratingKey" to ref.key, "key" to "/library/metadata/${ref.key}", "state" to state,
                    "time" to positionMs.coerceAtLeast(0), "duration" to durationMs.coerceAtLeast(0),
                )
                http.post(withQuery("$base/:/timeline", params), "", plexHeaders(token)).ok
            }
            MediaServer.JELLYFIN, MediaServer.EMBY -> {
                val path = when (event) {
                    "start" -> "/Sessions/Playing"
                    "stop" -> "/Sessions/Playing/Stopped"
                    else -> "/Sessions/Playing/Progress"
                }
                server(ref.server).postJson(path, mapOf(
                    "ItemId" to ref.key, "PositionTicks" to positionMs.coerceAtLeast(0) * TICKS_PER_MS,
                    "IsPaused" to (paused || event == "pause"), "CanSeek" to true, "PlayMethod" to "DirectStream",
                ))
            }
            else -> false
        }
    }.getOrDefault(false)

    companion object {
        const val PLEX = "plex"
        const val LIMIT = 40
        const val FIELDS = "Overview,MediaSources"

        /** The servers count time in ten-millionths of a second. */
        const val TICKS = 10_000_000L
        const val TICKS_PER_MS = 10_000L

        /** How often the place goes back to the server while it plays (mediaserver.REPORT_EVERY). */
        const val REPORT_EVERY_MS = 10_000L

        /** Rows are kept this long (plex.row 600 s, mediaserver.row 300 s). */
        const val PLEX_KEEP_MS = 600_000L
        const val SERVER_KEEP_MS = 300_000L

        /** The servers' rows (rows.ROWS) in the hub's default order. */
        val NAMES: Map<String, String> = linkedMapOf(
            "plex_ondeck" to "Plex · On Deck",
            "plex_recent_movies" to "Plex · Recently Added Movies",
            "plex_recent_shows" to "Plex · Recently Added Episodes",
            "jellyfin_resume" to "Jellyfin · Continue Watching",
            "jellyfin_nextup" to "Jellyfin · Next Up",
            "jellyfin_movies" to "Jellyfin · Recently Added Movies",
            "jellyfin_episodes" to "Jellyfin · Recently Added Episodes",
            "emby_resume" to "Emby · Continue Watching",
            "emby_nextup" to "Emby · Next Up",
            "emby_movies" to "Emby · Recently Added Movies",
            "emby_episodes" to "Emby · Recently Added Episodes",
        )
        val ROWS: Set<String> get() = NAMES.keys
    }
}
