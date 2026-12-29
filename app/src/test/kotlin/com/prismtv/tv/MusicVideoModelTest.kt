package com.prismtv.tv

import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicVideos
import com.prismtv.tv.music.MusicVideoModel
import com.prismtv.tv.trailer.YoutubeEnd
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trung, 28 Dec 2026: a music video goes on to the next music video (not back to the music), the ones to come in an
 * Up Next list (the player's Episodes button), YouTube's picks after them.
 */
class MusicVideoModelTest {
    private fun yt(id: String, artist: String = "Daft Punk") = MusicVideos.youtube(id, "Song $id", artist)
    private val serverVideo = MusicItem("jellyfin", MusicKind.VIDEO, "j1", title = "Around the World", artist = "Daft Punk")

    private val onYoutube = mutableListOf<String>()
    private var told: ((YoutubeEnd) -> Unit)? = null
    private val inPlayer = mutableListOf<String>()
    private var paused = 0
    private var done = 0
    private val said = mutableListOf<String>()
    private var picks: (MusicItem) -> List<MusicItem> = { emptyList() }
    private var subtitles = 0

    private val m = MusicVideoModel(
        picks = { picks(it) },
        stream = { MusicStream("http://server/${it.id}") },
        youtube = { v, over -> onYoutube += v.id; told = over; true },
        server = { v, _ -> inPlayer += v.id },
        pauseMusic = { paused++ },
        done = { done++ },
        say = { said += it },
        background = { runBlocking { it() } },
        subtitleWords = { "Subtitles · Off" },
        nextSubtitles = { subtitles++ },
    )

    @Test
    fun aRowsVideosPlayOneAfterAnotherThenYoutubesPicks() {
        picks = { after -> if (after.id == "c") listOf(yt("c"), yt("p1"), yt("p2")) else emptyList() }
        m.play(listOf(yt("a"), yt("b"), yt("c")), 1)
        assertEquals(1, paused)
        assertEquals(listOf("b"), onYoutube)
        // fewer than three to come: YouTube's picks after the last are added (the one already there left out)
        assertEquals(listOf("c", "p1", "p2"), m.upNext.map { it.id })
        told!!(YoutubeEnd.ENDED)
        assertEquals(listOf("b", "c"), onYoutube)
        told!!(YoutubeEnd.REFUSED)
        assertEquals("p1", m.now?.id)
    }

    @Test
    fun upNextBesideYoutubesPlayerHasASubtitlesButtonAboveTheVideos() {
        // Trung, 29 Dec 2026: "I can't seem to navigate to the cc and other options here"
        m.play(listOf(yt("a"), yt("b"), yt("c")), 0)
        assertTrue(m.subtitlesShown)
        assertTrue(m.onYoutubeKey(Nav.DOWN))
        assertTrue(m.listOpen)
        assertEquals(0, m.listAt)
        m.listKey(Nav.UP)
        assertTrue(m.onSubtitles)
        assertEquals("Subtitles · Off", m.subtitlesWords)
        m.listKey(Nav.OK)
        assertEquals(1, subtitles)
        assertTrue(m.listOpen)
        m.listKey(Nav.DOWN)
        assertEquals(0, m.listAt)
        // a server's video plays in Prism TV's player, which has its own subtitles button
        m.play(listOf(serverVideo), 0)
        assertFalse(m.subtitlesShown)
    }

    @Test
    fun backOnYoutubesPlayerStopsTheVideos() {
        m.play(listOf(yt("a"), yt("b")), 0)
        told!!(YoutubeEnd.CLOSED)
        assertFalse(m.active)
        // an ending told late, for a video already left, is not heard
        told!!(YoutubeEnd.ENDED)
        assertEquals(listOf("a"), onYoutube)
    }

    @Test
    fun downOpensUpNextBesideYoutubesPlayerAndOkPlaysTheOneInFocus() {
        m.play(listOf(yt("a"), yt("b"), yt("c"), yt("d")), 0)
        assertFalse(m.onYoutubeKey(Nav.LEFT))
        assertTrue(m.onYoutubeKey(Nav.DOWN))
        assertTrue(m.listOpen)
        m.onYoutubeKey(Nav.DOWN)
        m.onYoutubeKey(Nav.DOWN)
        assertEquals(2, m.listAt)
        m.onYoutubeKey(Nav.OK)
        assertEquals("d", m.now?.id)
        assertFalse(m.listOpen)
        assertTrue(m.upNext.isEmpty())
        // Back with the list open closes the list only
        m.onYoutubeKey(Nav.MENU)
        assertTrue(m.onYoutubeKey(Nav.BACK))
        assertFalse(m.listOpen)
        assertTrue(m.active)
    }

    @Test
    fun aServersVideoPlaysInPrismTvsPlayerAndTheNextFollowsItsEnd() {
        m.play(listOf(serverVideo, yt("b")), 0)
        assertEquals(listOf("j1"), inPlayer)
        assertTrue(m.serverEnded())
        assertEquals(listOf("b"), onYoutube)
        told!!(YoutubeEnd.ENDED)
        // nothing more, and no picks: the videos stop and the page they came from is back
        assertFalse(m.active)
        assertEquals(1, done)
    }

    @Test
    fun aVideoWithNoLinkIsSkipped() {
        val m2 = MusicVideoModel(
            picks = { emptyList() },
            stream = { MusicStream.NONE },
            youtube = { v, over -> onYoutube += v.id; told = over; true },
            server = { v, _ -> inPlayer += v.id },
            pauseMusic = {},
            done = { done++ },
            say = { said += it },
            background = { runBlocking { it() } },
        )
        m2.play(listOf(serverVideo, yt("b")), 0)
        assertTrue(inPlayer.isEmpty())
        assertEquals(listOf("b"), onYoutube)
        assertTrue(said.single().contains("skipped"))
    }
}
