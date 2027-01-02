package com.prismtv.tv

import com.prismtv.core.photos.SamplePhotos
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.photos.PhotosModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotosModelTest {
    private var closed = 0

    private fun model(empty: Boolean = false) = PhotosModel(
        FocusMotion(),
        library = { if (empty) emptyList() else SamplePhotos.library() },
        albums = { SamplePhotos.albums() },
        album = { SamplePhotos.album(it) },
        say = {},
        close = { closed++ },
        background = { f -> runBlocking { f() } },
    ).also { it.open() }

    @Test
    fun libraryGridViewerAndSlideshow() {
        val m = model()
        assertEquals(PhotosModel.Area.GRID, m.area)
        assertEquals("November 2026", m.heading)
        assertEquals("44 photos", m.sub)
        // a row goes round; Down moves a row and scrolls past four
        m.onKey(Nav.LEFT)
        assertEquals(7, m.at)
        repeat(5) { m.onKey(Nav.DOWN) }
        assertEquals(43, m.at)                                   // the last row is short: its last photo
        assertEquals(2, m.firstRow)
        assertEquals("June 2026", m.heading)
        m.onKey(Nav.OK)
        assertTrue(m.viewing)
        assertEquals("44 of 44", m.viewCount)
        assertEquals(0, m.viewWay)                               // a photo opened cross-fades
        m.onKey(Nav.RIGHT)
        assertEquals("1 of 44", m.viewCount)
        assertEquals(1, m.viewWay)                               // Right pushes the next one in from the right
        m.onKey(Nav.LEFT)
        assertEquals(-1, m.viewWay)
        m.onKey(Nav.RIGHT)
        m.onKey(Nav.OK)
        assertTrue(m.slideshow)
        m.slide()
        assertEquals("2 of 44", m.viewCount)
        assertEquals(0, m.viewWay)                               // the slideshow cross-fades
        m.onKey(Nav.BACK)
        assertFalse(m.viewing)
        assertEquals(1, m.at)
        assertEquals(0, m.firstRow)
        // Up from the top row: the tabs; Right opens Albums
        m.onKey(Nav.UP)
        assertEquals(PhotosModel.Area.TABS, m.area)
        m.onKey(Nav.RIGHT)
        assertEquals(PhotosModel.Section.ALBUMS, m.section)
        // six made-up albums, then the box's three made-up folders
        assertEquals("9 albums", m.sub)
        m.onKey(Nav.DOWN)
        m.onKey(Nav.OK)
        assertEquals(PhotosModel.Section.ALBUM, m.section)
        assertEquals("Summer by the sea", m.openAlbum!!.title)
        m.onKey(Nav.BACK)
        assertEquals(PhotosModel.Section.ALBUMS, m.section)
        m.onKey(Nav.BACK)
        m.onKey(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun noPhotosPutsTheFocusOnTheTabs() {
        val m = model(empty = true)
        assertEquals(PhotosModel.NO_PHOTOS, m.empty)
        assertEquals(PhotosModel.Area.TABS, m.area)
        assertEquals(0, m.tabAt)
    }
}
