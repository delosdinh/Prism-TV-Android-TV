package com.prismtv.tv

import com.prismtv.core.music.ArtistPage
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicRow
import com.prismtv.core.music.SampleMusic
import com.prismtv.tv.music.MusicModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Kodi skin's 0.99.144 on the Music page (his test of 0.99.143: "the music video page seems to be locked at 9
 * titles", "with the spacing between the rows maybe reduce it a little").
 */
class MusicVideoRowsPageTest {
    private val asked = ArrayList<String>()
    private var left = 2

    private fun page(rows: List<MusicRow>) = MusicModel(
        homeRows = { rows },
        merged = { _, _ -> emptyList() },
        history = { emptyList() },
        artistPage = { ArtistPage(emptyList()) },
        browse = { emptyList() },
        search = { com.prismtv.core.music.Found() },
        emptyHome = { "" },
        type = {},
        openAlbum = {},
        playSongs = { _, _ -> },
        openNowPlaying = { false },
        menu = { _, _, _ -> },
        close = {},
        background = { runBlocking { it() } },
        videoRows = { rows },
        rowHasMore = { title -> title.endsWith(" on YouTube") && left > 0 },
        rowMore = { title, have ->
            asked += title
            left--
            (have.size until have.size + 12).map(SampleMusic::video)
        },
    )

    @Test
    fun aYouTubeRowLoadsItsNextVideosNearItsEndAndTheFocusStays() {
        val rows = SampleMusic.videoRows("Aurora Lane")
        val page = page(rows)
        page.open("videos")
        page.onKey(Nav.RIGHT)
        assertEquals(MusicModel.Area.ROWS, page.area)
        assertEquals("Aurora Lane on YouTube", page.rows[0].title)
        // 24 cards: nothing asked until the focus comes within 8 of the end
        repeat(14) { page.onKey(Nav.RIGHT) }
        assertEquals(14, page.cardAt[0])
        assertTrue(asked.isEmpty())
        page.onKey(Nav.RIGHT)
        assertEquals(listOf("Aurora Lane on YouTube"), asked)
        assertEquals(36, page.rows[0].items.size)
        assertEquals(15, page.cardAt[0])
        // the next ask only near the new end; at the last page nothing more is asked
        repeat(12) { page.onKey(Nav.RIGHT) }
        assertEquals(2, asked.size)
        assertEquals(48, page.rows[0].items.size)
        repeat(20) { page.onKey(Nav.RIGHT) }
        assertEquals(2, asked.size)
    }

    @Test
    fun rowsOfWideCardsStandCloserToTheNextRowButNotTheLast() {
        val song = MusicItem("catalog", MusicKind.TRACK, "s1", title = "Song")
        val video = SampleMusic.video(1)
        val wide = MusicRow("Videos", listOf(video, video.copy(id = "v2")))
        val square = MusicRow("Songs", listOf(song))
        val mixed = MusicRow("Mixed", listOf(song, video))
        val tops = MusicModel.rowTops(listOf(wide, square, mixed, wide))
        assertEquals(listOf(0f, 160.5f, 380.5f, 600.5f, 816.5f), tops)
        // the last row is a row's whole height
        assertEquals(MusicModel.ROW_H, tops[4] - tops[3])
        // album rows scroll as before: a row at a time, the last two together at the top
        val albums = MusicModel.rowTops(List(4) { square })
        assertEquals(0f, MusicModel.rowsScroll(albums, 0))
        assertEquals(220f, MusicModel.rowsScroll(albums, 1))
        assertEquals(440f, MusicModel.rowsScroll(albums, 2))
        // wide rows: never past the last row's foot at the window's bottom
        val videos = MusicModel.rowTops(List(5) { wide })
        assertEquals(160.5f, MusicModel.rowsScroll(videos, 1))
        assertEquals(4 * 160.5f + MusicModel.ROW_H - MusicModel.ROWS_VIEW, MusicModel.rowsScroll(videos, 3))
    }
}
