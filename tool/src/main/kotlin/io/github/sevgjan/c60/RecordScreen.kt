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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.textentry.LightTextEditResult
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recording a tape: tap songs in the order you want them; side A fills first, then side B. */
class RecordScreen(sealed: SealedLightActivity, private val store: TapeStore) : SimpleLightScreen<Unit>(sealed) {
    private val scope = kotlinx.coroutines.MainScope()
    private var tape by mutableStateOf(Tape())
    private val songs = mutableStateListOf<Song>()
    private var status by mutableStateOf("finding songs…")
    private var sure by mutableStateOf(false)
    private var shown by mutableIntStateOf(0)

    override fun willShow() { shown++ }
    override fun onScreenDestroy() { scope.cancel() }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val music = rememberPermissionRequestLauncher(Manifest.permission.READ_MEDIA_AUDIO)
        LaunchedEffect(shown) {
            tape = store.load()
            val ok = checkPermission(Manifest.permission.READ_MEDIA_AUDIO).asKotlinResult.map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }.getOrDefault(false)
            val found = withContext(Dispatchers.IO) { Library.scan(lightContext.filesDir, ok) }
            songs.clear(); songs.addAll(found)
            status = if (found.isEmpty()) "No songs yet. Add some in the Tool Manager (C60 › Music)" + (if (!ok) ", or allow music access to use Light’s Music tool." else ".") else ""
            if (!ok && shown <= 1) music?.launch()
        }
        fun add(s: Song) {
            val next = tape.record(s) ?: run { status = "The tape is full"; return }
            tape = next; status = ""
            scope.launch { store.save(next) }
        }
        fun erase() {
            if (!sure) { sure = true; scope.launch { delay(3000); sure = false }; return }
            tape = Tape(name = tape.name); sure = false
            scope.launch { store.save(tape) }
        }
        fun rename() = editText(title = "Tape name", text = tape.name, singleLine = true, submitLabel = "DONE") { r ->
            if (r is LightTextEditResult.Submitted && r.text.isNotBlank()) { tape = tape.copy(name = r.text.trim()); scope.launch { store.save(tape) } }
        }
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack(Unit) }),
                    center = LightTopBarCenter.TwoLineDetail(tape.name, "A ${Tape.clock(tape.used(0))} · B ${Tape.clock(tape.used(1))} of 30:00", onClick = ::rename),
                )
                if (status.isNotEmpty()) LightText(text = status, variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(horizontal = 1f.gridUnitsAsDp()))
                LightScrollView(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp())) {
                    songs.forEach { s ->
                        val onA = tape.a.indexOfFirst { it.path == s.path }.takeIf { it >= 0 }?.let { "A${it + 1}" }
                        val onB = tape.b.indexOfFirst { it.path == s.path }.takeIf { it >= 0 }?.let { "B${it + 1}" }
                        Row(Modifier.fillMaxWidth().lightClickable { add(s) }.padding(vertical = 0.45f.gridUnitsAsDp())) {
                            Column(Modifier.weight(1f)) {
                                LightText(text = s.title, variant = LightTextVariant.Copy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LightText(text = listOfNotNull(s.artist.ifBlank { null }, Tape.clock(s.ms)).joinToString(" · "), variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                            }
                            (onA ?: onB)?.let { LightText(text = it, variant = LightTextVariant.Copy) }
                        }
                    }
                }
                LightBottomBar(
                    listOf(
                        LightBarButton.Text(text = if (sure) "SURE?" else "ERASE", onClick = ::erase),
                        LightBarButton.Text(text = "DONE", onClick = { goBack(Unit) }),
                    ),
                )
            }
        }
    }
}
