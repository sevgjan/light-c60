package io.github.sevgjan.c60

import android.media.MediaMetadataRetriever
import com.thelightphone.toolmanager.LightFileProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The songs a tape can be recorded from: files added through the Tool Manager (the tool's own
 * Music folder) and, with music access, the songs in Light's Music tool and the phone's Music folder.
 * What each file holds (title, artist, album, track) is read once and kept, so opening the list
 * again is quick even for a big library.
 */
object Library {
    /** Where Light's Music tool keeps its songs (flat, under generated names). */
    val lightMusic = File("/storage/emulated/0/Download/Persisted/Music")
    /** The phone's shared Music folder, where songs copied over USB usually land. */
    val sharedMusic = File("/storage/emulated/0/Music")
    const val FOLDER = "Music"
    private val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "mp4", "aiff", "aif")
    private val json = Json { ignoreUnknownKeys = true }

    /** The last scan, shown straight away the next time while the folders are looked at again. */
    @Volatile var last: List<Song> = emptyList()
        private set

    @Serializable
    private data class Known(val key: String, val song: Song)

    fun ownFolder(filesDir: File) = File(File(filesDir, LightFileProvider.SHARED_DIR), FOLDER).also { it.mkdirs() }

    /** The folders songs are found in; a song lying loose in one of them belongs to no folder album. */
    fun roots(filesDir: File): Set<String> = setOf(ownFolder(filesDir).absolutePath, lightMusic.absolutePath, sharedMusic.absolutePath)

    fun scan(filesDir: File, includeShared: Boolean): List<Song> {
        val files = mutableListOf<File>()
        fun walk(d: File, depth: Int) {
            if (depth > 5) return
            d.listFiles()?.forEach { f -> when { f.name.startsWith(".") -> Unit; f.isDirectory -> walk(f, depth + 1); f.extension.lowercase() in AUDIO -> files += f } }
        }
        walk(ownFolder(filesDir), 0)
        if (includeShared) { walk(lightMusic, 0); walk(sharedMusic, 0) }

        val store = File(filesDir, "library.json")
        val known = runCatching { json.decodeFromString(ListSerializer(Known.serializer()), store.readText()) }.getOrDefault(emptyList()).associate { it.key to it.song }
        var r: MediaMetadataRetriever? = null
        val now = mutableListOf<Known>()
        try {
            for (f in files) {
                val key = "${f.absolutePath}|${f.lastModified()}|${f.length()}"
                val song = known[key] ?: read(r ?: MediaMetadataRetriever().also { r = it }, f) ?: continue
                now += Known(key, song)
            }
        } finally {
            runCatching { r?.release() }
        }
        if (now.size != known.size || now.any { known[it.key] == null }) runCatching { store.writeText(json.encodeToString(ListSerializer(Known.serializer()), now)) }
        return now.map { it.song.mended() }.also { last = it }
    }

    private fun read(r: MediaMetadataRetriever, f: File): Song? = runCatching {
        r.setDataSource(f.absolutePath)
        fun tag(k: Int) = r.extractMetadata(k)?.let(Garbled::mend)?.takeIf { it.isNotEmpty() }
        val ms = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
        Song(
            path = f.absolutePath,
            title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: f.nameWithoutExtension,
            artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "",
            ms = ms,
            album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "",
            albumArtist = tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: "",
            track = number(tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)) ?: leadingNumber(f.nameWithoutExtension) ?: 0,
            disc = number(tag(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)) ?: 0,
        )
    }.getOrNull()

    /** "3/12" or "3" to 3. */
    fun number(s: String?): Int? = s?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    /** "03 Low Tide" or "3. Low Tide" to 3; "1979" (a year, more likely a title) is not a track. */
    fun leadingNumber(name: String): Int? = Regex("""^(\d{1,3})(?:\s*[-._)]\s*|\s+)""").find(name)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
}
