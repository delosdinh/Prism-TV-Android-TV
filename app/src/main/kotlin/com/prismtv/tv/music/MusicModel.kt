package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.ArtistPage
import com.prismtv.core.music.Found
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicRow
import com.prismtv.tv.Nav
import com.prismtv.tv.keyboard.PreviewCard
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.delay

/**
 * The Music page (the add-on's music_window.MusicWindow, the skin's prismtv-music.xml): a glass rail down the left
 * (Listen Now, Albums, Artists, Playlists, Recently Played, Now Playing), Search Music on top, rows of square cards
 * (Listen Now, Recently Played, an artist, a genre or mood, search) or a grid of five across (Albums, Artists,
 * Playlists). Resting on a rail button for a moment opens its section; OK on it goes into it at once.
 *
 * While a song plays (or is paused), Now Playing stands down the right as a side bar (0.99.115, his "In music can we
 * have it like a side bar for now playing which can be expanded to full screen"): its cover, the song, the bar,
 * Previous / Play-Pause / Next and the next two songs. The rows and the grid narrow to four cards beside it; Right at a
 * row's end or the grid's edge goes to its Play button, Right from the search to its cover; OK on the cover opens Now
 * Playing on the whole screen.
 */
class MusicModel(
    private val homeRows: suspend (Boolean) -> List<MusicRow>,
    private val merged: suspend (String, Boolean) -> List<MusicItem>,
    private val history: suspend () -> List<MusicRow>,
    private val artistPage: suspend (MusicItem) -> ArtistPage,
    private val browse: suspend (MusicItem) -> List<MusicRow>,
    private val search: suspend (String) -> Found,
    /** What Listen Now says when it has nothing (no sources, or add-ons that give no rows). */
    private val emptyHome: () -> String,
    /** The keyboard, for Search Music (with its results as typed). */
    private val type: (TextAsk) -> Unit,
    private val openAlbum: (MusicItem) -> Unit,
    /** Plays songs from one of them, in the side bar here (the page stays). */
    private val playSongs: (List<MusicItem>, Int) -> Unit,
    /** Now Playing, when music plays; false when none does. */
    private val openNowPlaying: () -> Boolean,
    /** A card's own menu (hold OK): the item, the songs of its row, where it is ("recent" for Recently Played). */
    private val menu: (MusicItem, List<MusicItem>, String) -> Unit,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    /** The music player: Now Playing's side bar shows while it has a song. */
    val player: MusicPlayer? = null,
    /** This page is the one in front (not under Now Playing, an album or another page). */
    private val front: () -> Boolean = { true },
    /** A card that does something rather than open (Import a Playlist at the start of Playlists). */
    private val action: (MusicItem) -> Unit = {},
    /** The Music Videos tab's rows (music.video_rows). */
    private val videoRows: suspend (Boolean) -> List<MusicRow> = { emptyList() },
    /** Music videos play, from one of them ([MusicVideoModel]). */
    private val playVideos: (List<MusicItem>, Int) -> Unit = { _, _ -> },
    /** A song of the side bar's Up Next held (or Menu): its menu, as Now Playing's Up Next has (by its place in Up Next). */
    private val sideSongMenu: (Int) -> Unit = {},
    /**
     * (Kodi 0.99.144) A row of the Music Videos tab that can load more (a YouTube row with pages left), by its title, and
     * its next videos (none it has already).
     */
    private val rowHasMore: (String) -> Boolean = { false },
    private val rowMore: suspend (String, List<MusicItem>) -> List<MusicItem> = { _, _ -> emptyList() },
) {
    enum class Area { RAIL, SEARCH, ROWS, GRID, SIDE, PILL }

    /**
     * The side bar's hide button, its cover, its three buttons and the two songs of its Up Next (the Kodi skin's
     * 0.99.140; Trung, 29 Dec 2026: "In the side panel music, currently cannot dismiss or interact with the up next
     * songs": OK plays one now, a hold opens its menu).
     */
    enum class Side { HIDE, COVER, PREV, PLAY, NEXT, UP }

    data class RailButton(val section: String, val label: String)

    var section by mutableStateOf("home")
        private set
    var query by mutableStateOf("")
        private set

    /** The artist, genre or mood whose page this is. */
    var subject by mutableStateOf<MusicItem?>(null)
        private set

    var rows by mutableStateOf<List<MusicRow>>(emptyList())
        private set
    var grid by mutableStateOf<List<MusicItem>>(emptyList())
        private set
    val isGrid: Boolean get() = grid.isNotEmpty()

    var loading by mutableStateOf(false)
        private set
    var empty by mutableStateOf("")
        private set

    var area by mutableStateOf(Area.RAIL)
        private set
    var railAt by mutableIntStateOf(0)
        private set
    var rowAt by mutableIntStateOf(0)
        private set

    /** Each row keeps its own card in focus and first card shown, as a Kodi list does. */
    val cardAt = mutableStateMapOf<Int, Int>()
    val firstCard = mutableStateMapOf<Int, Int>()

    /** The first row shown (Listen Now's rows scroll a row at a time). */
    var firstRow by mutableIntStateOf(0)
        private set

    var gridAt by mutableIntStateOf(0)
        private set
    var gridFirst by mutableIntStateOf(0)
        private set

    /** The side bar's button in focus (while [area] is [Area.SIDE]). */
    var sideAt by mutableStateOf(Side.PLAY)
        private set

    /**
     * The side bar's Up Next (Kodi 0.99.143, its list 457): one list of every song still to come, as Now Playing's
     * (the queue, autoplay's songs at its end), two in view, scrolling as the focus moves past one. [sideUp]: the song
     * in focus while [sideAt] is [Side.UP]; [sideUpTop]: the first in view.
     */
    var sideUp by mutableIntStateOf(0)
        private set
    var sideUpTop by mutableIntStateOf(0)
        private set

    /**
     * Now Playing down the right: a song plays or is paused. A song pressed here plays in it and the page stays. Under
     * another page the side bar stays as it was when that page opened, so songs sent from the phone open Now Playing
     * without the side bar floating in first; it comes once the page is in front again (music_window: `_side_check`
     * runs after `_over` returns).
     */
    val side: Boolean get() = !folded && playingHere

    private val playingHere: Boolean get() = if (front()) player?.now != null else sideUnder ?: (player?.now != null)

    /**
     * (Kodi 0.99.139; Trung, 28 Dec 2026: "Maybe add a button somewhere in the windowed now playing to hide/expand the
     * panel") The side bar folded away by its hide button: the cards have the whole width again, and the song that
     * plays is a pill right of Search ([pill]); OK on it opens the side bar again. Kept while the app runs (Kodi keeps
     * it on Home until Kodi starts again).
     */
    var folded by mutableStateOf(false)
        private set

    /** The folded side bar's pill right of Search: shown while a song plays and the side bar is folded. */
    val pill: Boolean get() = folded && playingHere

    /** The side bar as it was when a song started here and a page opened over this one; null when none did. */
    private var sideUnder by mutableStateOf<Boolean?>(null)

    /** A song is about to start and Now Playing to open over this page: keep the side bar as it is now under it. */
    fun cover() {
        sideUnder = player?.now != null
    }

    /** The song did not start after all: the side bar follows the player again. */
    fun uncover() {
        sideUnder = null
    }

    /** Cards wholly shown in a row, and the grid's columns: four beside the side bar, else five. */
    val cardsShown: Int get() = if (side) CARDS_SHOWN - 1 else CARDS_SHOWN
    val cols: Int get() = if (side) GRID_COLS - 1 else GRID_COLS

    /** Row [r]'s first card shown, kept so its focused card is in sight when the side bar came or went. */
    fun rowFirst(r: Int): Int {
        val at = cardAt[r] ?: 0
        val first = firstCard[r] ?: 0
        return first.coerceIn((at - cardsShown + 1).coerceAtLeast(0), at)
    }

    /** The grid's first line shown, its focused card's line in sight whatever the number of columns. */
    val gridTop: Int get() {
        val r = gridAt / cols
        return gridFirst.coerceIn((r - GRID_ROWS_SHOWN + 1).coerceAtLeast(0), r)
    }

    private var token = 0
    private var railSeq = 0

    /** The words beside the search: the section, the search, the artist's or genre's name. */
    val sub: String get() = when (section) {
        "search" -> "Results for “$query”"
        "artist", "browse" -> subject?.title.orEmpty()
        else -> HEAD[section].orEmpty()
    }

    /** The rail button lit as the section you are in. */
    val railSection: String get() = when (section) {
        "artist" -> "artists"
        "browse", "search" -> "home"
        else -> section
    }

    fun open(first: String = "home") {
        area = Area.RAIL
        railAt = RAIL.indexOfFirst { it.section == first }.coerceAtLeast(0)
        load(first)
    }

    /**
     * Shows [what]. [into]: the focus goes to the first card once it comes (a search's results, an artist, genre or mood
     * opened; Trung, 28 Dec 2026: "when I search for an artist and shows results, the focus is still on the search bar
     * and not the first item"), unless it was moved meanwhile; with nothing found it stays where it is.
     */
    fun load(what: String, q: String = "", about: MusicItem? = null, fresh: Boolean = false, into: Boolean = false) {
        val asked = area
        section = what
        query = q
        subject = about
        val mine = ++token
        loading = true
        empty = ""
        rows = emptyList()
        grid = emptyList()
        cardAt.clear()
        firstCard.clear()
        rowAt = 0
        firstRow = 0
        gridAt = 0
        gridFirst = 0
        background {
            var shownRows = emptyList<MusicRow>()
            var shownGrid = emptyList<MusicItem>()
            runCatching {
                when (what) {
                    "home" -> shownRows = homeRows(fresh)
                    "albums", "artists", "playlists" -> shownGrid = merged(what, fresh)
                    "recent" -> shownRows = history()
                    "videos" -> shownRows = videoRows(fresh)
                    "artist" -> about?.let { a ->
                        val p = artistPage(a)
                        shownRows = listOfNotNull(
                            p.top.takeIf { it.isNotEmpty() }?.let { MusicRow("Top Songs", it) },
                            p.albums.takeIf { it.isNotEmpty() }?.let { MusicRow("Albums", it) },
                            // (Kodi 0.99.143) as the search has one, after the page's own rows
                            p.videos.takeIf { it.isNotEmpty() }?.let { MusicRow("Music Videos", it) },
                        )
                    }
                    "browse" -> about?.let { shownRows = browse(it) }
                    "search" -> {
                        val f = search(q)
                        shownRows = listOf(
                            MusicRow("Songs", f.tracks), MusicRow("Albums", f.albums), MusicRow("Artists", f.artists),
                            MusicRow("Music Videos", f.videos), MusicRow("Playlists", f.playlists),
                        )
                    }
                }
            }
            if (mine != token) return@background
            rows = shownRows.filter { it.items.isNotEmpty() }.take(MAX_ROWS)
            grid = shownGrid
            loading = false
            empty = if (rows.isNotEmpty() || grid.isNotEmpty()) "" else when (what) {
                "home" -> emptyHome()
                else -> EMPTY[what].orEmpty()
            }
            if (into && area == asked && (isGrid || rows.isNotEmpty())) {
                area = if (isGrid) Area.GRID else Area.ROWS
            } else if (area == Area.ROWS || area == Area.GRID) {
                // the focus was in the old rows: it goes into the new ones (or back to the rail with nothing to show)
                area = if (isGrid) Area.GRID else if (rows.isNotEmpty()) Area.ROWS else Area.RAIL
            }
        }
    }

    /** The focused card and the songs of its row. */
    fun focused(): Pair<MusicItem, List<MusicItem>>? = when (area) {
        Area.GRID -> grid.getOrNull(gridAt)?.let { it to emptyList() }
        Area.ROWS -> rows.getOrNull(rowAt)?.let { r -> r.items.getOrNull(cardAt[rowAt] ?: 0)?.let { it to r.items.filter { t -> t.isTrack } } }
        else -> null
    }

    val canHold: Boolean get() = sideSong() != null || focused()?.first.let { it != null && it.src != ACTION && it.kind != MusicKind.VIDEO }

    /** The song of the side bar's Up Next in focus: its place in Up Next, or null. */
    private fun sideSong(): Int? {
        if (area != Area.SIDE || !side) return null
        if (sideAt != Side.UP) return null
        return sideUp.takeIf { it < (player?.queue?.upNext?.size ?: 0) }
    }

    /**
     * After a song of the side bar's Up Next played, moved or left (music_window._side_song_gone): the focus leaves a
     * place that is empty now, for the last song shown, else Play. [to] is where a moved song went in Up Next.
     */
    fun sideSongsChanged(to: Int? = null) {
        val n = player?.queue?.upNext?.size ?: 0
        if (sideAt == Side.UP) {
            if (to != null) sideUp = to
            if (n < 1) {
                sideAt = Side.PLAY
                sideUp = 0
            } else sideUp = sideUp.coerceIn(0, n - 1)
        }
        sideUpInView(n)
    }

    /** The song in focus kept in view: the list scrolls one song as the focus moves past the two shown. */
    private fun sideUpInView(n: Int) {
        if (sideAt == Side.UP) sideUpTop = sideUpTop.coerceIn((sideUp - (SIDE_UP_SHOWN - 1)).coerceAtLeast(0), sideUp)
        sideUpTop = sideUpTop.coerceIn(0, (n - SIDE_UP_SHOWN).coerceAtLeast(0))
    }

    /** Hold OK: the card's own menu (a song of the side bar's Up Next: its own). */
    fun hold() {
        sideUnder = null
        sideSong()?.let { sideSongMenu(it); return }
        val (m, songs) = focused() ?: return
        if (m.src == ACTION || m.kind == MusicKind.VIDEO) return
        val here = if (section == "recent" || (section == "home" && rows.getOrNull(rowAt)?.title == "Recently Played")) "recent" else ""
        menu(m, songs, here)
    }

    fun onKey(k: Nav): Boolean {
        sideUnder = null
        if (area == Area.SIDE && !side) leaveSide()
        if (area == Area.PILL && !pill) {
            // the song stopped: the pill went
            area = Area.SEARCH
            intoContent()
        }
        // Back while music plays (Trung, 29 Dec 2026: "navigating back ... should first put focus to the now playing
        // panel if it's active (unless it's already at the panel ...). Back again will go back to the hub, keeping
        // whatever is playing"): the side bar's cover first (its pill when folded), then out to Home, the music on
        // (as the Kodi skin's 0.99.140: the side bar's Play)
        if (k == Nav.BACK && (side || pill)) {
            when {
                area == Area.SIDE || area == Area.PILL -> close()
                side -> toSide(Side.PLAY)
                else -> area = Area.PILL
            }
            return true
        }
        when (area) {
            Area.RAIL -> rail(k)
            Area.SEARCH -> when (k) {
                Nav.DOWN -> intoContent()
                Nav.LEFT -> area = Area.RAIL
                // the side bar's cover, or the pill when the side bar is folded (gen_music SEARCH_SIDE)
                Nav.RIGHT -> if (side) toSide(Side.COVER) else if (pill) area = Area.PILL
                Nav.OK -> typeSearch()
                Nav.BACK -> area = Area.RAIL
                else -> Unit
            }
            Area.ROWS -> rowsKey(k)
            Area.GRID -> gridKey(k)
            Area.SIDE -> sideKey(k)
            // the folded side bar's pill: OK opens it again (Left to Search, Down to the cards)
            Area.PILL -> when (k) {
                Nav.OK -> fold(false)
                Nav.LEFT -> area = Area.SEARCH
                Nav.DOWN -> intoContent()
                Nav.BACK -> area = Area.RAIL
                else -> Unit
            }
        }
        return true
    }

    /** The side bar folded into the pill right of Search, or opened out of it, the focus going with it. */
    fun fold(away: Boolean) {
        folded = away
        if (away) area = Area.PILL else toSide(Side.COVER)
    }

    private fun toSide(at: Side) {
        sideAt = at
        area = Area.SIDE
    }

    /** From the side bar (Left, Back, or the song ended): to the cards, else the rail. */
    fun leaveSide() {
        if (area != Area.SIDE) return
        intoContent()
        if (area == Area.SIDE) toRail()
    }

    /**
     * The side bar's keys (gen_music.side_bar): Down from the cover to Play; Left and Right along Previous, Play and
     * Next (Left from Previous, or from the cover, back to the cards); Up from a button to the cover, from the cover to
     * the hide button at the top right (Left from it to Search, Down to the cover); OK on the cover opens Now Playing,
     * on hide folds the side bar into the pill, on a button does what it says. Down from a button to the first song of
     * Up Next in view, Down again along the list, which scrolls past the two shown (Up back, from the first to Play);
     * OK on one plays it now, a hold or Menu opens its menu, Left goes back to the cards (gen_music MS_UP, 0.99.140;
     * one scrolling list since 0.99.143).
     */
    private fun sideKey(k: Nav) {
        val p = player
        sideSongsChanged()
        val ahead = p?.queue?.upNext?.size ?: 0
        when (k) {
            Nav.LEFT -> when (sideAt) {
                Side.HIDE -> area = Area.SEARCH
                Side.COVER, Side.PREV, Side.UP -> leaveSide()
                Side.PLAY -> sideAt = Side.PREV
                Side.NEXT -> sideAt = Side.PLAY
            }
            Nav.RIGHT -> when (sideAt) {
                Side.PREV -> sideAt = Side.PLAY
                Side.PLAY -> sideAt = Side.NEXT
                else -> Unit
            }
            Nav.UP -> when (sideAt) {
                Side.HIDE, Side.COVER -> sideAt = Side.HIDE
                Side.UP -> if (sideUp > 0) sideUp -= 1 else sideAt = Side.PLAY
                else -> sideAt = Side.COVER
            }
            Nav.DOWN -> when (sideAt) {
                Side.HIDE -> sideAt = Side.COVER
                Side.COVER -> sideAt = Side.PLAY
                Side.PREV, Side.PLAY, Side.NEXT -> if (ahead > 0) {
                    sideAt = Side.UP
                    sideUp = sideUpTop
                }
                Side.UP -> if (sideUp + 1 < ahead) sideUp += 1
            }
            Nav.OK -> when (sideAt) {
                Side.HIDE -> fold(true)
                Side.COVER -> openNowPlaying()
                Side.PREV -> p?.previous()
                Side.PLAY -> p?.toggle()
                Side.NEXT -> p?.next()
                Side.UP -> sideSong()?.let { i ->
                    p?.jump(i)
                    sideSongsChanged()
                }
            }
            Nav.MENU -> sideSong()?.let(sideSongMenu)
            Nav.BACK -> leaveSide()
            else -> Unit
        }
        sideUpInView(p?.queue?.upNext?.size ?: 0)
    }

    private fun intoContent() {
        area = when {
            isGrid -> Area.GRID
            rows.isNotEmpty() -> Area.ROWS
            else -> area
        }
    }

    /**
     * Search Music on the keyboard, its results as typed beside the keys (Trung, 21 Dec 2026: "it's not showing any
     * results preview"): songs first, then albums, artists and playlists; their names are offered whole in the chips.
     * OK on one plays the song or opens it, with the results on the page behind; Search shows them all.
     */
    private fun typeSearch() = type(
        TextAsk(
            "Search Music", if (section == "search") query else "", doneLabel = "Search",
            preview = { q -> previewOf(search(q)) },
            recent = com.prismtv.core.keyboard.RecentSearches.MUSIC,
            pick = { card, text ->
                load("search", text, into = true)
                (card.item as? MusicItem)?.let { openItem(it, emptyList()) }
            },
        ) { text ->
            if (text.isNotBlank()) load("search", text.trim(), into = true)
        },
    )

    private fun previewOf(f: Found): List<PreviewCard> =
        (f.tracks.take(4) + f.albums.take(3) + f.artists.take(3) + f.videos.take(2) + f.playlists.take(2)).map { m ->
            val line = when (m.kind) {
                MusicKind.TRACK -> listOf("Song", m.artist).filter { it.isNotEmpty() }.joinToString(" · ")
                MusicKind.VIDEO -> listOf("Music Video", m.artist).filter { it.isNotEmpty() }.joinToString(" · ")
                MusicKind.ALBUM -> listOf("Album", m.artist).filter { it.isNotEmpty() }.joinToString(" · ")
                MusicKind.ARTIST -> "Artist"
                else -> m.line.ifEmpty { "Playlist" }
            }
            PreviewCard(m.title, line, m.art, round = m.round, item = m)
        }

    private fun rail(k: Nav) {
        when (k) {
            Nav.UP, Nav.DOWN -> {
                railAt = (railAt + if (k == Nav.UP) RAIL.size - 1 else 1) % RAIL.size
                val target = RAIL[railAt].section
                if (target == "nowplaying" || target == section) return
                val seq = ++railSeq
                background {
                    delay(RAIL_REST_MS)
                    if (seq == railSeq && area == Area.RAIL && RAIL[railAt].section == target && target != section) load(target)
                }
            }
            Nav.RIGHT -> intoContent()
            Nav.OK -> {
                val target = RAIL[railAt].section
                if (target == "nowplaying") {
                    openNowPlaying()
                    return
                }
                if (target != section || !(rows.isNotEmpty() || grid.isNotEmpty() || loading)) load(target)
                intoContent()
            }
            Nav.BACK -> when (section) {
                "artist" -> { railAt = RAIL.indexOfFirst { it.section == "artists" }; load("artists") }
                "search", "browse" -> { railAt = 0; load("home") }
                else -> close()
            }
            else -> Unit
        }
    }

    private fun toRail() {
        area = Area.RAIL
        railAt = RAIL.indexOfFirst { it.section == railSection }.coerceAtLeast(0)
    }

    private fun rowsKey(k: Nav) {
        val row = rows.getOrNull(rowAt) ?: return toRail()
        val at = cardAt[rowAt] ?: 0
        when (k) {
            Nav.LEFT -> if (at == 0) toRail() else moveCard(at - 1, row.items.size)
            // Left at a row's start is the rail; Right at its end goes round to the first card, or to Now Playing beside it
            Nav.RIGHT -> if (at + 1 < row.items.size) moveCard(at + 1, row.items.size)
                else if (side) toSide(Side.PLAY) else if (row.items.size > 1) moveCard(0, row.items.size)
            Nav.UP -> if (rowAt == 0) area = Area.SEARCH else moveRow(rowAt - 1)
            Nav.DOWN -> if (rowAt + 1 < rows.size) moveRow(rowAt + 1)
            Nav.OK -> openItem(row.items[at], row.items)
            Nav.MENU -> hold()
            Nav.BACK -> toRail()
            Nav.PLAY_PAUSE -> Unit
        }
    }

    private fun moveCard(to: Int, count: Int) {
        val first = rowFirst(rowAt)
        cardAt[rowAt] = to
        firstCard[rowAt] = when {
            to < first -> to
            to > first + cardsShown - 1 -> to - cardsShown + 1
            else -> first
        }.coerceIn(0, maxOf(0, count - 1))
        moreNear(rowAt, to, count)
    }

    /** The rows whose next videos are being asked for, by title (one ask at a time each). */
    private val askingMore = HashSet<String>()

    /**
     * (Kodi 0.99.144, music_window._row_more) Within [MORE_NEAR] cards of a Music Videos row's end, its next videos are
     * added to it (a YouTube row with pages left); the focus stays on its card.
     */
    private fun moreNear(r: Int, at: Int, count: Int) {
        if (section != "videos" || count - 1 - at > MORE_NEAR) return
        val title = rows.getOrNull(r)?.title ?: return
        if (title in askingMore || !rowHasMore(title)) return
        askingMore += title
        val mine = token
        background {
            val have = rows.firstOrNull { it.title == title }?.items.orEmpty()
            val more = runCatching { rowMore(title, have) }.getOrDefault(emptyList())
            askingMore -= title
            if (mine != token || more.isEmpty()) return@background
            rows = rows.map { if (it.title == title) it.copy(items = it.items + more.filter { m -> it.items.none { h -> h.key == m.key } }) else it }
        }
    }

    private fun moveRow(to: Int) {
        rowAt = to
        firstRow = when {
            to < firstRow -> to
            to > firstRow + ROWS_SHOWN - 1 -> to - ROWS_SHOWN + 1
            else -> firstRow
        }
        // a short row (one page of YouTube's) is near its end as soon as it has the focus
        rows.getOrNull(to)?.let { moreNear(to, cardAt[to] ?: 0, it.items.size) }
    }

    private fun gridKey(k: Nav) {
        val cols = cols
        val col = gridAt % cols
        when (k) {
            Nav.LEFT -> if (col == 0) toRail() else moveGrid(gridAt - 1)
            // a grid line goes round to its own first card (Left at the start is the rail), or to Now Playing beside it
            Nav.RIGHT -> if (col + 1 < cols && gridAt + 1 < grid.size) moveGrid(gridAt + 1)
                else if (side) toSide(Side.PLAY) else if (col > 0) moveGrid(gridAt - col)
            Nav.UP -> if (gridAt < cols) area = Area.SEARCH else moveGrid(gridAt - cols)
            Nav.DOWN -> if (gridAt + cols < grid.size) moveGrid(gridAt + cols)
                else if (gridAt / cols < (grid.size - 1) / cols) moveGrid(grid.size - 1)
            Nav.OK -> grid.getOrNull(gridAt)?.let { openItem(it, emptyList()) }
            Nav.MENU -> hold()
            Nav.BACK -> toRail()
            Nav.PLAY_PAUSE -> Unit
        }
    }

    private fun moveGrid(to: Int) {
        val top = gridTop
        gridAt = to
        val r = to / cols
        gridFirst = when {
            r < top -> r
            r > top + GRID_ROWS_SHOWN - 1 -> r - GRID_ROWS_SHOWN + 1
            else -> top
        }
    }

    private fun openItem(m: MusicItem, row: List<MusicItem>) {
        if (m.src == ACTION) return action(m)
        when (m.kind) {
            MusicKind.ARTIST -> load("artist", about = m, into = true)
            MusicKind.GENRE, MusicKind.MOOD -> load("browse", about = m, into = true)
            // the video plays, then YouTube's picks after it (music.start_videos)
            MusicKind.VIDEO -> playVideos(listOf(m), 0)
            MusicKind.TRACK -> {
                // a found song plays on its own and Up Next goes on with songs like it, as Apple Music does
                val songs = if (section == "search") listOf(m) else row.filter { it.isTrack }
                playSongs(songs, songs.indexOfFirst { it.key == m.key }.coerceAtLeast(0))
            }
            else -> openAlbum(m)
        }
    }

    /** An artist's page (Go to the artist from a song's or an album's menu), its songs in focus once they come. */
    fun showArtist(a: MusicItem) {
        railAt = RAIL.indexOfFirst { it.section == "artists" }
        area = Area.ROWS
        load("artist", about = a, into = true)
    }

    /** After a card's menu changed the library: the section read again. */
    fun reload() = load(section, query, subject, fresh = true)

    companion object {
        /** A Music Videos row's next videos are asked for this many cards before its end (Kodi: 8). */
        const val MORE_NEAR = 8

        /** A row of cards: its height and the gap to the next (dp; the skin's 432 px + 8). */
        const val ROW_H = 216f
        const val ROW_GAP = 4f

        /**
         * (Kodi 0.99.144, his "with the spacing between the rows maybe reduce it a little") A row of wide cards only
         * (music videos, genres, moods: 16:9 at the top of the square) is this much closer to the next row (Kodi 119 px),
         * as close as an album row; not the last row.
         */
        const val WIDE_LESS = 59.5f

        /** The rows' window: two album rows (dp); the scroll never goes past the last row's foot at its bottom. */
        const val ROWS_VIEW = 2 * ROW_H + ROW_GAP

        private val WIDE = setOf(MusicKind.GENRE, MusicKind.MOOD, MusicKind.VIDEO)

        fun wideRow(row: MusicRow): Boolean = row.items.isNotEmpty() && row.items.all { it.kind in WIDE }

        /** Each row's top (dp under the first row's), then the rows' whole height. */
        fun rowTops(rows: List<MusicRow>): List<Float> {
            val out = ArrayList<Float>(rows.size + 1)
            var y = 0f
            rows.forEachIndexed { r, row ->
                out += y
                y += if (r == rows.lastIndex) ROW_H else ROW_H + ROW_GAP - if (wideRow(row)) WIDE_LESS else 0f
            }
            out += y
            return out
        }

        /** How far the rows are scrolled with [first] at the top: never past the last row's foot (dp). */
        fun rowsScroll(tops: List<Float>, first: Int): Float {
            if (tops.size < 2) return 0f
            val top = tops[first.coerceIn(0, tops.size - 2)]
            return minOf(top, maxOf(0f, tops.last() - ROWS_VIEW))
        }

        /** The side bar's Up Next: how many songs show at once. */
        const val SIDE_UP_SHOWN = 2

        val RAIL = listOf(
            RailButton("home", "Listen Now"), RailButton("albums", "Albums"), RailButton("artists", "Artists"),
            RailButton("playlists", "Playlists"), RailButton("recent", "Recently Played"),
            // (the add-on's 416, his ask there: a tab of music videos only)
            RailButton("videos", "Music Videos"), RailButton("nowplaying", "Now Playing"),
        )
        val HEAD = mapOf(
            "home" to "Listen Now", "albums" to "Albums", "artists" to "Artists", "playlists" to "Playlists", "recent" to "Recently Played",
            "videos" to "Music Videos",
        )
        val EMPTY = mapOf(
            "albums" to "No albums found in your music sources.",
            "artists" to "No artists found in your music sources.",
            "playlists" to "No playlists in your music sources.",
            "recent" to "Nothing played yet.",
            "videos" to "No music videos yet: Jellyfin and Emby are read, and YouTube for the artist that plays.",
            "search" to "Nothing found.",
            "artist" to "Nothing found for this artist.",
            "browse" to "Nothing found.",
        )
        const val NO_SOURCES = "Nothing to play yet. Put music on the box or a USB drive, or choose where your music comes from in Settings › Media › Music sources (Plex, Jellyfin, Emby, Eclipse add-ons)."
        /** Own sources with nothing for Listen Now, and the charts hidden: no add-on and YouTube off can play them. */
        const val NO_CATALOGUE = "Your music sources have nothing for Listen Now. For the charts and new releases, add your Eclipse Music add-ons or turn on YouTube as a last resort (both in Settings › Media)."
        const val ECLIPSE_ONLY = "Your Eclipse add-ons find and play music but give no rows of their own. Search above for a song, an album or an artist."
        /** The source of a card that does something ([action]). */
        const val ACTION = "action"

        /** Playlists' first card: bring a playlist in from Spotify, YouTube or Deezer. */
        val IMPORT = MusicItem(ACTION, MusicKind.PLAYLIST, "import", title = "Import a Playlist", creator = "Spotify, YouTube, Deezer")
        /**
         * The most rows a page shows (only those in view are drawn). Was 10 until 2 Jan 2027: on his Shield Listen Now has
         * more, and the box's own songs' Recently Added, Popular Playlists and what follows never showed.
         */
        const val MAX_ROWS = 30
        const val CARDS_SHOWN = 5
        const val ROWS_SHOWN = 2
        const val GRID_COLS = 5
        const val GRID_ROWS_SHOWN = 2
        const val RAIL_REST_MS = 350L
    }
}
