package com.prismtv.tv

import com.prismtv.core.music.MusicKind
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.music.MusicModel
import com.prismtv.tv.music.NowPlayingModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Music hub over the made-up music: pages, keys, Back, the menus and the queue. */
class MusicPagesTest {
    private class FakePlatform : Platform {
        override val play = false
        override val versionName = "0.1.0"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
    }

    private val graph = AppGraph(SettingsStore(MemoryBackend()), FakePlatform(), minutesNow = { 12 * 60 }, clockMs = { 1_000_000L })

    @Test
    fun sideBarWaitsForNowPlayingToClose() {
        // Kodi 0.99.115: a song pressed on the Music page opens Now Playing over it, and the side bar comes only once
        // the page is in front again; it must not float in while Now Playing opens
        graph.openSampleMusic("home")
        val page = graph.music.page
        assertFalse(page.side)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        assertNotNull(graph.music.player.now)
        assertFalse(page.side)
        assertEquals(5, page.cardsShown)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        assertTrue(page.side)
        assertEquals(4, page.cardsShown)
        // with a song already playing, the side bar stays put under Now Playing when another song is pressed
        graph.onKey(Nav.OK)
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        assertTrue(page.side)
        graph.onKey(Nav.BACK)
        assertTrue(page.side)
    }

    @Test
    fun listenNowAlbumNowPlayingAndBack() {
        graph.openSampleMusic("home")
        assertEquals(Screen.MUSIC, graph.screen)
        val page = graph.music.page
        assertEquals("Top Songs in Australia", page.rows.first().title)
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.ROWS, page.area)
        // a song plays from its row and Now Playing opens
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        val player = graph.music.player
        assertEquals("ss1", player.now!!.id)
        // the row's other ten songs come next, then autoplay's songs like it (Up Next keeps itself filled)
        assertEquals((2 until 12).map { "ss$it" }, player.queue.upNext.take(10).map { it.id })
        assertTrue(player.queue.upNext.size > 10)
        // Up Next from the bottom row, then a song of it
        val np = graph.music.nowPlaying
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.RIGHT)
        // the screensaver button (between Lyrics and Stop, as the skin's): the music screensaver lies over everything;
        // any key closes it and does nothing else
        assertEquals(NowPlayingModel.Focus.SAVER, np.focus)
        assertTrue(player.playing)
        graph.onKey(Nav.OK)
        assertTrue(graph.musicSaver.open)
        graph.onKey(Nav.RIGHT)
        assertFalse(graph.musicSaver.open)
        assertEquals(NowPlayingModel.Focus.SAVER, np.focus)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.RIGHT)
        assertEquals(NowPlayingModel.Focus.QUEUE, np.focus)
        graph.onKey(Nav.OK)
        assertEquals("queue", np.mode)
        graph.onKey(Nav.DOWN)
        assertEquals(NowPlayingModel.Focus.LIST, np.focus)
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)
        assertEquals("ss3", player.now!!.id)
        // Back leaves Up Next, then the page
        graph.onKey(Nav.BACK)
        assertEquals("", np.mode)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        // an album from the next row
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)
        assertEquals(Screen.ALBUM, graph.screen)
        assertEquals(11, graph.music.album.tracks.size)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)                              // Shuffle
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        assertTrue(player.queue.shuffled)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.ALBUM, graph.screen)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        graph.onKey(Nav.LEFT)
        assertEquals(MusicModel.Area.RAIL, page.area)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.HOME, graph.screen)
        // the music plays on after Music closes; a film would stop it
        assertNotNull(player.now)
        graph.music.stopForVideo()
        assertNull(player.now)
    }

    @Test
    fun cardMenusAndTheLibrary() {
        graph.openSampleMusic("home")
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.DOWN)                            // Top Albums
        assertTrue(graph.canHold())
        graph.onHold()
        assertTrue(graph.pop.isOpen)
        assertEquals(listOf("Add to Library", "Go to Aurora Lane"), graph.pop.rows.map { it.words })
        graph.onKey(Nav.OK)
        assertTrue(!graph.pop.isOpen)
        // the album is in the library now: Albums lists it first among the made-up ones' names
        assertTrue(graph.music.page.rows.isNotEmpty())
        graph.onHold()
        assertEquals("Remove from Library", graph.pop.rows.first().words)
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)                              // Go to the artist
        assertEquals("artist", graph.music.page.section)
        assertEquals(listOf("Top Songs", "Albums"), graph.music.page.rows.map { it.title })
        // a song's menu: Play Next adds it after the song that plays
        graph.onKey(Nav.OK)
        val player = graph.music.player
        val before = player.queue.songs.size
        graph.onKey(Nav.BACK)
        graph.onKey(Nav.RIGHT)
        graph.onHold()
        assertEquals("Play Next", graph.pop.rows.first().words)
        graph.onKey(Nav.OK)
        assertEquals(before + 1, player.queue.songs.size)
        assertEquals(MusicKind.TRACK, player.queue.upNext.first().kind)
    }

    @Test
    fun playlistsStartWithImportAPlaylist() {
        // Trung's music list (21 Dec 2026), the third: bring a playlist in from a Spotify, YouTube or Deezer link
        graph.openSampleMusic("playlists")
        val page = graph.music.page
        assertEquals(MusicModel.IMPORT, page.grid.first())
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.GRID, page.area)
        assertFalse(graph.canHold())                     // nothing to hold on it
        graph.onKey(Nav.OK)
        assertEquals("Playlist link", graph.keyboard.ask?.title)
        assertEquals(Screen.MUSIC, graph.screen)
        // a link that is none of them: said so, and no playlist made
        graph.keyboard.ask!!.done("https://example.com/not-a-playlist")
        assertEquals("", graph.music.importing)
        assertEquals("That is not a Spotify, YouTube or Deezer playlist link.", graph.music.importNote)
    }
}
