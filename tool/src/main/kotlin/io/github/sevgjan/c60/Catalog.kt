package io.github.sevgjan.c60

import java.io.File

/** An album as the song list shows it: its songs in the order they're on the record. */
data class Album(val key: String, val title: String, val artist: String, val songs: List<Song>) {
    val ms: Long get() = songs.sumOf { it.ms }
}

/**
 * The songs found, arranged to be found again: by album (from the files' tags, or their folder
 * when untagged), by artist, and A to Z.
 */
class Catalog(songs: List<Song>, private val roots: Set<String>) {
    val albums: List<Album> = albumsOf(songs)
    val artists: List<Pair<String, List<Song>>> = songs.groupBy { it.artist.ifBlank { UNKNOWN } }
        .toList().sortedWith(compareBy({ it.first == UNKNOWN }, { sortKey(it.first) }))
    val titles: List<Song> = songs.sortedWith(compareBy({ sortKey(it.title) }, { sortKey(it.artist) }))

    fun album(key: String): Album? = albums.firstOrNull { it.key == key }
    fun artist(name: String): List<Album> = albumsOf(artists.firstOrNull { it.first == name }?.second.orEmpty())

    /** Songs whose title, artist or album has [q] in it. */
    fun find(q: String): List<Song> {
        val n = q.trim().lowercase()
        if (n.isEmpty()) return emptyList()
        return albums.flatMap { it.songs }.filter { s -> listOf(s.title, s.artist, s.album, s.albumArtist).any { it.lowercase().contains(n) } }
    }

    private fun albumsOf(songs: List<Song>): List<Album> =
        songs.groupBy { key(it) }.map { (k, list) ->
            val first = list.first()
            val parent = File(first.path).parentFile
            val title = when {
                first.album.isNotBlank() -> first.album
                k == LOOSE -> OTHER
                else -> parent?.name.orEmpty()
            }
            val artists = list.map { it.artist }.filter { it.isNotBlank() }.distinct()
            val artist = first.albumArtist.ifBlank { if (artists.size > 1) "Various artists" else artists.firstOrNull().orEmpty() }
            Album(k, title, artist, inOrder(list))
        }.sortedWith(compareBy({ it.key == LOOSE }, { sortKey(it.title) }, { sortKey(it.artist) }))

    /** Which album a song belongs to: its album tag (with the album artist, or the folder), else its folder. */
    private fun key(s: Song): String {
        val parent = File(s.path).parent.orEmpty()
        val loose = parent in roots
        return when {
            s.album.isNotBlank() -> "t:" + s.album.lowercase() + "|" + s.albumArtist.lowercase().ifBlank { if (loose) s.artist.lowercase() else parent }
            loose -> LOOSE
            else -> "f:$parent"
        }
    }

    companion object {
        const val UNKNOWN = "Unknown artist"
        const val OTHER = "Other songs"
        private const val LOOSE = "loose"

        /** Disc, then track, then file name; songs without a track number go last. */
        fun inOrder(list: List<Song>): List<Song> =
            list.sortedWith(compareBy({ it.disc }, { if (it.track > 0) it.track else Int.MAX_VALUE }, { File(it.path).name.lowercase() }))

        /** Sorting ignores case and a leading "The". */
        fun sortKey(s: String): String = s.trim().lowercase().removePrefix("the ").trim()
    }
}
