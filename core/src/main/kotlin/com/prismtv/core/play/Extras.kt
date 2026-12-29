package com.prismtv.core.play

import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject

/** One of a title's videos: a trailer, a teaser, a featurette, a clip from behind the scenes. */
data class Extra(
    /** IMDb's id ("vi1234567") or YouTube's key. */
    val id: String,
    val youtube: Boolean,
    val kind: Extras.Kind,
    /** Its name without the title in front ("Join Me In Death"). */
    val name: String,
    /** Seconds; 0 when not said (YouTube's). */
    val seconds: Int = 0,
    val picture: String = "",
) {
    /** "Trailer  ·  2:27" under its card. */
    val line: String get() = listOf(kind.label, Extras.clock(seconds)).filter { it.isNotEmpty() }.joinToString("  ·  ")
}

/**
 * The title page's Trailers & Extras row: every trailer, featurette and clip from behind the scenes, not only the first
 * trailer (Trung, 29 Dec 2026). The rules are the Kodi add-on's (extras.py, 0.99.141), so both show the same:
 *
 * - From IMDb (the default; Settings › Playback › Trailers from): the title's own video strip. It also carries IMDb's
 *   editorial pieces, adverts and each featurette again for every market: kept are trailers and featurettes, and clips
 *   and interviews the studio named after the title ("Dune: Join Me In Death"); a market's copy only when the plain one
 *   is missing, and only an English-speaking market's.
 * - From YouTube: TMDb's list of the title's videos there.
 */
object Extras {
    /** In the row's order. */
    enum class Kind(val label: String) {
        TRAILER("Trailer"), TEASER("Teaser"), FEATURETTE("Featurette"), BEHIND("Behind the Scenes"), INTERVIEW("Interview"), CLIP("Clip"),
        BLOOPERS("Bloopers"),
    }

    const val MOST = 20

    const val STRIP_ALL = "query PrismTVExtras(\$id: ID!) { title(id: \$id) { videoStrip(first: 60) { edges { node { id name { value } runtime { value } contentType { id } thumbnail { url } } } } } }"

    private val TMDB = mapOf(
        "Trailer" to Kind.TRAILER, "Teaser" to Kind.TEASER, "Featurette" to Kind.FEATURETTE, "Behind the Scenes" to Kind.BEHIND, "Clip" to Kind.CLIP,
        "Bloopers" to Kind.BLOOPERS,
    )
    private val IMDB = mapOf("trailer" to Kind.TRAILER, "featurette" to Kind.FEATURETTE, "interview" to Kind.INTERVIEW, "clip" to Kind.CLIP)

