package com.prismtv.tv

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.home.CardTrailer
import com.prismtv.tv.home.HomeTrailer
import com.prismtv.tv.home.TrailerVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTrailerTest {
    private class FakeVideo : TrailerVideo {
        var url: String? = null
        var level = 0f
        var at = -1L
        var ended = false
        override fun start(url: String, volume: Float) {
            this.url = url
            level = volume
            at = -1
            ended = false
        }
        override fun volume(v: Float) {
            level = v
        }
        override fun stop() {
            url = null
        }
        override val positionMs: Long get() = if (url == null) -1 else at
        override val over: Boolean get() = url == null || ended
    }

    private val store = SettingsStore(MemoryBackend())
    private val video = FakeVideo()
    private var clock = 1_000_000L
    private val asked = mutableListOf<String>()
    private val trailer = HomeTrailer(store, video, find = { t, done ->
        asked += t.title
        done(if (t.tmdb == 9) null else "https://trailers.invalid/${t.tmdb}.mp4")
    }, now = { clock })

    private val film = Title(Kind.MOVIE, tmdb = 603, title = "A Film")
    private val other = Title(Kind.MOVIE, tmdb = 604, title = "Another")

    private fun run(ms: Long, focus: Title?, onHome: Boolean = true, busy: Boolean = false) {
        var left = ms
        while (left > 0) {
            clock += 250
            left -= 250
            trailer.tick(focus, onHome, busy)
        }
    }

    @Test
    fun offByDefaultNothingStarts() {
        run(20_000, film)
        assertTrue(asked.isEmpty())
        assertNull(video.url)
    }

    @Test
    fun restingOnATitleStartsItsTrailerThenThePictureGivesWayAndBackStopsIt() {
        store["trailer_mode"] = "background"
        store["trailer_delay"] = "3"
        run(2_500, film)
        assertNull(video.url)
        run(750, film)
        assertEquals("https://trailers.invalid/603.mp4", video.url)
        assertTrue(trailer.shown && trailer.playing && !trailer.live)
        // a little lower to start (60 % set: 42 %), up to 60 % once the picture is in
        assertEquals(0.42f, video.level, 0.001f)
        video.at = 700
        run(250, film)
        assertTrue(trailer.live)
        run(1_000, film)
        assertEquals(0.6f, video.level, 0.001f)
        // never going full screen by default
        run(60_000, film)
        assertFalse(trailer.going)
        // Back: the picture fades back over it, then it stops, and it is not played again for this title
        trailer.stop()
        assertFalse(trailer.live)
        assertFalse(trailer.playing)
        run(1_000, film)
        assertNull(video.url)
        assertFalse(trailer.shown)
        run(20_000, film)
        assertEquals(1, asked.size)
    }

    @Test
    fun anotherCardOrLeavingHomeStopsItAndFullScreenTakesKeys() {
        store["trailer_mode"] = "background"
        store["trailer_delay"] = "1"
        store["trailer_full"] = "10"
        run(1_250, film)
        video.at = 700
        run(500, film)
        assertTrue(trailer.live)
        run(10_000, film)
        assertTrue(trailer.going)
        assertTrue(trailer.takesKeys)
        // full screen: the focus is no reason to stop; a key is
        run(1_000, null)
        assertTrue(trailer.playing)
        trailer.stop()
        run(1_000, null)
        assertNull(video.url)
        // another card: its own trailer after the wait; moving on stops it
        run(1_250, other)
        assertEquals("https://trailers.invalid/604.mp4", video.url)
        run(250, film)
        run(1_000, film)
        assertEquals("https://trailers.invalid/603.mp4", video.url)
        run(250, film, onHome = false)
        run(250, film, onHome = false)
        assertNull(video.url)
    }

    @Test
    fun aFilmOrMusicStopsItAndATitleWithNoTrailerIsNotAskedAgain() {
        store["trailer_mode"] = "fullscreen"
        store["trailer_delay"] = "1"
        run(1_250, film)
        video.at = 700
        run(250, film)
        // Full screen: the page goes as soon as the picture is in
        assertTrue(trailer.going)
        run(250, film, busy = true)
        assertNull(video.url)
        assertFalse(trailer.shown)
        val none = Title(Kind.MOVIE, tmdb = 9, title = "No Trailer")
        run(5_000, none)
        assertEquals(listOf("A Film", "No Trailer"), asked)
        // an episode's trailer is its show's; the bar has none
        assertEquals("tv:77", HomeTrailer.keyOf(Title(Kind.EPISODE, tmdb = 77, title = "Pilot")))
        assertEquals("", HomeTrailer.keyOf(null))
    }

    @Test
    fun aCardsTrailerStartsTwoSecondsAfterItsWordsAndStopsWithAnotherTitle() {
        val card = CardTrailer(store, video, find = { t, done -> asked += t.title; done("https://trailers.invalid/c${t.tmdb}.mp4") }, now = { clock })
        fun step(ms: Long, t: Title?, ready: Boolean, open: Boolean = true) {
            var left = ms
            while (left > 0) {
                clock += 250
                left -= 250
                card.tick(t, ready, open)
            }
        }
        // the card's words not on show yet: nothing
        step(5_000, film, ready = false)
        assertNull(video.url)
        // looked up as soon as the words are in; played two seconds later
        step(250, film, ready = true)
        assertEquals(listOf("A Film"), asked)
        step(1_500, film, ready = true)
        assertNull(video.url)
        step(500, film, ready = true)
        assertEquals("https://trailers.invalid/c603.mp4", video.url)
        assertEquals(1.35f, card.zoom, 0.001f)
        video.at = 700
        step(250, film, ready = false)
        assertTrue(card.live)
        // Down (the full page, no longer the card) keeps it; another title stops it
        step(1_000, film, ready = false)
        assertTrue(card.playing)
        step(250, other, ready = true)
        assertNull(video.url)
        assertFalse(card.shown)
        // switched off in Settings: never
        store["trailer_card"] = "false"
        step(5_000, other, ready = true)
        assertNull(video.url)
    }

    @Test
    fun aCardsTrailerPlaysAgainWhenTheCardOpensAgain() {
        val card = CardTrailer(store, video, find = { _, done -> done("https://trailers.invalid/again.mp4") }, now = { clock })
        fun step(ms: Long, ready: Boolean, open: Boolean) {
            var left = ms
            while (left > 0) {
                clock += 250
                left -= 250
                card.tick(film, ready, open)
            }
        }
        step(2_500, ready = true, open = true)
        assertTrue(card.playing)
        // Back: the card closes and its trailer stops
        step(250, ready = false, open = false)
        assertFalse(card.playing)
        step(1_000, ready = false, open = false)
        // the same title's card again: its trailer plays again
        step(2_500, ready = true, open = true)
        assertTrue(card.playing)
        assertEquals("https://trailers.invalid/again.mp4", video.url)
    }
}
