package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicWords
import com.prismtv.tv.Nav

/**
 * The music's "Play from…" as the films' source list (the add-on's 0.99.111 SourcesPage, prismtv-musicsources.xml):
 * the song at the top, its cover and the focused source on the left, a row for each add-on that has the song on the
 * right, the one that plays marked. OK picks the focused source, Back picks none.
 */
class MusicSourcesModel {
    /** An add-on's copy of the song; [playing]: the one heard now. */
    class Row(val stream: MusicStream, val playing: Boolean) {
        val name: String get() = stream.via
        /** Its quality words as tags (two at most): words and colour; a plain copy is STANDARD. */
        val tags: List<Pair<String, Long>> get() = (stream.quality.ifEmpty { listOf("") }).take(2).map(::tag)
        /** The left side's lines under the name: what it is, what it sends, Playing now. */
        val details: String
            get() = listOf(stream.quality.joinToString(" · ").ifEmpty { "Standard quality" }, stream.detail, if (playing) "Playing now" else "")
                .filter { it.isNotEmpty() }.joinToString("\n")
    }

    var song by mutableStateOf<MusicItem?>(null)
        private set
    /** The song last shown: the page keeps it while it fades out. */
    var shown by mutableStateOf<MusicItem?>(null)
        private set
    var rows by mutableStateOf<List<Row>>(emptyList())
        private set
    var at by mutableIntStateOf(0)
        private set
    /** The first row on the screen (the list scrolls a row at a time). */
    var first by mutableIntStateOf(0)
        private set
    private var picked: ((MusicStream) -> Unit)? = null

    val isOpen: Boolean get() = song != null

    /** "Artist — Album" under the cover. */
    val line: String get() = shown?.let { s -> listOf(s.artist, s.album).filter { it.isNotEmpty() }.joinToString(" — ") }.orEmpty()

    /** "3 sources have this song". */
    val summary: String
        get() = rows.size.let { n -> "$n source${if (n == 1) "" else "s"} ha${if (n == 1) "s" else "ve"} this song" }

    /** "2 of 5" at the top right. */
    val counter: String get() = if (rows.isEmpty()) "" else "${at + 1} of ${rows.size}"

    val focused: Row? get() = rows.getOrNull(at)

    /** Opens on the source that plays (else the first); [pick] hears the one chosen with OK. */
    fun open(t: MusicItem, options: List<Row>, pick: (MusicStream) -> Unit) {
        rows = options
        at = options.indexOfFirst { it.playing }.coerceAtLeast(0)
        first = (at - ROWS + 1).coerceAtLeast(0)
        picked = pick
        shown = t
        song = t
    }

    fun close() {
        song = null
        picked = null
    }

    fun onKey(k: Nav): Boolean {
        val n = rows.size
        when (k) {
            Nav.UP -> if (at > 0) move(at - 1)
            Nav.DOWN -> if (at < n - 1) move(at + 1)
            Nav.OK, Nav.PLAY_PAUSE -> {
                val r = rows.getOrNull(at)
                val then = picked
                close()
                if (r != null) then?.invoke(r.stream)
            }
            Nav.BACK, Nav.MENU -> close()
            else -> Unit
        }
        return true
    }

    private fun move(to: Int) {
        at = to
        first = when {
            to < first -> to
            to > first + ROWS - 1 -> to - ROWS + 1
            else -> first
        }
    }

    companion object {
        /** Rows on the screen: 870 px of 114 px rows (gen_sources_xml.music_page). */
        const val ROWS = 7

        /** music_window.SOURCE_TAGS: each quality word's tag, its words and colour. */
        fun tag(word: String): Pair<String, Long> = when (word) {
            MusicWords.DOLBY_ATMOS -> "DOLBY ATMOS" to 0xFF22A9A6
            MusicWords.HI_RES -> "HI-RES LOSSLESS" to 0xFFE8862A
            MusicWords.LOSSLESS_WORD -> "LOSSLESS" to 0xFF5864D6
            "" -> "STANDARD" to 0xFF4B5563
            else -> word.uppercase() to 0xFF4B5563
        }
    }
}
