package com.prismtv.core.net

import java.io.Closeable

/**
 * Bytes written on another thread, so the thread that hands them over doesn't wait for a slow disk: the disk cache's
 * writes, which Media3 makes on the very thread that reads the film from the network. On the AM9 Pro (25 Dec 2026, a
 * 4K HDR10 remux) the film loaded at 125 Mbit/s with the disk cache on and about 260 with it off; Nuvio measured the
 * same cost (writes on the read path) and writes its cache from a worker too.
 *
 * Bytes go into a ring ([ring]'s size), copied once, and [write] takes them out in order on its own thread. A
 * caller waits only while the ring is full (the disk is that far behind), never on each write. [finish] waits until
 * everything handed over is written. After [write] has failed once, later bytes are dropped and [failed] says so:
 * nothing is thrown at the caller (the cache simply holds less).
 */
class WriteBehind(
    /** The ring's memory (its size is the capacity): given, so a caller can keep it for the next one. */
    private val ring: ByteArray = ByteArray(CAPACITY),
    private val write: (ByteArray, Int, Int) -> Unit,
) : Closeable {
    private val capacity = ring.size
    private val lock = Object()
    private var head = 0L
    private var tail = 0L
    private var writing = 0
    private var stopped = false
    @Volatile var failed: Throwable? = null
        private set

    private val worker = Thread({ run() }, "PrismTV cache writes").apply {
        isDaemon = true
        start()
    }

    /** Copies [length] bytes of [bytes] from [offset] to be written; waits only while the ring is full. */
    fun put(bytes: ByteArray, offset: Int, length: Int) {
        var off = offset
        var left = length
        while (left > 0) {
            val n: Int
            val at: Int
            synchronized(lock) {
                while (tail - head >= capacity && !stopped && failed == null) lock.wait(WAIT_MS)
                if (stopped || failed != null) return
                val room = (capacity - (tail - head)).toInt()
                at = (tail % capacity).toInt()
                n = minOf(left, room, capacity - at)
            }
            System.arraycopy(bytes, off, ring, at, n)
            synchronized(lock) {
                tail += n
                lock.notifyAll()
            }
            off += n
            left -= n
        }
    }

    /** Waits until every byte handed over is written (or the writing has failed). */
    fun finish() {
        synchronized(lock) {
            while ((head < tail || writing > 0) && failed == null && !stopped) lock.wait(WAIT_MS)
        }
    }

    private fun run() {
        while (true) {
            val at: Int
            val n: Int
            synchronized(lock) {
                while (head >= tail && !stopped) lock.wait(WAIT_MS)
                if (stopped) return
                at = (head % capacity).toInt()
                n = minOf((tail - head).toInt(), capacity - at)
                writing = n
            }
            try {
                if (failed == null) write(ring, at, n)
            } catch (t: Throwable) {
                failed = t
            }
            synchronized(lock) {
                head += n
                writing = 0
                lock.notifyAll()
            }
        }
    }

    /** Stops the writing thread (what is not written yet is dropped: call [finish] first to keep it). */
    override fun close() {
        synchronized(lock) {
            stopped = true
            lock.notifyAll()
        }
        worker.join(JOIN_MS)
    }

    companion object {
        /** The disk may fall this far behind before the reader waits for it: about 0.6 s of a 100 Mbit/s film. */
        const val CAPACITY = 8 * 1024 * 1024

        private const val WAIT_MS = 250L
        private const val JOIN_MS = 2_000L
    }
}
