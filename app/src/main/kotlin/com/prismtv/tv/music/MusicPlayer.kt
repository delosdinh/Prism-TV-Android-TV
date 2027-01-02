package com.prismtv.tv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicEvent
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicQueue
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicWords
import com.prismtv.core.music.UpNextMix
import com.prismtv.tv.trailer.YoutubeEnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The music that plays (music.play and Kodi's music queue in the add-on): the queue, the song's stream asked for as
 * it starts (the next one's got ready while this one plays, so Next is quick), the box's audio player, Recently
 * Played, and Up Next's autoplay, which keeps Up Next filled (Trung, 21 Dec 2026): with [REFILL_AT] songs or fewer to
 * come, songs like the one playing are added, the person's own mixed in ([UpNextMix]), up to about [FILL_TO].
 */
class MusicPlayer(
    private val engine: () -> MusicEngine?,
    /** The song's stream (blocking; called on a worker thread by [background]'s caller). */
    private val stream: suspend (MusicItem) -> MusicStream,
    private val moreLike: suspend (MusicItem) -> List<MusicItem>,
    /** The person's own songs (Liked Songs, their playlists) for autoplay to mix in. */
    private val yours: suspend () -> List<MusicItem> = { emptyList() },
    private val played: (MusicItem) -> Unit,
    private val autoplay: () -> Boolean,
    private val say: (String) -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    /** Sound check: the song's volume from its loudness (0..1), or null when it is off. Network. */
    private val level: suspend (MusicItem) -> Float? = { null },
    /** Something went wrong that the log should keep (the crash note's "trouble"). */
    private val trouble: (Throwable?) -> Unit = {},
    /**
     * Another copy of the song when the box's player could not play the one it had (another Eclipse add-on's; a
     * plain one for Dolby Atmos): [MusicStream.NONE] when there is none. Network.
     */
    private val another: suspend (MusicItem, MusicStream) -> MusicStream = { _, _ -> MusicStream.NONE },
    /**
     * The last resort for a song no source has (Trung's music list, 21 Dec 2026: YouTube, last): true when it was
     * handed to YouTube's own player, which says when it is over through [youtubeOver]. Network.
     */
    private val lastResort: suspend (MusicItem) -> Boolean = { false },
    /** Closes YouTube's player when another song starts or the music stops while it plays one ([lastResort]). */
    private val leaveYoutube: () -> Unit = {},
    /** Runs a job on the main thread after a wait (ms): a song that never starts, a server's passing trouble. */
    private val later: (Long, () -> Unit) -> Unit = { _, _ -> },
    /** The longest a song's stream is looked for. */
    private val streamWaitMs: Long = STREAM_WAIT_MS,
    /**
     * A line for the box's log (Settings › Help › Share the log): which source each try used, how long it took and
     * how it ended. Never a link, a key or the song's name.
     */
    private val log: (String) -> Unit = {},
    /** Milliseconds, for the log's timings. */
    private val clockMs: () -> Long = System::currentTimeMillis,
    /**
     * The music ended by itself: the last song played to its end or Next went past it, or nothing could be played
     * (not after [stop], whose page closes itself). Now Playing closes then (box test of preview 509: it stayed open
     * with no title, the old cover and lyrics, and Play did nothing).
     */
    private val over: () -> Unit = {},
) {
    val queue = MusicQueue()

    /** The song that plays (or is being started), null when no music. */
    var now by mutableStateOf<MusicItem?>(null)
        private set

    var playing by mutableStateOf(false)
        private set

    /** The song's stream is being asked for. */
    var loading by mutableStateOf(false)
        private set

    /** Counts changes to the queue (Up Next redraws). */
    var changes by mutableIntStateOf(0)
        private set

    val positionMs: Long get() = engine()?.positionMs ?: 0L
    val durationMs: Long get() = engine()?.durationMs?.takeIf { it > 0 } ?: ((now?.duration ?: 0) * 1000L)

    /** The playing stream's own length in seconds, as the box's player reads it (0: not known yet). */
    val streamSeconds: Int get() = if (loading) 0 else ((engine()?.durationMs ?: 0L).coerceAtLeast(0L) / 1000L).toInt()
    val codec: String get() = engine()?.codec.orEmpty()

    private var ask = 0
    private var skipped = 0
    /** Where the next song to start begins (ms): "Play from…" switching the song that plays goes on where it was. */
    private var startAt = 0L
    private var grownFor = ""

    /** The songs autoplay added (taken out of Up Next again when Autoplay is switched off). */
    private val autoKeys = HashSet<String>()

    /** Songs taken out of Up Next by hand: autoplay never brings them back while this music plays. */
    private val dropped = ArrayList<MusicItem>()

    /** The stream the box's player was given for the song that plays. */
    private var given: MusicStream? = null

    /** The song another copy was already tried for (once a song). */
    private var retriedFor = ""
    private val ready = HashMap<String, MusicStream>()

    /** Sound check's volume for the next song, found while this one plays (as its stream is). */
    private val levels = HashMap<String, Float>()

    /** Plays [tracks] from [start] ([shuffle]: mixed, the chosen one first). False when there is nothing to play. */
    fun play(tracks: List<MusicItem>, start: Int = 0, shuffle: Boolean = false): Boolean {
        val songs = tracks.filter { it.isTrack }
        if (songs.isEmpty()) return false
        val first = tracks.getOrNull(start)?.let { t -> songs.indexOfFirst { it.key == t.key } }?.coerceAtLeast(0) ?: 0
        queue.set(songs, first, shuffle)
        skipped = 0
        youtubeShut = false
        changed()
        begin()
        return true
    }

    /**
     * "Play from…": the song from the add-on chosen ([s]). The song that plays switches over and goes on where it was;
     * another plays from [tracks].
     */
    fun playFrom(t: MusicItem, s: MusicStream, tracks: List<MusicItem> = listOf(t)) {
        ready[t.key] = s
        if (now?.key == t.key) {
            startAt = positionMs
            begin()
            return
        }
        val songs = tracks.ifEmpty { listOf(t) }
        val at = songs.indexOfFirst { it.key == t.key }
        if (at < 0) play(listOf(t)) else play(songs, at)
    }

    private fun changed() {
        changes++
    }

    private fun begin() {
        val t = queue.now ?: return finish()
        leftYoutube()
        now = t
        loading = true
        val mine = ++ask
        given = null
        engine()?.stop()
        val asked = clockMs()
        background {
            // (a source that fails in a way of its own is a song with no stream, never the app stopping)
            // (a lookup that hangs is a song with no stream after [streamWaitMs]: TV music stopped loading for good
            // on his Shield, 23 Dec 2026)
            val s = ready.remove(t.key) ?: runCatching { capped(streamWaitMs) { stream(t) } }.getOrNull() ?: MusicStream.NONE
            if (mine != ask) return@background
            loading = false
            if (!s.ok) {
                log("Music: no source gave a stream (looked for ${clockMs() - asked} ms)")
                if (!youtubeShut && runCatching { lastResort(t) }.getOrDefault(false)) {
                    if (mine != ask) {
                        if (onYoutube.isEmpty()) leaveYoutube()           // another song started meanwhile
                        return@background
                    }
                    onYoutube = t.key
                    played(t)
                    getNextReady()
                    grow()
                    return@background
                }
                if (mine != ask) return@background
                skipped++
                if (skipped >= MAX_SKIPS) {
                    say("These songs have no stream at the moment.")
                    return@background finish()
                }
                say("“${t.title}” has no stream at the moment: skipped.")
                if (queue.next(auto = false) != null) begin() else finish()
                return@background
            }
            val withStream = t.copy(quality = s.quality.ifEmpty { t.quality }, via = s.via)
            queue.update(withStream)
            now = withStream
            val e = engine() ?: return@background finish()
            // Sound check: the song's level before it plays (Deezer is waited for 2.5 s at most, as the add-on
            // does); Dolby Atmos goes to the amplifier as it is
            val vol = if ("Dolby Atmos" in withStream.quality) null
            else levels.remove(t.key) ?: runCatching { capped(LEVEL_WAIT_MS) { level(withStream) } }.getOrNull()
            if (mine != ask) return@background
            handedAt = clockMs()
            log("Music: playing from ${s.via.ifEmpty { "a source" }} (${s.kind.ifEmpty { "file" }}${withStream.quality.joinToString("") { ", $it" }}); stream found in ${handedAt - asked} ms")
            val started = runCatching {
                e.volume(vol ?: 1f)
                e.listener = ::onEvent
                given = s
                e.play(s, t.title, t.artist, t.art)
                if (startAt > 0) e.seekTo(startAt)
            }
            startAt = 0
            if (started.isFailure) {
                trouble(started.exceptionOrNull())
                return@background onEvent(MusicEvent.Failed("the box's player refused it"))
            }
            // (Recently Played gets the song once it starts: MusicEvent.Started)
            getNextReady()
            grow()
            // a song whose server sends nothing at all gives way after NO_ANSWER_MS (his Shield, 28 Dec 2026: a
            // lossless source that now and then never answered held Now Playing at 0:00 for 40 s)…
            later(NO_ANSWER_MS) {
                if (ask == mine && startedAsk != mine && now?.key == t.key && engine()?.bytesIn == 0L) {
                    onEvent(MusicEvent.Failed("its server didn’t answer", detail = "nothing came in ${NO_ANSWER_MS / 1000} s"))
                }
            }
            // …and one that sends something but neither starts nor fails gives way after START_WAIT_MS
            later(START_WAIT_MS) { if (ask == mine && startedAsk != mine && now?.key == t.key) onEvent(MusicEvent.Failed("it didn’t start")) }
        }
    }

    /** The [ask] whose song started (the box's player said so). */
    private var startedAsk = -1

    /** When the song was given to the box's player (the log's timings). */
    private var handedAt = 0L

    /** [job]'s answer, or null after [ms]: the job is then left to finish on its own and its answer dropped. */
    private suspend fun <T> capped(ms: Long, job: suspend () -> T): T? {
        val answer = lookups.async { job() }
        return withTimeoutOrNull(ms) { answer.await() } ?: run { answer.cancel(); null }
    }

    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The next song's stream, asked for now so Next and the end of this song start at once. */
    private fun getNextReady() {
        val n = queue.peekNext() ?: return
        if (n.key == now?.key || ready.containsKey(n.key)) return
        background {
            val s = stream(n)
            if (s.ok) {
                if (ready.size > 4) ready.clear()
                ready[n.key] = s
                runCatching { level(n) }.getOrNull()?.let { v ->
                    if (levels.size > 4) levels.clear()
                    levels[n.key] = v
                }
            }
        }
    }

    /**
     * Autoplay keeps Up Next filled: when a song starts with [REFILL_AT] songs or fewer to come, songs like it are added
     * (the person's own mixed in), up to about [FILL_TO]; once a song. A second ask, from the last song found, when the
     * first did not fill it. A queue on repeat goes round instead.
     */
    private fun grow() {
        val t = now ?: return
        if (!autoplay() || queue.repeat != MusicQueue.Repeat.OFF || grownFor == t.key) return
        if (queue.upNext.size > REFILL_AT) return
        grownFor = t.key
        background {
            val room = FILL_TO - queue.upNext.size
            val mine = runCatching { yours() }.getOrDefault(emptyList())
            val have = queue.songs + dropped
            var more = UpNextMix.pick(runCatching { moreLike(t) }.getOrDefault(emptyList()), mine, t, have, room)
            val last = more.lastOrNull()
            if (last != null && more.size < room && now?.key == t.key) {
                more = more + UpNextMix.pick(runCatching { moreLike(last) }.getOrDefault(emptyList()), mine, last, have + more, room - more.size)
            }
            if (more.isNotEmpty() && now?.key == t.key && autoplay()) {
                queue.addToEnd(more)
                autoKeys += more.map { it.key }
                changed()
                getNextReady()
            }
        }
    }

    /** Now Playing's Autoplay switch: off takes autoplay's songs out of Up Next; on fills it again at once. */
    fun autoplayChanged(on: Boolean) {
        if (now == null) return
        if (on) {
            grownFor = ""
            grow()
            return
        }
        if (queue.removeUpcoming(autoKeys) > 0) {
            changed()
            getNextReady()
        }
        autoKeys.clear()
    }

    fun onEvent(e: MusicEvent) {
        when (e) {
            MusicEvent.Started -> {
                if (startedAsk != ask) {
                    // Recently Played holds songs that started, not ones that were only asked for (his Shield, 28 Dec 2026)
                    now?.let { played(it) }
                    log("Music: started in ${clockMs() - handedAt} ms from ${given?.via?.ifEmpty { null } ?: "a source"}")
                }
                playing = true; skipped = 0; startedAsk = ask
            }
            is MusicEvent.Playing -> playing = e.on
            MusicEvent.Ended -> if (queue.next(auto = true) != null) begin() else finish()
            is MusicEvent.Failed -> {
                val t = now
                ready.remove(t?.key)
                val failed = given
                val bytes = engine()?.bytesIn ?: -1L
                log("Music: ${failed?.via?.ifEmpty { null } ?: "a source"} failed after ${clockMs() - handedAt} ms: ${e.why}" +
                    (if (e.detail.isNotEmpty()) " (${e.detail})" else "") + (if (bytes >= 0) "; ${bytes / 1024} KB came in" else ""))
                // the server's passing trouble: the same link once more after a moment, from where it stopped
                if (t != null && failed != null && e.again && againFor != t.key) {
                    againFor = t.key
                    return tryAgain(t, failed)
                }
                // Kodi's player plays nearly anything; Android's may not take a copy (Dolby Atmos the box or its
                // sound system does not have, a kind of link it cannot open): another add-on's copy before the song
                // is skipped, once a song
                if (t != null && failed != null && retriedFor != t.key) {
                    retriedFor = t.key
                    return tryAnother(t, failed, e.why)
                }
                skip(t, e.why)
            }
        }
    }

    private fun skip(t: MusicItem?, why: String) {
        if (t != null) say("“${t.title}” stopped: $why")
        skipped++
        if (skipped < MAX_SKIPS && queue.next(auto = false) != null) begin() else finish()
    }

    /** The song whose same link was tried once more (once a song). */
    private var againFor = ""

    private fun tryAgain(t: MusicItem, failed: MusicStream) {
        val at = positionMs.takeIf { it > RESTART_MS } ?: 0L
        val mine = ++ask
        given = null
        loading = true
        playing = false
        engine()?.stop()
        later(AGAIN_MS) {
            if (mine != ask) return@later
            ready[t.key] = failed
            startAt = at
            begin()
        }
    }

    private fun tryAnother(t: MusicItem, failed: MusicStream, why: String) {
        val at = positionMs.takeIf { it > RESTART_MS } ?: 0L
        val mine = ++ask
        given = null
        loading = true
        playing = false
        engine()?.stop()
        background {
            val s = runCatching { capped(streamWaitMs) { another(t, failed) } }.getOrNull() ?: MusicStream.NONE
            if (mine != ask) return@background
            if (!s.ok) {
                loading = false
                return@background skip(t, why)
            }
            if (failed.via.isNotEmpty() && s.via.isNotEmpty()) say("“${t.title}” from ${failed.via} wouldn't play: playing it from ${s.via}.")
            ready[t.key] = s
            startAt = at
            begin()
        }
    }

    /** The song YouTube's player plays for Prism TV ("" when none). */
    var onYoutube by mutableStateOf("")
        private set

    /**
     * Back closed YouTube's player: songs that would need it are skipped from then on, so the next one doesn't open it
     * again straight away, until a song is started by hand (play, Next, Previous, a tap on Up Next).
     */
    private var youtubeShut = false

    /** Another song starts, or the music stops: YouTube's player closes if it was playing one. */
    private fun leftYoutube() {
        if (onYoutube.isEmpty()) return
        onYoutube = ""
        leaveYoutube()
    }

    /**
     * YouTube's player is over with the song it played for Prism TV: it played to the end, YouTube refused it, or Back
     * closed it ([youtubeShut]); either way Up Next goes on, as after a song that ends or is skipped.
     */
    fun youtubeOver(how: YoutubeEnd) {
        val t = now ?: return
        if (onYoutube != t.key) return
        onYoutube = ""
        val ended = how == YoutubeEnd.ENDED
        if (ended) skipped = 0
        if (how == YoutubeEnd.CLOSED) youtubeShut = true
        if (queue.next(auto = ended) != null) begin() else finish()
    }

    fun toggle() {
        val e = engine() ?: return
        if (now == null || loading) return
        if (e.playing) e.pause() else e.resume()
        playing = e.playing
    }

    fun next() {
        if (now == null) return
        youtubeShut = false
        if (queue.next(auto = false) != null) { skipped = 0; begin() } else finish()
    }

    /** Back a song; more than three seconds in, this song from its start (as Apple Music). */
    fun previous() {
        if (now == null) return
        if (positionMs > RESTART_MS) {
            engine()?.seekTo(0)
            return
        }
        queue.previous(restart = false)
        youtubeShut = false
        begin()
    }

    fun seekBy(seconds: Int) {
        val e = engine() ?: return
        val to = (e.positionMs + seconds * 1000L).coerceIn(0L, maxOf(0L, durationMs - 1000L))
        e.seekTo(to)
    }

    /** A song of Up Next plays now. */
    fun jump(upNextIndex: Int) {
        if (queue.jump(upNextIndex) != null) { youtubeShut = false; changed(); begin() }
    }

    /** A song of Up Next moved up (-1) or down (1). Its new place in Up Next, or -1. */
    fun move(upNextIndex: Int, by: Int): Int {
        val to = queue.move(upNextIndex, by)
        if (to >= 0) {
            changed()
            getNextReady()
        }
        return to
    }

    /** A song taken out of Up Next. */
    fun remove(upNextIndex: Int): MusicItem? {
        val gone = queue.remove(upNextIndex) ?: return null
        autoKeys -= gone.key
        dropped += gone
        ready.remove(gone.key)
        changed()
        getNextReady()
        return gone
    }

    fun playNext(tracks: List<MusicItem>) {
        if (now == null) { play(tracks); return }
        queue.playNext(tracks.filter { it.isTrack })
        changed()
        getNextReady()
        say(added(tracks.count { it.isTrack }))
    }

    fun addToEnd(tracks: List<MusicItem>) {
        if (now == null) { play(tracks); return }
        queue.addToEnd(tracks.filter { it.isTrack })
        changed()
        say(added(tracks.count { it.isTrack }))
    }

    private fun added(n: Int) = "$n song${if (n == 1) "" else "s"} added"

    fun setShuffle(on: Boolean) {
        queue.shuffle(on)
        changed()
        ready.clear()
        getNextReady()
    }

    fun cycleRepeat(): MusicQueue.Repeat = queue.nextRepeat().also { changed(); getNextReady() }

    /** The music ends (Now Playing's Stop, a film starting). */
    fun stop() {
        if (now == null) return
        finish(byItself = false)
    }

    private fun finish(byItself: Boolean = true) {
        val was = now != null
        ask++
        engine()?.stop()
        leftYoutube()
        now = null
        playing = false
        loading = false
        queue.clear()
        ready.clear()
        autoKeys.clear()
        dropped.clear()
        grownFor = ""
        changed()
        if (byItself && was) over()
    }

    /** Dolby Atmos / Lossless for the song: what its source said, else what the player reports. */
    fun quality(): List<String> {
        val t = now ?: return emptyList()
        val c = codec.lowercase()
        var labels = t.quality
        if (c in setOf("flac", "alac")) labels = labels.filter { "Lossless" in it }.ifEmpty { MusicWords.qualityOf(c) }
        if (c in MusicWords.ATMOS && MusicWords.DOLBY_ATMOS !in labels) labels = listOf(MusicWords.DOLBY_ATMOS)
        if (labels.isEmpty() && c.isNotEmpty()) labels = MusicWords.qualityOf(c)
        return if (labels.size > 1 && MusicWords.DOLBY_ATMOS in labels) labels.take(1) else labels
    }

    companion object {
        const val MAX_SKIPS = 3

        /** The longest a song waits for its loudness from Deezer before it plays at its own level. */
        const val LEVEL_WAIT_MS = 2_500L
        const val RESTART_MS = 3_000L

        /** The longest a song's stream is looked for, and the longest it may take to start once given to the player. */
        const val STREAM_WAIT_MS = 30_000L
        const val START_WAIT_MS = 30_000L

        /** The longest a song's server may send nothing at all before the song gives way ([MusicEngine.bytesIn]). */
        const val NO_ANSWER_MS = 12_000L

        /** The wait before the same link is tried again after its server's passing trouble. */
        const val AGAIN_MS = 2_000L

        /** Autoplay fills Up Next when this many songs or fewer are to come… */
        const val REFILL_AT = 15

        /** …up to about this many. */
        const val FILL_TO = 50
    }
}
