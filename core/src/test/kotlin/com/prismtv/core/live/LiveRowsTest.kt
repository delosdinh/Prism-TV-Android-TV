package com.prismtv.core.live

import com.prismtv.core.browse.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's Channels Watched Lately (the add-on's iptv.row('live_recent') and _item). */
class LiveRowsTest {
    private val now = 1_767_225_600L

    @Test
    fun theChannelsWatchedLatelyComeNewestFirstWithWhatIsOn() {
        val channels = SampleLive.channels()
        val guide = SampleLive.guide(now)
        val news = channels[0]
        val chess = channels.first { it.name == "Chess Live" }
        // the newest first, a channel the sources no longer have left out
        val cards = LiveRows.recent(channels, guide, listOf(chess.id, "gone", news.id), now)
        assertEquals(listOf("Chess Live", "Harbour News"), cards.map { it.title })
        val card = cards[1]
        assertEquals(Kind.FOLDER, card.kind)
        assertEquals(news.id, card.channel)
        assertEquals("channel:${news.id}", card.key)
        assertFalse("a channel's name is not Prism TV's own words", card.ownName)
        val (on, next) = guide.nowNext(news.tvgId, now)
        assertEquals("Now: ${on!!.title}  ·  Next: ${next!!.title}", card.subtitle)
        assertEquals("the line is not the story again", news.description, card.plot)
        assertEquals(listOf("News"), card.genres)
        // no guide: its own description over the rows, nothing under the card
        assertEquals("", cards[0].subtitle)
        assertEquals("A channel with no programme guide.", cards[0].plot)
    }

    @Test
    fun aProvidersCategoryShowsItsProviderAndTheGuideIsNotNeeded() {
        val ch = Channel(id = "a1", name = "Arte", tvgId = "arte.fr", group = "Freeview · Culture", logo = "https://logo.example/arte.png")
        val card = LiveRows.card(ch, null, now)
        assertEquals(listOf("Freeview"), card.genres)
        assertEquals("", card.subtitle)
        assertEquals("https://logo.example/arte.png", card.logo)
        assertEquals("", card.landscape)
        assertTrue(LiveRows.recent(listOf(ch), null, emptyList(), now).isEmpty())
    }
}
