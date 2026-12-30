package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Subtitles that come on by themselves: muted, and for the stretch skipped back over (the add-on's own cases). */
class AutoSubsTest {
    private val forced = Engine.Track("0", "English · Forced", false, "eng", forced = true)
    private val english = Engine.Track("1", "English", false, "en")
    private val viet = Engine.Track("2", "Vietnamese", false, "vie")

    private inner class Video(var subs: List<Engine.Track> = listOf(forced, english, viet), private val sound: String = "eng") : Engine {
        var lent: String? = null
        var backs = 0
        override var listener: Engine.Listener? = null
        override val positionMs = 0L
        override val durationMs = 0L
        override val bufferedMs = 0L
        override val audioTracks get() = listOf(Engine.Track("a", "Sound", true, sound))
        override val subtitleTracks get() = subs
        override fun open(url: String, headers: Map<String, String>, startMs: Long) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(ms: Long) = Unit
        override fun stop() = Unit
        override fun lendSubtitles(id: String): Boolean {
            lent = id
            return true
        }
        override fun takeBackSubtitles() {
            lent = null
            backs++
        }
    }

    @Test
    fun theAudiosLanguageFirstWhenItIsYoursAndNeverForced() {
        val all = listOf(forced, english, viet)
        assertEquals(english, AutoSubs.pick(all, "en", listOf("en", "vi")))
        assertEquals(english, AutoSubs.pick(all, "eng", listOf("vi", "en")))
        assertEquals(viet, AutoSubs.pick(all, "fr", listOf("vi", "en")))
        assertNull(AutoSubs.pick(all, "ja", listOf("de")))
        assertNull(AutoSubs.pick(listOf(forced), "en", listOf("en")))
        val plain = Engine.Track("4", "Unknown language", false, "und")
        assertEquals(plain, AutoSubs.pick(listOf(plain), "", listOf("en")))
        assertNull(AutoSubs.pick(listOf(Engine.Track("4", "German", false, "ger")), "en", listOf("en", "vi")))
        // the plain ones before those for the hard of hearing
        val sdh = Engine.Track("5", "English · SDH", false, "en", described = true)
        assertEquals(english, AutoSubs.pick(listOf(sdh, english), "en", listOf("en")))
        assertEquals(sdh, AutoSubs.pick(listOf(sdh, viet), "en", listOf("en")))
    }

    @Test
    fun onWhileMutedAndBackAsTheyWere() {
        val v = Video()
        val a = AutoSubs()
        a.reset("both")
        a.tick(v, 1_000, { false }, listOf("en"))
        assertNull(v.lent)
        a.tick(v, 2_000, { true }, listOf("en"))
        assertEquals("1", v.lent)
        a.tick(v, 3_000, { true }, listOf("en"))
        a.tick(v, 4_000, { false }, listOf("en"))
        assertNull(v.lent)
        assertEquals(1, v.backs)
    }

    @Test
    fun subtitlesAlreadyOnAndOnesChosenMeanwhileStay() {
        val v = Video(listOf(english.copy(chosen = true)))
        val a = AutoSubs()
        a.reset("")
        a.tick(v, 1_000, { true }, listOf("en"))
        a.tick(v, 2_000, { false }, listOf("en"))
        assertNull(v.lent)
        assertEquals(0, v.backs)
        // only the forced ones show: as good as none
        v.subs = listOf(forced.copy(chosen = true), english)
        a.tick(v, 3_000, { true }, listOf("en"))
        assertEquals("1", v.lent)
        a.chosen()
        a.tick(v, 4_000, { false }, listOf("en"))
        assertEquals(0, v.backs)
    }

    @Test
    fun afterSkippingBackUntilPastThePlaceJumpedFrom() {
        val v = Video()
        val a = AutoSubs()
        a.reset("both")
        a.moved(600_000, 590_000)
        a.tick(v, 590_500, { false }, listOf("en"))
        assertEquals("1", v.lent)
        a.moved(599_000, 589_000)
        assertEquals(600_000, a.until)
        a.tick(v, 600_200, { false }, listOf("en"))
        assertEquals("1", v.lent)
        a.tick(v, 600_600, { false }, listOf("en"))
        assertNull(v.lent)
    }

    @Test
    fun whichJumpsCount() {
        val a = AutoSubs()
        a.reset("both")
        a.moved(501_000, 500_000)
        assertEquals(0, a.until)
        a.moved(500_000, 100_000)
        assertEquals(0, a.until)
        a.moved(120_000, 100_000)
        assertEquals(120_000, a.until)
        // forward, but not past it: still on; past it: over
        a.moved(100_000, 110_000)
        assertEquals(120_000, a.until)
        a.moved(110_000, 130_000)
        assertEquals(0, a.until)
        // a long jump back ends a stretch too
        a.moved(120_000, 100_000)
        a.moved(100_000, 10_000)
        assertEquals(0, a.until)
        for (off in listOf("muted", "off")) {
            a.reset(off)
            a.moved(120_000, 100_000)
            assertEquals(0, a.until)
        }
    }

    @Test
    fun onlyJumpsOfThirtySecondsOrLessTurnThemOn() {
        // (Kodi 0.99.146) a jump back to find a scene is not a missed line: 30 s at most, not a minute
        val a = AutoSubs()
        a.reset("both")
        a.moved(300_000, 270_000)
        assertEquals(300_000, a.until)
        a.reset("both")
        a.moved(300_000, 255_000)
        assertEquals(0, a.until)
    }

    @Test
    fun mutedAndSkippedBackTogetherEndOnlyWhenBothAreOver() {
        val v = Video()
        val a = AutoSubs()
        a.reset("both")
        a.moved(110_000, 100_000)
        a.tick(v, 100_000, { true }, listOf("en"))
        a.tick(v, 111_000, { true }, listOf("en"))
        assertEquals("1", v.lent)
        a.tick(v, 112_000, { false }, listOf("en"))
        assertNull(v.lent)
    }

    @Test
    fun offAsksNothing() {
        val v = Video()
        val a = AutoSubs()
        for (m in listOf("off", "skipback")) {
            a.reset(m)
            a.tick(v, 1_000, { error("asked") }, listOf("en"))
        }
        assertNull(v.lent)
    }
}
