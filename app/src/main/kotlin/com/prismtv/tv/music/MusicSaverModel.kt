package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicSaver

/**
 * The screensaver while music plays (music_window.MusicSaverWindow): true black, the cover, the song, the artist and
 * the time moving slowly together; or the person's photos one after another (each 12 s, cross-faded, drifting) with
 * the song in a corner. The album shows until the photos are found; with none it stays. Any key closes it (the key
 * does nothing else); it goes when the music stops.
 */
class MusicSaverModel(
    val player: MusicPlayer,
    private val setting: (String) -> String,
    /** The pictures to shuffle through (blocking: the photo sources are read). */
    private val photos: suspend () -> List<String>,
    private val clock: () -> Long,
    private val background: (suspend () -> Unit) -> Unit,
) {
    var open by mutableStateOf(false)
        private set

    /** The photo on show (null: the album that plays). */
    var photo by mutableStateOf<String?>(null)
        private set

    private var list: List<String> = emptyList()
    private var at = -1
    private var shownAt = 0L
    private var quietSince = 0L
    private var run = 0

    private val musicOn: Boolean get() = player.now != null && (player.playing || player.loading)

    /** Opens it; false when no music plays (the box's own screensaver is for that). */
    fun show(): Boolean {
        if (!musicOn) return false
        if (open) return true
        open = true
        photo = null
        list = emptyList()
        at = -1
        quietSince = 0L
        val r = ++run
        if (setting(MusicSaver.SETTING) == "photos") background {
            val found = runCatching { photos() }.getOrDefault(emptyList())
            if (r == run && open && found.isNotEmpty()) {
                list = found
                next()
            }
        }
        return true
    }

    fun close() {
        open = false
        photo = null
        list = emptyList()
        run++
    }

    /** Any key closes it, and does nothing else. */
    fun onKey(): Boolean {
        close()
        return true
    }

    /** Four times a second while Prism TV is on the screen: the music still on, and the next photo when its time is up. */
    fun tick() {
        if (!open) return
        val now = clock()
        if (musicOn) quietSince = 0L
        else if (quietSince == 0L) quietSince = now
        else if (now - quietSince >= MusicSaver.QUIET_MS) {
            close()
            return
        }
        if (list.isNotEmpty() && now - shownAt >= MusicSaver.PHOTO_MS) next()
    }

    private fun next() {
        if (list.isEmpty()) return
        at = (at + 1) % list.size
        shownAt = clock()
        photo = list[at]
    }
}
