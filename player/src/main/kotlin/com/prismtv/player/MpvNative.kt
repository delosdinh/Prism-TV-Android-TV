package com.prismtv.player

import android.content.Context
import android.view.Surface

/**
 * Prism TV's link to libmpv (native/mpv on LGPL libmpv and FFmpeg, shared libraries built by CI for each processor:
 * scripts/build-mpv.sh). Missing (a build without it, or a processor it wasn't built for), Settings › Playback › Video
 * player is hidden and Media3 plays everything, as before.
 *
 * Every call takes the handle [create] gave. Nothing here logs what it is handed: a link and its headers can hold a key.
 */
internal object MpvNative {
    val ready: Boolean = runCatching { System.loadLibrary("prismmpv") }.isSuccess

    /** A new mpv (0 when it can't be made), sending log lines at [logLevel] ("error", "warn", "info") and above. */
    @JvmStatic external fun create(context: Context, logLevel: String): Long

    /** After the options: mpv starts (0, or mpv's error code). */
    @JvmStatic external fun initialize(handle: Long): Int

    /** mpv stops and lets go of everything. The event thread must have finished first. */
    @JvmStatic external fun destroy(handle: Long)

    /** [waitEvent] returns at once, with nothing. */
    @JvmStatic external fun wakeup(handle: Long)

    @JvmStatic external fun setOption(handle: Long, name: String, value: String): Int

    @JvmStatic external fun setProperty(handle: Long, name: String, value: String): Int

    @JvmStatic external fun getProperty(handle: Long, name: String): String?

    @JvmStatic external fun command(handle: Long, args: Array<String>): Int

    /** [name]'s value comes as a property-change event (with [id]) each time it changes, in mpv's own words. */
    @JvmStatic external fun observe(handle: Long, name: String, id: Long): Int

    /** mpv draws on [surface] from now (its "wid"): a reference to hand back to [detachSurface], 0 when refused. */
    @JvmStatic external fun attachSurface(handle: Long, surface: Surface): Long

    @JvmStatic external fun detachSurface(handle: Long, ref: Long)

    /** The next event within [timeout] seconds, as words (see native/mpv/prism_mpv.c), or null for none. */
    @JvmStatic external fun waitEvent(handle: Long, timeout: Double): Array<String?>?

    @JvmStatic external fun errorWords(code: Int): String

    // mpv's event numbers (mpv/client.h, a stable part of its API)
    const val EVENT_SHUTDOWN = 1
    const val EVENT_LOG_MESSAGE = 2
    const val EVENT_START_FILE = 6
    const val EVENT_END_FILE = 7
    const val EVENT_FILE_LOADED = 8
    const val EVENT_VIDEO_RECONFIG = 17
    const val EVENT_AUDIO_RECONFIG = 18
    const val EVENT_SEEK = 20
    const val EVENT_PLAYBACK_RESTART = 21
    const val EVENT_PROPERTY_CHANGE = 22

    // why a file ended (mpv_end_file_reason)
    const val END_EOF = 0
    const val END_STOP = 2
    const val END_QUIT = 3
    const val END_ERROR = 4
    const val END_REDIRECT = 5
}
