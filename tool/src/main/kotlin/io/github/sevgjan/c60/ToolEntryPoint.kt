package io.github.sevgjan.c60

import com.thelightphone.sdk.EntryPoint
import com.thelightphone.sdk.LightEntryPoint
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.ClientToolManifest
import com.thelightphone.toolmanager.FileBrowserSpec

@EntryPoint
object ToolEntryPoint : LightEntryPoint {
    override fun getToolManagerManifest() = ClientToolManifest(
        title = "C60",
        roots = listOf(
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Music",
                    path = Library.FOLDER,
                    headerText = "Add songs here, then record them onto a tape on the phone. MP3, M4A, FLAC, OGG and WAV.",
                ),
            ),
        ),
    )
}
