package com.prismtv.tv

import com.prismtv.core.music.ArtistPage
import com.prismtv.core.music.Found
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicRow
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.music.MusicModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Trung, 28 Dec 2026: after a search, or an artist opened, the first card has the focus (not the search or the rail). */
class MusicFocusTest {
    private val artist = MusicItem("catalog", MusicKind.ARTIST, "a1", title = "Daft Punk")
    private val song = MusicItem("catalog", MusicKind.TRACK, "s1", title = "Get Lucky", artist = "Daft Punk")
    private var ask: TextAsk? = null
    private val page = MusicModel(
        homeRows = { listOf(MusicRow("Top Songs", listOf(song))) },
        merged = { _, _ -> emptyList() },
        history = { emptyList() },
        artistPage = { ArtistPage(top = listOf(song)) },
        browse = { emptyList() },
        search = { q -> if (q == "nothing") Found() else Found(emptyList(), listOf(artist), emptyList(), listOf(song)) },
        emptyHome = { "" },
        type = { ask = it },
        openAlbum = {},
        playSongs = { _, _ -> },
        openNowPlaying = { false },
        menu = { _, _, _ -> },
        close = {},
        background = { runBlocking { it() } },
    )

    @Test
    fun aSearchsResultsTakeTheFocus() {
        page.open("home")
        page.onKey(Nav.RIGHT)
        page.onKey(Nav.UP)
        assertEquals(MusicModel.Area.SEARCH, page.area)
        page.onKey(Nav.OK)
        ask!!.done("daft punk")
        assertEquals("search", page.section)
        assertEquals(MusicModel.Area.ROWS, page.area)
        assertEquals(0, page.rowAt)
        // nothing found: the focus stays on the search, to search again
        page.onKey(Nav.UP)
        page.onKey(Nav.OK)
        ask!!.done("nothing")
        assertEquals(MusicModel.Area.SEARCH, page.area)
    }

    @Test
    fun anArtistPickedFromTheKeyboardsResultsOpensOnItsFirstSong() {
        page.open("home")
        page.onKey(Nav.RIGHT)
        page.onKey(Nav.UP)
        page.onKey(Nav.OK)
        ask!!.pick(com.prismtv.tv.keyboard.PreviewCard(artist.title, item = artist), "daft")
        assertEquals("artist", page.section)
        assertEquals(MusicModel.Area.ROWS, page.area)
        assertEquals(song, page.focused()?.first)
    }

    @Test
    fun anArtistOpenedFromTheResultsOpensOnItsFirstSong() {
        page.open("home")
        page.onKey(Nav.RIGHT)
        page.onKey(Nav.UP)
        page.onKey(Nav.OK)
        ask!!.done("daft punk")
        // Songs first, then Artists: Down to the artist, OK
        page.onKey(Nav.DOWN)
        assertEquals(artist, page.focused()?.first)
        page.onKey(Nav.OK)
        assertEquals("artist", page.section)
        assertEquals(MusicModel.Area.ROWS, page.area)
        assertEquals(song, page.focused()?.first)
    }
}
