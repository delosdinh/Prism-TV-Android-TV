package com.prismtv.core.play

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.accounts.body
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/** What is being played: a film, or a show's episode (its show's TMDb id, the season and the episode). */
data class Playing(val tmdb: Int, val imdb: String, val season: Int? = null, val episode: Int? = null) {
    val film: Boolean get() = season == null || episode == null

    /** Where its place is kept on the box. */
    val key: String get() = if (film) "movie:$tmdb" else "tv:$tmdb:$season:$episode"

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
class Progress(private val keep: Keep, private val accounts: Accounts, private val clock: () -> Long = { System.currentTimeMillis() }) {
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

    /** Tells the trackers being sent to (network: call off the main thread). [what]: start, pause or stop. */
    fun scrobble(p: Playing, what: String, percent: Double) {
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
                    else -> Unit       // Nuvio, Stremio and MDBList keep progress their own ways: a later step
                }
            }
        }
    }

    companion object {
        const val KEPT = "resume_points"
        const val MOST = 300
    }
}
