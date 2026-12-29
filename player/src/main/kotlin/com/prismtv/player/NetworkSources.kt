package com.prismtv.player

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.prismtv.core.net.KeptBytes
import com.prismtv.core.net.ParallelReader
import com.prismtv.core.net.RangeRequest
import com.prismtv.core.play.DiskCache
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * A film's or an episode's bytes through several connections at once (Settings › Playback › Network › Connections per
 * video; Nuvio's parallel connections for progressive links), else through one.
 *
 * The first request goes out as it would on one connection. When the server says it takes byte ranges (Accept-Ranges,
 * or an answer with a Content-Range) and more than [ParallelReader.WORTH] is left, [ParallelReader] reads the rest in
 * chunks over [connections] connections, the first request serving the first chunk. A server that refuses the extra
 * connections (its error ends the read) is read on one connection from then on, for this run of Prism TV.
 *
 * Without ranges a request for a later place would be answered from the start of the file: such a server is always
 * read on one connection, and a further chunk answered with anything but its own range is refused before a byte of
 * it is read ([RangeRequest]).
 *
 * Every open after the first goes straight to where the link led ([pins]), not through the add-on's and the debrid
 * service's redirects again.
 */
@OptIn(markerClass = [UnstableApi::class])
internal class ParallelDataSource(
    private val web: HttpDataSource.Factory,
    private val agent: String,
    private val connections: () -> Int,
) : BaseDataSource(true) {
    private var first: HttpDataSource? = null
    private var reader: ParallelReader? = null
    private var host = ""
    private var uri: Uri? = null
    private var headers: Map<String, List<String>> = emptyMap()
    private var opened = false

    class Factory(private val web: HttpDataSource.Factory, private val agent: String, private val connections: () -> Int) : DataSource.Factory {
        override fun createDataSource(): DataSource = ParallelDataSource(web, agent, connections)
    }

    /** A film's own read (not a small piece such as a subtitle), timed for the playback record: when it opened, bytes read. */
    private var timed = false
    private var openedAt = 0L
    private var readBytes = 0L
    private var firstByteMs = -1L

    /** A small read (Matroska's index, a subtitle), timed for the playback record too: what it read. */
    private var shortRead = false
    private var shortBytes = 0L

    /** The open's own request, and how many of its bytes have been handed over (from memory or from the server). */
    private var spec: DataSpec? = null
    private var served = 0L

    /** A part of the film read before the player opened it ([kept]), handed over from [partAt] before the server is asked. */
    private var part: KeptBytes.Part? = null
    private var partAt = 0

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        spec = dataSpec
        served = 0
        val asked = dataSpec.uri.toString()
        // the film's header and index read before the player (probe): from memory, not another wait for the server
        val held = try {
            kept.find(asked, dataSpec.position, INDEX_WAIT_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.io.InterruptedIOException("the read was given up")
        }
        val bounded = dataSpec.length != C.LENGTH_UNSET.toLong()
        if (held != null && (!bounded || dataSpec.position + dataSpec.length <= held.total)) {
            part = held
            partAt = (dataSpec.position - held.from).toInt()
            uri = pins[asked]?.let(Uri::parse) ?: dataSpec.uri
            headers = emptyMap()
            host = dataSpec.uri.host.orEmpty()
            timed = false
            PlaybackTrail.note("video read at ${dataSpec.position / MB} MB: from the ${held.length / 1024} KB read before the player")
            opened = true
            transferStarted(dataSpec)
            return if (bounded) dataSpec.length else held.total - dataSpec.position
        }
        val length = openServer(dataSpec)
        opened = true
        transferStarted(dataSpec)
        return length
    }

    /** Asks the server for [dataSpec] (straight to where the link led once known), over [connections] where it pays. */
    private fun openServer(dataSpec: DataSpec): Long {
        val started = android.os.SystemClock.elapsedRealtime()
        readBytes = 0
        firstByteMs = -1
        val asked = dataSpec.uri.toString()
        val pin = pins[asked]
        var up = web.createDataSource()
        first = up
        val length = if (pin == null) {
            up.open(dataSpec)
        } else {
            try {
                up.open(dataSpec.withUri(Uri.parse(pin)))
            } catch (e: IOException) {
                // the player gave the read up (a seek, a stop): nothing to try again
                if (e is java.io.InterruptedIOException || Thread.currentThread().isInterrupted) throw e
                // the address it led to has run out (a signed link expires): through the add-on's link again
                pins.remove(asked)
                runCatching { up.close() }
                up = web.createDataSource()
                first = up
                up.open(dataSpec)
            }
        }
        val answered = android.os.SystemClock.elapsedRealtime() - started
        uri = up.uri ?: dataSpec.uri
        // where the link led (the add-on's and the debrid service's redirects): the next opens of this video (Media3
        // opens a Matroska file 3 or 4 times as it starts, for its index at the end) go straight there, as Nuvio's do
        val landed = uri?.toString()
        if (pin == null && landed != null && landed != asked && landed.startsWith("http")) pinFor(asked, landed)
        headers = up.responseHeaders
        nameFor(asked, landed ?: asked, headers.entries.firstOrNull { it.key.equals("Content-Disposition", ignoreCase = true) }?.value?.firstOrNull().orEmpty())
        host = dataSpec.uri.host.orEmpty()
        val n = connections()
        // a film's own read (not a small piece such as a subtitle or Matroska's index)
        val film = length == C.LENGTH_UNSET.toLong() || length >= ParallelReader.WORTH
        // a server slow to answer each request (0.6 to 1.3 s on the AM9 Pro, 25 Dec 2026): every further connection's
        // chunk waits as long again, and two connections loaded slower than one (18 s to play against 12.7 s)
        val direct = pin != null || landed == asked
        if (film && n > 1 && direct && answered > SLOW_ANSWER_MS && host.isNotEmpty() && host !in single) {
            single += host
            slow += host
            PlaybackTrail.note("the server took $answered ms to answer: one connection for it from now on (each further one would wait as long)")
        }
        if (n > 1 && length != C.LENGTH_UNSET.toLong() && length >= ParallelReader.WORTH && host !in single && takesRanges(up)) {
            val at = dataSpec.position
            val where = uri ?: dataSpec.uri
            val sent = dataSpec.httpRequestHeaders
            // each further chunk asks for its own range of where the first request ended up (after any redirect)
            reader = ParallelReader(at, at + length, n, first = Stream(up)) { from, to ->
                RangeRequest.open(where.toString(), sent, from, to, agent)
            }
            first = null
        }
        timed = film
        // a film's first bytes: its frame rate from its own header, as they go by (Matroska's: MatroskaRate)
        head = if (film && dataSpec.position == 0L && headRates[asked] == null) ByteArray(HEAD) else null
        headLength = 0
        headKey = asked
        openedAt = android.os.SystemClock.elapsedRealtime()
        // only a film whose header was read before it played (not live TV's or a trailer's many small pieces)
        shortRead = !film && kept.knows(asked)
        if (film) {
            lastWay = if (reader != null) n else 1
            lastSlow = host in slow
            // where in the file and how long the server took to answer (no address: it can hold a key)
            PlaybackTrail.note(
                "video read opened at ${dataSpec.position / MB} MB: answered in $answered ms" +
                    (if (pin != null) ", straight to where the link led" else "") + ", ${if (reader != null) "$n connections" else "one connection"}",
            )
        } else if (shortRead) {
            // Matroska's index, a subtitle: when and how long, to see where a start's time goes
            PlaybackTrail.note("short read opened at ${dataSpec.position / MB} MB: answered in $answered ms")
        }
        return length
    }

    /** The answer says byte ranges are taken: Accept-Ranges: bytes, or a part of the file was sent (206). */
    private fun takesRanges(up: HttpDataSource): Boolean {
        if (up.responseCode == 206) return true
        return headers.entries.any { (k, v) -> k.equals("Accept-Ranges", ignoreCase = true) && v.any { it.contains("bytes", ignoreCase = true) } }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        part?.let { p ->
            val s = spec ?: throw IOException("not open")
            val bounded = s.length != C.LENGTH_UNSET.toLong()
            val left = minOf((p.length - partAt).toLong(), if (bounded) s.length - served else Long.MAX_VALUE)
            if (left > 0) {
                val n = minOf(length.toLong(), left).toInt()
                System.arraycopy(p.bytes, partAt, buffer, offset, n)
                partAt += n
                served += n
                bytesTransferred(n)
                return n
            }
            // the kept bytes are used up: the rest from the server, from where they end
            part = null
            if ((bounded && served >= s.length) || s.position + served >= p.total) return C.RESULT_END_OF_INPUT
            openServer(s.subrange(served))
        }
        val r = reader
        val n = if (r != null) {
            try {
                r.read(buffer, offset, length)
            } catch (e: IOException) {
                // the extra connections were turned away or broke: one connection for this server from now on. Not when
                // the player gave the read up itself (a seek, a stop, the TV's switch): that once left every film on one
                // connection for the rest of the run whatever the setting said (the AM9 Pro, 25 Dec 2026)
                val givenUp = e is java.io.InterruptedIOException || Thread.currentThread().isInterrupted
                if (host.isNotEmpty() && !givenUp) single += host
                throw e
            }
        } else {
            first?.read(buffer, offset, length) ?: throw IOException("not open")
        }
        if (n < 0 || n == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT
        served += n
        if (shortRead) shortBytes += n
        if (timed) {
            if (firstByteMs < 0) firstByteMs = android.os.SystemClock.elapsedRealtime() - openedAt
            readBytes += n
        }
        head?.let { h ->
            val k = minOf(n, h.size - headLength)
            if (k > 0) {
                val before = headLength
                System.arraycopy(buffer, offset, h, headLength, k)
                headLength += k
                if (headLength / HEAD_STEP != before / HEAD_STEP || headLength == h.size) readHead(h)
            }
        }
        bytesTransferred(n)
        return n
    }

    /** The film's first bytes kept so far ([head]), read for its frame rate; let go once it is known or can't be. */
    private var head: ByteArray? = null
    private var headLength = 0
    private var headKey = ""

    private fun readHead(h: ByteArray) {
        when (val r = com.prismtv.core.play.MatroskaRate.read(h, headLength)) {
            is com.prismtv.core.play.MatroskaRate.Read.Rate -> {
                headRates[headKey] = r.fps
                head = null
            }
            com.prismtv.core.play.MatroskaRate.Read.None -> head = null
            com.prismtv.core.play.MatroskaRate.Read.More -> if (headLength >= h.size) head = null
        }
    }

    /** The playback record's line for a film's read as it closes: how much it read, and how fast. */
    private fun sayClosed() {
        if (!timed) return
        timed = false
        val ms = android.os.SystemClock.elapsedRealtime() - openedAt
        // short reads (Matroska's header and index) say only that they ended
        if (readBytes < MB || ms <= 0) {
            PlaybackTrail.note("video read closed after ${readBytes / 1024} KB")
            return
        }
        val mbit = readBytes * 8.0 / 1_000_000 / (ms / 1000.0)
        PlaybackTrail.note("video read closed after ${readBytes / MB} MB in ${"%.1f".format(java.util.Locale.ROOT, ms / 1000.0)} s (${mbit.toInt()} Mbit/s, first byte after $firstByteMs ms)")
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        try {
            // Media3 reads a Matroska film's tracks, then goes to its index: what came is read once more first
            head?.let { if (headLength > 0) readHead(it) }
            head = null
            sayClosed()
            if (shortRead) {
                shortRead = false
                PlaybackTrail.note("short read closed after ${shortBytes / 1024} KB in ${android.os.SystemClock.elapsedRealtime() - openedAt} ms")
            }
            shortBytes = 0
            reader?.close()
            first?.close()
        } finally {
            reader = null
            first = null
            part = null
            spec = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    /** An open request read as a stream (for [ParallelReader]). */
    private class Stream(private val source: DataSource) : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = source.read(b, off, len)
            return if (n == C.RESULT_END_OF_INPUT) -1 else n
        }

        override fun close() = source.close()
    }

    companion object {
        /** Servers that turned the extra connections away: one connection for them (this run of Prism TV). */
        private val single: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Of those, the ones put on one connection for answering slowly ([SLOW_ANSWER_MS]). */
        private val slow: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Longer than this to answer a request (straight to where the link led): one connection reads faster. */
        private const val SLOW_ANSWER_MS = 500L

        /** Films' headers and indexes read before the player opens them ([probe]), by link (never logged). */
        private val kept = KeptBytes()

        /** How long the player's open waits for a film's index still being read ahead, before asking the server itself. */
        private const val INDEX_WAIT_MS = 10_000L

        /** The wait for the index's bytes once its read is answered. */
        private const val INDEX_READ_MS = 6_000

        /**
         * Where a video's link led after its redirects, by the link (this run of Prism TV; never logged: both can hold
         * a key). A failed open there goes back through the link and drops it.
         */
        private val pins: MutableMap<String, String> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, String>(PINS, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > PINS
            },
        )

        /** Videos whose redirect is kept at most (the one least recently opened goes first). */
        private const val PINS = 16

        private const val MB = 1024L * 1024

        /** A film's first bytes kept to read its frame rate from (Matroska's tracks come well within them). */
        private const val HEAD = 1024 * 1024

        /** The kept bytes are read again each time this many more have come. */
        private const val HEAD_STEP = 4 * 1024

        /** Frame rates read from films' own headers, by their link (this run of Prism TV; never logged). */
        private val headRates: MutableMap<String, Float> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Float>(PINS, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?): Boolean = size > PINS
            },
        )

        /** The frame rate read from the header of the film at [link], if it said one. */
        fun headRate(link: String): Float? = headRates[link]

        /** A film's first bytes read before it plays ([probe]): enough for a Matroska file's tracks. */
        private const val PROBE = 256 * 1024
        private const val PROBE_CONNECT_MS = 4_000
        private const val PROBE_READ_MS = 4_000

        /**
         * The frame rate and size in the header of the film at [link], read before the player is made (Nuvio's
         * preflight: a range request for the first [PROBE] bytes), so the TV can take the film's mode first. Where the
         * link led is kept ([pins]), so the player's own first open goes straight there. Null when the header doesn't
         * say (not Matroska, no frame length) or the server doesn't answer a range in time.
         */
        fun probe(link: String, headers: Map<String, String>, agent: String): com.prismtv.core.play.MatroskaRate.Read.Rate? {
            // the same film again (played again, or made again): its header is still kept
            kept.find(link, 0)?.let { k ->
                val again = com.prismtv.core.play.MatroskaRate.read(k.bytes, k.length) as? com.prismtv.core.play.MatroskaRate.Read.Rate
                if (again != null) {
                    headRates[link] = again.fps
                    readIndexAhead(link, k.bytes, k.length, k.total, headers, agent)
                    return again
                }
            }
            val pin = pins[link]
            val head = try {
                com.prismtv.core.net.RangeRequest.head(pin ?: link, headers, PROBE, agent, PROBE_CONNECT_MS, PROBE_READ_MS)
            } catch (e: Exception) {
                if (pin != null) pins.remove(link)
                return null
            }
            val landed = head.landed
            if (pin == null && landed != link && landed.startsWith("http")) pinFor(link, landed)
            nameFor(link, landed, head.disposition)
            // the player's own opens of the film's start are answered from these bytes
            if (head.total > 0 && head.length > 0) kept.keep(link, KeptBytes.Part(0, head.bytes, head.length, head.total))
            val rate = com.prismtv.core.play.MatroskaRate.read(head.bytes, head.length) as? com.prismtv.core.play.MatroskaRate.Read.Rate
            if (rate != null) headRates[link] = rate.fps
            readIndexAhead(link, head.bytes, head.length, head.total, headers, agent)
            return rate
        }

        /**
         * Reads the film's index (Matroska's Cues, where its seek head in [bytes] says) on a thread of its own, while
         * the TV takes the film's mode; the player's open there waits for it ([INDEX_WAIT_MS]) and is answered from
         * memory. Nothing when the index is in the header already, isn't known, or is being read.
         */
        private fun readIndexAhead(link: String, bytes: ByteArray, length: Int, total: Long, headers: Map<String, String>, agent: String) {
            if (total <= 0) return
            val at = com.prismtv.core.play.MatroskaRate.cuesAt(bytes, length)
            if (at < length || at >= total) return
            if (!kept.coming(link, at)) return
            val where = pins[link] ?: link
            Thread({
                val started = android.os.SystemClock.elapsedRealtime()
                try {
                    val part = com.prismtv.core.play.MatroskaIndex.read(where, headers, at, total, agent, PROBE_CONNECT_MS, INDEX_READ_MS)
                    if (part != null) kept.keep(link, part)
                    val took = android.os.SystemClock.elapsedRealtime() - started
                    PlaybackTrail.note(if (part != null) "film's index read before the player: ${part.length / 1024} KB in $took ms" else "film's index not read ahead (after $took ms)")
                } catch (e: Exception) {
                    PlaybackTrail.note("film's index not read ahead: ${e.javaClass.simpleName} after ${android.os.SystemClock.elapsedRealtime() - started} ms")
                } finally {
                    kept.came(link, at)
                }
            }, "PrismTV index read").apply { isDaemon = true }.start()
        }

        private fun pinFor(link: String, landed: String) {
            pins[link] = landed
        }

        /**
         * The names of the files the links led to (this run of Prism TV; never logged): what the server calls the file
         * (Content-Disposition), else the end of the address the link ended at. For [com.prismtv.core.play.Engine.fileName].
         */
        private val names: MutableMap<String, String> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, String>(PINS, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > PINS
            },
        )

        private fun nameFor(link: String, landed: String, disposition: String) {
            val name = com.prismtv.core.sources.EpisodeNames.dispositionName(disposition)
                .ifEmpty { if (landed != link) com.prismtv.core.sources.EpisodeNames.linkName(landed) else "" }
            if (name.isNotEmpty()) names[link] = name
        }

        /** The name of the file [link] led to, once its server has answered; "" before, or when it didn't say. */
        fun fileName(link: String): String = names[link].orEmpty()

        /** Connections the last film read opened with (Stream info's Loading line); 0 before any. */
        @Volatile var lastWay = 0

        /** The last film read was on one connection because its server answers slowly ([slow]). */
        @Volatile var lastSlow = false
    }
}

