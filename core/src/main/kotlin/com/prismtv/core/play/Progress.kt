package com.prismtv.core.play

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.KeyCheck
import com.prismtv.core.accounts.Nuvio
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.accounts.body
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.str
import com.prismtv.core.sync.MdblistSource
import com.prismtv.core.sync.MediaRef
import com.prismtv.core.sync.StremioLibrary
import com.prismtv.core.sync.Position
import com.prismtv.core.sync.isoOfMs
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * What is being played: a film, or a show's episode (its show's TMDb id, the season and the episode), with the film's
 * or show's name and poster (Stremio shows them in its Continue Watching).
 */
data class Playing(
    val tmdb: Int,
    val imdb: String,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String = "",
    val poster: String = "",
) {
    val film: Boolean get() = season == null || episode == null

    /** Where its place is kept on the box. */
    val key: String get() = if (film) "movie:$tmdb" else "tv:$tmdb:$season:$episode"

    /** The same title as the accounts name it. */
    val ref: MediaRef?
        get() {
            val ids = buildMap<String, Any?> {
                if (tmdb != 0) put("tmdb", tmdb)
                if (imdb.isNotEmpty()) put("imdb", imdb)
            }
            return if (film) MediaRef.movie(ids) else MediaRef.ep(ids, season, episode)
        }

    /** Trakt's and Simkl's scrobble body (sync/base.scrobble_body). */
    fun scrobble(percent: Double): String {
        val pct = Math.round(percent.coerceIn(0.0, 100.0) * 100) / 100.0
        val ids = buildMap<String, Any?> {
            if (tmdb != 0) put("tmdb", tmdb)
            if (imdb.isNotEmpty()) put("imdb", imdb)
        }
        return if (film) {
            body(mapOf("movie" to mapOf("ids" to ids), "progress" to pct))
        } else {
            body(mapOf("show" to mapOf("ids" to ids), "episode" to mapOf("season" to season, "number" to episode), "progress" to pct))
        }
    }
}

/**
 * Where each title was stopped, kept on the box (so Play resumes there), and the trackers told as playing starts,
 * pauses and stops (Trakt and Simkl's scrobble: a stop past 80 % marks it watched there). Only the accounts the Sync
 * page sends to are told.
 */
