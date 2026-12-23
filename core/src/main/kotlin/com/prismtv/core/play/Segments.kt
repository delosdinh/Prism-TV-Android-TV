package com.prismtv.core.play

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.double
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import java.net.URLEncoder

/**
 * Intro, recap, credits and preview times for the playing title, from TheIntroDB (theintrodb.org, free and
 * community-run, no key; the add-on's segments.py). A title is asked for by its TMDb id; an episode adds its season
 * and number. Times come back in milliseconds as {start_ms, end_ms}: no start means the video's start, no end its end.
 */
object Segments {
    const val API = "https://api.theintrodb.org/v4/media"
    val KINDS = listOf("intro", "recap", "credits", "preview")
    val LABELS = mapOf("intro" to "Skip Intro", "recap" to "Skip Recap", "credits" to "Skip Credits", "preview" to "Skip Preview")
    private const val FOUND_TTL = 7 * 86_400_000L
    private const val MISSING_TTL = 6 * 3_600_000L
    private const val TROUBLE_TTL = 120_000L

    /** A stretch of the video in seconds; [end] null: to the video's end. */
    data class Span(val start: Double, val end: Double?)

    /** The query for a film ([season] null) or an episode, or null when it can't be asked for. */
    fun params(tmdb: Int, imdb: String, season: Int?, episode: Int?, film: Boolean, durationS: Double = 0.0): List<Pair<String, String>>? {
        val out = mutableListOf<Pair<String, String>>()
        when {
            tmdb > 0 -> out += "tmdb_id" to tmdb.toString()
            film && imdb.startsWith("tt") -> out += "imdb_id" to imdb
            else -> return null
        }
        if (!film) {
            if (season == null || episode == null) return null
            out += "season" to season.toString()
            out += "episode" to episode.toString()
        }
        if (durationS > 0) out += "duration_ms" to (durationS * 1000).toLong().toString()
        return out
    }

    /** {kind: spans}, sensible ones only, overlapping submissions merged (one button per stretch). */
    fun parse(body: String?, durationS: Double = 0.0): Map<String, List<Span>> {
        val data = parseJson(body).obj ?: return emptyMap()
        val out = LinkedHashMap<String, List<Span>>()
        for (kind in KINDS) {
            val spans = data[kind].objs.mapNotNull { row ->
                val start = (row["start_ms"].double ?: 0.0) / 1000.0
                val end = row["end_ms"].double?.let { it / 1000.0 } ?: durationS.takeIf { it > 0 }
                if (end != null && end - start < 2) null else Span(start, end)
            }.sortedBy { it.start }
            if (spans.isEmpty()) continue
            val merged = ArrayList<Span>()
            for (s in spans) {
                val last = merged.lastOrNull()
                if (last != null && (last.end == null || s.start <= last.end + 1)) {
                    merged[merged.size - 1] = Span(last.start, if (last.end == null || s.end == null) null else maxOf(last.end, s.end))
                } else {
                    merged += s
                }
            }
            out[kind] = merged
        }
        return out
    }

    /** The title's times (kept a week when found, six hours when not); empty when none or unreachable. */
    fun fetch(http: Http, cache: Cache?, query: List<Pair<String, String>>, durationS: Double, now: Long): Map<String, List<Span>> {
        val key = "tidb4:" + encode(query.filter { it.first != "duration_ms" })
        val kept = cache?.read(key)?.takeIf { it.until > now }
        val body = kept?.body ?: run {
            var (b, ttl) = ask(http, query)
            if (durationS > 0 && !found(b)) {
                // v4 matches the release by its length (within 5 minutes): asked once more without it
                val again = ask(http, query.filter { it.first != "duration_ms" })
                b = again.first
                ttl = again.second
            }
            cache?.write(key, Kept(b, now + ttl))
            b
        }
        return parse(body, durationS)
    }

    private fun found(body: String): Boolean = parseJson(body).obj?.let { d -> KINDS.any { d[it].objs.isNotEmpty() } } == true

    private fun ask(http: Http, query: List<Pair<String, String>>): Pair<String, Long> {
        val a = runCatching { http.get("$API?" + encode(query), mapOf("Accept" to "application/json")) }.getOrNull()
            ?: return "{}" to TROUBLE_TTL
        return when {
            a.ok -> a.body to (if (found(a.body)) FOUND_TTL else MISSING_TTL)
            a.status in setOf(400, 404, 422) -> "{}" to MISSING_TTL
            else -> "{}" to TROUBLE_TTL
        }
    }

    private fun encode(q: List<Pair<String, String>>) =
        q.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }

    /** The segment playing at [pos] (seconds): its kind and where it ends, or null. */
    fun active(segments: Map<String, List<Span>>, pos: Double, total: Double = 0.0, kinds: Collection<String> = KINDS): Pair<String, Double>? {
        for (kind in kinds) {
            for (s in segments[kind].orEmpty()) {
                val stop = s.end ?: total
                if (stop > 0 && s.start <= pos && pos < stop - 1) return kind to stop
            }
        }
        return null
    }

    /** Where the credits start (the last credits span), or null. */
    fun creditsStart(segments: Map<String, List<Span>>): Double? = segments["credits"]?.lastOrNull()?.start
}
