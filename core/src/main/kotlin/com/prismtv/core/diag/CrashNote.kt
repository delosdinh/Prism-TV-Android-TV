package com.prismtv.core.diag

/**
 * A crash written down without its messages (a message can hold a link with a key in it): the kinds of trouble, one
 * cause under the other, and where each happened. Kept by the app when it stops, shown once at the next start and put
 * at the top of the shared log.
 */
object CrashNote {
    private const val CAUSE = "Caused by: "

    fun of(e: Throwable, frames: Int = 30): String = buildString {
        var t: Throwable? = e
        val seen = HashSet<Throwable>()
        while (t != null && seen.add(t)) {
            if (isNotEmpty()) append(CAUSE)
            append(t.javaClass.name).append('\n')
            t.stackTrace.take(frames).forEach { append("    at ").append(it.toString()).append('\n') }
            t = t.cause
        }
    }

    /**
     * One line for a notice: the deepest cause's short name, and the first place in Prism TV's own code under it
     * (else the first place at all), as "IllegalStateException (MusicPlayer.kt:120)".
     */
    fun headline(note: String): String {
        val lines = note.lines()
        val heads = lines.indices.filter { lines[it].isNotBlank() && !lines[it].startsWith(" ") }
        val last = heads.lastOrNull() ?: return ""
        val kind = lines[last].removePrefix(CAUSE).trim().substringAfterLast('.')
        val frames = lines.drop(last + 1).takeWhile { it.startsWith(" ") }.map { it.trim().removePrefix("at ") }
        val all = heads.flatMap { h -> lines.drop(h + 1).takeWhile { it.startsWith(" ") }.map { it.trim().removePrefix("at ") } }
        val place = (frames.firstOrNull { it.startsWith("com.prismtv.") } ?: all.firstOrNull { it.startsWith("com.prismtv.") } ?: frames.firstOrNull())
            ?.let { Regex("\\(([^()]+)\\)\\s*$").find(it)?.groupValues?.get(1) }
        // said in brackets ("stopped last time (…)."): no brackets of its own (box test of preview 509: "(…509))")
        return if (place != null) "$kind, $place" else kind
    }
}
