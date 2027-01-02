package com.prismtv.tv

import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicEvent
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.SampleMusic
import com.prismtv.core.music.SilentEngine
import com.prismtv.tv.music.MusicPlayer
import com.prismtv.tv.trailer.YoutubeEnd
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The music that plays: a source or the box's player failing skips the song and is said, never stops the app. */
class MusicPlayerTest {
    private val said = mutableListOf<String>()
    private val kept = mutableListOf<Throwable?>()
    private val logged = mutableListOf<String>()
    private val history = mutableListOf<String>()
    private val songs = (0 until 3).map { SampleMusic.song(it, 1, it) }

    private fun player(
        engine: MusicEngine,
        another: suspend (com.prismtv.core.music.MusicItem, MusicStream) -> MusicStream = { _, _ -> MusicStream.NONE },
        later: (Long, () -> Unit) -> Unit = { _, _ -> },
        streamWaitMs: Long = MusicPlayer.STREAM_WAIT_MS,
        over: () -> Unit = {},
        stream: suspend (com.prismtv.core.music.MusicItem) -> MusicStream,
    ) = MusicPlayer(
        engine = { engine },
        stream = stream,
        moreLike = { emptyList() },
        played = { history += it.key },
        autoplay = { false },
        say = { said += it },
        background = { f -> runBlocking { f() } },
        trouble = { kept += it },
        another = another,
        later = later,
        streamWaitMs = streamWaitMs,
        log = { logged += it },
        over = over,
    )

