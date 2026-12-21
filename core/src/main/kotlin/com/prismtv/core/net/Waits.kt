package com.prismtv.core.net

import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Each job's answer, all of them waited for together for at most [waitMs] in all. Waiting for each in turn with its
 * own full wait let one slow add-on hand the next a fresh wait, so a list could take far longer than its limit.
 * Null where a job failed or hadn't answered in time; a job already done when the time is up still counts.
 */
fun <T> answersWithin(jobs: List<Future<T>>, waitMs: Long, nanoTime: () -> Long = System::nanoTime): List<T?> {
    val end = nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs)
    return jobs.map { job ->
        val left = end - nanoTime()
        runCatching {
            when {
                left > 0 -> job.get(left, TimeUnit.NANOSECONDS)
                job.isDone -> job.get()
                else -> null
            }
        }.getOrNull()
    }
}
