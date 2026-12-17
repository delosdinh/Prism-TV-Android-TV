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
}
