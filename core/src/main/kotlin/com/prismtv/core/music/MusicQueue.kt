package com.prismtv.core.music

/**
 * The songs that play, in order (Kodi's music playlist in the add-on): shuffle keeps the song that plays and mixes the
 * rest after it; repeat goes off, all, one (Kodi's PlayerControl(Repeat) order); Play Next puts songs right after the
 * one that plays, Add to Up Next at the end.
 */
class MusicQueue(private val random: java.util.Random = java.util.Random()) {
    enum class Repeat { OFF, ALL, ONE }

    /** The songs in the order they play. */
    var songs: List<MusicItem> = emptyList()
        private set

    /** The song that plays (-1 with none). */
    var at: Int = -1
        private set

    var shuffled: Boolean = false
        private set

    var repeat: Repeat = Repeat.OFF

    /** The order before shuffling, to go back to. */
    private var plain: List<MusicItem> = emptyList()

    val now: MusicItem? get() = songs.getOrNull(at)

    /** What comes after the song that plays. */
    val upNext: List<MusicItem> get() = if (at < 0) emptyList() else songs.drop(at + 1)

    val isLast: Boolean get() = at >= 0 && at == songs.size - 1

    fun set(tracks: List<MusicItem>, start: Int = 0, shuffle: Boolean = false) {
        songs = tracks
        plain = tracks
        at = if (tracks.isEmpty()) -1 else start.coerceIn(0, tracks.size - 1)
        shuffled = false
        if (shuffle) shuffle(true)
    }

    fun shuffle(on: Boolean) {
        if (on == shuffled || songs.isEmpty()) {
            shuffled = on && songs.isNotEmpty()
            return
        }
        val current = now
        if (on) {
            plain = songs
            val rest = songs.filterIndexed { i, _ -> i != at }.toMutableList()
            java.util.Collections.shuffle(rest, random)
            songs = listOfNotNull(current) + rest
            at = if (current != null) 0 else -1
        } else {
            songs = plain
            at = if (current != null) songs.indexOfFirst { it.key == current.key }.coerceAtLeast(0) else -1
        }
        shuffled = on
    }

    /** Off, all, one, off. */
    fun nextRepeat(): Repeat {
        repeat = Repeat.entries[(repeat.ordinal + 1) % Repeat.entries.size]
        return repeat
    }

    /**
     * The song after this one when it ends by itself ([auto]: repeat one plays it again) or on Next; null at the end
     * of the queue with repeat off.
     */
    fun next(auto: Boolean): MusicItem? {
        if (songs.isEmpty()) return null
        if (auto && repeat == Repeat.ONE) return now
        if (at + 1 < songs.size) at++
        else if (repeat != Repeat.OFF) at = 0
        else return null
        return now
    }

    /** The song before ([restart]: more than three seconds in, the same song again, as Apple Music). */
    fun previous(restart: Boolean): MusicItem? {
        if (songs.isEmpty()) return null
        if (!restart && at > 0) at--
        return now
    }

    /** A song of Up Next plays now (its place in [upNext]). */
    fun jump(upNextIndex: Int): MusicItem? {
        val target = at + 1 + upNextIndex
        if (target !in songs.indices) return null
        at = target
        return now
    }

    fun playNext(tracks: List<MusicItem>) {
        if (at < 0) return set(tracks)
        songs = songs.take(at + 1) + tracks + songs.drop(at + 1)
        plain = plain + tracks
    }

    fun addToEnd(tracks: List<MusicItem>) {
        if (at < 0) return set(tracks)
        songs = songs + tracks
        plain = plain + tracks
    }

    /**
     * A song of Up Next ([upNextIndex], its place in [upNext]) moved [by] places (-1 up, 1 down), never before the
     * song that plays nor past the end. Its new place in [upNext], or -1 when it did not move.
     */
    fun move(upNextIndex: Int, by: Int): Int {
        val from = at + 1 + upNextIndex
        val to = from + by
        if (at < 0 || from !in songs.indices || to !in (at + 1) until songs.size || by == 0) return -1
        val list = songs.toMutableList()
        list.add(to, list.removeAt(from))
        songs = list
        // the order to go back to after Shuffle follows a move made in it
        if (!shuffled) plain = songs
        return to - at - 1
    }

    /** A song of Up Next taken out ([upNextIndex], its place in [upNext]). The song taken out, or null. */
    fun remove(upNextIndex: Int): MusicItem? {
        val i = at + 1 + upNextIndex
        if (at < 0 || i !in songs.indices) return null
        val gone = songs[i]
        songs = songs.filterIndexed { n, _ -> n != i }
        plain = plain.filter { it.key != gone.key }
        return gone
    }

    /** The songs of Up Next whose keys are in [keys] taken out (autoplay's, when it is switched off). How many. */
    fun removeUpcoming(keys: Set<String>): Int {
        if (at < 0 || keys.isEmpty()) return 0
        val before = songs.size
        val gone = songs.drop(at + 1).filter { it.key in keys }.map { it.key }.toSet()
        if (gone.isEmpty()) return 0
        songs = songs.take(at + 1) + songs.drop(at + 1).filter { it.key !in gone }
        plain = plain.filter { it.key !in gone }
        return before - songs.size
    }

    /** The song after the one that plays, for getting its stream ready ([repeat] counted). */
    fun peekNext(): MusicItem? = when {
        songs.isEmpty() -> null
        repeat == Repeat.ONE -> now
        at + 1 < songs.size -> songs[at + 1]
        repeat == Repeat.ALL -> songs.firstOrNull()
        else -> null
    }

    /** The same song with what its stream said (its quality, its add-on). */
    fun update(t: MusicItem) {
        songs = songs.map { if (it.key == t.key) t else it }
    }

    fun clear() {
        songs = emptyList()
        plain = emptyList()
        at = -1
        shuffled = false
    }
}

/** The box's audio player for music (Media3 on Android; a stand-in in tests). */
interface MusicEngine {
    /** Plays [url] from its start; [title], [artist] and [art] for the box's own media controls. */
    fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String)

    /** Plays [s]: its link with its headers, told what kind of link it is ([MusicStream.kind]: a playlist of parts or a file). */
    fun play(s: MusicStream, title: String, artist: String, art: String) = play(s.url, s.headers, title, artist, art)
    fun pause()
    fun resume()
    fun seekTo(ms: Long)
    fun stop()
    val positionMs: Long
    val durationMs: Long
    val playing: Boolean

    /** What the codec in use is (for Now Playing's tags), "" when unknown. */
    val codec: String get() = ""

    /** The song's level (Sound check), 0..1; 1 plays it as it is. */
    fun volume(level: Float) = Unit

    /**
     * Bytes of the song's link that came in since it was given to [play]: 0 while its server has said nothing, -1 when
     * the engine can't tell. A song whose server sends nothing gives way sooner than one that is slow to start.
     */
    val bytesIn: Long get() = -1L

    /** Called on the main thread: [MusicEvent]s. */
    var listener: ((MusicEvent) -> Unit)?
}

sealed interface MusicEvent {
    data object Started : MusicEvent
    data object Ended : MusicEvent
    /**
     * The song stopped: [why] in plain words; [again] when it was its server's passing trouble (an answer from 500 to
     * 599, as the 504s his Shield had on 23 Dec 2026, or a connection that timed out): the same link is worth one more try.
     * [detail] is for the box's log only (the player's error and the server's answer), never a link.
     */
    data class Failed(val why: String, val again: Boolean = false, val detail: String = "") : MusicEvent
    data class Playing(val on: Boolean) : MusicEvent
}
