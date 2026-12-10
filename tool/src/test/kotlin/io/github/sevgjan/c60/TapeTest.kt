package io.github.sevgjan.c60

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TapeTest {
    private fun s(min: Int, n: Int = min) = Song("/x/$n", "Song $n", "Artist", min * 60_000L)

    @Test
    fun songsFillSideAThenSideB() {
        var t = Tape()
        for (i in 1..7) t = t.add(s(4, i))!! // 28 min on A
        t = t.add(s(4, 8))!!                 // doesn't fit A, starts B
        assertEquals(7, t.a.size)
        assertEquals(1, t.b.size)
        for (i in 9..14) t = t.add(s(4, i))!!
        assertNull(t.add(s(4, 15)))
        assertEquals(t, t.add(s(4, 3)))      // already on the tape
        assertEquals(2 * 60_000L, t.free())
    }

    @Test
    fun sidesFollowTheOrder() {
        // Once a song goes to B, everything after it does too, even a short one.
        val t = Tape(list = listOf(s(20, 1), s(15, 2), s(1, 3)))
        assertEquals(listOf("/x/1"), t.a.map { it.path })
        assertEquals(listOf("/x/2", "/x/3"), t.b.map { it.path })
        assertEquals(1 to 1, t.place(2))
        // Moving the short one up puts it on A.
        val m = t.moved(2, 1)
        assertEquals(listOf("/x/1", "/x/3"), m.a.map { it.path })
        assertTrue(m.over.isEmpty())
        // Too much for both sides spills over.
        val full = Tape(list = listOf(s(25, 1), s(25, 2), s(25, 3)))
        assertEquals(1, full.over.size)
        assertEquals(2 to 0, full.place(2))
    }

    @Test
    fun positionMapsToSongs() {
        val t = Tape(list = listOf(s(3, 1), s(5, 2)))
        assertEquals(0 to 60_000L, t.at(60_000))
        assertEquals(1 to 30_000L, t.at(210_000))
        assertNull(t.at(9 * 60_000))
        assertEquals(180_000L, t.startOf(1))
    }

    @Test
    fun flippingMirrorsTheHead() {
        val t = Tape(posMs = 10 * 60_000L)
        val f = t.flipped()
        assertEquals(1, f.side)
        assertEquals(20 * 60_000L, f.posMs)
        assertEquals(t, f.flipped())
        assertEquals("1:05", Tape.clock(65_000))
    }

    @Test
    fun fillAndRemove() {
        val songs = (1..20).map { s(4, it) }
        val t = Tape().fill(songs)
        assertEquals(7, t.a.size)
        assertEquals(7, t.b.size)
        assertEquals(t, t.fill(songs))
        // Taking one off side A pulls the first song of side B up.
        val r = t.remove("/x/2")
        assertEquals(7, r.a.size)
        assertEquals(6, r.b.size)
    }

    @Test
    fun shelfAddsDeletesAndMigrates() {
        var sh = Shelf()
        sh = sh.added("Road")
        assertEquals(2L, sh.current)
        assertEquals("Road", sh.now.name)
        assertEquals(Look.Chrome, sh.now.look)
        sh = sh.deleted(2)
        assertEquals(1L, sh.current)
        val last = Shelf().deleted(1)
        assertEquals(1, last.tapes.size)
        val old = Shelf.fromOld(Shelf.Companion.OldTape("Late summer", listOf(s(3, 1)), listOf(s(4, 2)), 1, 5_000), Look.Clear)
        assertEquals(listOf("/x/1", "/x/2"), old.now.list.map { it.path })
        assertEquals(Look.Clear, old.now.look)
    }
}
