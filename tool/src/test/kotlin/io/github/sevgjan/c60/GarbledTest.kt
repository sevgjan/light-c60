package io.github.sevgjan.c60

import kotlin.test.Test
import kotlin.test.assertEquals

class GarbledTest {
    @Test
    fun garbledNamesAreMended() {
        assertEquals("There\u2019s", Garbled.mend("There\u00E2\u20AC\u2122s"))
        assertEquals("Blowin\u2019", Garbled.mend("Blowin\u00E2\u20AC\u2122\uFE0E"))
        assertEquals("There\u2019s", Garbled.mend("There\u00E2\u0080\u0099s")) // read as plain Latin-1
        assertEquals("Beyonc\u00E9", Garbled.mend("Beyonc\u00C3\u00A9"))
        assertEquals("\u201CHeroes\u201D", Garbled.mend("\u00E2\u20AC\u0153Heroes\u00E2\u20AC\u009D"))
        assertEquals("Beyonc\u00E9", Garbled.mend("Beyonc\u00C3\u0192\u00C2\u00A9")) // twice over
    }

    @Test
    fun partlyGarbledNamesAreMended() {
        assertEquals("Voil\u00E0", Garbled.mend("Voil\u00C3\u00A0"))
        assertEquals("Voil\u00E0", Garbled.mend("Voil\u00C3")) // its second half trimmed off, as 0.1.2 kept it
        assertEquals("Citt\u00E0 vuota", Garbled.mend("Citt\u00C3 vuota"))
        assertEquals("Caf\u00E9 There\u2019s", Garbled.mend("Caf\u00E9 There\u00E2\u20AC\u2122s"))
        assertEquals("\u5BC2 There\u2019s \u2013 x", Garbled.mend("\u5BC2 There\u00E2\u20AC\u2122s \u00E2\u20AC\u201C x"))
    }

    @Test
    fun webCodesAccentsAndHiddenLetters() {
        assertEquals("Rock & Roll Don't", Garbled.mend("Rock &amp; Roll Don&#39;t"))
        assertEquals("There\u2019s", Garbled.mend("There&#x2019;s"))
        assertEquals("Beyonc\u00E9", Garbled.mend("Beyonce\u0301"))
        assertEquals("Kettle", Garbled.mend("\uFEFFKet\u200Btle\u0000"))
        assertEquals("R&B; Q&A", Garbled.mend("R&B; Q&A"))
    }

    @Test
    fun goodNamesStayAsTheyAre() {
        for (s in listOf("Blowin' in the Wind", "There\u2019s", "Beyonc\u00E9", "Sigur R\u00F3s", "Bj\u00F6rk \u2013 J\u00F3ga", "\u00C2ge", "\u5BC2\u3057\u3044", "Hits\u2122", "S\u00C3O PAULO", "IRM\u00C3", "\u00C3 Toa", "\u00AB Voil\u00E0 \u00BB", "\u041A\u0438\u043D\u043E", ""))
            assertEquals(s, Garbled.mend(s))
    }

    @Test
    fun aMendedSongKeepsItsFile() {
        val path = "/x/There\u00E2\u20AC\u2122s.mp3"
        val s = Song(path, "There\u00E2\u20AC\u2122s", "Artist", 1_000).mended()
        assertEquals("There\u2019s", s.title)
        assertEquals(path, s.path)
    }
}
