package com.prismtv.tv.music

import com.prismtv.core.play.YoutubeEmbed
import com.prismtv.tv.trailer.YoutubeModel
import kotlin.math.abs

/**
 * A song the music plays in YouTube's own player (its last resort: a web page, not the app's music player), as
 * Android's media session shows it. Without it the session was empty while such a song played (Prism TV 305 on his
 * Shield, 23 Dec 2026: no title, nothing playing), so the launcher's Now Playing, the remote's Play/Pause and Google
 * Home saw nothing.
 */
data class WebSong(
    val key: String,
    val title: String,
    val artist: String,
    val art: String,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
)

object MusicWeb {
    /** A place more than this far from where the last one said it would be is a seek (or a stall): told again. */
    const val JUMP_MS = 2_000L

    /** The song YouTube's player plays for the music now, or null (none, or a trailer's video). */
    fun of(player: MusicPlayer, youtube: YoutubeModel): WebSong? {
        val t = player.now ?: return null
        if (player.onYoutube.isEmpty() || player.onYoutube != t.key || youtube.key == null) return null
        val playing = youtube.state == YoutubeEmbed.State.PLAYING || youtube.state == YoutubeEmbed.State.BUFFERING
        val length = (youtube.length * 1000).toLong()
        return WebSong(
            key = t.key,
            title = t.title,
            artist = t.artist,
            art = t.art,
            playing = playing,
            positionMs = (youtube.position * 1000).toLong().coerceAtLeast(0L),
            durationMs = if (length > 0) length else t.duration * 1000L,
        )
    }

    /**
     * Whether the session must be told again: the song came or went, or something but the place changed, or the place
     * is not where the last one ([old], read [elapsedMs] ago) would be by now. The place running on as it plays is the
     * session's own work.
     */
    fun worthTelling(old: WebSong?, new: WebSong?, elapsedMs: Long): Boolean {
        if (old == null || new == null) return old != new
        if (old.copy(positionMs = 0) != new.copy(positionMs = 0)) return true
        val expected = old.positionMs + if (old.playing) elapsedMs else 0L
        return abs(new.positionMs - expected) > JUMP_MS
    }
}
