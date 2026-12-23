package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicHub
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicWords
import com.prismtv.tv.Nav

/**
 * An album or a playlist (music_window.AlbumWindow, the skin's prismtv-album.xml), as Apple Music shows one: the
 * cover's colour behind it, the cover on the left with the songs' count and length under it, the title, the artist,
 * the genre, year and source with Dolby Atmos / Lossless, Play, Shuffle and more, the songs on the right.
 */
class AlbumModel(
    private val tracksOf: suspend (MusicItem) -> List<MusicItem>,
    /** Plays the songs from one of them ([Boolean]: shuffled) and opens Now Playing. */
    private val playSongs: (List<MusicItem>, Int, Boolean) -> Unit,
    /** The more button's menu (the album and its songs). */
    private val more: (MusicItem, List<MusicItem>) -> Unit,
    /** A song's own menu (hold OK). */
    private val songMenu: (MusicItem, List<MusicItem>) -> Unit,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
) {
    enum class Focus { PLAY, SHUFFLE, MORE, TRACKS }

    var item by mutableStateOf<MusicItem?>(null)
        private set
    var tracks by mutableStateOf<List<MusicItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var focus by mutableStateOf(Focus.PLAY)
        private set
    var at by mutableIntStateOf(0)
        private set
    var first by mutableIntStateOf(0)
        private set

    private var token = 0

    fun open(m: MusicItem) {
        item = m
        tracks = emptyList()
        focus = Focus.PLAY
        at = 0
        first = 0
        loading = true
        val mine = ++token
        background {
            val found = runCatching { tracksOf(m) }.getOrDefault(emptyList())
            if (mine != token) return@background
            tracks = found
            loading = false
        }
    }

    /** Genre, year and the source (not the catalogue's or the library's) under the artist. */
    val meta: String get() {
        val m = item ?: return ""
        val src = if (m.src in setOf("catalog", "library")) "" else MusicHub.NAMES[m.src].orEmpty()
        return listOf(m.genre.split(',')[0].trim(), m.year, src).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    val artistLine: String get() = item?.let { it.artist.ifEmpty { it.creator } }.orEmpty()

    /** "12 songs, 48 minutes" under the cover; while loading, nothing. */
    val info: String get() {
        if (loading) return ""
        val n = tracks.size
        val total = tracks.sumOf { it.duration }
        return "$n song${if (n == 1) "" else "s"}" + if (total > 0) ", ${Math.round(total / 60.0)} minutes" else ""
    }

    val extra: String get() = if (!loading && tracks.isEmpty()) "No songs could be read from ${MusicHub.NAMES[item?.src].orEmpty().ifEmpty { "this source" }}." else ""

    /** Dolby Atmos when a song has it; Lossless / Hi-Res Lossless when every song is. */
    val tags: List<String> get() = MusicWords.albumQuality(tracks)

    /** A playlist's songs show their artist beside the title. */
    fun label(t: MusicItem): String = if (item?.kind == MusicKind.PLAYLIST && t.artist.isNotEmpty()) "${t.title}  ·  ${t.artist}" else t.title

    fun number(i: Int): String = tracks.getOrNull(i)?.number?.takeIf { it > 0 }?.toString() ?: (i + 1).toString()

    val canHold: Boolean get() = focus == Focus.TRACKS && tracks.isNotEmpty()

    fun hold() {
        if (canHold) songMenu(tracks[at], tracks)
    }

    fun onKey(k: Nav): Boolean {
        when (focus) {
            Focus.TRACKS -> when (k) {
                Nav.UP -> if (at == 0) focus = Focus.PLAY else move(at - 1)
                Nav.DOWN -> if (at + 1 < tracks.size) move(at + 1)
                Nav.OK -> playSongs(tracks, at, false)
                Nav.MENU -> hold()
                Nav.BACK -> close()
                else -> Unit
            }
            else -> when (k) {
                // the buttons go round (Trung, 13 Dec 2026: "Most menus should be a rail")
                Nav.LEFT -> focus = when (focus) { Focus.MORE -> Focus.SHUFFLE; Focus.SHUFFLE -> Focus.PLAY; else -> Focus.MORE }
                Nav.RIGHT -> focus = when (focus) { Focus.PLAY -> Focus.SHUFFLE; Focus.SHUFFLE -> Focus.MORE; else -> Focus.PLAY }
                Nav.DOWN -> if (tracks.isNotEmpty()) focus = Focus.TRACKS
                Nav.OK -> if (tracks.isNotEmpty()) when (focus) {
                    Focus.PLAY -> playSongs(tracks, 0, false)
                    Focus.SHUFFLE -> playSongs(tracks, 0, true)
                    else -> item?.let { more(it, tracks) }
                }
                Nav.BACK -> close()
                else -> Unit
            }
        }
        return true
    }

    private fun move(to: Int) {
        at = to
        first = when {
            to < first -> to
            to > first + SHOWN - 1 -> to - SHOWN + 1
            else -> first
        }
    }

    companion object {
        /** Songs in view (the skin's list: 650 px high, rows of 80). */
        const val SHOWN = 8
    }
}
