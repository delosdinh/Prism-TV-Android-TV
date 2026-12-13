package com.prismtv.tv

import com.prismtv.core.live.Channel
import com.prismtv.tv.home.TrailerVideo
import com.prismtv.tv.live.LivePreview
import com.prismtv.tv.live.LivePreview.State
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePreviewTest {
    private class FakeVideo : TrailerVideo {
        var url: String? = null
        var headers: Map<String, String> = emptyMap()
        var drawn = false
        var failed = false
        var radio = false
        var starts = 0
        var stops = 0
        override fun start(url: String, volume: Float) = start(url, volume, emptyMap())
        override fun start(url: String, volume: Float, headers: Map<String, String>) {
            this.url = url
            this.headers = headers
            drawn = false
            failed = false
            starts++
        }
        override fun volume(v: Float) = Unit
        override fun stop() {
            url = null
            stops++
        }
        override val positionMs: Long get() = if (url != null && drawn) 0 else -1
        override val over: Boolean get() = url == null || failed
        override val noPicture: Boolean get() = radio
    }

    private var now = 0L
    private val video = FakeVideo()
    private val links = mutableMapOf(
        "a" to listOf("https://example.invalid/a.m3u8" to mapOf("User-Agent" to "VLC")),
        "b" to listOf("https://example.invalid/b.ts" to emptyMap()),
        "c" to emptyList(),
    )
    private val preview = LivePreview(video, streams = { links[it.id].orEmpty() }, clock = { now }, background = { runBlocking { it() } })
    private val a = Channel("a", "Channel A")
    private val b = Channel("b", "Channel B")
    private val c = Channel("c", "Channel C")

    private fun rest(ch: Channel?, ms: Long, can: Boolean = true) {
        preview.tick(ch, can)
        var left = ms
        while (left > 0) {
            val step = minOf(250L, left)
            now += step
            left -= step
            preview.tick(ch, can)
        }
    }

    @Test
    fun aChannelRestedOnForFiveSecondsPlaysInTheSmallScreenAndStopsWhenTheFocusMoves() {
        rest(a, 4_750)
        assertEquals(State.NONE, preview.state)
        assertNull(video.url)
        rest(a, 250)
        assertEquals(State.WAIT, preview.state)
        assertEquals("https://example.invalid/a.m3u8", video.url)
        assertEquals("VLC", video.headers["User-Agent"])
        video.drawn = true
        rest(a, 250)
        assertEquals(State.LIVE, preview.state)
        assertEquals("a", preview.playing)
        // the focus moves: it stops at once
        rest(b, 0)
        assertNull(video.url)
        assertEquals(State.NONE, preview.state)
        assertNull(preview.playing)
    }

    @Test
    fun nothingStartsWhileSomethingElsePlaysOrTheFocusIsElsewhere() {
        rest(a, 10_000, can = false)
        assertEquals(0, video.starts)
        rest(null, 10_000)
        assertEquals(0, video.starts)
    }

    @Test
    fun aChannelWithoutAPictureIsLeftAloneForThisVisit() {
        // no link
        rest(c, 5_000)
        assertEquals(State.NO_PREVIEW, preview.state)
        // a failure
        rest(b, 5_000)
        video.failed = true
        rest(b, 250)
        assertEquals(State.NO_PREVIEW, preview.state)
        // a radio channel: sound and no picture for 2.5 s
        video.failed = false
        rest(a, 5_000)
        video.radio = true
        rest(a, 2_500)
        assertEquals(State.NO_PREVIEW, preview.state)
        assertNull(video.url)
        // coming back to it in the same visit: still none, nothing started again
        val starts = video.starts
        rest(b, 0)
        rest(a, 10_000)
        assertEquals(State.NO_PREVIEW, preview.state)
        assertEquals(starts, video.starts)
        // the next visit tries again
        preview.leave()
        video.radio = false
        rest(a, 5_000)
        assertEquals(State.WAIT, preview.state)
    }

    @Test
    fun aPictureThatNeverComesIsGivenUpAfterTwentySeconds() {
        rest(a, 5_000)
        assertEquals(State.WAIT, preview.state)
        rest(a, LivePreview.OPEN_WAIT_MS - 250)
        assertEquals(State.WAIT, preview.state)
        rest(a, 250)
        assertEquals(State.NO_PREVIEW, preview.state)
        assertTrue(video.stops > 0)
    }
}
