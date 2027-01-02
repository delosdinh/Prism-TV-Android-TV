package com.prismtv.tv.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.photos.Photo
import com.prismtv.core.photos.Photos
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/**
 * The Photos page (the add-on's photos.PhotosWindow and PhotoView, the skin's prismtv-photos.xml): Library, every
 * photo newest first in a grid of squares with the month of the photo in focus at the top; Albums, the sources'
 * albums. OK on a photo shows it on the whole screen: Left / Right go through them, OK starts or stops the
 * slideshow, Up or Down shows its date again, Back returns to the grid.
 */
class PhotosModel(
    private val motion: FocusMotion,
    private val library: suspend () -> List<Photo>,
    private val albums: suspend () -> List<Photo>,
    private val album: suspend (Photo) -> List<Photo>,
    private val say: (String) -> Unit,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
) {
    enum class Section { LIBRARY, ALBUMS, ALBUM }
    enum class Area { TABS, GRID }

    var section by mutableStateOf(Section.LIBRARY)
        private set
    var area by mutableStateOf(Area.GRID)
        private set

    /** The tab in focus: 0 Library, 1 Albums. */
    var tabAt by mutableIntStateOf(0)
        private set
    var items by mutableStateOf<List<Photo>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var empty by mutableStateOf("")
        private set
    var at by mutableIntStateOf(0)
        private set

    /** The grid's first row on the screen. */
    var firstRow by mutableIntStateOf(0)
        private set

    /** The album open (Section.ALBUM). */
    var openAlbum by mutableStateOf<Photo?>(null)
        private set

    /** A photo on the whole screen: which, and whether the slideshow runs. */
    var viewing by mutableStateOf(false)
        private set
    var viewAt by mutableIntStateOf(0)
        private set
    var slideshow by mutableStateOf(false)
        private set

    /**
     * How the next photo comes in: 1 or -1 after Right or Left, pushed in from that side as Home's pictures turn (Trung,
     * 21 Dec 2026: "consistency please"); 0 (a cross-fade) for the slideshow and a photo opened.
     */
    var viewWay by mutableIntStateOf(0)
        private set

    /** Counts the times its date and place should show again (for three seconds). */
    var infoTick by mutableIntStateOf(0)
        private set

    private var token = 0

    /** The tab of the section shown (an album is Albums'). */
    val sectionTab: Int get() = if (section == Section.LIBRARY) 0 else 1

    /** The page's heading: the month of the photo in focus, "Albums", or the album's name. */
    val heading: String
        get() = when (section) {
            Section.ALBUMS -> "Albums"
            else -> items.getOrNull(at)?.let { Photos.monthOf(it.date) }?.ifEmpty { null }
                ?: openAlbum?.title ?: "Photos"
        }

    val sub: String
        get() {
            val n = items.size
            return when (section) {
                Section.ALBUMS -> "$n album${if (n == 1) "" else "s"}"
                Section.ALBUM -> "${openAlbum?.title.orEmpty()} · $n photo${if (n == 1) "" else "s"}"
                Section.LIBRARY -> "$n photo${if (n == 1) "" else "s"}"
            }
        }

    /** The photos of the grid shown (an album's or the library's), for the whole-screen view. */
    private val photos: List<Photo> get() = items.filter { !it.album }

    val viewed: Photo? get() = photos.getOrNull(viewAt)

    val viewCount: String get() = if (photos.isEmpty()) "" else "${viewAt + 1} of ${photos.size}"

    fun open() {
        viewing = false
        slideshow = false
        area = Area.GRID
        tabAt = 0
        load(Section.LIBRARY)
    }

    private fun load(s: Section, a: Photo? = null) {
        section = s
        openAlbum = a
        val ask = ++token
        loading = true
        empty = ""
        items = emptyList()
        at = 0
        firstRow = 0
        background {
            val found = try {
                when (s) {
                    Section.LIBRARY -> library()
                    Section.ALBUMS -> albums()
                    Section.ALBUM -> album(a!!)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (ask != token) return@background
            items = found
            loading = false
            empty = when {
                found.isNotEmpty() -> ""
                s == Section.LIBRARY -> NO_PHOTOS
                else -> "Nothing here."
            }
            // an empty grid can't hold the focus: the section's tab has it (the add-on's F-049)
            if (found.isEmpty()) {
                area = Area.TABS
                tabAt = sectionTab
            }
        }
    }

    fun onKey(k: Nav): Boolean {
        if (viewing) return viewKey(k)
        when (area) {
            Area.TABS -> tabsKey(k)
            Area.GRID -> gridKey(k)
        }
        return true
    }

    private fun tabsKey(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                // two tabs: either key goes to the other (the rail's rule)
                tabAt = 1 - tabAt
                motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                if (tabAt != sectionTab || section == Section.ALBUM) load(if (tabAt == 0) Section.LIBRARY else Section.ALBUMS)
            }
            Nav.DOWN -> if (items.isNotEmpty()) {
                area = Area.GRID
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> {
                if (tabAt != sectionTab || section == Section.ALBUM) load(if (tabAt == 0) Section.LIBRARY else Section.ALBUMS)
                if (items.isNotEmpty()) area = Area.GRID
            }
            Nav.UP -> motion.bumped(0f, -1f)
            Nav.BACK -> close()
            else -> Unit
        }
    }

    private fun gridKey(k: Nav) {
        val n = items.size
        if (n == 0) {
            if (k == Nav.BACK) close()
            return
        }
        val col = at % COLUMNS
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                val way = if (k == Nav.LEFT) -1 else 1
                val rowStart = at - col
                val rowSize = minOf(COLUMNS, n - rowStart)
                if (rowSize > 1) {
                    // a row goes round at its ends
                    at = rowStart + (col + way + rowSize) % rowSize
                    motion.moved(way.toFloat(), 0f)
                } else {
                    motion.bumped(way.toFloat(), 0f)
                }
            }
            Nav.UP -> if (at >= COLUMNS) {
                at -= COLUMNS
                scroll()
                motion.moved(0f, -1f)
            } else {
                area = Area.TABS
                tabAt = sectionTab
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> {
                val below = at + COLUMNS
                val lastRow = (n - 1) / COLUMNS
                if (at / COLUMNS < lastRow) {
                    at = minOf(below, n - 1)
                    scroll()
                    motion.moved(0f, 1f)
                } else {
                    motion.bumped(0f, 1f)
                }
            }
            Nav.OK -> press(items[at])
            Nav.BACK -> if (section == Section.ALBUM) {
                load(Section.ALBUMS)
                area = Area.GRID
            } else {
                area = Area.TABS
                tabAt = sectionTab
            }
            else -> Unit
        }
    }

    private fun scroll() {
        val row = at / COLUMNS
        if (row < firstRow) firstRow = row
        if (row > firstRow + ROWS - 1) firstRow = row - ROWS + 1
    }

    private fun press(p: Photo) {
        if (p.album) {
            load(Section.ALBUM, p)
            return
        }
        viewAt = photos.indexOf(p).coerceAtLeast(0)
        viewWay = 0
        viewing = true
        slideshow = false
        infoTick++
    }

    private fun viewKey(k: Nav): Boolean {
        val n = photos.size
        when (k) {
            Nav.LEFT, Nav.RIGHT -> if (n > 0) {
                val way = if (k == Nav.LEFT) -1 else 1
                viewAt = (viewAt + way + n) % n
                viewWay = way
                infoTick++
            }
            Nav.UP, Nav.DOWN -> infoTick++
            Nav.OK, Nav.PLAY_PAUSE -> {
                slideshow = !slideshow
                if (slideshow) say("Slideshow")
            }
            Nav.BACK -> {
                slideshow = false
                viewing = false
                // the grid's focus on the photo last shown
                photos.getOrNull(viewAt)?.let { p -> at = items.indexOf(p).coerceAtLeast(0) }
                scroll()
            }
            else -> Unit
        }
        return true
    }

    /** The slideshow's next photo (every five seconds while it runs). */
    fun slide() {
        val n = photos.size
        if (!viewing || !slideshow || n == 0) return
        viewAt = (viewAt + 1) % n
        viewWay = 0
        infoTick++
    }

    companion object {
        /** The skin's panel: squares 214 px apart across 1720 px, 920 px high. */
        const val COLUMNS = 8
        const val ROWS = 4

        const val NO_PHOTOS = "No photos yet. Put photos on the box or a USB drive, or sign in to Plex, Jellyfin or Emby in Settings › Accounts, and choose which of them in Settings › Media › Photo sources."
    }
}