class Progress(
    private val keep: Keep,
    private val accounts: Accounts,
    /** A series' episodes (Cinemeta's): Stremio's watched marks need them. */
    videos: (String) -> List<JsonObject>? = { null },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val stremio = StremioLibrary(accounts.stremio, videos, clock)

    /** The place kept for [p] in ms, or 0 when there is none (not started, or watched to the end). */
    fun resumeAt(p: Playing): Long {
        val row = keep.json(KEPT)(p.key) as? JsonObject ?: return 0
        val at = row("at").long ?: 0
        val of = row("of").long ?: 0
        return if (of > 0 && at > of * 2 / 100 && at < of * 92 / 100) at else 0
    }

    /** Keeps the place (at most [MOST] titles, the latest). Past 92 % it is forgotten: watched. */
    fun keepPlace(p: Playing, atMs: Long, ofMs: Long) {
        val all = keep.json(KEPT).toMutableMap()
        all.remove(p.key)
        val rows = all.entries.sortedByDescending { (it.value as? JsonObject)("when").long ?: 0 }.take(MOST - 1)
        val out = LinkedHashMap<String, Any?>()
        if (ofMs > 0 && atMs < ofMs * 92 / 100) out[p.key] = mapOf("at" to atMs, "of" to ofMs, "when" to clock())
        rows.forEach { out[it.key] = it.value }
        keep.putJson(KEPT, out)
    }

    /** This box's own places (2 to 92 %), as the watch rows take them: newest first. */
    fun places(): List<Position> = keep.json(KEPT).mapNotNull { (key, v) ->
        val row = v as? JsonObject ?: return@mapNotNull null
        val at = row("at").long ?: 0
        val of = row("of").long ?: 0
        if (of <= 0 || at <= of * 2 / 100 || at >= of * 92 / 100) return@mapNotNull null
        val p = key.split(':')
        val tmdb = p.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        val ref = when {
            p[0] == "movie" -> MediaRef.movie(mapOf("tmdb" to tmdb))
            p[0] == "tv" && p.size == 4 -> MediaRef.ep(mapOf("tmdb" to tmdb), p[2].toIntOrNull(), p[3].toIntOrNull())
            else -> null
        } ?: return@mapNotNull null
        Position(ref, at * 100.0 / of, isoOfMs(row("when").long), "box")
    }.sortedByDescending { it.pausedAt }

    /** Told when something stops playing (Back, or the end), with how far it got: the watch rows follow at once. */
    @Volatile var stopped: (Playing, Double) -> Unit = { _, _ -> }

    /**
     * Tells the accounts being sent to (network: call off the main thread). [what]: start, pause or stop; [times]:
     * the place and the length in seconds, which Nuvio needs.
     */
    fun scrobble(p: Playing, what: String, percent: Double, times: Pair<Double, Double>? = null) {
        if (what == "stop") runCatching { stopped(p, percent) }
        val text = p.scrobble(percent)
        val rows = accounts.sync.rows()
        for (r in rows.filter { it.send }) {
            runCatching {
                when (r.id) {
                    "trakt" -> accounts.http.post("${Trakt.API}/scrobble/$what", text, accounts.trakt.headers())
                    "simkl" -> accounts.http.post(
                        withQuery("${Simkl.API}/scrobble/$what", mapOf("client_id" to accounts.simkl.clientId, "app-name" to Simkl.APP_NAME, "app-version" to Simkl.APP_VERSION)),
                        text, accounts.simkl.headers(),
                    )
                    "mdblist" -> mdblist(p, what, percent)
                    "nuvio" -> nuvio(p, what, percent, times)
                    // Stremio keeps its places in its library items (sync/stremio_account.scrobble)
                    "stremio" -> stremio.progress(
                        StremioLibrary.Mark(p.imdb, p.film, p.season, p.episode, p.title, p.poster), what == "stop", percent,
                        times?.first ?: 0.0, times?.second ?: 0.0,
                    )
                    else -> Unit
                }
            }
        }
    }

    /** MDBList's scrobble (sync/mdblist.scrobble): an episode nests under its show and season. */
    private fun mdblist(p: Playing, what: String, percent: Double) {
        val key = accounts.keep[KeyCheck.MDBLIST].trim()
        if (key.isEmpty()) return
        val pct = Math.round(percent.coerceIn(0.0, 100.0) * 100) / 100.0
        val ids = buildMap<String, Any?> {
            if (p.tmdb != 0) put("tmdb", p.tmdb)
            if (p.imdb.isNotEmpty()) put("imdb", p.imdb)
        }
        val text = if (p.film) body(mapOf("movie" to mapOf("ids" to ids), "progress" to pct))
        else body(mapOf("show" to mapOf("ids" to ids, "season" to mapOf("number" to p.season, "episode" to mapOf("number" to p.episode))), "progress" to pct))
        accounts.http.post(withQuery("${MdblistSource.API}/scrobble/$what", mapOf("apikey" to key)), text)
    }

    /**
     * Nuvio's place (sync/nuvio.scrobble, the calls Nuvio's apps make): kept with real times; a stop past 90 % marks
     * it watched there and takes the place away.
     */
    private fun nuvio(p: Playing, what: String, percent: Double, times: Pair<Double, Double>?) {
        val cid = p.imdb.takeIf { it.startsWith("tt") } ?: return
        val h = accounts.nuvio.headers() ?: return
        val url = accounts.nuvio.url + "/rest/v1/rpc/"
        val origin = accounts.keep.json(Nuvio.TOKEN)("client_id").str
        val key = if (p.film) cid else "${cid}_s${p.season}e${p.episode}"
        if (what == "stop" && percent >= 90) {
            val item = mapOf(
                "content_id" to cid, "content_type" to if (p.film) "movie" else "series", "title" to "",
                "season" to p.season, "episode" to p.episode, "watched_at" to clock(),
            )
            accounts.http.post(url + "sync_push_watched_items", body(mapOf("p_items" to listOf(item), "p_profile_id" to accounts.nuvio.profile, "p_origin_client_id" to origin)), h)
            accounts.http.post(url + "sync_delete_watch_progress", body(mapOf("p_keys" to listOf(key), "p_profile_id" to accounts.nuvio.profile, "p_origin_client_id" to origin)), h)
            return
        }
        val (position, duration) = times ?: return
        val durationMs = (duration * 1000).toLong()
        if (durationMs <= 0) return     // Nuvio needs real times; without them the entry would show nonsense
        val entry = buildMap<String, Any?> {
            put("content_id", cid)
            put("content_type", if (p.film) "movie" else "series")
            put("video_id", if (p.film) cid else "$cid:${p.season}:${p.episode}")
            put("position", (position * 1000).toLong())
            put("duration", durationMs)
            put("last_watched", clock())
            put("progress_key", key)
            if (!p.film) {
                put("season", p.season)
                put("episode", p.episode)
            }
        }
        accounts.http.post(url + "sync_push_watch_progress", body(mapOf("p_entries" to listOf(entry), "p_profile_id" to accounts.nuvio.profile, "p_origin_client_id" to origin)), h)
    }

    companion object {
        const val KEPT = "resume_points"
        const val MOST = 300
    }
}