    @Test
    fun nextOnTheLastSongEndsTheMusicAndSaysSoButStopDoesNot() {
        // the box test of preview 509 (2 Jan 2027): Next on the last song left Now Playing open with nothing playing
        var ended = 0
        val engine = Answering { _, _ -> MusicEvent.Started }
        val p = player(engine, over = { ended++ }) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs.take(1))
        assertEquals(songs[0].key, p.now?.key)
        p.next()
        assertNull(p.now)
        assertEquals(1, ended)
        // the last song playing to its end is the same
        p.play(songs.take(1))
        engine.listener?.invoke(MusicEvent.Ended)
        assertNull(p.now)
        assertEquals(2, ended)
        // Stop (Now Playing closes itself) and a film starting are not
        p.play(songs.take(1))
        p.stop()
        assertEquals(2, ended)
    }

    /** An engine that answers each link as [answer] says: an event, or nothing (a server that never answers). */
    private class Answering(val answer: (String, Int) -> MusicEvent?) : MusicEngine {
        override var listener: ((MusicEvent) -> Unit)? = null
        val given = ArrayList<String>()
        override var bytesIn = -1L
        override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) {
            given += url
            answer(url, given.count { it == url })?.let { listener?.invoke(it) }
        }
        override fun pause() = Unit
        override fun resume() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
        override val positionMs = 0L
        override val durationMs = 0L
        override val playing = false
    }

    @Test
    fun aServersPassingTroubleTriesTheSameLinkOnceMore() {
        // his Shield, 23 Dec 2026: "Response code: 504" twice and the music stopped
        val waits = ArrayList<Pair<Long, () -> Unit>>()
        val engine = Answering { url, times -> if (url.endsWith(songs[0].key) && times == 1) MusicEvent.Failed("its server refused it", again = true) else MusicEvent.Started }
        val p = player(engine, later = { ms, job -> waits += ms to job }) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        assertTrue(p.loading)
        val again = waits.first { it.first == MusicPlayer.AGAIN_MS }
        waits.clear()
        again.second()
        assertEquals(listOf("https://example.invalid/${songs[0].key}", "https://example.invalid/${songs[0].key}"), engine.given)
        assertEquals(songs[0].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.isEmpty())
        // it started: the watch for a song that never starts does nothing
        waits.filter { it.first == MusicPlayer.START_WAIT_MS }.forEach { it.second() }
        assertEquals(songs[0].key, p.now?.key)
    }

    @Test
    fun aSongThatNeverStartsGivesWayToTheNextOne() {
        val waits = ArrayList<Pair<Long, () -> Unit>>()
        val engine = Answering { url, _ -> if (url.endsWith(songs[0].key)) null else MusicEvent.Started }
        val p = player(engine, later = { ms, job -> waits += ms to job }) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        assertEquals(songs[0].key, p.now?.key)
        assertFalse(p.playing)
        waits.single { it.first == MusicPlayer.START_WAIT_MS }.second()
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.single(), said.single().contains("didn’t start"))
    }

    @Test
    fun aServerThatSendsNothingGivesWaySooner() {
        // his Shield, 28 Dec 2026: a lossless source now and then never answered; Now Playing sat at 0:00 for 40 s
        val waits = ArrayList<Pair<Long, () -> Unit>>()
        val engine = Answering { url, _ -> if (url.endsWith(songs[0].key)) null else MusicEvent.Started }
        engine.bytesIn = 0L
        val p = player(engine, later = { ms, job -> waits += ms to job }) { t -> MusicStream("https://example.invalid/${t.key}", via = "Lossless") }
        p.play(songs)
        assertEquals(songs[0].key, p.now?.key)
        assertTrue(MusicPlayer.NO_ANSWER_MS < MusicPlayer.START_WAIT_MS)
        waits.single { it.first == MusicPlayer.NO_ANSWER_MS }.second()
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.single(), said.single().contains("didn’t answer"))
        // the log says which source and how it ended, never the link or the song
        assertTrue(logged.joinToString("\n"), logged.any { "Lossless failed after" in it && "nothing came in" in it })
        assertTrue(logged.none { "example.invalid" in it || songs[0].title in it })
    }

    @Test
    fun aServerThatSendsSomethingIsGivenTheLongerWait() {
        val waits = ArrayList<Pair<Long, () -> Unit>>()
        val engine = Answering { url, _ -> if (url.endsWith(songs[0].key)) null else MusicEvent.Started }
        engine.bytesIn = 64 * 1024L
        val p = player(engine, later = { ms, job -> waits += ms to job }) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        waits.single { it.first == MusicPlayer.NO_ANSWER_MS }.second()
        assertEquals(songs[0].key, p.now?.key)
        assertTrue(said.isEmpty())
        waits.single { it.first == MusicPlayer.START_WAIT_MS }.second()
        assertEquals(songs[1].key, p.now?.key)
    }

    @Test
    fun recentlyPlayedGetsOnlySongsThatStarted() {
        // his Shield, 28 Dec 2026: Recently Played listed a song that never played
        val waits = ArrayList<Pair<Long, () -> Unit>>()
        val engine = Answering { url, _ -> if (url.endsWith(songs[0].key)) null else MusicEvent.Started }
        val p = player(engine, later = { ms, job -> waits += ms to job }) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        assertTrue(history.isEmpty())
        waits.single { it.first == MusicPlayer.START_WAIT_MS }.second()
        assertEquals(listOf(songs[1].key), history)
        assertTrue(logged.joinToString("\n"), logged.any { it.startsWith("Music: started in") })
    }

    @Test
    fun aLookupThatHangsIsASongWithNoStream() {
        val engine = SilentEngine()
        val t0 = System.nanoTime()
        val p = player(engine, streamWaitMs = 200) { t ->
            if (t.key == songs[0].key) Thread.sleep(3_000)    // a blocking lookup that time can't cut short
            MusicStream("https://example.invalid/${t.key}")
        }
        p.play(songs)
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 2_000)
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.single().contains("no stream"))
    }

    /** A box that cannot play Dolby Atmos: its player refuses an Atmos copy. */
    private class NoAtmos : MusicEngine {
        override var listener: ((MusicEvent) -> Unit)? = null
        val given = ArrayList<String>()
        override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) {
            given += url
            listener?.invoke(if ("atmos" in url) MusicEvent.Failed("this box cannot play its sound") else MusicEvent.Started)
        }
        override fun pause() = Unit
        override fun resume() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
        override val positionMs = 0L
        override val durationMs = 0L
        override val playing = false
    }

    @Test
    fun aCopyTheBoxCannotPlayGivesWayToAnotherAddOnsCopy() {
        val engine = NoAtmos()
        val p = player(engine, another = { t, failed ->
            assertEquals("Tido", failed.via)
            MusicStream("https://b.invalid/${t.key}.flac", via = "Nebula")
        }) { t -> MusicStream("https://a.invalid/${t.key}-atmos", quality = listOf("Dolby Atmos"), via = "Tido") }
        p.play(songs.take(1))
        assertEquals(songs[0].key, p.now?.key)
        assertTrue(p.playing)
        assertEquals(2, engine.given.size)
        assertEquals("Nebula", p.now?.via)
        assertTrue(said.single().contains("playing it from Nebula"))
    }

    @Test
    fun aSourceThatFailsSkipsTheSong() {
        val engine = SilentEngine()
        var asked = 0
        val p = player(engine) { t ->
            asked++
            if (t.key == songs[0].key) error("a source answered in a way of its own") else MusicStream("https://example.invalid/${t.key}")
        }
        assertTrue(p.play(songs))
        assertEquals("the song, the next one, and the one after got ready", 3, asked)
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(p.playing)
        assertTrue(said.single().contains("no stream"))
    }

    @Test
    fun aPlayerThatRefusesIsSaidAndTheNextSongTried() {
        val refusing = object : MusicEngine {
            override var listener: ((MusicEvent) -> Unit)? = null
            override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) = throw IllegalStateException("refused")
            override fun volume(level: Float) = Unit
            override fun pause() = Unit
            override fun resume() = Unit
            override fun seekTo(ms: Long) = Unit
            override fun stop() = Unit
            override val positionMs = 0L
            override val durationMs = 0L
            override val playing = false
            override val codec = ""
        }
        val p = player(refusing) { t -> MusicStream("https://example.invalid/${t.key}") }
        p.play(songs)
        assertFalse(p.playing)
        assertNull(p.now)
        assertEquals(3, kept.size)
        assertTrue(said.first().contains("stopped"))
    }

    @Test
    fun upNextKeepsItselfFilledWithYourSongsMixedInAndAutoplayOffTakesThemOut() {
        var auto = true
        val radio = (0 until 40).map { com.prismtv.core.music.MusicItem("catalog", com.prismtv.core.music.MusicKind.TRACK, "r$it", title = "Radio $it", artist = songs[0].artist) }
        val liked = listOf(com.prismtv.core.music.MusicItem("library", com.prismtv.core.music.MusicKind.TRACK, "mine", title = "Mine", artist = songs[0].artist))
        val asked = ArrayList<String>()
        val engine = SilentEngine()
        val p = MusicPlayer(
            engine = { engine },
            stream = { t -> MusicStream("https://example.invalid/${t.key}") },
            moreLike = { t -> asked += t.id; if (t.id == songs[0].id) radio.take(25) else radio.drop(25) },
            yours = { liked },
            played = {},
            autoplay = { auto },
            say = { said += it },
            background = { f -> runBlocking { f() } },
        )
        p.play(songs, 0)
        // 2 songs to come, so autoplay filled Up Next: the radio of the song, then of the last song it found
        assertEquals(listOf(songs[0].id, "r24"), asked)
        val next = p.queue.upNext
        assertEquals(listOf(songs[1].id, songs[2].id), next.take(2).map { it.id })
        assertEquals(2 + 25 + 15 + 1, next.size)
        assertEquals("mine", next[2 + 3].id)
        // more than 15 to come: the next song adds nothing
        p.next()
        assertEquals(2, asked.size)
        // the Up Next menu: Move Down, Remove (it never comes back), Play Now
        assertEquals(1, p.move(0, 1))
        assertEquals(songs[2].id, p.queue.upNext[1].id)
        val gone = p.remove(1)
        assertEquals(songs[2].id, gone?.id)
        assertTrue(p.queue.upNext.none { it.id == songs[2].id })
        // Autoplay off: autoplay's songs leave Up Next, the person's own queue stays
        auto = false
        p.autoplayChanged(false)
        assertEquals(emptyList<String>(), p.queue.upNext.map { it.id })
        assertEquals(songs[1].id, p.now?.id)
    }
    @Test
    fun aSongNoSourceHasPlaysOnYouTubeAndUpNextGoesOnAfter() {
        // Trung's music list (21 Dec 2026), the fourth: YouTube, last. The middle song has no stream anywhere
        val engine = NoAtmos()
        val handed = ArrayList<String>()
        var closed = 0
        val p = MusicPlayer(
            engine = { engine },
            stream = { t -> if (t.key == songs[1].key || t.id == "again") MusicStream.NONE else MusicStream("https://a.invalid/${t.key}.flac", via = "Nebula") },
            moreLike = { emptyList() }, played = {}, autoplay = { false }, say = { said += it },
            background = { f -> runBlocking { f() } },
            lastResort = { t -> handed += t.key; true },
            leaveYoutube = { closed++ },
        )
        p.play(songs, 1)
        assertEquals(listOf(songs[1].key), handed)
        assertEquals(songs[1].key, p.onYoutube)
        assertEquals(songs[1].key, p.now?.key)
        assertTrue(said.isEmpty())                        // not skipped
        // YouTube's player played it to the end: the next song plays here
        p.youtubeOver(YoutubeEnd.ENDED)
        assertEquals("", p.onYoutube)
        assertEquals(songs[2].key, p.now?.key)
        assertEquals(0, closed)
        // Previous back to it, then Next while YouTube plays it: YouTube's player is closed and the queue goes on
        p.previous()
        assertEquals(songs[1].key, p.onYoutube)
        p.next()
        assertEquals(1, closed)
        assertEquals(songs[2].key, p.now?.key)
        // a late word from YouTube's player about a song no longer playing changes nothing
        p.youtubeOver(YoutubeEnd.CLOSED)
        assertEquals(songs[2].key, p.now?.key)
        // Back closes YouTube's player: Up Next goes on, and a song needing YouTube that comes up by itself is
        // skipped rather than opening it again straight away
        p.play(listOf(songs[1], songs[1].copy(id = "again", title = "Again"), songs[2]), 0)
        assertEquals(songs[1].key, p.onYoutube)
        val before = handed.size
        p.youtubeOver(YoutubeEnd.CLOSED)
        assertEquals(before, handed.size)
        assertEquals(songs[2].key, p.now?.key)
        assertTrue(said.last().contains("“Again”") && said.last().contains("skipped"))
        // a song started by hand may use YouTube again
        p.previous()
        assertEquals(before + 1, handed.size)
        assertTrue(p.onYoutube.endsWith("|again"))
    }
}
