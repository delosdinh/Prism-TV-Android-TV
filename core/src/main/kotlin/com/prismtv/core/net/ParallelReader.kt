package com.prismtv.core.net

import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * One stretch of a file read through several connections at once (Nuvio's parallel download connections for
 * progressive links; Settings › Playback › Network › Connections per video).
 *
 * The stretch from [start] up to [end] (not included) is cut into chunks of [chunk] bytes. Each chunk is fetched by a
 * request of its own ([open]: the bytes from one place to another, both included), up to [connections] at a time, and
 * handed over in order. One chunk more than the connections is asked for ahead (as Nuvio's parallel reader does), so
 * a connection that has finished its chunk goes straight on to the next instead of waiting for the player to read the
 * one before. The chunk being read is handed over as its bytes arrive, so a video starts as soon as it would on one
 * connection. [first], when given, is a request already open at [start]: it serves the first chunk.
 *
 * The other connections start once the player has read [EARNED] bytes here (half a chunk at most): Media3 opens a
 * Matroska file three or four times as it starts and reads only a little each time (its header, then its index at the
 * end), and chunks asked for at each of those opens were thrown away unread, taking the line from the read that
 * mattered (Nuvio's parallel reader earns its prefetch the same way).
 *
 * A chunk whose request fails or ends early is asked for again from where it stopped, [RETRIES] times; then reading
 * fails with that error (the player opens the stretch again). Memory: at most [connections] + 1 chunks; full-size
 * chunks' memory is kept for the next ones (and the next reader) instead of being made afresh for each, which kept
 * the box's memory cleaner busy near its limit (the AM9 Pro, 23 Dec 2026).
 */
class ParallelReader(
    private val start: Long,
    private val end: Long,
    connections: Int,
    private val chunk: Int = CHUNK,
    first: InputStream? = null,
    private val open: (from: Long, to: Long) -> InputStream,
) : Closeable {
    private val ahead = connections.coerceIn(1, MOST)
    /** Chunks asked for ahead of the one being read, that one included. */
    private val depth = ahead + 1
    private val count = ((end - start + chunk - 1) / chunk).toInt()
    private val lock = Object()
    private val parts = HashMap<Int, Part>()
    private val streams = HashSet<InputStream>()
    private val workers: ExecutorService = Executors.newFixedThreadPool(ahead) { r ->
        Thread(r, "PrismTV parallel read").apply { isDaemon = true }
    }
    @Volatile private var closed = false
    @Volatile private var opening: InputStream? = first
    private var position = start
    private var next = 0
    /** The bytes read here before the other connections start ([EARNED], half a chunk at most). */
    private val earnAt = start + minOf(EARNED, chunk / 2L)
    private var earned = false

    private inner class Part(val index: Int) {
        val from = start + index.toLong() * chunk
        val to = minOf(end, from + chunk)
        val size = (to - from).toInt()
        val bytes = if (chunk == CHUNK) take() else ByteArray(size)
        var filled = 0
        var failed: IOException? = null
    }

    init {
        require(end > start) { "nothing to read" }
        fill(0)
    }

    /** Starts the chunks from [at] up to [depth] of them (those not started yet); one only until [earned]. */
    private fun fill(at: Int) {
        val ahead = if (earned) depth else 1
        while (next < count && next < at + ahead) {
            val p = Part(next++)
            synchronized(lock) { parts[p.index] = p }
            workers.execute { fetch(p) }
        }
    }

    private fun fetch(p: Part) {
        var tries = 0
        while (!closed) {
            val size = p.size
            val stream = try {
                (if (p.index == 0) opening?.also { opening = null } else null) ?: open(p.from + p.filled, p.to - 1)
            } catch (e: Exception) {
                if (fail(p, e, ++tries)) return else continue
            }
            synchronized(lock) {
                if (closed) {
                    quietly(stream)
                    return
                }
                streams += stream
            }
            try {
                while (p.filled < size) {
                    if (closed) return
                    val n = stream.read(p.bytes, p.filled, minOf(PIECE, size - p.filled))
                    if (n < 0) throw EOFException("the server ended a chunk early")
                    synchronized(lock) {
                        p.filled += n
                        lock.notifyAll()
                    }
                }
                return
            } catch (e: Exception) {
                if (fail(p, e, ++tries)) return
            } finally {
                synchronized(lock) { streams -= stream }
                quietly(stream)
            }
        }
    }

    /** A request for [p] failed: true when that was the last try (the reader then fails with it). */
    private fun fail(p: Part, e: Exception, tries: Int): Boolean {
        if (closed) return true
        if (tries <= RETRIES && !Thread.currentThread().isInterrupted) {
            try {
                Thread.sleep(BACK_OFF_MS * tries)
                return false
            } catch (_: InterruptedException) {
            }
        }
        synchronized(lock) {
            p.failed = e as? IOException ?: IOException(e)
            lock.notifyAll()
        }
        return true
    }

    /** Up to [length] bytes into [into] from [offset]; -1 at the end of the stretch. */
    fun read(into: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("closed")
        if (length == 0) return 0
        if (position >= end) return -1
        val index = ((position - start) / chunk).toInt()
        val p = synchronized(lock) { parts[index] } ?: throw IOException("chunk $index was not asked for")
        val at = (position - p.from).toInt()
        val got = synchronized(lock) {
            while (p.filled <= at && p.failed == null && !closed) {
                try {
                    lock.wait(WAIT_MS)
                } catch (_: InterruptedException) {
                    // the player gave up this read (a seek, a stop): said as its readers expect it
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("read given up")
                }
            }
            p.failed?.let { throw IOException(it.message, it) }
            if (closed) throw IOException("closed")
            p.filled
        }
        val n = minOf(length, got - at)
        System.arraycopy(p.bytes, at, into, offset, n)
        position += n
        if (!earned && position >= earnAt) {
            earned = true
            fill(index)
        }
        if (position >= p.to) {
            synchronized(lock) { parts.remove(index) }
            // read to its end, so its request is over: its memory serves a later chunk
            if (p.bytes.size == CHUNK) give(p.bytes)
            fill(index + 1)
        }
        return n
    }

    override fun close() {
        if (closed) return
        closed = true
        val open = synchronized(lock) {
            lock.notifyAll()
            parts.clear()
            streams.toList().also { streams.clear() }
        }
        workers.shutdownNow()
        // a socket blocked in a read wakes only when its stream is closed
        opening?.let(::quietly)
        open.forEach(::quietly)
    }

    private fun quietly(s: InputStream) {
        try {
            s.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        /**
         * A chunk: 8 MB (a 4K remux at 100 Mb/s takes about 0.7 s of it). Each chunk's request first waits for the
         * server's answer (0.2 to 1 s from a debrid server): at 4 MB that wait took up half of each connection's time,
         * and two connections gave less than one long read.
         */
        const val CHUNK = 8 * 1024 * 1024

        /** Full-size chunks' memory kept for the next chunks: enough for four connections' worth. */
        private const val KEPT = 5
        private val kept = ArrayDeque<ByteArray>()

        private fun take(): ByteArray = synchronized(kept) { kept.removeLastOrNull() } ?: ByteArray(CHUNK)

        private fun give(b: ByteArray) {
            synchronized(kept) { if (kept.size < KEPT) kept.addLast(b) }
        }

        /** Connections at most. */
        const val MOST = 4

        /** A failed chunk is asked for again this many times. */
        const val RETRIES = 2

        /** Read from a connection this much at a time. */
        private const val PIECE = 64 * 1024

        /** A failed chunk waits this long times its tries before it is asked for again (ms). */
        private const val BACK_OFF_MS = 300L

        /** A wait for bytes looks again this often (ms), so a closed reader is noticed. */
        private const val WAIT_MS = 250L

        /** The other connections start once this much has been read here (or half a chunk, if less). */
        const val EARNED = 1024L * 1024

        /** Several connections are worth it from this many bytes left to read (three chunks). */
        const val WORTH = 3L * CHUNK
    }
}
