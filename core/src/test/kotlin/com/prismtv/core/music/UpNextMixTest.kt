package com.prismtv.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpNextMixTest {
    private fun song(id: String, title: String, artist: String, src: String = "catalog") =
        MusicItem(src, MusicKind.TRACK, id, title = title, artist = artist)

    private val playing = song("p", "Gold", "Aurora Lane")
    private val radio = (1..10).map { song("r$it", "Radio $it", if (it % 2 == 0) "Coastal" else "Sola") }

    @Test
    fun `the radio's order with one of your own fitting songs in every four`() {
        val yours = listOf(
            song("y1", "Mine One", "Coastal"),
            song("y2", "Mine Two", "Aurora Lane", src = "library"),
            song("y3", "Elsewhere", "Nobody Here"),
        )
        val out = UpNextMix.pick(radio, yours, playing, listOf(playing), room = 12, random = java.util.Random(1))
        assertEquals(12, out.size)
        // the fourth and the eighth are yours (by the playing song's artist or one the radio brought); never the one
        // by an artist that has nothing to do with it
        assertTrue(out[3].id in setOf("y1", "y2"))
        assertTrue(out[7].id in setOf("y1", "y2"))
        assertTrue(out.none { it.id == "y3" })
        assertEquals(radio.map { it.id }, out.filter { it.id.startsWith("r") }.map { it.id })
    }

    @Test
    fun `nothing already in the queue, nor the same song from another source, and no more than the room`() {
        val have = listOf(playing, song("r1", "Radio 1", "Sola"), song("x", "Radio 2 (2011 Remaster)", "Coastal", src = "plex"))
        val yours = listOf(song("lib-gold", "Gold", "Aurora Lane", src = "library"))
        val out = UpNextMix.pick(radio, yours, playing, have, room = 3)
        assertEquals(listOf("r3", "r4", "r5"), out.map { it.id })
        assertTrue(UpNextMix.pick(radio, yours, playing, have, room = 0).isEmpty())
    }

    @Test
    fun `with no radio your own songs keep the music going`() {
        val yours = listOf(song("y1", "One", "Anyone"), song("y2", "Two", "Someone"), song("y1", "One", "Anyone"))
        val out = UpNextMix.pick(emptyList(), yours, playing, listOf(playing), room = 10)
        assertEquals(setOf("y1", "y2"), out.map { it.id }.toSet())
        assertEquals(2, out.size)
    }
}
