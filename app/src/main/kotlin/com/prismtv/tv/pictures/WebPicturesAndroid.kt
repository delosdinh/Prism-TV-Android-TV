package com.prismtv.tv.pictures

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.prismtv.core.browse.SampleFeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Pictures from the web (TMDb's), kept in memory (an eighth of the app's memory) and on disk (the app's cache,
 * trimmed to [DISK_BYTES]), decoded no larger than they are drawn. Six at a time; a picture asked for twice while it
 * loads is fetched once. `sample:SHAPE/N` pictures are drawn here for the made-up titles.
 */
class WebPictures(context: Context) : PictureSource {
    private val dir = File(context.cacheDir, "pictures").apply { mkdirs() }
    private val held = HashMap<String, WeakReference<Bitmap>>()
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount

        // a picture pushed out of memory may still be on the screen (Home's backdrop, a card): it is found again
        // while something holds it, so the card stage grows out of it at once instead of loading it again
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (!evicted) return
            synchronized(held) {
                if (held.size > 300) held.values.removeAll { it.get() == null }
                held[key] = WeakReference(oldValue)
            }
        }
    }
    private val waiting = HashMap<String, CompletableDeferred<Bitmap?>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(6)

    private fun key(url: String, width: Int) = "$width|$url"

    /** The widths pictures are kept at, so near sizes share one copy. */
    private fun bucket(maxWidth: Int): Int = WIDTHS.firstOrNull { it >= maxWidth } ?: WIDTHS.last()

    /** In memory, or pushed out of it but still held by something on the screen (put back in then). */
    private fun inMemory(k: String): Bitmap? {
        memory.get(k)?.let { return it }
        val b = synchronized(held) { held.remove(k)?.get() } ?: return null
        memory.put(k, b)
        return b
    }

    override fun cached(url: String, maxWidth: Int): ImageBitmap? = inMemory(key(url, bucket(maxWidth)))?.asImageBitmap()

    override fun cachedAny(url: String): ImageBitmap? =
        WIDTHS.reversed().firstNotNullOfOrNull { inMemory(key(url, it)) }?.asImageBitmap()

    override suspend fun load(url: String, maxWidth: Int): ImageBitmap? {
        val width = bucket(maxWidth)
        val k = key(url, width)
        inMemory(k)?.let { return it.asImageBitmap() }
        val (mine, wait) = synchronized(waiting) {
            waiting[k]?.let { false to it } ?: (true to CompletableDeferred<Bitmap?>().also { waiting[k] = it })
        }
        if (!mine) return wait.await()?.asImageBitmap()
        var made: Bitmap? = null
        try {
            made = withContext(io) { if (url.startsWith(SAMPLE)) sample(url.removePrefix(SAMPLE), width) else web(url, width) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            memory.evictAll()
            synchronized(held) { held.clear() }
        } catch (e: Exception) {
            // a picture that can't be had is simply not shown: nothing in fetching, keeping or decoding one may close
            // the app (15 Dec 2026: the disk cache's tidying threw on his Shield and took the app down)
        } finally {
            made?.let { memory.put(k, it) }
            synchronized(waiting) { waiting.remove(k) }
            wait.complete(made)
        }
        return made?.asImageBitmap()
    }

    /**
     * From the disk cache, else fetched straight into it; decoded from the file. Nothing holds a picture's whole
     * file in memory: his Shield's log (15 Dec 2026) showed the large-object heap churning around Home, and every
     * picture read into a byte array (twice over while a download's buffer grew) was part of it.
     */
    private fun web(url: String, width: Int): Bitmap? {
        if (!url.startsWith("https://")) return null
        val file = File(dir, sha(url))
        if (file.isFile) {
            file.setLastModified(System.currentTimeMillis())
            decode(file, width)?.let { return it }
            file.delete() // a copy that no longer decodes is fetched again
        }
        if (!fetch(url, file)) return null
        trimSoon()
        return decode(file, width)
    }

    /** The picture written to [file] through a file of its own (two sizes of one picture may load at once). */
    private fun fetch(url: String, file: File): Boolean {
        val c = URL(url).openConnection() as HttpURLConnection
        val tmp = File(dir, "${file.name}.${System.nanoTime()}.${(Math.random() * 1e6).toInt()}.tmp")
        return try {
            c.connectTimeout = 8_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "PrismTV-Android")
            if (c.responseCode != 200) return false
            c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file) || file.isFile
        } finally {
            tmp.delete()
            c.disconnect()
        }
    }

    private fun decode(file: File, width: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(file.path, opts) ?: return null
        // logos keep their transparency; the rest could be RGB_565, but posters and backdrops show banding there
        bitmap.prepareToDraw()
        return bitmap
    }

    private val trimming = AtomicBoolean(false)
    private val trimmedAt = AtomicLong(0)

    /** After a download: the disk cache looked at, at most once in [TRIM_EVERY_MS] and by one thread at a time. */
    private fun trimSoon() {
        val now = System.currentTimeMillis()
        val last = trimmedAt.get()
        if (now - last < TRIM_EVERY_MS || !trimmedAt.compareAndSet(last, now)) return
        if (!trimming.compareAndSet(false, true)) return
        try {
            trim()
        } finally {
            trimming.set(false)
        }
    }

    /**
     * The disk cache kept under [DISK_BYTES]: the pictures least recently shown go first. Each file's time is read
     * once before sorting: other threads touch the files while this runs (a picture shown again, a new one written),
     * and a time that changes during the sort broke the sort's rules (Java's "Comparison method violates its general
     * contract!", the crash on his Shield, 15 Dec 2026).
     */
    private fun trim() {
        val all = dir.listFiles() ?: return
        // a download the app was closed in the middle of
        val stale = System.currentTimeMillis() - 10 * 60_000L
        all.filter { it.name.endsWith(".tmp") && it.lastModified() < stale }.forEach { it.delete() }
        val files = all.filter { it.isFile && !it.name.endsWith(".tmp") }
        val known = files.map { Triple(it, it.lastModified(), it.length()) }
        var total = known.sumOf { it.third }
        if (total <= DISK_BYTES) return
        for ((f, _, size) in known.sortedBy { it.second }) {
            if (total <= DISK_BYTES * 3 / 4) break
            total -= size
            f.delete()
        }
    }

    /**
     * A made-up title's card: a gradient in its own colour (nothing fetched). A poster carries the name, as a real
     * poster does; a wide card's name is the card's own words, so its picture has none, nor does a square cover
     * (the made-up music's).
     */
    private fun sample(what: String, width: Int): Bitmap {
        val shape = what.substringBefore('/')
        val n = what.substringAfter('/').toIntOrNull() ?: 0
        val w = minOf(width, if (shape == "poster") 500 else 780)
        val h = when (shape) {
            "poster" -> w * 3 / 2
            "square" -> w
            else -> w * 9 / 16
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val hue = (n * 47f) % 360f
        val top = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f))
        val bottom = android.graphics.Color.HSVToColor(floatArrayOf((hue + 40f) % 360f, 0.75f, 0.22f))
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
        if (shape != "poster") return bitmap
        val name = SampleFeed.title(n).title
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = w * 0.11f
        }
        val words = name.split(' ')
        val lines = if (words.size > 1) listOf(words.dropLast(1).joinToString(" "), words.last()) else listOf(name)
        val x = w * 0.08f
        var y = h - w * 0.08f - (lines.size - 1) * text.textSize * 1.1f
        for (line in lines) {
            canvas.drawText(line, x, y, text)
            y += text.textSize * 1.1f
        }
        return bitmap
    }

    private fun sha(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SAMPLE = "sample:"
        const val DISK_BYTES = 160L * 1024 * 1024
        const val TRIM_EVERY_MS = 20_000L
        val WIDTHS = intArrayOf(240, 400, 640, 960, 1280, 1920)
    }
}
