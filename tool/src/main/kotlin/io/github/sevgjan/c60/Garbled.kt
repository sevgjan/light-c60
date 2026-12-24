package io.github.sevgjan.c60

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.text.Normalizer

/**
 * Mends names whose UTF-8 letters were read as Windows Latin ones, as some files' tags are:
 * "BeyoncÃ©" is Beyoncé, and "â€™" is an apostrophe. Also web codes ("&amp;"), accents kept apart from
 * their letters, and invisible characters. Anything that isn't clearly one of those stays as it is.
 */
object Garbled {
    /** What Windows Latin (cp1252) shows for the bytes 0x80 to 0x9F; 0 where it has nothing. */
    private val HIGH = intArrayOf(
        0x20AC, 0, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021, 0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0, 0x017D, 0,
        0, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014, 0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0, 0x017E, 0x0178,
    )

    /** Two to four letters that can only be one UTF-8 letter read wrongly, inside a name that is otherwise fine. */
    private val PIECE = (HIGH.filter { it != 0 }.joinToString("") { it.toChar().toString() } + "\\u0080-\\u00BF").let {
        Regex("[\u00C2\u00C3][$it]|[\u00E2-\u00EF][$it]{2}|[\u00F0-\u00F4][$it]{3}")
    }
    /** What is left of a garbled \u00E0 when its second half, an unbreakable space, was trimmed or made plain. */
    private val HALF_A = Regex("(?<=\\p{Ll})\u00C3(?=\\s|$)")
    private val CODE = Regex("&(?:#(\\d{1,6})|#[xX]([0-9a-fA-F]{1,5})|(amp|quot|apos|lt|gt|nbsp));")
    private val HIDDEN = Regex("[\\u0000-\\u001F\\u007F-\\u009F\\u200B\\uFEFF\\uFE0E]")

    fun mend(s: String): String {
        if (s.all { it.code in 0x20..0x7E && it != '&' }) return s
        var t = s.replace(CODE, ::decode)
        // Some have been through it twice.
        for (i in 0 until 2) t = once(t) ?: t.replace(PIECE) { once(it.value) ?: it.value }
        t = t.replace(HALF_A, "\u00E0").replace(HIDDEN, "")
        return Normalizer.normalize(t, Normalizer.Form.NFC).trim()
    }

    private fun decode(m: MatchResult): String {
        val (dec, hex, name) = m.destructured
        val code = dec.toIntOrNull() ?: hex.toIntOrNull(16) ?: return when (name) {
            "amp" -> "&"; "quot" -> "\""; "apos" -> "'"; "lt" -> "<"; "gt" -> ">"; else -> " "
        }
        return if (code >= 0x20 && Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF) String(Character.toChars(code)) else m.value
    }

    /** The text these letters were as bytes, or null when they don't make proper UTF-8. */
    private fun once(s: String): String? {
        if (s.all { it.code < 0x80 }) return null
        // An invisible "show as text" mark can trail the trademark sign.
        val plain = s.filterNot { it == '\uFE0E' || it == '\uFE0F' }
        if (plain.all { it.code < 0x80 }) return null
        val bytes = ByteArray(plain.length)
        plain.forEachIndexed { i, c ->
            val code = c.code
            bytes[i] = when {
                code <= 0xFF -> code.toByte()
                else -> HIGH.indexOf(code).takeIf { it >= 0 }?.let { (0x80 + it).toByte() } ?: return null
            }
        }
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}

/** The song with its names mended. */
fun Song.mended(): Song = copy(title = Garbled.mend(title), artist = Garbled.mend(artist), album = Garbled.mend(album), albumArtist = Garbled.mend(albumArtist))
