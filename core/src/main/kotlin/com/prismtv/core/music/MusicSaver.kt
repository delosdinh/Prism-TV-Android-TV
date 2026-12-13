package com.prismtv.core.music

import com.prismtv.core.photos.Photo
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The screensaver while music plays (the add-on's music_window.MusicSaverWindow and music.saver_tick, the skin's
 * prismtv-musicsaver.xml). Trung (0.98.1): "I have OLED TV so like a moving screensaver is best"; (0.99.0) true
 * black, the album moving. On Android the box's own screensaver (the launcher's Aerial, or Android's) would start
 * over the music after its time: so while music plays and Prism TV is on the screen, the screen is kept on and, after
 * the box's own screensaver time with no key pressed, this one opens. Settings › Media › Music screensaver: the album
 * that plays (moving on black) or the person's photos shuffled with the song in a corner.
 */
object MusicSaver {
    /** "album" (the default) or "photos". */
    const val SETTING = "music_saver"

    /** JSON of the album chosen, as the add-on keeps it ({"src", "kind": "album", "id", "title"}); empty = every photo. */
    const val PHOTOS_SETTING = "saver_photos"

    /** A photo stays this long (photos.PHOTO_S). */
    const val PHOTO_MS = 12_000L

    /** Pictures in one run of the screensaver (photos.SAVER_MOST). */
    const val MOST = 500

    /** Between two songs (or while the next is tried) nothing plays for a moment: silent this long, it closes. */
    const val QUIET_MS = 4_000L

    /** Asked to open at most once a minute (saver_tick). */
    const val ASK_GAP_MS = 60_000L

    const val ALL_PHOTOS = "All my photos"

    /**
     * saver_tick: music plays, the box has a screensaver after [minutes] (null: none, or never), no key for that long,
     * it is not open already and was not asked for in the last minute.
     */
    fun due(musicOn: Boolean, minutes: Int?, idleMs: Long, open: Boolean, sinceAskedMs: Long): Boolean =
        musicOn && minutes != null && minutes > 0 && !open && idleMs >= minutes * 60_000L && sinceAskedMs >= ASK_GAP_MS

    /** The album chosen for the screensaver: where it comes from, its id and name. */
    data class Choice(val src: String, val id: String, val title: String) {
        /** The album as the Photos page knows it, to read its photos. */
        val album: Photo get() = Photo(src, true, id, "", "", "", title)
    }

    /**
     * The album chosen, or null for every photo. A folder chosen in Kodi (a Kodi backup) means nothing on Android:
     * every photo then.
     */
    fun choice(stored: String): Choice? {
        val o = runCatching { com.prismtv.core.net.parseJson(stored) as? JsonObject }.getOrNull() ?: return null
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (s("id").isEmpty() || s("kind") == "folder") return null
        return Choice(s("src"), s("id"), s("title"))
    }

    /** The setting's value for [c] (null: every photo), in the add-on's shape. */
    fun store(c: Choice?): String = if (c == null) "" else JsonObject(
        mapOf("src" to JsonPrimitive(c.src), "kind" to JsonPrimitive("album"), "id" to JsonPrimitive(c.id), "title" to JsonPrimitive(c.title)),
    ).toString()

    /** What Settings shows for the choice (saver_name). */
    fun name(stored: String): String = choice(stored)?.let { it.title.ifEmpty { "An album" } } ?: ALL_PHOTOS

    /** The pictures to show, shuffled, at most [MOST] (saver_pictures): each photo's whole picture, else its small one. */
    fun pictures(found: List<Photo>, shuffle: (MutableList<String>) -> Unit = { it.shuffle() }): List<String> {
        val out = found.filter { !it.album }.mapNotNull { p -> p.full.ifEmpty { p.thumb }.ifEmpty { null } }.toMutableList()
        shuffle(out)
        return out.take(MOST)
    }

    /**
     * The box's screensaver time in whole minutes from Android's screen time-out in ms (Android TV's "Start
     * screensaver after"): null when there is no screensaver, or when it never starts.
     */
    fun minutesOf(timeoutMs: Long, enabled: Boolean): Int? = when {
        !enabled || timeoutMs <= 0 || timeoutMs >= NEVER_MS -> null
        else -> ((timeoutMs + 59_999) / 60_000).toInt()
    }

    /** A time-out this long or longer is "Never" (Android keeps Int.MAX_VALUE for it). */
    private const val NEVER_MS = 24L * 60 * 60_000
}