    private val MARKET = Regex(
        """\((?:[^()]*\b(?:market|subtitled|dubbed|uk|australia|international|french|spanish|german|italian|japanese|korean|chinese|latin america|brazil|mexico|india|canada|spain)\b[^()]*)\)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val ENGLISH_MARKET = Regex("""\b(uk|australia|international|canada)\b""", RegexOption.IGNORE_CASE)
    private val OTHER_TONGUE = Regex("subtitled|dubbed", RegexOption.IGNORE_CASE)
    private val TAIL = Regex("""\s*\((?:official\s+)?(?:featurette|trailer|teaser|clip|behind the scenes)\)\s*$""", RegexOption.IGNORE_CASE)
    private val ADVERT = Regex("""\b(book tickets|tickets on sale|now streaming|new on|same day premieres)\b""", RegexOption.IGNORE_CASE)
    private val IMDB_VIDEO = Regex("^vi\\d{5,12}$")

    fun isImdbVideo(id: String) = IMDB_VIDEO.matches(id)

    /** 2:27, or 1:02:05 from the first hour on; "" without a length. */
    fun clock(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = (seconds % 60).toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
    }

    /**
     * The video's name without the title in front ("Dune: The Royal Houses" is "The Royal Houses"), and without a
     * "(Featurette)" at its end or brackets round all of it; as it was when nothing is left.
     */
    fun plainName(name: String, title: String): String {
        val whole = name.trim()
        var out = whole.replace(TAIL, "")
        val t = title.trim()
        val at = if (t.isEmpty()) -1 else out.lowercase().indexOf(t.lowercase())
        if (at in 0..30) out = out.substring((at + t.length).coerceAtMost(out.length)).trimStart(' ', ':', '-', '–', '—', '|').trim().ifEmpty { out }
        if (out.startsWith("(") && out.endsWith(")") && out.count { it == '(' } == 1) out = out.substring(1, out.length - 1).trim()
        return out.ifEmpty { whole }
    }

    /** An IMDb picture asked for at [width] pixels (its server scales them). */
    fun imdbPicture(url: String, width: Int = 480): String = if ("._V1_" !in url) url else url.substringBefore("._V1_") + "._V1_UX${width}_.jpg"

    /** IMDb's video strip as the row shows it. */
    fun fromImdb(edges: List<JsonObject>, title: String): List<Extra> {
        val plain = ArrayList<Extra>()
        val market = ArrayList<Extra>()
        val seen = HashSet<Triple<Kind, String, Int>>()
        for (edge in edges) {
            val node = edge("node").obj
            val id = node("id").str
            val name = node("name").obj("value").str.trim()
            val kind = IMDB[node("contentType").obj("id").str.substringAfterLast('.').lowercase()] ?: continue
            if (!isImdbVideo(id) || name.isEmpty() || ADVERT.containsMatchIn(name)) continue
            // IMDb's own editorial pieces are clips and interviews too: the studio's start with the title
            if ((kind == Kind.CLIP || kind == Kind.INTERVIEW) && (title.isEmpty() || !name.startsWith("$title:", ignoreCase = true))) continue
            val tag = MARKET.find(name)
            val base = name.replace(MARKET, "").trim()
            val length = node("runtime").obj("value").str.toDoubleOrNull()?.toInt() ?: 0
            val video = Extra(id, youtube = false, kind, plainName(base, title), length, imdbPicture(node("thumbnail").obj("url").str))
            if (tag != null) {
                if (ENGLISH_MARKET.containsMatchIn(tag.value) && !OTHER_TONGUE.containsMatchIn(tag.value)) market += video
            } else if (seen.add(Triple(kind, base.lowercase(), length))) {
                plain += video
            }
        }
        val names = plain.map { it.name.lowercase() }.toHashSet()
        for (v in market) if (names.add(v.name.lowercase())) plain += v
        return ordered(oneCopy(plain, title))
    }

    /**
     * The same video under two names once: a copy named only after the title beside its named twin of the same length,
     * or the same name again within three seconds.
     */
    private fun oneCopy(videos: List<Extra>, title: String): List<Extra> {
        fun bare(v: Extra) = title.isNotEmpty() && v.name.equals(title, ignoreCase = true)
        val out = ArrayList<Extra>()
        for (v in videos) {
            val near = out.filter { it.kind == v.kind && kotlin.math.abs(it.seconds - v.seconds) <= 3 }
            if (near.any { it.name.equals(v.name, ignoreCase = true) }) continue
            if (bare(v) && near.any { it.seconds == v.seconds }) continue
            out += v
        }
        return out.filterNot { v -> bare(v) && out.any { it !== v && it.kind == v.kind && it.seconds == v.seconds } }
    }

    /** TMDb's list of a title's videos on YouTube: the official ones first, then the newest. */
    fun fromTmdb(videos: JsonObject?, title: String): List<Extra> {
        val seen = HashSet<String>()
        val rows = videos("results").objs.mapNotNull { row ->
            val key = row("key").str
            val kind = TMDB[row("type").str]
            if (row("site").str.lowercase() != "youtube" || kind == null || !Trailers.isYoutubeKey(key) || !seen.add(key)) return@mapNotNull null
            Triple(row("official").str == "true", row("published_at").str.take(10), Extra(key, youtube = true, kind, plainName(row("name").str, title), 0, "https://img.youtube.com/vi/$key/hqdefault.jpg"))
        }
        return ordered(rows.sortedWith(compareByDescending<Triple<Boolean, String, Extra>> { it.first }.thenByDescending { it.second }).map { it.third })
    }

    private fun ordered(videos: List<Extra>): List<Extra> = videos.sortedBy { it.kind.ordinal }.take(MOST)
}