/**
 * The disk cache for films and episodes (Settings › Playback › Network › Disk cache; Nuvio's VOD disk cache): Media3's
 * cache in the app's own cache folder (Android empties it when storage runs low), the least recently read parts let go
 * first. One at a time, as Media3 asks; made again when its size changes (the player is made again first).
 */
@OptIn(markerClass = [UnstableApi::class])
internal object VideoCache {
    private const val FOLDER = "video"
    private var cache: SimpleCache? = null
    private var made: DiskCache = DiskCache.OFF
    private var database: StandaloneDatabaseProvider? = null

    /** The cache for [choice] (null for Off: the cache and its folder are let go). */
    @Synchronized
    fun use(context: Context, choice: DiskCache): SimpleCache? {
        if (choice == made && (cache != null || choice == DiskCache.OFF)) return cache
        val dir = File(context.cacheDir, FOLDER)
        val db = database ?: StandaloneDatabaseProvider(context.applicationContext).also { database = it }
        runCatching { cache?.release() }
        cache = null
        made = choice
        if (choice == DiskCache.OFF) {
            if (dir.exists()) runCatching { SimpleCache.delete(dir, db) }
            return null
        }
        dir.mkdirs()
        val free = runCatching { StatFs(context.cacheDir.path).availableBytes }.getOrDefault(0L)
        // what the cache holds already counts as room it may use
        val held = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val bytes = choice.bytes(free + held)
        return runCatching { SimpleCache(dir, LeastRecentlyUsedCacheEvictor(bytes), db) }.getOrNull().also { cache = it }
    }

