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

    /**
     * Where the end credits start: (the add-on's 0.99.128) the FIRST stretch of credits in the second half of the video
     * (it was the last one: a film with a scene between two stretches of credits now gets its end screen when the
     * story ends, with a button for the scene, [scenes]). Without the video's length, the first stretch there is.
     */
    fun creditsStart(segments: Map<String, List<Span>>, total: Double = 0.0): Double? =
        segments["credits"].orEmpty().firstOrNull { total <= 0 || it.start >= total / 2 }?.start

    /** A scene in the end credits ([mid]) or after them: where it starts, in seconds. */
    data class Scene(val start: Double, val mid: Boolean)

    /** Seconds: a shorter gap between two stretches of credits is a studio's logo or a black frame, not a scene. */
    const val SCENE_MIN = 10.0

    /** Seconds: a scene between two stretches must start at least this long before the video ends. */
    const val SCENE_TAIL = 5.0

    /**
     * (the add-on's 0.99.128, segments.scenes) The scenes during and after the end credits, oldest first. TheIntroDB has
     * no kind for them; its credits come as stretches, and what lies between two stretches of credits (mid-credits), or
     * after the last one before the video ends (post-credits), is a scene, if at least [SCENE_MIN] long. An episode's
     * "next time on" (a preview) is not a scene. Only with the video's length: a time it does not reach belongs to
     * another cut. (TMDb's keywords say only THAT a film has one, never where: no button from them.)
     */
    fun scenes(segments: Map<String, List<Span>>, total: Double): List<Scene> {
        if (total <= 0) return emptyList()
        val spans = segments["credits"].orEmpty().filter { it.start >= total / 2 }
        if (spans.isEmpty()) return emptyList()
        val previews = segments["preview"].orEmpty()
        // most of this stretch is a preview
        fun preview(start: Double, end: Double): Boolean {
            val covered = previews.sumOf { p -> maxOf(0.0, minOf(end, p.end ?: total) - maxOf(start, p.start)) }
            return covered >= (end - start) / 2
        }
        val out = ArrayList<Scene>()
        for ((a, b) in spans.zipWithNext()) {
            val end = a.end ?: continue
            if (b.start - end >= SCENE_MIN && end < total - SCENE_TAIL && !preview(end, b.start)) out += Scene(end, mid = true)
        }
        val last = spans.last().end
        if (last != null && total - last >= SCENE_MIN && !preview(last, total)) out += Scene(last, mid = false)
        return out
    }

    /**
     * The scene buttons' words (the add-on's 0.99.132, his sketch: "Mid credit" and "End credit" side by side under
     * "Continue watching"): Mid-Credits and Post-Credits, numbered when there are two of a kind.
     */
    fun sceneLabels(found: List<Scene>): List<Pair<Double, String>> {
        val seen = HashMap<Boolean, Int>()
        return found.map { sc ->
            val n = (seen[sc.mid] ?: 0) + 1
            seen[sc.mid] = n
            val name = if (sc.mid) "Mid-Credits" else "Post-Credits"
            sc.start to (if (found.count { it.mid == sc.mid } > 1) "$name $n" else name)
        }
    }
}
