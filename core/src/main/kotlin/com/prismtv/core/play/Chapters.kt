package com.prismtv.core.play

import kotlin.math.round

/**
 * A video's chapters as Kodi's player uses them (the skin's Previous / Next buttons: PlayerControl(Previous) and
 * PlayerControl(Next) while Player.ChapterCount; the bar's marks: a ranges control on Player.Chapters). [starts] are
 * the chapters' starts in ms, in order (Media3 1.11 reads Matroska's and MP4's); empty: the video has none, and the
 * buttons are Start over and Skip ahead again.
 */
object Chapters {
    /** Kodi's grace (VideoPlayer::GetPreviousChapter): this soon after a chapter starts, Previous goes to the one before. */
    const val GRACE_MS = 5_000L

    /** The chapter playing at [ms], counted from 1 as Kodi does (GetChapter); 0 before the first one starts. */
    fun current(starts: List<Long>, ms: Long): Int = starts.indexOfLast { it <= ms } + 1

    /**
     * Where Previous goes: the start of the chapter playing, or of the one before within [GRACE_MS] of its start
     * (the first chapter's start from the first chapter); the beginning before the first chapter.
     */
    fun previous(starts: List<Long>, ms: Long): Long {
        val c = current(starts, ms)
        if (c == 0) return 0
        val to = if (ms < starts[c - 1] + GRACE_MS) c - 1 else c
        return starts[(to - 1).coerceAtLeast(0)]
    }

    /** Where Next goes: the next chapter's start; null in the last chapter (Kodi's Next does nothing there). */
    fun next(starts: List<Long>, ms: Long): Long? = starts.getOrNull(current(starts, ms))

    /**
     * The bar's marks, as fractions of its length: one at each chapter's start but the first at the beginning (Kodi's
     * ranges run from one chapter's start to the next, each drawn with a mark at its end).
     */
    fun marks(starts: List<Long>, durationMs: Long): List<Float> =
        if (durationMs <= 0) emptyList() else starts.filter { it in 1 until durationMs }.map { it.toFloat() / durationMs }

    /**
     * (the add-on's 0.99.120, prismtv/chapters.py; Trung: "Also in film, the show episode panel should be chapters?",
     * then "Don't episodes have chapters too?") The rows of the player's side bar of chapters, one a chapter: its own
     * name, else "Chapter 3"; "Chapter 3 · 24:10" (only the time when the name is "Chapter 3" already); how long it is,
     * or for the one that plays "Playing now · 6 min left" and the bar of how far into it the video is. One chapter
     * alone counts as none ([listed]). [names] beside [starts] ("" where a chapter has none).
     */
    fun rows(starts: List<Long>, names: List<String>, durationMs: Long, nowMs: Long): List<ChapterRow> {
        if (!listed(starts)) return emptyList()
        val playing = (current(starts, nowMs) - 1).coerceAtLeast(0)
        return starts.mapIndexed { n, start ->
            val end = starts.getOrNull(n + 1) ?: if (durationMs > 0) durationMs else start
            val own = plainName(names.getOrNull(n).orEmpty(), start)
            val number = "Chapter ${n + 1}"
            val length = (end - start).coerceAtLeast(0)
            val label2 = listOf(if (own.isNotEmpty()) number else "", clock(start)).filter { it.isNotEmpty() }.joinToString("  ·  ")
            if (n == playing && length > 0) {
                val done = (nowMs - start).coerceIn(0, length)
                val left = round((length - done) / 60_000.0).toInt()
                val info = listOf("Playing now", if (length - done >= 30_000) "${maxOf(left, 1)} min left" else "")
                    .filter { it.isNotEmpty() }.joinToString("  ·  ")
                ChapterRow(start, own.ifEmpty { number }, label2, info, playing = true, progress = (done * 100 / length).toInt())
            } else {
                val minutes = round(length / 60_000.0).toInt()
                val info = if (minutes > 0) "$minutes min" else if (length > 0) "${length / 1000} s" else ""
                ChapterRow(start, own.ifEmpty { number }, label2, info, playing = n == playing, progress = null)
            }
        }
    }

    /** Chapters worth a list: two or more (one alone counts as none, chapters.read). */
    fun listed(starts: List<Long>): Boolean = starts.size > 1

    /** 24:10, or 1:24:10 from the first hour on (as the player writes its times). */
    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = s % 3600 / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    private val UNNAMED = Regex("""^\s*(chapter|chapitre|kapitel|cap[ií]tulo|capitolo)?\s*0*\d+\s*$""", RegexOption.IGNORE_CASE)
    private val STAMP = Regex("""^\d{1,2}:\d{2}(:\d{2})?([.,]\d+)?$""")

    /**
     * A chapter's own name, or "" when it has none worth showing: empty, a number ("Chapter 01", "3") or its own time
     * ("00:24:10.000"), as Kodi's own chapter list decides (GUIDialogVideoBookmarks.cpp).
     */
    fun plainName(name: String, startMs: Long): String {
        val n = name.trim()
        if (n.isEmpty() || UNNAMED.matches(n)) return ""
        if (n.startsWith(clock(startMs)) || STAMP.matches(n)) return ""
        return n
    }
}

/** One row of the side bar of chapters ([Chapters.rows]): where it starts (ms), its words, and its bar (per cent). */
data class ChapterRow(
    val start: Long, val label: String, val label2: String, val info: String, val playing: Boolean, val progress: Int?,
)
