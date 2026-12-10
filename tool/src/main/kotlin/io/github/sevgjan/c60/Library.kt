package io.github.sevgjan.c60

import android.media.MediaMetadataRetriever
import com.thelightphone.toolmanager.LightFileProvider
import java.io.File

/**
 * The songs a tape can be recorded from: files added through the Tool Manager (the tool's own
 * Music folder) and, with music access, the songs in Light's Music tool and the phone's Music folder.
 */
object Library {
    /** Where Light's Music tool keeps its songs (flat, under generated names). */
    val lightMusic = File("/storage/emulated/0/Download/Persisted/Music")
    /** The phone's shared Music folder, where songs copied over USB usually land. */
    val sharedMusic = File("/storage/emulated/0/Music")
    const val FOLDER = "Music"
    private val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "mp4", "aiff", "aif")

    fun ownFolder(filesDir: File) = File(File(filesDir, LightFileProvider.SHARED_DIR), FOLDER).also { it.mkdirs() }

    fun scan(filesDir: File, includeLightMusic: Boolean): List<Song> {
        val files = mutableListOf<File>()
        fun walk(d: File, depth: Int) {
            if (depth > 4) return
            d.listFiles()?.forEach { f -> when { f.name.startsWith(".") -> Unit; f.isDirectory -> walk(f, depth + 1); f.extension.lowercase() in AUDIO -> files += f } }
        }
        walk(ownFolder(filesDir), 0)
        if (includeLightMusic) { walk(lightMusic, 0); walk(sharedMusic, 0) }
        val r = MediaMetadataRetriever()
        try {
            return files.mapNotNull { f ->
                runCatching {
                    r.setDataSource(f.absolutePath)
                    val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return@runCatching null
                    Song(
                        f.absolutePath,
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension,
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "",
                        ms,
                    )
                }.getOrNull()
            }.sortedWith(compareBy({ it.artist.lowercase() }, { File(it.path).parent.orEmpty().lowercase() }, { File(it.path).name.lowercase() }))
        } finally {
            runCatching { r.release() }
        }
    }
}
