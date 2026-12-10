package io.github.sevgjan.c60

import kotlinx.serialization.Serializable

@Serializable
data class Song(val path: String, val title: String, val artist: String, val ms: Long)

/** A C60: two sides of up to thirty minutes, played in order, with no skipping. */
@Serializable
data class Tape(
    val name: String = "Untitled tape",
    val a: List<Song> = emptyList(),
    val b: List<Song> = emptyList(),
    val side: Int = 0,
    val posMs: Long = 0,
) {
    fun songs(s: Int = side) = if (s == 0) a else b
    fun used(s: Int) = songs(s).sumOf { it.ms }
    val empty: Boolean get() = a.isEmpty() && b.isEmpty()

    /** Which song is under the head at [pos] on side [s], and how far into it; null past the last song. */
    fun at(pos: Long, s: Int = side): Pair<Int, Long>? {
        var start = 0L
        songs(s).forEachIndexed { i, song -> if (pos < start + song.ms) return i to (pos - start); start += song.ms }
        return null
    }

    fun startOf(index: Int, s: Int = side): Long = songs(s).take(index).sumOf { it.ms }

    /** Turning the cassette over: the head is now as far from the end of the other side as it was from the start. */
    fun flipped(): Tape = copy(side = 1 - side, posMs = (SIDE_MS - posMs).coerceIn(0, SIDE_MS))

    /** Adds [song] to the first side with room for it, or returns null when the tape is full. */
    fun record(song: Song): Tape? = when {
        used(0) + song.ms <= SIDE_MS -> copy(a = a + song)
        used(1) + song.ms <= SIDE_MS -> copy(b = b + song)
        else -> null
    }

    fun has(path: String) = a.any { it.path == path } || b.any { it.path == path }

    /** Takes a song off the tape; the head stays where it was, within what is left. */
    fun erase(path: String): Tape {
        val t = copy(a = a.filterNot { it.path == path }, b = b.filterNot { it.path == path })
        return t.copy(posMs = t.posMs.coerceAtMost(t.used(t.side)))
    }

    /** Records every song not yet on the tape, in order, while there is room. */
    fun fill(songs: List<Song>): Tape = songs.filterNot { has(it.path) }.fold(this) { t, s -> t.record(s) ?: t }

    companion object {
        const val SIDE_MS = 30 * 60 * 1000L

        fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }
    }
}
