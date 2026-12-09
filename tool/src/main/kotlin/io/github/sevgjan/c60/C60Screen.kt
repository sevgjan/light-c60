package io.github.sevgjan.c60

import android.media.AudioAttributes
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextAlign
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.audio.DefaultLightAudio
import com.thelightphone.sdk.audio.LightAudio
import com.thelightphone.sdk.audio.LightAudioItem
import com.thelightphone.sdk.audio.LightAudioPlayback
import com.thelightphone.sdk.audio.LightAudioPlayer
import com.thelightphone.sdk.audio.LightAudioSource
import com.thelightphone.sdk.audio.LightMediaMetadata
import com.thelightphone.sdk.audio.LightPlayerSpec
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class TapeStore(private val ds: DataStore<Preferences>) {
    suspend fun load(): Tape = ds.data.first()[KEY]?.let { runCatching { Json.decodeFromString(Tape.serializer(), it) }.getOrNull() } ?: Tape()
    suspend fun save(t: Tape) = ds.edit { it[KEY] = Json.encodeToString(Tape.serializer(), t) }
    private companion object { val KEY = stringPreferencesKey("tape") }
}

/**
 * The deck. Playback is one detached player holding the current side's songs, so it carries on
 * with the screen off; the tape position (where the head is on the side) is kept here and saved.
 */
class DeckViewModel(val store: TapeStore, private val audio: LightAudio, private val mixer: Mixer) : LightViewModel<Unit>() {
    val volume = VolumeKeys(audio)
    val tape = MutableStateFlow(Tape())
    val playing = MutableStateFlow(false)
    val winding = MutableStateFlow(0)
    private var player: LightAudioPlayer? = null
    private var queuedSide = -1
    private var whirr: FloatArray? = null
    private var windStopAt = 0L

    init {
        viewModelScope.launch { tape.value = store.load() }
        viewModelScope.launch(Dispatchers.Default) { whirr = whirrSound(mixer.rate) }
        viewModelScope.launch {
            while (isActive) {
                delay(250)
                val p = player ?: continue
                if (!playing.value) continue
                val idx = p.currentMediaItemIndex.value
                if (idx >= 0 && queuedSide == tape.value.side) {
                    tape.value = tape.value.copy(posMs = tape.value.startOf(idx) + p.positionMs.value)
                }
                if (p.playbackState.value.toString().contains("Ended", ignoreCase = true)) { playing.value = false; tape.value = tape.value.copy(posMs = tape.value.used(tape.value.side)); save() }
            }
        }
    }

    fun reload() { viewModelScope.launch { tape.value = store.load().let { it.copy(side = tape.value.side.takeIf { _ -> !it.empty } ?: it.side) }; queuedSide = -1 } }

    private suspend fun handle(): LightAudioPlayer? {
        player?.let { return it }
        val p = audio.newPlayer(LightPlayerSpec(playback = LightAudioPlayback.Detached))
        if (!p.awaitReady()) return null
        player = p
        return p
    }

    fun toggle() {
        viewModelScope.launch {
            val p = handle() ?: return@launch
            val t = tape.value
            if (playing.value) { p.pause(); playing.value = false; save(); return@launch }
            val (index, offset) = t.at(t.posMs) ?: return@launch
            if (queuedSide != t.side) {
                p.setMediaQueue(t.songs().map { LightAudioItem(LightAudioSource.FileSource(File(it.path)), LightMediaMetadata(title = it.title, artist = it.artist, album = t.name)) }, index, offset)
                queuedSide = t.side
            } else cue(p, index, offset)
            p.play()
            playing.value = true
        }
    }

    private fun cue(p: LightAudioPlayer, index: Int, offset: Long) {
        if (p.currentMediaItemIndex.value == index) p.seekTo(offset)
        else {
            val t = tape.value
            p.setMediaQueue(t.songs().map { LightAudioItem(LightAudioSource.FileSource(File(it.path)), LightMediaMetadata(title = it.title, artist = it.artist, album = t.name)) }, index, offset)
        }
    }

