package com.prismtv.tv

import com.prismtv.tv.music.MusicWeb
import com.prismtv.tv.music.WebSong
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A song in YouTube's player as the box's media session shows it: told again only when it matters. */
class MusicWebTest {
    private val song = WebSong("deezer|track|1", "Song", "Artist", "https://example.com/a.jpg", playing = true, positionMs = 10_000, durationMs = 200_000)

    @Test
    fun theSongComingOrGoingIsTold() {
        assertTrue(MusicWeb.worthTelling(null, song, 0))
        assertTrue(MusicWeb.worthTelling(song, null, 0))
        assertFalse(MusicWeb.worthTelling(null, null, 0))
    }

    @Test
    fun playPauseAndAnotherSongAreTold() {
        assertTrue(MusicWeb.worthTelling(song, song.copy(playing = false), 0))
        assertTrue(MusicWeb.worthTelling(song, song.copy(key = "deezer|track|2", title = "Next"), 0))
        assertTrue(MusicWeb.worthTelling(song, song.copy(durationMs = 210_000), 0))
    }

    @Test
    fun thePlaceRunningOnIsNotToldButAJumpIs() {
        // playing: five seconds later it is five seconds on
        assertFalse(MusicWeb.worthTelling(song, song.copy(positionMs = 15_000), 5_000))
        assertFalse(MusicWeb.worthTelling(song, song.copy(positionMs = 16_500), 5_000))
        // a seek of 10 seconds, or a stall
        assertTrue(MusicWeb.worthTelling(song, song.copy(positionMs = 25_000), 5_000))
        assertTrue(MusicWeb.worthTelling(song, song.copy(positionMs = 10_000), 5_000))
        // paused: the place stays
        val paused = song.copy(playing = false)
        assertFalse(MusicWeb.worthTelling(paused, paused, 60_000))
    }
}
