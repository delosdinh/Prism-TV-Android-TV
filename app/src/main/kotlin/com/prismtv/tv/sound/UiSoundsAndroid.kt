package com.prismtv.tv.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.prismtv.core.sound.Cue
import com.prismtv.tv.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Prism TV's interface sounds on the box (the launcher's sound/UiSounds.kt): SoundPool for low latency, with
 * sonification attributes, so they follow the box's volume and duck like other interface sounds. Loaded once for
 * the app's life, [LOAD_AFTER_MS] after the first use: loading all 16 at once made 16 decoders in the app's first
 * two seconds, right as the AM9 Pro's first frames stuttered (23 Dec 2026). A cue not loaded yet is skipped. The
 * start-up piece is too long for SoundPool: a MediaPlayer.
 */
class UiSounds(private val context: Context) {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val pool: SoundPool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
    private val ready = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var ids: Map<Cue, Int> = emptyMap()

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready += id }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            ids = Cue.entries.associateWith { pool.load(context, raw(it), 1) }
        }, LOAD_AFTER_MS)
    }

    fun play(cue: Cue, volume: Float) {
        val id = ids[cue] ?: return
        if (id !in ready) return
        val v = volume.coerceIn(0f, 1f)
        pool.play(id, v, v, 1, 0, 1f)
    }

    private var hello: MediaPlayer? = null

    /** The start-up piece, once per app start (Kodi's at its own start). */
    fun hello(file: String, volume: Float) {
        if (started) return
        started = true
        val res = when (file) {
            "ui_startup_crystal" -> R.raw.ui_startup_crystal
            else -> R.raw.ui_startup
        }
        hello = runCatching {
            MediaPlayer.create(context, res, attributes, 0)?.apply {
                setVolume(volume, volume)
                setOnCompletionListener { stopHello() }
                start()
            }
        }.getOrNull()
    }

    fun stopHello() {
        val p = hello ?: return
        hello = null
        runCatching {
            p.stop()
            p.release()
        }
    }

    private companion object {
        /** The start-up piece has played in this run of the app. */
        var started = false

        /** After the first screen has settled. */
        const val LOAD_AFTER_MS = 4_000L

        /** Named here (not looked up by name) so the build's resource shrinking keeps every file. */
        fun raw(cue: Cue): Int = when (cue) {
            Cue.FocusSmall -> R.raw.ui_cursor
            Cue.FocusLarge -> R.raw.ui_focus_large
            Cue.FocusApp -> R.raw.ui_focus_app
            Cue.FocusKey -> R.raw.ui_focus_key
            Cue.Click -> R.raw.ui_click
            Cue.Back -> R.raw.ui_back
            Cue.Open -> R.raw.ui_open
            Cue.Toggle -> R.raw.ui_toggle
            Cue.RevealRight -> R.raw.ui_reveal_right
            Cue.HideRight -> R.raw.ui_hide_right
            Cue.Key -> R.raw.ui_key
            Cue.Delete -> R.raw.ui_delete
            Cue.Clear -> R.raw.ui_clear
            Cue.Notify -> R.raw.ui_notify
            Cue.Confirm -> R.raw.ui_confirm
            Cue.Error -> R.raw.ui_error
        }
    }
}
