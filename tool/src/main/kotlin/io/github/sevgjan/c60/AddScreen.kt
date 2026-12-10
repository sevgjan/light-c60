package io.github.sevgjan.c60

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Choosing songs for the tape in the deck: tap a song to put it on the end of the tape, tap it
 * again to take it off; ADD ALL puts a whole folder on, in order, as far as it fits.
 */
class AddScreen(sealed: SealedLightActivity, private val deck: DeckViewModel) : SimpleLightScreen<Unit>(sealed) {
    private val songs = mutableStateListOf<Song>()
    private var status by mutableStateOf("Finding songs…")
    private var shown by mutableIntStateOf(0)

    override fun willShow() { shown++ }

    private fun toggle(s: Song) {
        val t = deck.tape
        if (t.has(s.path)) { deck.change { it.remove(s.path) }; status = ""; return }
        if (t.add(s) == null) { status = "No room left on the tape for that one (${Tape.clock(s.ms)})."; return }
        deck.change { it.add(s) ?: it }
        status = ""
    }

    private fun addAll(folder: List<Song>) {
        val before = deck.tape
        val after = before.fill(folder)
        deck.change { it.fill(folder) }
        val missed = folder.count { !after.has(it.path) }
        status = if (missed > 0) "The tape is full: $missed ${if (missed == 1) "song didn't" else "songs didn't"} fit." else ""
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val shelf by deck.shelf.collectAsState()
        val t = shelf.now
        val music = rememberPermissionRequestLauncher(Manifest.permission.READ_MEDIA_AUDIO)
        LaunchedEffect(shown) {
            val ok = checkPermission(Manifest.permission.READ_MEDIA_AUDIO).asKotlinResult.map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }.getOrDefault(false)
            val found = withContext(Dispatchers.IO) { Library.scan(lightContext.filesDir, ok) }
            songs.clear(); songs.addAll(found)
            status = if (found.isEmpty()) {
                "No songs yet. On a computer, open the Tool Manager and put music in C60 › Music. Songs in Light’s Music tool show up here too" + (if (!ok) ", once you allow music access." else ".")
            } else ""
            if (!ok && shown <= 1) music?.launch()
        }
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack(Unit) }),
                    center = LightTopBarCenter.TwoLineDetail("Add to ${t.name}", "${Tape.clock(t.free())} free on the tape"),
                )
                if (status.isNotEmpty()) LightText(text = status, variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.3f.gridUnitsAsDp()))
                LightScrollView(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp())) {
                    songs.groupBy { File(it.path).parentFile?.name.orEmpty() }.forEach { (folder, list) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f)) { Header(folder.ifBlank { "Music" }) }
                            if (list.any { !t.has(it.path) }) {
                                LightText(text = "ADD ALL", variant = LightTextVariant.Fine, modifier = Modifier.lightClickable { addAll(list) }.padding(start = 0.6f.gridUnitsAsDp(), top = 0.6f.gridUnitsAsDp(), bottom = 0.1f.gridUnitsAsDp()))
                            }
                        }
                        list.forEach { s ->
                            SongRow(number = "", song = s, right = if (t.has(s.path)) "ADDED" else null, modifier = Modifier.lightClickable { toggle(s) })
                        }
                    }
                    if (songs.isNotEmpty()) LightText(text = "Tap a song to put it on the end of the tape; tap it again to take it off.", variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(vertical = 0.8f.gridUnitsAsDp()))
                }
                LightBottomBar(listOf(LightBarButton.Text(text = "DONE", onClick = { goBack(Unit) })))
            }
        }
    }
}
