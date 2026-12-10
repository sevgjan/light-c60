package io.github.sevgjan.c60

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TapeTest {
    private fun s(min: Int) = Song("/x/$min", "Song $min", "Artist", min * 60_000L)

    @Test
    fun recordingFillsSideAThenSideB() {
        var t = Tape()
        repeat(7) { t = t.record(s(4))!! } // 28 min on A
        t = t.record(s(4))!!               // doesn't fit A, goes to B
        assertEquals(7, t.a.size)
        assertEquals(1, t.b.size)
        var full = t
        repeat(6) { full = full.record(s(4))!! }
        assertNull(full.record(s(4)))
    }

    @Test
    fun positionMapsToSongs() {
        val t = Tape(a = listOf(s(3), s(5)))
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
    fun fillAndErase() {
        val songs = (1..20).map { s(4) .copy(path = "/x/$it") }
        val t = Tape().fill(songs)
        assertEquals(7, t.a.size)
        assertEquals(7, t.b.size)
        assertEquals(t, t.fill(songs))
        val e = t.copy(posMs = 28 * 60_000L).erase("/x/2")
        assertEquals(6, e.a.size)
        assertEquals(24 * 60_000L, e.posMs)
    }
}
