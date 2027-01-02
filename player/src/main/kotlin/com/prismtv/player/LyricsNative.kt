package com.prismtv.player

import android.os.Process
import com.prismtv.core.music.LyricsEngine
import java.io.File

/**
 * Prism TV's lyrics translator (native/translate: Firefox's translation models and the fxtranslate engine, MPL-2.0),
 * built by CI for each processor. Missing (a build without it), lyrics simply show no translation.
 */
internal object LyricsNative {
    val ready: Boolean = runCatching { System.loadLibrary("prismtranslate") }.isSuccess

    @JvmStatic external fun language(text: String): String?

    @JvmStatic external fun english(text: String): Boolean

    /** Each of [lines] by the model in the folder [model]; null when that failed. */
    @JvmStatic external fun translate(model: String, lines: Array<String>): Array<String>?
}

/** [LyricsNative] at a low priority: a song's words may take a second or two, and Now Playing goes on moving. */
object BoxLyrics : LyricsEngine {
    /** Android's own background priority would hold it to a small share of the slow cores. */
    private const val LESS = 5 * Process.THREAD_PRIORITY_LESS_FAVORABLE

    /** The engine, or null in a build without its library. */
    fun orNull(): LyricsEngine? = takeIf { LyricsNative.ready }

    override fun languageOf(text: String): String = quietly { LyricsNative.language(text) }.orEmpty()

    override fun isEnglish(text: String): Boolean = quietly { LyricsNative.english(text) }

    override fun translate(model: File, lines: List<String>): List<String>? =
        quietly { LyricsNative.translate(model.path, lines.toTypedArray())?.toList() }

    private fun <T> quietly(work: () -> T): T {
        val me = Process.myTid()
        val before = Process.getThreadPriority(me)
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + LESS)
        try {
            return work()
        } finally {
            Process.setThreadPriority(before)
        }
    }
}