    /** One detent of the wheel winds twelve seconds of tape, with the sound of it. */
    fun wind(d: Int) {
        val t = tape.value
        val pos = (t.posMs + d * 12_000L).coerceIn(0, Tape.SIDE_MS)
        tape.value = t.copy(posMs = pos)
        winding.value = d
        windStopAt = System.currentTimeMillis() + 300
        whirr?.let { mixer.play(it, 0.6f) }
        viewModelScope.launch {
            delay(320)
            if (System.currentTimeMillis() >= windStopAt) {
                winding.value = 0
                val p = player
                if (playing.value && p != null) { val at = tape.value.at(pos); if (at == null) { p.pause(); playing.value = false } else cue(p, at.first, at.second) }
                save()
            }
        }
    }

    fun flip() {
        player?.pause()
        playing.value = false
        tape.value = tape.value.flipped()
        queuedSide = -1
        save()
    }

    private fun save() { val t = tape.value; viewModelScope.launch { store.save(t) } }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val t = WheelKeys.turn(keyCode)
        when { t != 0 -> wind(t); WheelKeys.isPress(keyCode) -> if (event.repeatCount == 0) toggle(); else -> return volume.onKeyDown(keyCode) }
        return true
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = WheelKeys.isWheel(keyCode) || volume.isVolume(keyCode)
    override fun onCleared() { save(); volume.release(); player?.release(); mixer.release(); super.onCleared() }

    private fun whirrSound(rate: Int): FloatArray {
        val n = (rate * 0.32).toInt()
        val out = FloatArray(n)
        val r = kotlin.random.Random(3)
        var lp = 0.0; var bp = 0.0
        for (i in 0 until n) {
            val x = r.nextDouble() * 2 - 1
            lp += 0.25 * (x - lp); bp += 0.5 * (lp - bp)
            val env = minOf(1.0, i / (rate * 0.03)) * minOf(1.0, (n - i) / (rate * 0.08))
            out[i] = ((lp - bp) * 0.9 * env * (0.7 + 0.3 * sin(i * 2 * Math.PI * 38 / rate))).toFloat()
        }
        return out
    }
}

@InitialScreen
class C60Screen(private val sealed: SealedLightActivity) : LightScreen<Unit, DeckViewModel>(sealed) {
    override val viewModelClass: Class<DeckViewModel> get() = DeckViewModel::class.java
    override fun createViewModel(): DeckViewModel {
        val audio = DefaultLightAudio(sealed)
        val rate = audio.capabilities.sampleRate.takeIf { it > 0 } ?: 44_100
        return DeckViewModel(TapeStore(lightContext.dataStore), audio, Mixer(rate, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, "c60-whirr"))
    }
    override fun willShow() { viewModel.reload() }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val tape by viewModel.tape.collectAsState()
        val playing by viewModel.playing.collectAsState()
        val winding by viewModel.winding.collectAsState()
        var angle by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(playing, winding) {
            var last = 0L
            while (playing || winding != 0) withFrameNanos { n -> if (last != 0L) angle += ((n - last) / 1e9f) * (if (winding != 0) 900f * winding else 70f); last = n }
        }
        val at = tape.at(tape.posMs)
        val song = at?.let { tape.songs()[it.first] }
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                VolumeBar(viewModel.volume)
                LightTopBar(center = LightTopBarCenter.TwoLineDetail("C60", "side ${if (tape.side == 0) "A" else "B"}"), rightButton = LightBarButton.Text(text = "TAPE", onClick = ::openRecord))
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(1.56f).pointerInput(Unit) {
                            // Dragging across the cassette winds it, like turning a reel with a pencil.
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                var acc = 0f
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    acc += ch.positionChange().x
                                    val step = size.width / 14f
                                    while (acc >= step) { viewModel.wind(1); acc -= step }
                                    while (acc <= -step) { viewModel.wind(-1); acc += step }
                                    if (!ch.pressed) break
                                }
                            }
                        },
                    ) { cassette(tape, angle) }
                    LightText(text = tape.counter(), variant = LightTextVariant.Heading, modifier = Modifier.padding(top = 0.6f.gridUnitsAsDp()))
                    when {
                        tape.empty -> LightText(text = "A blank tape. Tap TAPE to record songs onto it.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center, modifier = Modifier.padding(top = 1f.gridUnitsAsDp()))
                        song != null -> {
                            LightText(text = "${at.first + 1}. ${song.title}", variant = LightTextVariant.Copy, align = TextAlign.Center, maxLines = 1)
                            LightText(text = song.artist, variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                        }
                        else -> LightText(text = "end of side ${if (tape.side == 0) "A" else "B"}. flip the tape", variant = LightTextVariant.Copy, lighten = true)
                    }
                    LightText(text = "${Tape.clock(tape.posMs)} / 30:00 \u00b7 drag to wind", variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.3f.gridUnitsAsDp()))
                }
                LightBottomBar(
                    listOf(
                        LightBarButton.Text(text = "FLIP", onClick = viewModel::flip),
                        LightBarButton.Text(text = if (playing) "PAUSE" else "PLAY", onClick = viewModel::toggle),
                    ),
                )
            }
        }
    }

    private fun openRecord() = navigateTo(screenFactory = { RecordScreen(it, viewModel.store) })
}

