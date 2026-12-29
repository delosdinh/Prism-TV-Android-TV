package com.prismtv.core.play

/**
 * Where an episode's end credits start when TheIntroDB has no time for it (the Kodi add-on's 0.99.143). Trung found
 * the next-episode card minutes into WandaVision's credits (29 Dec 2026): TheIntroDB has no credits for 1x03 and 1x09,
 * and the fallback, 99 % of the episode, lies well inside them. The first of these that exists:
 * 1. a chapter in the second half of the file named for the credits ("Credits", "End Credits", "Générique", "Abspann",
 *    "エンディング" and the like: [creditsName]);
 * 2. the show's own credits length, learnt on this box from its recent episodes that had a time: the median of the
 *    last [KEEP], counting only lengths from [SHORTEST] seconds to a quarter of the episode;
 * 3. nothing: the card comes at 99 %, as before. A first episode of a show with no times still comes late.
 *
 * A show's lengths are kept as one line, newest last: "1x3=95.5,1x4=88" (season x episode = seconds).
 */
object CreditsGuess {
    /** The store's key: a JSON object of show (its TMDb id) -> lengths. */
    const val STORE = "credits_lengths"

    /** How many of a show's latest lengths are kept, and their median taken. */
    const val KEEP = 6

    /** Seconds: a shorter "credits" is a caption card or a logo, not the credits. */
    const val SHORTEST = 20.0

    /** How many shows are kept (the ones played longest ago go first). */
    const val SHOWS = 60

    private val CREDITS = Regex(
        """\bcredits?\b|\bend\s*titles?\b|g[ée]n[ée]rique|\babspann\b|\bnachspann\b|\bcr[ée]ditos?\b|titoli\s+di\s+coda|""" +
            """\bcrediti\b|\baftiteling\b|\beindtiteling\b|napisy\s+ko[ńn]cowe|титры|エンディング|片尾|엔딩|크레딧""",
        RegexOption.IGNORE_CASE,
    )

    /** Names that are the credits only when they are the whole name (an anime's "ED", a series' "Ending"). */
    private val WHOLE = Regex("""^\s*(ed|ending|outro)\s*\d*\s*$""", RegexOption.IGNORE_CASE)

    /** The opening titles, which share some of those words. */
    private val OPENING = Regex("""opening|ouverture|d[ée]but|vorspann|\bintro|apertura|オープニング|片头|오프닝""", RegexOption.IGNORE_CASE)

    /** A chapter's name says it is the end credits. */
    fun creditsName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || OPENING.containsMatchIn(n)) return false
        return CREDITS.containsMatchIn(n) || WHOLE.matches(n)
    }

    /** Seconds: the first chapter in the second half of the file named for the credits, or null. */
    fun fromChapters(starts: List<Long>, names: List<String>, totalS: Double): Double? {
        if (totalS <= 0) return null
        for ((n, ms) in starts.withIndex()) {
            val at = ms / 1000.0
            if (at < totalS / 2 || at >= totalS - UpNext.CREDITS_TAIL) continue
            if (creditsName(names.getOrNull(n).orEmpty())) return at
        }
        return null
    }

    /** A show's kept lengths, oldest first: (episode, seconds). */
    fun lengths(entry: String?): List<Pair<String, Double>> = entry.orEmpty().split(',').mapNotNull { part ->
        val ep = part.substringBefore('=', "").trim()
        val s = part.substringAfter('=', "").trim().toDoubleOrNull()
        if (ep.isEmpty() || s == null) null else ep to s
    }

    /** Seconds: the median of a show's last [KEEP] lengths, or null when none was learnt. */
    fun learnt(entry: String?): Double? {
        val last = lengths(entry).takeLast(KEEP).map { it.second }.sorted()
        if (last.isEmpty()) return null
        val mid = last.size / 2
        return if (last.size % 2 == 1) last[mid] else (last[mid - 1] + last[mid]) / 2
    }

    /**
     * The show's line once [episode]'s credits are learnt: TheIntroDB said they start at [creditsAt] in a file of
     * [totalS] seconds. Null when there is nothing to learn: credits at the very end or past it (a source cut without
     * them), a length out of bounds, or the same length already kept for that episode.
     */
    fun learn(entry: String?, episode: String, creditsAt: Double, totalS: Double): String? {
        if (totalS <= 0 || creditsAt < totalS / 2 || creditsAt >= totalS - UpNext.CREDITS_TAIL) return null
        val length = Math.round((totalS - creditsAt) * 10) / 10.0
        if (length < SHORTEST || length > totalS / 4) return null
        val kept = lengths(entry)
        if (kept.any { it.first == episode && it.second == length }) return null
        val all = kept.filter { it.first != episode } + (episode to length)
        return all.takeLast(KEEP).joinToString(",") { (ep, s) -> "$ep=${fmt(s)}" }
    }

    /** Seconds: where the credits likely start (a credits chapter, else the show's own length), or null. */
    fun guess(starts: List<Long>, names: List<String>, totalS: Double, entry: String?): Double? {
        fromChapters(starts, names, totalS)?.let { return it }
        val length = learnt(entry) ?: return null
        val at = totalS - length
        return if (totalS > 0 && at >= totalS / 2 && at < totalS - UpNext.CREDITS_TAIL) at else null
    }

    /** The key of an episode in a show's line. */
    fun episodeKey(season: Int, episode: Int): String = "${season}x$episode"

    private fun fmt(s: Double): String = if (s == Math.floor(s)) s.toLong().toString() else s.toString()
}
