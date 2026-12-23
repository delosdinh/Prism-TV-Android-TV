package com.prismtv.core.diag

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The heavy jobs running now, by a plain label ("home: refresh", "history: trakt"), for the box's log: when the app's
 * memory jumps, the line says what was busy then (Trung's "a bit laggy", 22 Dec 2026: the Shield froze while the
 * app's memory went from about 100 MB to 494 MB, and nothing in the log said what it was doing). A job slower than
 * [SLOW_MS] says how long it took. Labels never carry a link, a key or a name.
 */
object Busy {
    /** Where the lines go (the app sets the box's log; nowhere in tests). */
    @Volatile var log: (String) -> Unit = {}

    /**
     * Bytes the whole app has made so far (Android: ART's "art.gc.bytes-allocated"), or -1 where unknown. A job that
     * made [BIG_BYTES] or more while it ran says so, slow or not (the start-up jump of 23 Dec 2026, 95 to 371 MB on
     * the AM9 Pro, had three jobs running and no way to tell which made it). Jobs running alongside count too.
     */
    @Volatile var allocated: () -> Long = { -1L }

    private val running = ConcurrentHashMap<String, AtomicInteger>()

    /** Runs [job] under [label]. */
    inline fun <T> run(label: String, job: () -> T): T {
        val started = enter(label)
        val made = allocated()
        try {
            return job()
        } finally {
            leave(label, started, made)
        }
    }

    /** (for [run]) */
    fun enter(label: String): Long {
        running.computeIfAbsent(label) { AtomicInteger() }.incrementAndGet()
        return System.nanoTime()
    }

    /** (for [run]) [made]: [allocated] when it started. */
    fun leave(label: String, started: Long, made: Long = -1L) {
        running[label]?.let { if (it.decrementAndGet() <= 0) running.remove(label, it) }
        val ms = (System.nanoTime() - started) / 1_000_000
        line(label, ms, if (made < 0) -1L else allocated().let { if (it < 0) -1L else it - made })?.let(log)
    }

    /** The line for a job that took [ms] and made [bytes] (-1: unknown), or null when it was neither slow nor big. */
    fun line(label: String, ms: Long, bytes: Long): String? {
        val big = bytes >= BIG_BYTES
        if (ms < SLOW_MS && !big) return null
        val made = if (big) ", ${bytes / (1024 * 1024)} MB made meanwhile" else ""
        return "Busy: $label took ${"%.1f".format(ms / 1000.0)} s$made"
    }

    /** What runs now, "x2" where more than one of a kind; "nothing" when idle. */
    fun now(): String = running.entries.mapNotNull { (k, n) -> n.get().takeIf { it > 0 }?.let { if (it > 1) "$k x$it" else k } }
        .sorted().joinToString(", ").ifEmpty { "nothing" }

    const val SLOW_MS = 1_500L
    const val BIG_BYTES = 48L * 1024 * 1024
}

/**
 * Watches the app's Java heap, sampled every couple of seconds: a jump of [JUMP_MB] or more since the sample before, or
 * a heap past [HIGH_MB], writes one line (at most one each [QUIET_MS]) with what was [Busy] then and on which page.
 */
class MemoryWatch(private val clock: () -> Long = System::currentTimeMillis) {
    private var lastMb = -1L
    private var saidAt = Long.MIN_VALUE / 2

    /** The line to log for this sample, or null. */
    fun sample(usedBytes: Long, page: String, busy: String = Busy.now()): String? {
        val mb = usedBytes / (1024 * 1024)
        val before = lastMb
        lastMb = mb
        if (before < 0) return null
        val now = clock()
        if (now - saidAt < QUIET_MS) return null
        if (mb - before < JUMP_MB && mb < HIGH_MB) return null
        saidAt = now
        return "Memory: Java heap $mb MB (was $before MB) on $page; busy: $busy"
    }

    companion object {
        const val JUMP_MB = 64L
        const val HIGH_MB = 256L
        const val QUIET_MS = 5_000L
    }
}
