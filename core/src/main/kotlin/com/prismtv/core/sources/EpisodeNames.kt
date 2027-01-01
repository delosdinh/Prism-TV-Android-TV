package com.prismtv.core.sources

import com.prismtv.core.browse.Title
import java.net.URLDecoder

/** What a source's file says it is, against the episode asked for. */
enum class EpisodeFit { SAME, OTHER, UNKNOWN }

/**
 * Which episode a file is, by its name. Trung, 29 Dec 2026: for Crazy Ex-Girlfriend "several sources is playing a
 * different episodes (usually the same episode)". A season pack is one torrent with many files, and where an add-on or
 * the debrid service can't tell which of them is the episode asked for it often hands over the largest, so every such
 * source plays the same wrong one. The file's own name says so: before it plays (the add-on's row), or once the server
 * has answered (the address the link led to, or the name the server gives the file).
 */
object EpisodeNames {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    // S02E05, T02E05 (Spanish and Portuguese), S02.E05, s2 e5, S02E05E06, S02E05-E06, S02E05-06 (not S02E05-720p)
    private val SE = rx("""(?<![a-z0-9])[st](\d{1,4})[ ._-]{0,3}e(?:p[ .]?)?(\d{1,4})((?:(?:[ ._]?-[ ._]?e?|[ ._]?[&+][ ._]?e?|[ ._]?e)\d{1,4}(?![\dpi]))*)(?![0-9])""")
    private val MORE = rx("""(-)?[ ._]?(?:[&+e][ ._]?e?)?(\d{1,4})""")

    // 2x05, 02x05-06 (not 1920x1080, nor DD5.1x264)
    private val X = rx("""(?<![\da-z])(\d{1,2})x(?!26[456](?!\d))(\d{2,3})(?:-(?:\d{1,2}x)?(\d{2,3}))?(?![\da-z])""")

    // Season 2 Episode 5, Season 2, Ep. 5
    private val WORDS = rx("""\bseason[ ._]?(\d{1,2})\b[ ._,:·|-]{0,4}\b(?:episode|ep)\b[ ._]{0,2}(\d{1,3})\b""")

    // S2 - 05 (fansubs); "S01 - 04" alone is a run of seasons only when nothing says an episode, so spaces are asked for
    private val DASH = rx("""(?<![a-z0-9])s(\d{1,2}) - (\d{2,3})(?![\dpi])(?= ?(?:v\d|\[|\(|\.|$))""")

    /** Every (season, episode) [name] says, in order; empty when it names none (a season's folder, a film). */
    fun named(name: String): Set<Pair<Int, Int>> {
        val text = name.replace('_', ' ')
        val out = LinkedHashSet<Pair<Int, Int>>()
        for (m in SE.findAll(text)) {
            val s = m.groupValues[1].toInt()
            var last = m.groupValues[2].toInt()
            out += s to last
            for (more in MORE.findAll(m.groupValues[3])) {
                val n = more.groupValues[2].toInt()
                // a dash is a run of episodes (S01E01-03), anything else one more of them
                if (more.groupValues[1].isNotEmpty() && n > last && n - last <= MOST) for (e in last + 1..n) out += s to e
                else if (n > last) out += s to n
                last = maxOf(last, n)
            }
        }
        for (m in X.findAll(text)) {
            val s = m.groupValues[1].toInt()
            val a = m.groupValues[2].toInt()
            out += s to a
            val b = m.groupValues[3].toIntOrNull() ?: continue
            if (b > a && b - a <= MOST) for (e in a + 1..b) out += s to e
        }
        for (m in WORDS.findAll(text)) out += m.groupValues[1].toInt() to m.groupValues[2].toInt()
        if (out.isEmpty()) for (m in DASH.findAll(text)) out += m.groupValues[1].toInt() to m.groupValues[2].toInt()
        return out
    }

    /** "S01E05", as the lists and messages write an episode's file. */
    fun label(season: Int, episode: Int): String = String.format(java.util.Locale.ROOT, "S%02dE%02d", season, episode)

