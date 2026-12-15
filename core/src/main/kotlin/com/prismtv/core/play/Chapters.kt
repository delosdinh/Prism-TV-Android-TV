package com.prismtv.core.play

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
}
