package com.prismtv.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicQueueTest {
    private fun songs(n: Int) = (0 until n).map { MusicItem("x", MusicKind.TRACK, "$it", title = "S$it") }
    private fun ids(q: MusicQueue) = q.songs.map { it.id }

    @Test
    fun `next, the end, repeat all and repeat one`() {
        val q = MusicQueue()
        q.set(songs(3), 1)
        assertEquals("1", q.now!!.id)
        assertEquals(listOf("2"), q.upNext.map { it.id })
        assertEquals("2", q.next(auto = true)!!.id)
        assertTrue(q.isLast)
        assertNull(q.next(auto = true))
        assertEquals(MusicQueue.Repeat.ALL, q.nextRepeat())
        assertEquals("0", q.peekNext()!!.id)
        assertEquals("0", q.next(auto = true)!!.id)
        assertEquals(MusicQueue.Repeat.ONE, q.nextRepeat())
        assertEquals("0", q.next(auto = true)!!.id)
        // Next by hand still moves on with repeat one
        assertEquals("1", q.next(auto = false)!!.id)
        assertEquals(MusicQueue.Repeat.OFF, q.nextRepeat())
    }

    @Test
    fun `shuffle keeps the song that plays first and goes back to the order`() {
        val q = MusicQueue(java.util.Random(7))
        q.set(songs(8), 3)
        q.shuffle(true)
        assertEquals("3", q.now!!.id)
        assertEquals(0, q.at)
        assertEquals(songs(8).map { it.id }.toSet(), ids(q).toSet())
        q.next(auto = false)
        val playing = q.now!!.id
        q.shuffle(false)
        assertEquals(songs(8).map { it.id }, ids(q))
        assertEquals(playing, q.now!!.id)
    }

    @Test
    fun `play next, add to the end, jump and previous`() {
        val q = MusicQueue()
        q.set(songs(3), 0)
        q.playNext(listOf(MusicItem("x", MusicKind.TRACK, "n")))
        q.addToEnd(listOf(MusicItem("x", MusicKind.TRACK, "e")))
        assertEquals(listOf("0", "n", "1", "2", "e"), ids(q))
        assertEquals("2", q.jump(2)!!.id)
        assertEquals("1", q.previous(restart = false)!!.id)
        assertEquals("1", q.previous(restart = true)!!.id)
        assertNull(q.jump(9))
        q.clear()
        assertNull(q.now)
        q.addToEnd(songs(2))
        assertEquals("0", q.now!!.id)
    }

    @Test
    fun `move up and down within Up Next, remove, and autoplay's songs taken out`() {
        val q = MusicQueue()
        q.set(songs(6), 1)
        // Up Next is 2 3 4 5: the second (3) down one, then up two (never before the song that plays)
        assertEquals(2, q.move(1, 1))
        assertEquals(listOf("0", "1", "2", "4", "3", "5"), ids(q))
        assertEquals(0, q.move(2, -2))
        assertEquals(listOf("0", "1", "3", "2", "4", "5"), ids(q))
        assertEquals(-1, q.move(0, -1))
        assertEquals(-1, q.move(3, 1))
        assertEquals("2", q.remove(1)!!.id)
        assertEquals(listOf("3", "4", "5"), q.upNext.map { it.id })
        assertNull(q.remove(3))
        // a move made without shuffle is the order Shuffle goes back to; a removed song does not come back
        q.shuffle(true)
        q.shuffle(false)
        assertEquals(listOf("0", "1", "3", "4", "5"), ids(q))
        assertEquals(2, q.removeUpcoming(setOf("4", "5", "0").map { "x|track|$it" }.toSet()))
        assertEquals(listOf("0", "1", "3"), ids(q))
        assertEquals("1", q.now!!.id)
    }
}
