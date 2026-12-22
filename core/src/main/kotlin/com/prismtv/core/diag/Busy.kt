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

    private val running = ConcurrentHashMap<String, AtomicInteger>()

    /** Runs [job] under [label]. */
    inline fun <T> run(label: String, job: () -> T): T {
        val started = enter(label)
        try {
            return job()
        } finally {
            leave(label, started)
        }
    }

    /** (for [run]) */
    fun enter(label: String): Long {
        running.computeIfAbsent(label) { AtomicInteger() }.incrementAndGet()
        return System.nanoTime()
    }

    /** (for [run]) */
    fun leave(label: String, started: Long) {
        running[label]?.let { if (it.decrementAndGet() <= 0) running.remove(label, it) }
        val ms = (System.nanoTime() - started) / 1_000_000
        if (ms >= SLOW_MS) log("Busy: $label took ${"%.1f".format(ms / 1000.0)} s")
    }

    /** What runs now, "x2" where more than one of a kind; "nothing" when idle. */
    fun now(): String = running.entries.mapNotNull { (k, n) -> n.get().takeIf { it > 0 }?.let { if (it > 1) "$k x$it" else k } }
        .sorted().joinToString(", ").ifEmpty { "nothing" }

    const val SLOW_MS = 1_500L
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
