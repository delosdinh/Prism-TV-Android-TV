package com.prismtv.core.watch

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * A film's bytes, read anywhere (Watch here, Prism TV on the phone stage 3; Trung, 21 Dec 2026: "All three stages"):
 * the box reads the source's file in pieces while it repackages it for the phone.
 */
interface RangeSource {
    /** The file's length in bytes. */
    val size: Long

    /** [len] bytes from [pos] (fewer only at the end of the file). */
    fun read(pos: Long, len: Int): ByteArray

    /** A hint: the bytes from [from] to [to] are read next, so they can come in one request. */
    fun want(from: Long, to: Long) {}
}

/** Bytes in memory (tests). */
class MemoryRange(private val bytes: ByteArray) : RangeSource {
    override val size: Long get() = bytes.size.toLong()
    override fun read(pos: Long, len: Int): ByteArray {
        if (pos >= bytes.size) return ByteArray(0)
        return bytes.copyOfRange(pos.toInt(), minOf(bytes.size.toLong(), pos + len).toInt())
    }
}

/**
 * A file on the web, read by Range requests. [open] gives the bytes from `from` up to (not including) `to`. A span
 * wanted next ([want]) comes in one request and is kept in blocks of [BLOCK] bytes: a few in memory, the rest in
 * [dir] on the box's disk (the video and the sound of a piece are asked for apart, and must not be fetched twice).
 */
class Blocks(
    override val size: Long,
    private val open: (from: Long, to: Long) -> InputStream,
    private val dir: File? = null,
    /** Without a folder a whole request's blocks must fit in memory, or they'd be pushed out before they're read. */
    private val inMemory: Int = if (dir == null) RUN + 8 else 8,
    /** 160 MB at most on the disk for one film: a piece's run and the next. */
    private val onDisk: Int = 160,
) : RangeSource {
    companion object {
        const val BLOCK = 1 shl 20
        /** One request at most this many blocks (a 4K film's six seconds are 30 to 60). */
        const val RUN = 96
    }

    private val memory = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) = size > inMemory
    }
    private val disk = object : LinkedHashMap<Long, File>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, File>?): Boolean {
            if (size <= onDisk) return false
            eldest?.value?.delete()
            return true
        }
    }
    private val fetching = Any()
    @Volatile private var wantFrom = -1L
    @Volatile private var wantTo = -1L

    /** Fetched from the web so far (the box's log says how much a film took). */
    @Volatile var fetched = 0L
        private set

    private val blocks: Long get() = (size + BLOCK - 1) / BLOCK

    override fun want(from: Long, to: Long) {
        wantFrom = from.coerceAtLeast(0)
        wantTo = to.coerceAtMost(size)
    }

    private fun kept(i: Long): ByteArray? {
        synchronized(memory) { memory[i]?.let { return it } }
        val f = synchronized(disk) { disk[i] } ?: return null
        val b = try { f.readBytes() } catch (e: IOException) { return null }
        synchronized(memory) { memory[i] = b }
        return b
    }

    private fun keep(i: Long, b: ByteArray) {
        synchronized(memory) { memory[i] = b }
        val d = dir ?: return
        try {
            d.mkdirs()
            val f = File(d, i.toString())
            f.writeBytes(b)
            synchronized(disk) { disk[i] = f }
        } catch (e: IOException) {
            // a full disk: the block stays in memory only
        }
    }

    /** True when block [i] is kept (memory or disk). */
    fun has(i: Long): Boolean = synchronized(memory) { i in memory } || synchronized(disk) { i in disk }

    private fun block(i: Long): ByteArray {
        kept(i)?.let { return it }
        synchronized(fetching) {
            kept(i)?.let { return it }
            // one request: this block and those after it that are wanted and not kept
            val wf = wantFrom / BLOCK
            val wt = if (wantTo > 0) (wantTo - 1) / BLOCK else -1
            var last = i
            if (i in wf..wt) while (last + 1 <= wt && last + 1 < blocks && last + 1 - i < RUN && !has(last + 1)) last++
            fetchRun(i, last)
            return kept(i) ?: throw IOException("block $i did not come")
        }
    }

    private fun fetchRun(first: Long, last: Long) {
        val from = first * BLOCK
        val to = minOf(size, (last + 1) * BLOCK)
        open(from, to).use { input ->
            var i = first
            while (i <= last) {
                val len = (minOf(size, (i + 1) * BLOCK) - i * BLOCK).toInt()
                val b = ByteArray(len)
                var got = 0
                while (got < len) {
                    val n = input.read(b, got, len - got)
                    if (n < 0) throw IOException("the file ended early")
                    got += n
                }
                fetched += len
                keep(i, b)
                i++
            }
        }
    }

    override fun read(pos: Long, len: Int): ByteArray {
        if (pos >= size || len <= 0) return ByteArray(0)
        val end = minOf(size, pos + len)
        val out = ByteArray((end - pos).toInt())
        var at = pos
        while (at < end) {
            val i = at / BLOCK
            val b = block(i)
            val off = (at - i * BLOCK).toInt()
            val n = minOf(b.size - off, (end - at).toInt())
            System.arraycopy(b, off, out, (at - pos).toInt(), n)
            at += n
        }
        return out
    }

    /** Takes the kept blocks off the disk (the film was closed). */
    fun forget() {
        synchronized(memory) { memory.clear() }
        synchronized(disk) { disk.values.forEach { it.delete() }; disk.clear() }
        dir?.delete()
    }
}

/**
 * A file on the web: its length and its final address (after the add-on's and the debrid service's redirects), and
 * the bytes of a span. [headers] go with every request (an add-on's own; never logged).
 */
open class WebFile internal constructor(
    val url: String,
    val size: Long,
    val type: String,
    private val headers: Map<String, String>,
    /** False when the host sends only the whole file (a playlist, a small host): it can't be read from the middle. */
    val ranged: Boolean = true,
) {
    companion object {
        private const val TIMEOUT_MS = 20_000

        private fun connect(url: String, headers: Map<String, String>, from: Long, to: Long): HttpURLConnection {
            var at = url
            repeat(6) {
                val c = URL(at).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                c.setRequestProperty("Range", if (to > 0) "bytes=$from-${to - 1}" else "bytes=$from-")
                val code = c.responseCode
                if (code in 300..399) {
                    val next = c.getHeaderField("Location") ?: throw IOException("a redirect with no address")
                    c.disconnect()
                    at = URL(URL(at), next).toString()
                    return@repeat
                }
                if (code != 206 && code != 200) {
                    c.disconnect()
                    throw IOException("the file's host said $code")
                }
                return c
            }
            throw IOException("too many redirects")
        }

        /** Asks for the first byte: the final address, the length (Content-Range) and the type. */
        fun open(url: String, headers: Map<String, String> = emptyMap()): WebFile {
            val c = connect(url, headers, 0, 1)
            try {
                val range = c.getHeaderField("Content-Range").orEmpty()
                val total = range.substringAfter('/', "").trim().toLongOrNull()
                    ?: c.contentLengthLong.takeIf { c.responseCode == 200 && it > 0 }
                    ?: throw IOException("the host gives no length")
                return WebFile(c.url.toString(), total, c.contentType.orEmpty(), headers, ranged = c.responseCode == 206 || range.isNotEmpty())
            } finally {
                c.disconnect()
            }
        }
    }

    /** The bytes from [from] up to [to]. */
    open fun stream(from: Long, to: Long): InputStream {
        val c = connect(url, headers, from, to)
        if (c.responseCode == 200 && from > 0) {
            c.disconnect()
            throw IOException("the host sent the whole file")
        }
        return c.inputStream
    }
}