/** The cassette, drawn in outline: label with the tape's name, the window, and both reels. */
private fun DrawScope.cassette(t: Tape, angle: Float) {
    val w = size.width; val h = size.height
    val line = Color.White
    drawRoundRect(Color(0xFF0E0E0E), Offset(1f, 1f), Size(w - 2, h - 2), CornerRadius(w * 0.04f))
    drawRoundRect(line, Offset(1f, 1f), Size(w - 2, h - 2), CornerRadius(w * 0.04f), style = Stroke(3f))
    val lx = w * 0.07f; val ly = h * 0.09f; val lw = w * 0.86f; val lh = h * 0.6f
    drawRoundRect(Color(0xFF1A1A1A), Offset(lx, ly), Size(lw, lh), CornerRadius(w * 0.015f))
    val nc = drawContext.canvas.nativeCanvas
    val p = android.graphics.Paint().apply { isAntiAlias = true; color = line.toArgb(); textSize = h * 0.09f; textSkewX = -0.22f }
    nc.drawText(t.name, lx + w * 0.04f, ly + h * 0.14f, p)
    p.textSkewX = 0f; p.isFakeBoldText = true; p.textSize = h * 0.11f; p.textAlign = android.graphics.Paint.Align.RIGHT
    nc.drawText(if (t.side == 0) "A" else "B", lx + lw - w * 0.04f, ly + h * 0.15f, p)
    val wx = w * 0.2f; val wy = h * 0.27f; val ww = w * 0.6f; val wh = h * 0.3f
    val window = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(wx, wy, wx + ww, wy + wh, wh / 2, wh / 2)) }
    drawPath(window, Color.Black)
    val f = (t.posMs.toFloat() / Tape.SIDE_MS).coerceIn(0f, 1f)
    val c0 = Offset(w * 0.33f, wy + wh / 2); val c1 = Offset(w * 0.67f, wy + wh / 2)
    val hub = wh * 0.24f
    val maxR = w * 0.15f
    clipPath(window) {
        drawCircle(Color(0xFF3A3A3A), hub + (maxR - hub) * (1 - f), c0)
        drawCircle(Color(0xFF3A3A3A), hub + (maxR - hub) * f, c1)
    }
    drawPath(window, line, style = Stroke(2f))
    for ((c, k) in listOf(c0 to 1f, c1 to 1f)) {
        drawCircle(line, hub, c, style = Stroke(3f))
        rotate(angle * k, c) { for (i in 0 until 6) { val a = i * Math.PI / 3; drawLine(line, Offset(c.x + (hub * 0.35f * cos(a)).toFloat(), c.y + (hub * 0.35f * sin(a)).toFloat()), Offset(c.x + (hub * cos(a)).toFloat(), c.y + (hub * sin(a)).toFloat()), 3f) } }
    }
    val bt = Path().apply { moveTo(w * 0.22f, h - 1); lineTo(w * 0.27f, h * 0.8f); lineTo(w * 0.73f, h * 0.8f); lineTo(w * 0.78f, h - 1) }
    drawPath(bt, line, style = Stroke(2f))
    for ((x, y) in listOf(0.04f to 0.06f, 0.96f to 0.06f, 0.04f to 0.92f, 0.96f to 0.92f)) drawCircle(Color(0xFF555555), min(w, h) * 0.012f, Offset(w * x, h * y))
}
