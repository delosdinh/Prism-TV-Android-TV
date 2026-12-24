package com.prismtv.core.net

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Parts of a film read before the player opens it (its header, its index), kept in memory by the film's link, so the
 * player's own opens there are answered at once and not by the server. On the AM9 Pro (25 Dec 2026) the server took
 * 0.6 to 1.3 s to answer each request, and Media3 opened a Matroska film three times before its first frame: the
 * start, the index at the end, the start again. A part still being read is waited for, not asked for again. Only the
 * last few films are kept ([films]).
 */
class KeptBytes(private val films: Int = FILMS) {
    /** [length] bytes of a film from [from] on, the film being [total] bytes long. */
    class Part(val from: Long, val bytes: ByteArray, val length: Int, val total: Long) {
        /** Just past the last byte held. */
        val end: Long get() = from + length

        fun holds(position: Long): Boolean = position >= from && position < end
    }

    private class Film {
        val parts = mutableListOf<Part>()
        val coming = mutableMapOf<Long, CountDownLatch>()
    }

    private val lock = Any()
    private val byLink = object : LinkedHashMap<String, Film>(films, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Film>?): Boolean = size > films
    }

    private fun film(link: String): Film = byLink.getOrPut(link) { Film() }

    /** Keeps [part] of the film at [link] (a part kept before from the same place is let go). */
    fun keep(link: String, part: Part) {
        if (part.length <= 0 || part.total <= 0) return
        synchronized(lock) {
            val f = film(link)
            f.parts.removeAll { it.from == part.from }
            f.parts += part
        }
    }

    /**
     * A part from [from] is about to be read: an open there waits for it ([find]). False when a part from there is
     * kept or already coming (nothing more to read).
     */
    fun coming(link: String, from: Long): Boolean = synchronized(lock) {
        val f = film(link)
        if (f.parts.any { it.holds(from) } || from in f.coming) return false
        f.coming[from] = CountDownLatch(1)
        true
    }

    /** The part coming from [from] has been read and kept, or could not be: whoever waits for it goes on. */
    fun came(link: String, from: Long) {
        val latch = synchronized(lock) { byLink[link]?.coming?.remove(from) }
        latch?.countDown()
    }

    /**
     * The kept part holding [position] of the film at [link]; when a part from that very place is still coming, waits
     * for it up to [waitMs]. Null when nothing is kept there.
     */
    @Throws(InterruptedException::class)
    fun find(link: String, position: Long, waitMs: Long = 0): Part? {
        val latch = synchronized(lock) {
            val f = byLink[link] ?: return null
            f.parts.firstOrNull { it.holds(position) }?.let { return it }
            f.coming[position]
        } ?: return null
        if (!latch.await(waitMs, TimeUnit.MILLISECONDS)) return null
        return synchronized(lock) { byLink[link]?.parts?.firstOrNull { it.holds(position) } }
    }

    /** Something of the film at [link] is kept or coming. */
    fun knows(link: String): Boolean = synchronized(lock) { byLink.containsKey(link) }

    companion object {
        /** Films whose parts are kept at most (the one least recently asked for goes first). */
        const val FILMS = 2
    }
}