    /**
     * Films and episodes read through [cache], what is not in it from [upstream]. What is read from the server goes
     * into the cache from a thread of its own ([BehindSink]): Media3 writes it on the thread that reads the film, and
     * on the AM9 Pro (25 Dec 2026) the disk's writes held a 4K remux to 125 Mbit/s where it loaded at 260 without them.
     */
    fun factory(cache: SimpleCache, upstream: DataSource.Factory): DataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setCacheWriteDataSinkFactory { BehindSink(CacheDataSink.Factory().setCache(cache).createDataSink()) }
            .setUpstreamDataSourceFactory(upstream)
            // a broken cache file is read past from the server rather than stopping the video
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
}

/**
 * The disk cache's writes on a thread of their own ([com.prismtv.core.net.WriteBehind]): the read hands its bytes over
 * and goes on; a part of the film is committed to the cache as its read closes, once its bytes are all written. A
 * write that fails drops the rest of that part quietly (an error here would turn the cache off for the whole film).
 */
@OptIn(markerClass = [UnstableApi::class])
internal class BehindSink(private val sink: DataSink) : DataSink {
    private var behind: com.prismtv.core.net.WriteBehind? = null

    private var ring: ByteArray? = null

    override fun open(dataSpec: DataSpec) {
        sink.open(dataSpec)
        val r = take()
        ring = r
        behind = com.prismtv.core.net.WriteBehind(r) { b, o, n -> sink.write(b, o, n) }
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        behind?.put(buffer, offset, length)
    }

    override fun close() {
        val b = behind
        behind = null
        try {
            b?.finish()
            b?.close()
        } finally {
            ring?.let(::give)
            ring = null
            try {
                sink.close()
            } catch (_: IOException) {
                // the part isn't kept: read from the server again next time
            }
        }
    }

    private companion object {
        /** Rings kept for the next parts (one film reads one part at a time; two allow for an overlap). */
        private const val KEPT = 2
        private val kept = ArrayDeque<ByteArray>()

        fun take(): ByteArray = synchronized(kept) { kept.removeLastOrNull() } ?: ByteArray(com.prismtv.core.net.WriteBehind.CAPACITY)

        fun give(r: ByteArray) {
            synchronized(kept) { if (kept.size < KEPT) kept.addLast(r) }
        }
    }
}
