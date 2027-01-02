package com.prismtv.tv

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.prismtv.core.music.LyricLine
import com.prismtv.core.music.LyricsFound
import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicEvent
import com.prismtv.core.music.SampleMusic
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.music.NowPlayingModel
import com.prismtv.tv.ui.NowPlayingScreen
import kotlin.random.Random
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Now Playing's lyrics with a translation under each line, drawn for real from a song's first line to its last: the page
 * closed the app on both his boxes as the song moved on a line (2 Jan 2027), which no test of the model could see.
 */
class LyricsPageTest {
    private class Engine : MusicEngine {
        override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) {
            playing = true
            listener?.invoke(MusicEvent.Started)
        }
        override fun pause() = Unit
        override fun resume() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
        override var positionMs = 0L
        override val durationMs = 0L
        override var playing = false
        override var listener: ((MusicEvent) -> Unit)? = null
    }

    private class Box(override val musicEngine: MusicEngine) : Platform {
        override val play = false
        override val versionName = "0"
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

    /** What went wrong as the page showed [lines] with [said] under them, all through; null: nothing. */
    private fun playThrough(lines: List<LyricLine>, said: List<String>): Throwable? {
        SampleMusic.realUrl = "https://example.invalid/song"
        val engine = Engine()
        val graph = AppGraph(SettingsStore(MemoryBackend()), Box(engine), minutesNow = { 720 }, clockMs = { 1_000_000L }, pause = {})
        graph.openSampleMusic("nowplaying")
        val page = NowPlayingModel(
            graph.music.player, lyricsOf = { _, _ -> LyricsFound(lines) }, autoplay = { false }, setAutoplay = {}, more = {}, close = {},
            background = { runBlocking { it() } }, pause = {}, languageOf = { "vi" }, saidOf = { _, _ -> said },
        )
        page.open("lyrics")
        assertEquals(said, page.said)
        // the composer swallows what goes wrong while it applies a change unless it is told whom to tell
        var wrong: Throwable? = null
        val scene = ImageComposeScene(960, 540, Density(1f), Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> wrong = e }) { NowPlayingScreen(page) }
        try {
            var t = 0L
            while (wrong == null && t < lines.last().at * 1000 + 2000) {
                engine.positionMs = t
                scene.render(t * 1_000_000)
                t += 250
            }
        } catch (e: Exception) {
            wrong = e
        } finally {
            runCatching { scene.close() }
        }
        return wrong
    }

    @Test
    fun theSampleSongPlaysThrough() {
        val lines = SampleMusic.lyrics(SampleMusic.video(0)).lines
        assertEquals(null, playThrough(lines, SampleMusic.said(lines.map { it.words }, "vi")))
    }

    @Test
    fun anySongPlaysThrough() {
        val r = Random(1)
        repeat(20) { n ->
            val words = List(r.nextInt(5, 12)) { if (r.nextInt(4) == 0) "" else "Line number $it" }
            val said = words.map { if (it.isEmpty() || r.nextInt(4) == 0) "" else "Câu: $it" }
            assertEquals("song $n: $words", null, playThrough(words.mapIndexed { i, w -> LyricLine(i.toDouble(), w) }, said))
        }
    }
}
