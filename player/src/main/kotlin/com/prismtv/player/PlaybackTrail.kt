package com.prismtv.player

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * A short record of each playback step, kept on the box's storage line by line, each line pushed to the storage
 * before the next ([FileOutputStream.getFD] sync), so that after a whole-box restart the last step reached is still
 * there. The AM9 Pro restarted three times while a video played (23-24 Dec 2026) and its own logs simply stopped, with
 * nothing to say which step came last. Formats, states, decoders, modes and times only: never a link, a title, a name
 * or an address.
 *
 * Each line also goes to the system log (tag PrismTrail), as it is noted.
 *
 * Written on a thread of its own (a sync can take a moment on a box's flash), in the order noted, with the time taken
 * when noted. Kept small: past [MOST] bytes the older half goes.
 */
object PlaybackTrail {
    private const val FILE = "playback-trail.txt"
    private const val MOST = 48 * 1024

    @Volatile private var dir: File? = null
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "prism-trail").apply { isDaemon = true } }

    /** Only [writer] formats times. */
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun use(context: Context) {
        if (dir == null) dir = context.applicationContext.filesDir
    }

    /** Adds [text] (one line) to the record. */
    fun note(text: String) {
        val d = dir ?: return
        val at = System.currentTimeMillis()
        val line = text.replace(Regex("\\s+"), " ").trim()
        // the system log too, where a session reading the box's log can see the steps of a run that went well
        Log.i("PrismTrail", line)
        runCatching {
            writer.execute {
                runCatching {
                    val f = File(d, FILE)
                    if (f.length() > MOST) {
                        val kept = f.readLines()
                        f.writeText(kept.drop(kept.size / 2).joinToString("\n", postfix = "\n"))
                    }
                    FileOutputStream(f, true).use { out ->
                        out.write("${clock.format(Date(at))} $line\n".toByteArray())
                        out.fd.sync()
                    }
                }
            }
        }
    }

    /** The record's last [n] lines (read on the caller's thread: once, as the player is made). */
    fun last(n: Int): List<String> {
        val d = dir ?: return emptyList()
        return runCatching { File(d, FILE).takeIf { it.exists() }?.readLines()?.takeLast(n) }.getOrNull().orEmpty()
    }

    /** Says the record's last steps in the log, after the box or Prism TV stopped while a video played. */
    fun sayLast(n: Int) {
        val lines = last(n)
        if (lines.isEmpty()) return
        Log.i("PrismTV", "the last playback steps recorded before that (${lines.size}):")
        lines.forEach { Log.i("PrismTV", "  $it") }
    }
}
