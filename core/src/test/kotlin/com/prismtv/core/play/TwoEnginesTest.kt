package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoEnginesTest {
    private class Fake(val name: String) : Engine {
        val opened = mutableListOf<Pair<String, Long>>()
        var stops = 0
        var subs: List<Engine.OutsideSubtitle> = emptyList()
        var setupSeen: PlayerSetup? = null
        override var positionMs = 0L
        override val durationMs = 0L
        override val bufferedMs = 0L
        override var listener: Engine.Listener? = null
        override fun setup(s: PlayerSetup) { setupSeen = s }
        override fun open(url: String, headers: Map<String, String>, startMs: Long) { opened += url to startMs }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() { stops++ }
        var asleep = false
        var wakes = 0
        override fun sleep(): Boolean { asleep = name == "exo"; return asleep }
        override fun wake() { wakes++; asleep = false }
        override fun addSubtitles(list: List<Engine.OutsideSubtitle>) { subs = list }
        override val about get() = name
        override fun probedLengthMs(url: String) = if (name == "exo") 2_700_000L else 0L
    }

    private class Heard : Engine.Listener {
        val failures = mutableListOf<Pair<String, Boolean>>()
        val states = mutableListOf<Boolean>()
        override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) { states += playing }
        override fun failed(why: String, unreachable: Boolean) { failures += why to unreachable }
    }

    private fun pair(mode: EngineMode, mpv: Boolean = true): Triple<TwoEngines, Fake, Fake> {
        val exo = Fake("exo")
        val mpvEngine = Fake("mpv")
        val two = TwoEngines(exo) { if (mpv) mpvEngine else null }
        two.setup(PlayerSetup(engine = mode))
        return Triple(two, exo, mpvEngine)
    }

    @Test
    fun theLengthTheHeaderGaveComesFromTheFirstPlayer() {
        // the player opens a film resumed from an account's place there at once only if the pair passes this on
        val (two, _, _) = pair(EngineMode.AUTO)
        assertEquals(2_700_000L, two.probedLengthMs("https://video.example/film.mkv"))
    }

    @Test
    fun aVideoMedia3CantPlayGoesToMpvFromTheSamePlace() {
        val (two, exo, mpv) = pair(EngineMode.AUTO)
        val heard = Heard()
        two.listener = heard
        var shown: Engine? = null
        two.onSwitch = { shown = it }
        val sub = Engine.OutsideSubtitle("https://subs.example/a.srt", "en", "English")
        two.addSubtitles(listOf(sub))
        two.open("https://video.example/film.avi", mapOf("Referer" to "x"), 5_000)
        assertEquals(listOf("https://video.example/film.avi" to 5_000L), exo.opened)
        exo.positionMs = 61_000
        exo.listener!!.failed("Media3 can't read this", unreachable = false)
        assertEquals("tried from where Media3 stopped", listOf("https://video.example/film.avi" to 61_000L), mpv.opened)
        assertEquals(listOf(sub), mpv.subs)
        assertSame(mpv, two.current)
        assertSame(mpv, shown)
        assertEquals(1, exo.stops)
        assertTrue(two.onSecond)
        assertEquals("mpv", two.about)
        assertTrue("not told as failed", heard.failures.isEmpty())
        // mpv's own news goes on; a word from the stopped Media3 doesn't
        mpv.listener!!.state(playing = true, buffering = false, ended = false)
        exo.listener!!.state(playing = false, buffering = false, ended = true)
        assertEquals(listOf(true), heard.states)
        // and if mpv can't either, the failure is told as before
        mpv.listener!!.failed("mpv can't either", unreachable = false)
        assertEquals(listOf("mpv can't either" to false), heard.failures)
    }

    @Test
    fun aFailureAtTheStartTriesMpvFromTheAskedPlace() {
        val (two, exo, mpv) = pair(EngineMode.AUTO)
        two.listener = Heard()
        two.open("u", emptyMap(), 12_000)
        exo.listener!!.failed("no", unreachable = false)
        assertEquals(listOf("u" to 12_000L), mpv.opened)
    }

    @Test
    fun aDeadLinkIsNotTriedAgain() {
        val (two, exo, mpv) = pair(EngineMode.AUTO)
        val heard = Heard()
        two.listener = heard
        two.open("u", emptyMap(), 0)
        exo.listener!!.failed("server didn't answer", unreachable = true)
        assertTrue(mpv.opened.isEmpty())
        assertEquals(listOf("server didn't answer" to true), heard.failures)
    }

    @Test
    fun media3OnlyOrNoMpvTellsTheFailure() {
        for ((mode, has) in listOf(EngineMode.MEDIA3 to true, EngineMode.AUTO to false)) {
            val (two, exo, mpv) = pair(mode, has)
            val heard = Heard()
            two.listener = heard
            two.open("u", emptyMap(), 0)
            exo.listener!!.failed("no", unreachable = false)
            assertTrue(mpv.opened.isEmpty())
            assertEquals(1, heard.failures.size)
        }
    }

    @Test
    fun mpvForEveryVideoAndBackToMedia3() {
        val (two, exo, mpv) = pair(EngineMode.MPV)
        two.listener = Heard()
        two.open("a", emptyMap(), 0)
        assertTrue(exo.opened.isEmpty())
        assertEquals(listOf("a" to 0L), mpv.opened)
        assertEquals(EngineMode.MPV, mpv.setupSeen?.engine)
        // the setting changed: the next video plays with Media3 again
        two.setup(PlayerSetup(engine = EngineMode.AUTO))
        two.open("b", emptyMap(), 0)
        assertEquals(listOf("b" to 0L), exo.opened)
        assertSame(exo, two.current)
        assertFalse(two.onSecond)
    }

    @Test
    fun eachVideoGetsOneTryWithMpv() {
        val (two, exo, mpv) = pair(EngineMode.AUTO)
        val heard = Heard()
        two.listener = heard
        two.open("a", emptyMap(), 0)
        exo.listener!!.failed("no", unreachable = false)
        // the next video starts on Media3 again, and gets its own try
        two.open("b", emptyMap(), 0)
        assertSame(exo, two.current)
        exo.listener!!.failed("no", unreachable = false)
        assertEquals(listOf("a" to 0L, "b" to 0L), mpv.opened)
        assertTrue(heard.failures.isEmpty())
    }

    @Test
    fun theSettingIsReadOnlyWhereMpvIsIn() {
        val values = mapOf(EngineMode.ID to "mpv")
        assertEquals(EngineMode.MPV, PlayerSetup.from({ values[it] ?: "" }, BoxCaps(mpv = true)).engine)
        assertEquals(EngineMode.MEDIA3, PlayerSetup.from({ values[it] ?: "" }, BoxCaps(mpv = false)).engine)
        assertEquals(EngineMode.AUTO, PlayerSetup.from({ "" }, BoxCaps(mpv = true)).engine)
        assertEquals("true", BoxCaps(mpv = true).answer(BoxCaps.MPV))
    }

    @Test
    fun theAppLeavingTheScreenPutsThePlayingEngineToSleepAndBackNotTheOther() {
        val (two, exo, mpv) = pair(EngineMode.AUTO)
        two.open("https://video.example/film.mkv", emptyMap(), 0)
        assertTrue("Media3 lets go of its decoders", two.sleep())
        assertTrue(exo.asleep)
        assertFalse(mpv.asleep)
        two.wake()
        assertEquals(1, exo.wakes)
        assertEquals(0, mpv.wakes)
        // mpv keeps everything (the default): nothing to wake
        val (twoMpv, _, mpvOnly) = pair(EngineMode.MPV)
        twoMpv.open("https://video.example/film.mkv", emptyMap(), 0)
        assertFalse(twoMpv.sleep())
        assertFalse(mpvOnly.asleep)
    }
}