    /** [name] names episodes only as runs of them ("S01E01-E18"): a season's pack, not one episode's release. */
    fun onlyRuns(name: String): Boolean {
        val marks = SE.findAll(name.replace('_', ' ')).toList()
        return marks.isNotEmpty() && marks.all { m -> MORE.findAll(m.groupValues[3]).any { it.groupValues[1].isNotEmpty() } }
    }

    /** The first episode [s]'s row names (its file, its link's end, its description), "S01E01"; "" when none. */
    fun other(s: Source, season: Int, episode: Int): String =
        listOf(s.stream.filename, linkName(s.stream.url), s.stream.description + "\n" + s.stream.name).firstNotNullOfOrNull { n ->
            named(n).takeIf { it.isNotEmpty() && (season to episode) !in it }?.first()?.let { label(it.first, it.second) }
        }.orEmpty()

    /** [name] against the episode asked for: it names it, names only others, or names none. */
    fun fit(name: String, season: Int, episode: Int): EpisodeFit {
        val n = named(name)
        return if (n.isEmpty()) EpisodeFit.UNKNOWN else if ((season to episode) in n) EpisodeFit.SAME else EpisodeFit.OTHER
    }

    /**
     * What a source's row says: its file's name first (the add-on's own word for the file it will play), else the end
     * of its link, else its description (which can name the pack and the file: the episode asked for in it is enough).
     */
    fun fit(s: Source, season: Int, episode: Int): EpisodeFit {
        for (name in listOf(s.stream.filename, linkName(s.stream.url))) {
            if (name.isEmpty()) continue
            fit(name, season, episode).takeIf { it != EpisodeFit.UNKNOWN }?.let { return it }
        }
        return fit(s.stream.description + "\n" + s.stream.name, season, episode)
    }

    /** The end of a link's path when it is a file's name (percent signs read), else "". */
    fun linkName(url: String): String {
        val end = url.substringBefore('?').substringBefore('#').substringAfter("://", "").substringAfterLast('/', "")
        if (end.isEmpty()) return ""
        return runCatching { URLDecoder.decode(end.replace("+", "%2B"), "UTF-8") }.getOrDefault(end)
    }

    /** The file's name in an answer's Content-Disposition (filename*= first, read as written), or "". */
    fun dispositionName(value: String): String {
        Regex("""filename\*\s*=\s*[\w-]*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(value)?.let { m ->
            val raw = m.groupValues[1].trim().trim('"')
            return runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw)
        }
        return Regex("""filename\s*=\s*(?:"([^"]*)"|([^;]+))""", RegexOption.IGNORE_CASE).find(value)
            ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.trim().orEmpty()
    }

    // download_failed.mp4 (TorBox's, for a source marked cached), downloading.mp4, no_matching_file.mp4, not-ready.mp4…
    private val STAND_IN = rx(
        """(downloading|download[_ -]?failed|failed[_ -][a-z_ -]+|no[_ -]matching[_ -]file|[a-z_ -]*not[_ -]?(ready|cached|available|found)|""" +
            """unavailable[a-z_ -]*|limits?[_ -]exceeded|[a-z_ -]*error)\.(mp4|mkv|webm|m4v)""",
    )

    /**
     * [name] is the clip a debrid service or an add-on sends in place of a file it can't give now (sources.stand_in_clip,
     * the add-on's 0.99.141; seen on his box, 29 Dec 2026): a word or two and no episode, never judged by its length.
     */
    fun standIn(name: String): Boolean = name.isNotBlank() && named(name).isEmpty() && STAND_IN.matches(name.trim())

    /**
     * Whether a title's episodes are looked at at all. Not Japanese animation: its files are numbered by broadcast
     * seasons, or straight through, where TMDb has one long season, so a right file often names another number.
     */
    fun judged(t: Title): Boolean = !(t.language == "ja" && (ANIMATION in t.genreIds || t.genres.any { it.contains("Animation", ignoreCase = true) }))

    /** TMDb's genre id for Animation, films and shows alike (its name follows the menus' language). */
    private const val ANIMATION = 16

    /** A run of episodes in one file at most (S01E01-E10 is a whole season joined, no more than this). */
    private const val MOST = 40
}
