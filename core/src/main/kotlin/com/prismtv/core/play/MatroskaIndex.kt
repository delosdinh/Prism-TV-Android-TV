package com.prismtv.core.play

import com.prismtv.core.net.KeptBytes
import com.prismtv.core.net.RangeRequest
import java.io.InputStream

/**
 * A Matroska film's index (its Cues), read before the player opens the film: Media3 reads the header, goes to the
 * index (at the end of most films) and back before the first frame, and on the AM9 Pro (25 Dec 2026) that trip took
 * 3 to 4 s. Read while the TV takes the film's mode, it is waiting in memory ([KeptBytes]) when the player asks.
 */
object MatroskaIndex {
    /** An index larger than this is left to the player (about 4 hours of a film indexed at every second). */
    const val MOST = 4 * 1024 * 1024

    /** Enough for the index's id and size. */
    private const val START = 12

    /**
     * The index of the film at [url] ([headers]: an add-on's, never logged), [from] being where [MatroskaRate.cuesAt]
     * says it starts and [total] the film's size; null when it isn't there, is too large, or the server fails.
     */
    fun read(url: String, headers: Map<String, String>, from: Long, total: Long, agent: String, connectMs: Int, readMs: Int): KeptBytes.Part? {
        if (from < 0 || total <= from) return null
        val to = minOf(total - 1, from + MOST - 1)
        RangeRequest.open(url, headers, from, to, agent, connectMs, readMs).use { s ->
            val start = ByteArray(minOf(START.toLong(), to - from + 1).toInt())
            if (fill(s, start, 0, start.size) < start.size) return null
            val whole = MatroskaRate.wholeLength(start, start.size, MatroskaRate.CUES)
            if (whole < start.size || whole > MOST || from + whole > total) return null
            val bytes = start.copyOf(whole.toInt())
            if (fill(s, bytes, start.size, bytes.size - start.size) < bytes.size - start.size) return null
            return KeptBytes.Part(from, bytes, bytes.size, total)
        }
    }

    /** Reads [n] bytes into [into] at [at] unless the answer ends first; how many came. */
    private fun fill(s: InputStream, into: ByteArray, at: Int, n: Int): Int {
        var got = 0
        while (got < n) {
            val k = s.read(into, at + got, n - got)
            if (k < 0) break
            got += k
        }
        return got
    }
}
