package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.sources.Source
import com.prismtv.core.sources.Sources
import com.prismtv.core.stremio.Stream
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Switch sources automatically (Trung, 2 Jan 2027: "say you play a source and throws back a playback error, it will go
 * down the list of sources until one works").
 */
class SwitchSourcesTest {
    /** Plays at once, but for the links in [bad] (and those on [deadHost], whose server doesn't answer). */
    private class Video(var bad: Set<String> = emptySet(), val deadHost: String? = null) : Engine {
        val opened = mutableListOf<Pair<String, Long>>()
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            opened += url to startMs
            if (deadHost != null && deadHost in url) {
                positionMs = 0
                listener?.failed("No answer.", unreachable = true)
            } else if (url in bad) {
                // a player that failed can say it is at the start
                positionMs = 0
                listener?.state(playing = false, buffering = true, ended = false)
                listener?.failed("This source didn’t play.")
            } else {
                positionMs = startMs
                durationMs = 6_000_000
                listener?.state(playing = true, buffering = false, ended = false)
            }
        }
        override fun play() = Unit
        override fun pause() {
            listener?.state(playing = false, buffering = false, ended = false)
        }
        override fun seekTo(ms: Long) {
            positionMs = ms
        }
        override fun stop() = Unit
        val urls get() = opened.map { it.first.substringAfterLast('/').toInt() }
    }

    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }
    private val store = SettingsStore(MemoryBackend())
    private val keep = Keep({ store[it] }, { id, v -> store[id] = v })
    private val progress = Progress(keep, Accounts(object : com.prismtv.core.net.Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
    }, keep))

    private val film = PlayItem(SampleFeed.title(0).copy(imdb = "tt0000001"))
    private fun url(n: Int, host: String = "a.invalid") = "https://$host/play/$n"
    private fun row(n: Int, words: String = "2160p WEB-DL", host: String = "a.invalid") =
        Sources.describe(Stream(url(n, host), emptyMap(), "[TB+] One", "$words ${40 - n} GB", "", "Film.$n.mkv", 0, "One"), n)
    private fun rows(n: Int) = (1..n).map { row(it) }

    private val said = mutableListOf<String>()
    private var back: Triple<PlayItem, List<Source>, Source>? = null
    private var online = true

    private fun model(v: Video) = PlayerModel(
        worker, engine = { v }, progress = { progress }, say = { said += it }, failed = { p, l, s -> back = Triple(p, l, s) }, close = {},
        inTurn = { l, at -> Sources.inTurn(l, at, second = "vi") }, online = { online },
    )

    @Test
    fun itGoesDownTheListUntilOnePlays() {
        val v = Video(bad = (1..7).map { url(it) }.toSet())
        val m = model(v)
        m.start(film, rows(10), 0, fallBack = true)
        assertEquals((1..8).toList(), v.urls)
        assertEquals(url(8), m.source?.stream?.url)
        assertTrue(m.playing)
        assertEquals("", m.status)
        assertEquals(setOf("That source didn’t play. Trying the next one…"), said.toSet())
        assertNull(back)
    }

    @Test
    fun turnedOffTheListComesBackAtOnce() {
        val v = Video(bad = setOf(url(1)))
        val m = model(v)
        m.start(film, rows(4), 0, fallBack = false)
        assertEquals(listOf(1), v.urls)
        assertEquals("This source didn’t play.", m.whyNot)
        assertEquals(url(1), back!!.third.stream.url)
    }

    @Test
    fun noneThatPlaysBringsTheListAndSaysHowMany() {
        val v = Video(bad = (1..4).map { url(it) }.toSet())
        val m = model(v)
        // chosen second in the list: the ones below it, not the one above
        m.start(film, rows(4), 1, fallBack = true)
        assertEquals(listOf(2, 3, 4), v.urls)
        assertNull(m.item)
        assertEquals("3 sources tried, none played. Choose another source.", said.last())
        assertEquals("3 sources tried, none played.\nThis source didn’t play.", m.whyNot)
        assertEquals(url(4), back!!.third.stream.url)
    }

    @Test
    fun theSecondLanguageIsNotNextOnlyForBeingNearTheTop() {
        // as the list shows them: the best, the Vietnamese ones, then the rest
        val list = listOf(row(1), row(2, "1080p WEB-DL Thuyet Minh"), row(3, "1080p WEB-DL Thuyet Minh"), row(4), row(5, "720p WEB-DL"))
        val v = Video(bad = setOf(url(1), url(4)))
        model(v).start(film, list, 0, fallBack = true)
        // the other 4K one, then the Vietnamese 1080p one in its own place, before the 720p
        assertEquals(listOf(1, 4, 2), v.urls)
    }

    @Test
    fun oneThatStopsPartWayGoesOnFromTheSameSecond() {
        val v = Video(bad = setOf(url(2)))
        val m = model(v)
        m.start(film, rows(4), 0, fallBack = true)
        v.positionMs = 1_800_000
        m.tick()
        v.listener!!.failed("The server stopped sending.")
        // the second doesn't play (and its player says it is at the start): the third, at the same second all the same
        assertEquals(listOf(url(1) to 0L, url(2) to 1_800_000L, url(3) to 1_800_000L), v.opened)
        assertEquals("That source stopped playing. Trying the next one…", said.first { "stopped" in it })
        assertEquals(1_800_000L, m.positionMs)
        assertEquals(1_800_000L, progress.resumeAt(film.playing))
    }

    @Test
    fun onePausedStaysPausedWithTheNext() {
        val v = Video(bad = setOf(url(2)))
        val m = model(v)
        m.start(film, rows(4), 0, fallBack = true)
        v.pause()
        assertTrue(m.held)
        v.listener!!.failed("The server closed the line.")
        assertEquals(listOf(1, 2, 3), v.urls)
        assertTrue(m.held && !m.playing && m.running)
    }

    @Test
    fun aServerThatDoesNotAnswerIsAskedLastAndNoNetworkStopsIt() {
        val list = listOf(row(1, host = "dead.invalid"), row(2, host = "dead.invalid"), row(3), row(4, host = "dead.invalid"))
        val v = Video(deadHost = "dead.invalid", bad = setOf(url(3)))
        model(v).start(film, list, 0, fallBack = true)
        assertEquals(listOf(1, 3, 2, 4), v.urls)
        online = false
        val w = Video(bad = setOf(url(1)))
        val m = model(w)
        m.start(film, rows(4), 0, fallBack = true)
        assertEquals(listOf(1), w.urls)
        assertEquals("This source didn’t play.", m.whyNot)
    }

    private class Box(val e: Engine) : Platform {
        override val play = false
        override val versionName = "0.1.0"
        override val engine: Engine get() = e
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true
    }

    @Test
    fun fromTheListBackGoesToTheOneThatPlays() {
        val v = Video()
        val graph = AppGraph(SettingsStore(MemoryBackend()), Box(v)).also { it.sampleTitles = true }
        graph.openSampleSources()
        val m = graph.sources
        val (first, second, third) = m.shown.map { it.stream.url }
        v.bad = setOf(first, second)
        graph.onKey(Nav.OK)
        assertEquals(Screen.PLAYER, graph.screen)
        assertEquals(listOf(first, second, third), v.opened.map { it.first })
        assertEquals("That source didn’t play. Trying the next one…", graph.notice)
        graph.player.stopAndClose()
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals(third, m.focused?.stream?.url)
        // the setting off: the list at once, saying why
        graph.store[AndroidCatalogue.SWITCH_SOURCES] = "false"
        graph.openSampleSources()
        graph.onKey(Nav.OK)
        assertEquals(Screen.SOURCES, graph.screen)
        assertEquals("This source didn’t play.", m.note)
    }
}
