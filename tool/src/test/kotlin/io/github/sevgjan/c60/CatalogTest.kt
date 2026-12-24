package io.github.sevgjan.c60

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogTest {
    private val roots = setOf("/m", "/light")
    private fun s(path: String, title: String, artist: String = "", album: String = "", track: Int = 0, albumArtist: String = "") =
        Song(path, title, artist, 180_000, album, albumArtist, track)

    private val songs = listOf(
        // Tagged album whose file names don't carry the order.
        s("/m/Juniper Lane/Night Ferry/Arrivals.mp3", "Arrivals", "Juniper Lane", "Night Ferry", 5),
        s("/m/Juniper Lane/Night Ferry/Departures.mp3", "Departures", "Juniper Lane", "Night Ferry", 1),
        s("/m/Juniper Lane/Night Ferry/Port Side.mp3", "Port Side", "Juniper Lane", "Night Ferry", 2),
        // A compilation: several artists, one album.
        s("/m/Summer Radio/02 Open Windows.mp3", "Open Windows", "Nils Arden", "Summer Radio", 2, "Various Artists"),
        s("/m/Summer Radio/01 Sunburn.mp3", "Sunburn", "Hazel Fold", "Summer Radio", 1, "Various Artists"),
        // Light's Music tool: flat, generated names, tagged.
        s("/light/a1b2.mp3", "Kettle", "The Quiet Hours", "Small Hours", 2),
        s("/light/c3d4.mp3", "Small Hours", "The Quiet Hours", "Small Hours", 1),
        // Untagged: one in a folder, two loose.
        s("/m/Demos/take 1.mp3", "take 1"),
        s("/m/voice memo.m4a", "voice memo"),
        s("/m/kitchen.mp3", "kitchen"),
    )
    private val c = Catalog(songs, roots)

    @Test
    fun albumsKeepTheirOrder() {
        assertEquals(listOf("Demos", "Night Ferry", "Small Hours", "Summer Radio", "Other songs"), c.albums.map { it.title })
        val ferry = c.albums.first { it.title == "Night Ferry" }
        assertEquals(listOf("Departures", "Port Side", "Arrivals"), ferry.songs.map { it.title })
        assertEquals("Juniper Lane", ferry.artist)
        val radio = c.albums.first { it.title == "Summer Radio" }
        assertEquals(listOf("Sunburn", "Open Windows"), radio.songs.map { it.title })
        assertEquals("Various Artists", radio.artist)
        assertEquals(listOf("Small Hours", "Kettle"), c.albums.first { it.title == "Small Hours" }.songs.map { it.title })
        assertEquals(2, c.albums.last().songs.size)
    }

    @Test
    fun artistsAndTitles() {
        // "The" is ignored when sorting; songs without an artist go last.
        assertEquals(listOf("Hazel Fold", "Juniper Lane", "Nils Arden", "The Quiet Hours", Catalog.UNKNOWN), c.artists.map { it.first })
        assertEquals(listOf("Night Ferry"), c.artist("Juniper Lane").map { it.title })
        assertEquals("Arrivals", c.titles.first().title)
    }

    @Test
    fun findLooksEverywhere() {
        assertEquals(setOf("Kettle", "Small Hours"), c.find("quiet").map { it.title }.toSet())
        assertEquals(listOf("Open Windows"), c.find("WINDOW").map { it.title })
        assertEquals(emptyList(), c.find("  "))
    }

    @Test
    fun findAndSortIgnoreAccentsAndCurlyQuotes() {
        val k = Catalog(listOf(s("/a/1.mp3", "There\u2019s a Light"), s("/a/2.mp3", "Zebra"), s("/a/3.mp3", "\u00C9toile")), emptySet())
        assertEquals(listOf("There\u2019s a Light"), k.find("there's").map { it.title })
        assertEquals(listOf("\u00C9toile"), k.find("etoile").map { it.title })
        assertEquals(listOf("\u00C9toile", "There\u2019s a Light", "Zebra"), k.titles.map { it.title })
    }

    @Test
    fun trackNumbers() {
        assertEquals(3, Library.number("3/12"))
        assertNull(Library.number("0"))
        assertEquals(3, Library.leadingNumber("03 Low Tide"))
        assertEquals(12, Library.leadingNumber("12. Gulls"))
        assertEquals(7, Library.leadingNumber("7 - Undertow"))
        assertNull(Library.leadingNumber("1979"))
        assertNull(Library.leadingNumber("Low Tide"))
    }
}
