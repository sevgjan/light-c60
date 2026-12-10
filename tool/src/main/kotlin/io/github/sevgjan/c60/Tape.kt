package io.github.sevgjan.c60

import kotlinx.serialization.Serializable

@Serializable
data class Song(
    val path: String,
    val title: String,
    val artist: String,
    val ms: Long,
    val album: String = "",
    val albumArtist: String = "",
    val track: Int = 0,
    val disc: Int = 0,
)

/**
 * A C60: up to thirty minutes a side. The songs are one list, in the order they play: side A takes
 * them until the next one doesn't fit, side B takes the rest, and anything past that doesn't fit
 * on the tape (it stays listed, greyed, until it's moved or taken off).
 */
@Serializable
data class Tape(
    val id: Long = 1,
    val name: String = "Tape 1",
    val list: List<Song> = emptyList(),
    val look: Look = Look.Classic,
    val side: Int = 0,
    val posMs: Long = 0,
) {
    private val sides: List<List<Song>> by lazy { split(list) }

    val a: List<Song> get() = sides[0]
    val b: List<Song> get() = sides[1]
    val over: List<Song> get() = sides[2]
    val empty: Boolean get() = list.isEmpty()

    fun songs(s: Int = side): List<Song> = sides[s]
    fun used(s: Int): Long = songs(s).sumOf { it.ms }
    fun has(path: String) = list.any { it.path == path }

    /** Which song is under the head at [pos] on side [s], and how far into it; null past the last song. */
    fun at(pos: Long, s: Int = side): Pair<Int, Long>? {
        var start = 0L
        songs(s).forEachIndexed { i, song -> if (pos < start + song.ms) return i to (pos - start); start += song.ms }
        return null
    }

    fun startOf(index: Int, s: Int = side): Long = songs(s).take(index).sumOf { it.ms }

    /** Where the [i]th song of the list sits: its side (2 = doesn't fit) and its number on that side. */
    fun place(i: Int): Pair<Int, Int> {
        val na = a.size; val nb = b.size
        return when {
            i < na -> 0 to i
            i < na + nb -> 1 to i - na
            else -> 2 to i - na - nb
        }
    }

    /** Turning the cassette over: the head is now as far from the end of the other side as it was from the start. */
    fun flipped(): Tape = copy(side = 1 - side, posMs = (SIDE_MS - posMs).coerceIn(0, SIDE_MS))

    /** Adds [song] at the end, or returns null when it would not fit on the tape. */
    fun add(song: Song): Tape? {
        if (has(song.path)) return this
        val t = copy(list = list + song)
        return if (t.over.isEmpty()) t else null
    }

    fun remove(path: String): Tape = copy(list = list.filterNot { it.path == path })

    fun moved(from: Int, to: Int): Tape = copy(list = list.toMutableList().apply { add(to, removeAt(from)) })

    /** Adds every song not yet on the tape, in order, while there is room. */
    fun fill(songs: List<Song>): Tape = songs.fold(this) { t, s -> t.add(s) ?: t }

    /** Room left for songs added at the end. */
    fun free(): Long = if (b.isEmpty()) (SIDE_MS - used(0)) + SIDE_MS else SIDE_MS - used(1)

    val length: Long get() = list.sumOf { it.ms }

    companion object {
        const val SIDE_MS = 30 * 60 * 1000L

        fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

        fun split(list: List<Song>): List<List<Song>> {
            val a = mutableListOf<Song>(); val b = mutableListOf<Song>(); val over = mutableListOf<Song>()
            var side = 0; var used = 0L
            for (s in list) {
                if (side == 0 && used + s.ms <= SIDE_MS) { a += s; used += s.ms; continue }
                if (side == 0) { side = 1; used = 0 }
                if (side == 1 && used + s.ms <= SIDE_MS) { b += s; used += s.ms; continue }
                side = 2; over += s
            }
            return listOf(a, b, over)
        }
    }
}

/** All the tapes, and which one is in the deck. */
@Serializable
data class Shelf(val tapes: List<Tape> = listOf(Tape()), val current: Long = tapes.first().id) {
    val now: Tape get() = tapes.firstOrNull { it.id == current } ?: tapes.first()

    fun with(t: Tape): Shelf = copy(tapes = tapes.map { if (it.id == t.id) t else it })

    /** A blank tape on the shelf, in the next design along, put in the deck. */
    fun added(name: String): Shelf {
        val id = (tapes.maxOfOrNull { it.id } ?: 0) + 1
        val look = Look.entries[((tapes.lastOrNull()?.look?.ordinal ?: -1) + 1) % Look.entries.size]
        return copy(tapes = tapes + Tape(id = id, name = name.ifBlank { "Tape $id" }, look = look), current = id)
    }

    fun deleted(id: Long): Shelf {
        val left = tapes.filterNot { it.id == id }.ifEmpty { listOf(Tape(id = id + 1, name = "Tape ${id + 1}")) }
        return Shelf(left, if (current == id) left.first().id else current)
    }

    companion object {
        /** The single tape of 0.1.0, which kept its two sides apart. */
        @Serializable
        data class OldTape(val name: String = "Tape 1", val a: List<Song> = emptyList(), val b: List<Song> = emptyList(), val side: Int = 0, val posMs: Long = 0)

        fun fromOld(o: OldTape, look: Look) = Shelf(listOf(Tape(id = 1, name = o.name, list = o.a + o.b, look = look, side = o.side, posMs = o.posMs)))
    }
}
