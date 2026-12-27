package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndScreensTest {
    private fun credits(vararg spans: Pair<Double, Double?>) = mapOf("credits" to spans.map { Segments.Span(it.first, it.second) })

    @Test
    fun theEndScreenComesAtTheFirstStretchOfCreditsInTheSecondHalf() {
        // an early stretch (the opening titles) is not the end credits; the first late one is
        val s = credits(30.0 to 90.0, 6000.0 to 6200.0, 6260.0 to 6500.0)
        assertEquals(6000.0, Segments.creditsStart(s, 6600.0)!!, 0.0)
        // without the length, the first stretch there is
        assertEquals(30.0, Segments.creditsStart(s)!!, 0.0)
        assertNull(Segments.creditsStart(emptyMap(), 6600.0))
    }

    @Test
    fun aGapBetweenStretchesIsAMidCreditsSceneAndWhatFollowsTheLastIsPostCredits() {
        val total = 6600.0
        val s = credits(6000.0 to 6200.0, 6260.0 to 6500.0)
        assertEquals(listOf(Segments.Scene(6200.0, mid = true), Segments.Scene(6500.0, mid = false)), Segments.scenes(s, total))
        assertEquals(listOf(6200.0 to "Mid-Credits", 6500.0 to "Post-Credits"), Segments.sceneLabels(Segments.scenes(s, total)))
        // two of a kind are numbered
        val three = credits(6000.0 to 6100.0, 6160.0 to 6300.0, 6340.0 to 6500.0)
        assertEquals(listOf("Mid-Credits 1", "Mid-Credits 2", "Post-Credits"), Segments.sceneLabels(Segments.scenes(three, total)).map { it.second })
    }

    @Test
    fun aShortGapAPreviewCreditsToTheEndOrNoLengthAreNoScene() {
        val total = 2700.0
        // a 5 s gap (a studio's logo) and credits that run to the end
        assertEquals(emptyList<Segments.Scene>(), Segments.scenes(credits(2500.0 to 2600.0, 2605.0 to 2700.0), total))
        // an open end (to the video's end) is no post-credits scene
        assertEquals(emptyList<Segments.Scene>(), Segments.scenes(credits(2500.0 to null), total))
        // an episode's "next time on" after the credits is a preview, not a scene
        val withPreview = credits(2500.0 to 2620.0) + ("preview" to listOf(Segments.Span(2625.0, 2700.0)))
        assertEquals(emptyList<Segments.Scene>(), Segments.scenes(withPreview, total))
        // without the video's length nothing is known
        assertEquals(emptyList<Segments.Scene>(), Segments.scenes(credits(6000.0 to 6200.0, 6260.0 to 6500.0), 0.0))
    }

    @Test
    fun watchCreditsHasTheTopRowAndTheScenesFillRowsNoWiderThanTheCorner() {
        // made-up widths: Watch Credits 140, a scene 125 (two fit in 320 with an 8 gap, three do not)
        val width = { s: String -> if (s == "Watch Credits") 140f else 125f }
        assertEquals(listOf(listOf(0)), EndScreens.cornerRows(listOf("Watch Credits"), width, 320f, 8f))
        assertEquals(listOf(listOf(0), listOf(1, 2)), EndScreens.cornerRows(listOf("Watch Credits", "Mid-Credits", "Post-Credits"), width, 320f, 8f))
        assertEquals(
            listOf(listOf(0), listOf(1, 2), listOf(3)),
            EndScreens.cornerRows(listOf("Watch Credits", "Mid-Credits 1", "Mid-Credits 2", "Post-Credits"), width, 320f, 8f),
        )
        // narrow buttons: three to a row at most
        assertEquals(listOf(listOf(0), listOf(1, 2, 3), listOf(4)), EndScreens.cornerRows(listOf("W", "a", "b", "c", "d"), { 60f }, 320f, 8f))
        assertEquals(emptyList<List<Int>>(), EndScreens.cornerRows(emptyList(), width, 320f, 8f))
    }

    @Test
    fun theNextEpisodesWordsFollowSpoilers() {
        assertEquals("S2 E5  ·  The Long Way Round" to "A plot.", EndScreens.nextEpisodeText(2, 5, "The Long Way Round", "A plot.", "show"))
        assertEquals("S2 E5  ·  The Long Way Round" to "A plot.", EndScreens.nextEpisodeText(2, 5, "The Long Way Round", "A plot.", "blur"))
        assertEquals("Season 2  ·  Episode 5" to "", EndScreens.nextEpisodeText(2, 5, "The Long Way Round", "A plot.", "hide"))
        assertEquals("Special 3" to "", EndScreens.nextEpisodeText(0, 3, "", "", "show"))
        // an episode watched already is shown as it is
        assertEquals("show", EndScreens.spoilers("hide", fresh = false))
        assertEquals("hide", EndScreens.spoilers("hide", fresh = true))
        assertEquals("show", EndScreens.spoilers("", fresh = true))
        assertEquals("48m  ·  14 Mar 2025", EndScreens.episodeFacts(48, "2025-03-14"))
    }
}
