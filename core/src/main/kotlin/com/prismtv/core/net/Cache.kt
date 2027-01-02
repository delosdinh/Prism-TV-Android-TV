package com.prismtv.core.net

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A kept answer: its body and when it goes stale (milliseconds since 1970). */
data class Kept(val body: String, val until: Long)

/**
 * Answers kept for a while, as the add-on's cache.py keeps them: fresh ones are used without asking again; a stale
 * one stands in when the web cannot be reached, so Home still fills on a bad connection.
 */
interface Cache {
    fun read(key: String): Kept?
    fun write(key: String, kept: Kept)

    /** Everything kept is forgotten (Settings › System › Clear cache). */
    fun clear() {}
}

/**
 * In memory only, at most [limit] answers and [maxChars] letters in all (the least recently used go first). An answer
 * longer than [maxBody] is not kept here at all (over a disk, [LayeredCache]: it is read from the disk each time). Until
 * 2 Jan 2027 only the number of answers was counted: 400 of TMDb's show answers, some near a megabyte each, could hold
 * most of the Shield's 512 MB (the box test of preview 509).
 */
class MemoryCache(
    private val limit: Int = 400,
    private val maxChars: Long = Long.MAX_VALUE,
    private val maxBody: Int = Int.MAX_VALUE,
) : Cache {
    private val map = LinkedHashMap<String, Kept>(64, 0.75f, true)
    private var chars = 0L

    @Synchronized override fun read(key: String): Kept? = map[key]

    @Synchronized override fun write(key: String, kept: Kept) {
        map.remove(key)?.let { chars -= it.body.length }
        if (kept.body.length > maxBody) return
        map[key] = kept
        chars += kept.body.length
        val it = map.entries.iterator()
        while ((map.size > limit || chars > maxChars) && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            chars -= e.value.body.length
            it.remove()
        }
    }

    /** Letters held now (for tests and the log). */
    @Synchronized fun size(): Long = chars

    @Synchronized override fun clear() {
        map.clear()
        chars = 0
    }
}

/** On disk, one file per answer under [dir], named by the key's hash (a key can hold a search's words). */
class DiskCache(private val dir: File) : Cache {
    private val locks = ConcurrentHashMap<String, Any>()

    private fun fileOf(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, hash.take(32))
    }

    override fun read(key: String): Kept? {
        val f = fileOf(key)
        synchronized(locks.getOrPut(f.name) { Any() }) {
            if (!f.isFile) return null
            val text = try { f.readText() } catch (e: Exception) { return null }
            val cut = text.indexOf('\n')
            if (cut < 0) return null
            val until = text.substring(0, cut).toLongOrNull() ?: return null
            return Kept(text.substring(cut + 1), until)
        }
    }

    override fun write(key: String, kept: Kept) {
        val f = fileOf(key)
        synchronized(locks.getOrPut(f.name) { Any() }) {
            try {
                dir.mkdirs()
                val tmp = File(dir, f.name + ".tmp")
                tmp.writeText("${kept.until}\n${kept.body}")
                if (!tmp.renameTo(f)) {
                    f.delete()
                    tmp.renameTo(f)
                }
            } catch (e: Exception) {
                // a full disk: the answer is simply not kept
            }
        }
    }

    override fun clear() {
        dir.listFiles()?.filter { it.isFile }?.forEach { f -> synchronized(locks.getOrPut(f.name) { Any() }) { f.delete() } }
    }

    /** Removes files past their time by more than [graceMs], oldest first, and keeps the folder under [maxBytes]. */
    fun tidy(now: Long, graceMs: Long, maxBytes: Long) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        files.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
        // each file's time read once: answers written while this runs would change it mid-sort, which breaks the sort
        val live = files.filter { !it.name.endsWith(".tmp") }.map { it to it.lastModified() }.sortedBy { it.second }
            .map { it.first }.toMutableList()
        val it = live.iterator()
        while (it.hasNext()) {
            val f = it.next()
            val until = try { f.bufferedReader().use { r -> r.readLine()?.toLongOrNull() } } catch (e: Exception) { null }
            if (until == null || until + graceMs < now) {
                f.delete()
                it.remove()
            }
        }
        var total = live.sumOf { it.length() }
        for (f in live) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }
}

/** Memory first, then disk; what the disk had is kept in memory too. */
class LayeredCache(private val memory: Cache, private val disk: Cache) : Cache {
    override fun read(key: String): Kept? = memory.read(key) ?: disk.read(key)?.also { memory.write(key, it) }

    override fun write(key: String, kept: Kept) {
        memory.write(key, kept)
        disk.write(key, kept)
    }

    override fun clear() {
        memory.clear()
        disk.clear()
    }
}

/**
 * The kept answer for [key] while it is fresh; else [load]'s, kept for [ttlMs]; else, when [load] gives nothing,
 * the stale one, if any.
 */
fun Cache.fetch(key: String, ttlMs: Long, now: Long, load: () -> String?): String? {
    val kept = read(key)
    if (kept != null && kept.until > now) return kept.body
    val fresh = load()
    if (fresh != null) {
        write(key, Kept(fresh, now + ttlMs))
        return fresh
    }
    return kept?.body
}
