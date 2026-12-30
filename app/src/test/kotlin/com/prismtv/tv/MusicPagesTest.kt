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

    // pause: the music waits (a song that never starts, the stream's length for its lyrics) take no time here
    private val graph = AppGraph(SettingsStore(MemoryBackend()), FakePlatform(), minutesNow = { 12 * 60 }, clockMs = { 1_000_000L }, pause = {})

    @Test
    fun aSongPressedOnTheMusicPagePlaysInItsSideBar() {
        // Trung's pick, 22 Dec 2026 ("Stay on the page"): a song pressed on the Music page plays in Now Playing's side
        // bar and the page stays, its focus where it was (Kodi opens Now Playing full screen)
        graph.openSampleMusic("home")
        val page = graph.music.page
        assertFalse(page.side)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertEquals(Screen.MUSIC, graph.screen)
        assertEquals("ss1", graph.music.player.now!!.id)
        assertTrue(page.side)
        assertEquals(4, page.cardsShown)
        assertEquals(MusicModel.Area.ROWS, page.area)
        assertEquals(1, page.cardAt[0])
        // another song there changes the song and stays too
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertEquals(Screen.MUSIC, graph.screen)
        assertEquals("ss2", graph.music.player.now!!.id)
    }

    @Test
    fun theLyricsAreTranslatedInTheLanguagePickedInNowPlayingsMore() {
        // Trung, 29 Dec 2026 ("Lyrics translation"), as the Kodi add-on's 0.99.141: off to start, picked in more ›
        // Translate Lyrics… or in Settings › Music
        graph.openSampleMusic("lyrics")
        val np = graph.music.nowPlaying
        assertTrue(np.lyrics!!.lines.isNotEmpty())
        assertEquals(emptyList<String>(), np.said)
        fun pick(row: String) = graph.pop.rows.first { it.words == row }.also { r -> while (graph.pop.rows[graph.pop.at] != r) graph.onKey(Nav.DOWN); graph.onKey(Nav.OK) }
        while (np.focus != com.prismtv.tv.music.NowPlayingModel.Focus.MORE) graph.onKey(Nav.UP)
        graph.onKey(Nav.OK)
        pick("Translate Lyrics…")
        assertEquals(0, graph.pop.at)
        pick("Vietnamese")
        assertEquals("vi", graph.store["lyrics_translate"])
        assertEquals(np.lyrics!!.lines.size, np.said.size)
        assertEquals("Ngoài kia, nơi ánh đèn thành phố nhạt dần", np.said[0])
        // a pause has none
        assertEquals("", np.said[2])
        // no answer for that language here: none is shown, and Off takes them away
        graph.store["lyrics_translate"] = "off"
        np.languageChanged()
        assertEquals(emptyList<String>(), np.said)
    }

    @Test
    fun lyricsWithNoTimesShowEachLineAndItsTranslationUnderIt() {
        graph.openSampleMusic("nowplaying")
        var language = "vi"
        var answers = true
        var told = 0
        val np = com.prismtv.tv.music.NowPlayingModel(
            graph.music.player, lyricsOf = { _, _ -> com.prismtv.core.music.LyricsFound(plain = "One\n\nOh, oh\nTwo") }, autoplay = { false }, setAutoplay = {}, more = {}, close = {},
            background = { kotlinx.coroutines.runBlocking { it() } }, pause = {}, languageOf = { language },
            saidOf = { l, to -> if (answers) l.map { if (it == "One" || it == "Two") "$to $it" else "" } else null },
        )
        np.open("lyrics")
        assertEquals(listOf("One" to false, "vi One" to true, "" to false, "Oh, oh" to false, "Two" to false, "vi Two" to true), np.plainLines)
        assertTrue(np.ownWords)
        // another language, and one the translator does not answer for: the words alone, and it says so
        language = "de"
        np.languageChanged { told++ }
        assertEquals("de One" to true, np.plainLines[1])
        answers = false
        language = "fr"
        np.languageChanged { told++ }
        assertEquals(listOf("One", "", "Oh, oh", "Two"), np.plainLines.map { it.first })
        assertEquals(1, told)
    }

    @Test
    fun theSideBarFoldsIntoAPillBesideSearchAndBack() {
        // Trung, 28 Dec 2026 ("a button somewhere in the windowed now playing to hide/expand the panel"), as Kodi
        // 0.99.139: Up from the cover is hide; folded, the cards have the whole width and a pill right of Search
        // shows the song; OK on it opens the side bar again
        graph.openSampleMusic("home")
        val page = graph.music.page
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertTrue(page.side)
        graph.onKey(Nav.UP)
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Side.COVER, page.sideAt)
        graph.onKey(Nav.UP)
        assertEquals(MusicModel.Side.HIDE, page.sideAt)
        graph.onKey(Nav.OK)
        assertFalse(page.side)
        assertTrue(page.pill)
        assertEquals(MusicModel.Area.PILL, page.area)
        assertEquals(5, page.cardsShown)
        // Left to Search, Right back to the pill, Down to the cards (Right at a row's end no longer reaches a side bar)
        graph.onKey(Nav.LEFT)
        assertEquals(MusicModel.Area.SEARCH, page.area)
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.PILL, page.area)
        graph.onKey(Nav.OK)
        assertTrue(page.side)
        assertFalse(page.pill)
        assertEquals(MusicModel.Area.SIDE, page.area)
        assertEquals(MusicModel.Side.COVER, page.sideAt)
        // the hide button: Down to the cover, Left to Search
        graph.onKey(Nav.UP)
        graph.onKey(Nav.LEFT)
        assertEquals(MusicModel.Area.SEARCH, page.area)
    }

    @Test
    fun theSideBarsUpNextSongsPlayAndHaveTheirMenu() {
        // Trung, 29 Dec 2026 ("In the side panel music, currently cannot dismiss or interact with the up next songs"),
        // as the Kodi skin's 0.99.140: Down from the buttons to the first song, Down again to the second; OK plays one
        // now; a hold opens Now Playing's Up Next menu (Play Now, Move, Remove from Up Next, Like)
        graph.openSampleMusic("home")
        val page = graph.music.page
        val player = graph.music.player
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        graph.onKey(Nav.UP)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.DOWN)
        assertEquals(MusicModel.Side.PLAY, page.sideAt)
        graph.onKey(Nav.DOWN)
        assertEquals(MusicModel.Side.UP, page.sideAt)
        assertEquals(0, page.sideUp)
        graph.onKey(Nav.DOWN)
        assertEquals(1, page.sideUp)
        val second = player.queue.upNext[1]
        graph.onKey(Nav.OK)
        assertEquals(second.key, player.now!!.key)
        assertEquals(Screen.MUSIC, graph.screen)
        // a hold on the first song: its menu, the song's own words (Like, not Add to Library)
        graph.onKey(Nav.UP)
        assertEquals(MusicModel.Side.UP, page.sideAt)
        assertEquals(0, page.sideUp)
        assertTrue(graph.canHold())
        val first = player.queue.upNext[0]
        graph.onHold()
        val words = graph.pop.rows.map { it.words }
        assertEquals(listOf("Play Now", "Move Down", "Remove from Up Next", "Like"), words.take(4))
        // Remove from Up Next: gone, the focus on the song that took its place
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)
        assertFalse(player.queue.upNext.any { it.key == first.key })
        assertEquals(MusicModel.Side.UP, page.sideAt)
        assertEquals(0, page.sideUp)
        // Up to Play, Left from a song back to the cards
        graph.onKey(Nav.UP)
        assertEquals(MusicModel.Side.PLAY, page.sideAt)
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.LEFT)
        assertEquals(MusicModel.Area.ROWS, page.area)
    }

    @Test
    fun theSideBarsUpNextScrollsThroughEverySongToCome() {
        // the Kodi skin's 0.99.143 (his test of 0.99.142): the side bar's Up Next is one list of every song still to
        // come, as Now Playing's, two in view; it scrolls a song at a time as the focus moves past them
        graph.openSampleMusic("home")
        val page = graph.music.page
        val player = graph.music.player
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        graph.onKey(Nav.UP)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.DOWN)
        val n = player.queue.upNext.size
        assertTrue("the made-up queue has more than two songs to come", n > 2)
        graph.onKey(Nav.DOWN)
        assertEquals(0, page.sideUp)
        assertEquals(0, page.sideUpTop)
        graph.onKey(Nav.DOWN)
        assertEquals(1, page.sideUp)
        assertEquals(0, page.sideUpTop)
        graph.onKey(Nav.DOWN)
        assertEquals(2, page.sideUp)
        assertEquals(1, page.sideUpTop)
        // to the last song and no further
        repeat(n + 3) { graph.onKey(Nav.DOWN) }
        assertEquals(n - 1, page.sideUp)
        assertEquals(n - 2, page.sideUpTop)
        // back up: the list scrolls back once the focus passes its top; from the first song Up goes to Play
        graph.onKey(Nav.UP)
        assertEquals(n - 2, page.sideUp)
        assertEquals(n - 2, page.sideUpTop)
        graph.onKey(Nav.UP)
        assertEquals(n - 3, page.sideUp)
        assertEquals(n - 3, page.sideUpTop)
        repeat(n - 3) { graph.onKey(Nav.UP) }
        assertEquals(0, page.sideUp)
        assertEquals(0, page.sideUpTop)
        graph.onKey(Nav.UP)
        assertEquals(MusicModel.Side.PLAY, page.sideAt)
        // OK on a song deep in the list plays it; the songs after it stay, the focus kept on a song in view
        repeat(3) { graph.onKey(Nav.DOWN) }
        val third = player.queue.upNext[2]
        assertEquals(2, page.sideUp)
        graph.onKey(Nav.OK)
        assertEquals(third.key, player.now!!.key)
        assertEquals(MusicModel.Side.UP, page.sideAt)
        assertTrue(page.sideUp < player.queue.upNext.size)
        assertTrue(page.sideUp - page.sideUpTop in 0..1)
    }

    @Test
    fun aSongIsLikedAndTheRestAddedToTheLibrary() {
        // his "Like" for songs (the Kodi skin's 0.99.140): songs say Like / Remove from Liked Songs; albums, artists and
        // playlists keep Add to Library
        graph.openSampleMusic("home")
        graph.onKey(Nav.RIGHT)
        graph.onHold()
        assertTrue("Like" in graph.pop.rows.map { it.words })
        assertEquals("favorite", graph.pop.rows.first { it.words == "Like" }.symbol)
        val at = graph.pop.rows.indexOfFirst { it.words == "Like" }
        repeat(at) { graph.onKey(Nav.DOWN) }
        graph.onKey(Nav.OK)
        assertEquals("Added to Liked Songs", graph.notice)
        graph.onHold()
        assertTrue("Remove from Liked Songs" in graph.pop.rows.map { it.words })
        assertTrue(graph.pop.rows.first { it.words == "Remove from Liked Songs" }.red)
    }

    @Test
    fun songsFromThePhoneOpenNowPlayingWithoutTheSideBarFlashing() {
        // Now Playing opens over the Music page; the side bar comes only once the page is in front again (music_window:
        // _side_check after _over), so it does not float in while Now Playing opens
        graph.openSampleMusic("home")
        val page = graph.music.page
        val songs = page.rows.first().items.filter { it.isTrack }
        assertTrue(graph.music.playFromPhone(songs, 0, false))
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        assertFalse(page.side)
        assertEquals(5, page.cardsShown)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        assertTrue(page.side)
        assertEquals(4, page.cardsShown)
    }

    @Test
    fun listenNowAlbumNowPlayingAndBack() {
        graph.openSampleMusic("home")
        assertEquals(Screen.MUSIC, graph.screen)
        val page = graph.music.page
        assertEquals("Top Songs in Australia", page.rows.first().title)
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.ROWS, page.area)
        // a song plays from its row in the side bar; its cover opens Now Playing
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        assertEquals(Screen.MUSIC, graph.screen)
        graph.onKey(Nav.UP)
        assertEquals(MusicModel.Area.SEARCH, page.area)
        graph.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.SIDE, page.area)
        assertEquals(MusicModel.Side.COVER, page.sideAt)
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
        // Down from the controls lands on Stop (Trung, 29 Dec 2026)
        assertEquals(NowPlayingModel.Focus.STOP, np.focus)
        graph.onKey(Nav.LEFT)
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
        // Down from Up Next's last song: Stop, as from the controls (the Kodi skin's 0.99.140)
        repeat(player.queue.upNext.size + 1) { graph.onKey(Nav.DOWN) }
        assertEquals(NowPlayingModel.Focus.STOP, np.focus)
        // Back leaves Up Next, then the page
        graph.onKey(Nav.BACK)
        assertEquals("", np.mode)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        // Left from the side bar's cover is the cards again; an album from the next row
        graph.onKey(Nav.LEFT)
        assertEquals(MusicModel.Area.ROWS, page.area)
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
        // Back while music plays: the side bar's Play first, then out to Home (Trung, 29 Dec 2026; the Kodi skin's
        // 0.99.140)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.MUSIC, graph.screen)
        assertEquals(MusicModel.Area.SIDE, page.area)
        assertEquals(MusicModel.Side.PLAY, page.sideAt)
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
        // (Kodi 0.99.143) the artist's music videos after its own rows, as the search has them
        assertEquals(listOf("Top Songs", "Albums", "Music Videos"), graph.music.page.rows.map { it.title })
        // a song's menu: Play Next adds it after the song that plays
        graph.onKey(Nav.OK)
        val player = graph.music.player
        val before = player.queue.songs.size
        // Back with the song playing: the side bar's Play (Trung, 29 Dec 2026); Left twice, the cards again
        graph.onKey(Nav.BACK)
        assertEquals(MusicModel.Area.SIDE, graph.music.page.area)
        graph.onKey(Nav.LEFT)
        graph.onKey(Nav.LEFT)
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
