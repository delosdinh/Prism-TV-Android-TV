package com.prismtv.core.sync

import com.prismtv.core.accounts.StremioAccount
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.bool
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Writes to a Stremio account's library (the add-on's sync/stremio_account.py writes, from Stremio's own published
 * client code): where a film or an episode was stopped, watched marks (a film's count, a series' bit per episode,
 * then its place moved on to the next unwatched episode), and the Library as the watchlist. A title only played is
 * kept as Stremio's apps keep it: in the account but not in the Library (`removed` and `temp`).
 *
 * Every call reads the title's item first and writes the whole item back. Blocking: call off the main thread. A
 * refusal throws [SyncTrouble].
 */
class StremioLibrary(
    private val stremio: StremioAccount,
    /** A series' episodes (Cinemeta's, kept): a series' watched marks need them, and are left alone without. */
    private val videos: (String) -> List<JsonObject>?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** One film or episode, by its IMDb id (an episode's is its show's). */
    data class Mark(
        val imdb: String,
        val film: Boolean,
        val season: Int? = null,
        val episode: Int? = null,
        val title: String = "",
        val poster: String = "",
    ) {
        val videoId: String get() = if (film) imdb else "$imdb:$season:$episode"
    }

    fun ready(): Boolean = stremio.ready()

    /**
     * Where [m] was stopped: [positionS] of [durationS] seconds ([percent] when the place is not known). Past [DONE] %
     * on a stop it is marked watched instead. Nothing is written without a length: Stremio keeps real times.
     */
    fun progress(m: Mark, stop: Boolean, percent: Double, positionS: Double, durationS: Double) {
        if (!m.imdb.startsWith("tt")) return
        if (stop && percent >= DONE) return watched(listOf(m), true)
        val durationMs = (durationS * 1000).toLong()
        if (durationMs <= 0) return
        val positionMs = if (positionS > 0) (positionS * 1000).toLong() else (durationMs * percent / 100).toLong()
        val (item, state) = itemOf(m.imdb, m.film, m.title, m.poster)
        state["timeOffset"] = maxOf(1L, positionMs)
        state["duration"] = durationMs
        state["lastWatched"] = now()
        state["video_id"] = m.videoId
        put(listOf(item to state))
    }

    /** Marks films and episodes watched or not; a series whose episodes cannot be read is left as it is. */
    fun watched(marks: List<Mark>, on: Boolean) {
        val changed = mutableListOf<Pair<MutableMap<String, Any?>, MutableMap<String, Any?>>>()
        for ((key, group) in marks.filter { it.imdb.startsWith("tt") }.groupBy { it.imdb to it.film }) {
            val (imdb, film) = key
            val (item, state) = itemOf(imdb, film, group.first().title, group.first().poster)
            if (film) {
                state["timesWatched"] = if (on) number(state["timesWatched"]) + 1 else 0
                state["flaggedWatched"] = if (on) 1 else 0
                if (on) {
                    state["timeOffset"] = 0
                    state["lastWatched"] = now()
                }
                changed += item to state
                continue
            }
            val ids = videos(imdb)?.let(WatchedField::orderVideos)?.takeIf { it.isNotEmpty() } ?: continue
            val field = WatchedField.parse(text(state["watched"]), ids)
            val touched = group.count { field.mark(it.videoId, on) }
            if (touched == 0) continue
            state["watched"] = if (field.watchedIds().isNotEmpty()) field.toString() else JsonNull
            if (on) {
                state["lastWatched"] = now()
                state["timesWatched"] = number(state["timesWatched"]) + touched
                val current = text(state["video_id"])
                if (WatchedField.episodeOf(current) != null && field.has(current)) advance(state, field, current)
            }
            changed += item to state
        }
        put(changed)
    }

    /**
     * After an episode is finished Stremio moves the series' place on to the next unwatched episode (so it stays in
     * its Continue Watching), or clears it when there is none (LibraryItem::advance_to_video).
     */
    private fun advance(state: MutableMap<String, Any?>, field: WatchedField, current: String) {
        val ids = field.videoIds
        for (vid in ids.drop(ids.indexOf(current) + 1)) {
            val ep = WatchedField.episodeOf(vid) ?: continue
            if (ep.second > 0 && !field.has(vid)) {
                state["video_id"] = vid
                state["timeOffset"] = 1
                state["timeWatched"] = 0
                state["flaggedWatched"] = 0
                return
            }
        }
        state["timeOffset"] = 0
    }

    /** Puts a film or a show in the Library (Stremio's watchlist), or takes it out. */
    fun library(imdb: String, film: Boolean, add: Boolean, title: String = "", poster: String = "") {
        if (!imdb.startsWith("tt")) return
        if (!add) {
            val found = stremio.items(listOf(imdb)) ?: throw SyncTrouble("Stremio did not answer")
            val row = found.firstOrNull() ?: return
            val item = row.toMutableMap<String, Any?>()
            item["removed"] = true
            return putItems(listOf(item))
        }
        val (item, state) = itemOf(imdb, film, title, poster)
        item["removed"] = false
        item["temp"] = false
        if (text(item["name"]).isEmpty() && title.isNotEmpty()) item["name"] = title
        put(listOf(item to state))
    }

    /** The Library's titles (not those only played): (IMDb id, film). */
    fun libraryTitles(): List<Pair<String, Boolean>> {
        val rows = stremio.library() ?: throw SyncTrouble("Stremio did not answer")
        return rows.filter { r ->
            r("_id").str.startsWith("tt") && r("removed").bool != true && r("temp").bool != true && r("type").str in setOf("movie", "series")
        }.map { it("_id").str to (it("type").str == "movie") }
    }

    /** The account's item for a title, or a new one as Stremio's apps make it; with its state to change. */
    private fun itemOf(imdb: String, film: Boolean, title: String, poster: String = ""): Pair<MutableMap<String, Any?>, MutableMap<String, Any?>> {
        val found = stremio.items(listOf(imdb)) ?: throw SyncTrouble("Stremio did not answer")
        found.firstOrNull()?.let { row ->
            val state = (row["state"] as? JsonObject)?.toMutableMap<String, Any?>() ?: mutableMapOf()
            return row.toMutableMap<String, Any?>() to state
        }
        val stamp = now()
        val item = mutableMapOf<String, Any?>(
            "_id" to imdb, "name" to title, "type" to if (film) "movie" else "series",
            "poster" to (poster.ifEmpty { null } ?: JsonNull), "posterShape" to "poster", "removed" to true, "temp" to true,
            "_ctime" to stamp, "_mtime" to stamp,
            "behaviorHints" to mapOf("defaultVideoId" to JsonNull, "featuredVideoId" to JsonNull, "hasScheduledVideos" to false),
        )
        val state = mutableMapOf<String, Any?>(
            "lastWatched" to stamp, "timeWatched" to 0, "timeOffset" to 0, "overallTimeWatched" to 0, "timesWatched" to 0,
            "flaggedWatched" to 0, "duration" to 0, "video_id" to JsonNull, "watched" to JsonNull, "noNotif" to false,
        )
        return item to state
    }

    private fun put(items: List<Pair<MutableMap<String, Any?>, MutableMap<String, Any?>>>) =
        putItems(items.map { (item, state) -> item.also { it["state"] = state } })

    private fun putItems(items: List<MutableMap<String, Any?>>) {
        if (items.isEmpty()) return
        val stamp = now()
        items.forEach { it["_mtime"] = stamp }
        if (!stremio.put(items)) throw SyncTrouble("Stremio refused the change")
    }

    private fun now(): String = TIME.format(Instant.ofEpochMilli(clock()))

    private fun number(v: Any?): Int = when (v) {
        is Number -> v.toInt()
        is JsonElement -> v.int ?: 0
        else -> 0
    }

    private fun text(v: Any?): String = when (v) {
        is String -> v
        is JsonElement -> v.str
        else -> ""
    }

    companion object {
        /** Per cent after which a stop counts as watched (as for the other accounts). */
        const val DONE = 90.0

        /** Stremio's time stamps: ISO, always ".000" for the milliseconds (as the add-on writes them). */
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'.000Z'").withZone(ZoneOffset.UTC)
    }
}
