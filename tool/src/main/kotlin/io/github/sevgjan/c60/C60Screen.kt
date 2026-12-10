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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.sin

class TapeStore(private val ds: DataStore<Preferences>) {
    suspend fun load(): Tape = ds.data.first()[KEY]?.let { runCatching { Json.decodeFromString(Tape.serializer(), it) }.getOrNull() } ?: Tape()
    suspend fun save(t: Tape) = ds.edit { it[KEY] = Json.encodeToString(Tape.serializer(), t) }
    suspend fun look(): Look = ds.data.first()[LOOK]?.let { n -> Look.entries.firstOrNull { it.name == n } } ?: Look.Classic
    suspend fun saveLook(l: Look) = ds.edit { it[LOOK] = l.name }
    private companion object { val KEY = stringPreferencesKey("tape"); val LOOK = stringPreferencesKey("look") }
}

/**
 * The deck. Playback is one detached player holding the current side's songs, so it carries on
 * with the screen off; the tape position (where the head is on the side) is kept here and saved.
 */
class DeckViewModel(val store: TapeStore, private val audio: LightAudio, private val mixer: Mixer) : LightViewModel<Unit>() {
    val volume = VolumeKeys(audio)
    val tape = MutableStateFlow(Tape())
    val playing = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val winding = MutableStateFlow(0)
    val look = MutableStateFlow(Look.Classic)
    private var player: LightAudioPlayer? = null
    private var queuedSide = -1
    private var whirr: FloatArray? = null
    private var clack: FloatArray? = null
    private var windStopAt = 0L

    init {
        viewModelScope.launch { tape.value = store.load(); look.value = store.look() }
        viewModelScope.launch(Dispatchers.Default) { whirr = whirrSound(mixer.rate); clack = clackSound(mixer.rate) }
        viewModelScope.launch {
            while (isActive) {
                delay(250)
                val p = player ?: continue
                if (!playing.value) continue
                val idx = p.currentMediaItemIndex.value
                if (idx >= 0 && queuedSide == tape.value.side) {
                    tape.value = tape.value.copy(posMs = tape.value.startOf(idx) + p.positionMs.value)
                }
                if (p.playbackState.value.toString().contains("Ended", ignoreCase = true)) { playing.value = false; paused.value = false; tape.value = tape.value.copy(posMs = tape.value.used(tape.value.side)); save() }
            }
        }
    }

    fun reload() { viewModelScope.launch { tape.value = store.load().let { it.copy(side = tape.value.side.takeIf { _ -> !it.empty } ?: it.side) }; queuedSide = -1 } }

    private val opening = kotlinx.coroutines.sync.Mutex()

    /** The one detached player; quick presses wait for the first to open it rather than opening a second. */
    private suspend fun handle(): LightAudioPlayer? = opening.withLock {
        player?.let { return@withLock it }
        val p = runCatching { audio.newPlayer(LightPlayerSpec(playback = LightAudioPlayback.Detached)) }.getOrNull() ?: return@withLock null
        if (!p.awaitReady()) { p.release(); return@withLock null }
        player = p
        p
    }

    /** PLAY latches down; pressed again while paused it carries on. */
    fun play() {
        if (playing.value) { if (paused.value) pause(); return }
        viewModelScope.launch {
            val p = handle() ?: return@launch
            val t = tape.value
            val (index, offset) = t.at(t.posMs) ?: return@launch
            if (queuedSide != t.side) {
                p.setMediaQueue(t.songs().map { LightAudioItem(LightAudioSource.FileSource(File(it.path)), LightMediaMetadata(title = it.title, artist = it.artist, album = t.name)) }, index, offset)
                queuedSide = t.side
            } else cue(p, index, offset)
            p.play()
            playing.value = true
            paused.value = false
        }
    }

    /** PAUSE latches too: the tape stops under the head and PLAY stays down. */
    fun pause() {
        val p = player ?: return
        if (!playing.value) return
        if (paused.value) { p.play(); paused.value = false } else { p.pause(); paused.value = true; save() }
    }

    /** STOP releases PLAY and PAUSE and takes the head back to the start of the song. */
    fun stop() {
        player?.pause()
        val t = tape.value
        t.at(t.posMs)?.let { (i, _) -> tape.value = t.copy(posMs = t.startOf(i)); player?.let { p -> if (queuedSide == t.side) cue(p, i, 0) } }
        playing.value = false
        paused.value = false
        save()
    }

    fun press() = if (playing.value) pause() else play()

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
                if (playing.value && p != null) { val at = tape.value.at(pos); if (at == null) { p.pause(); playing.value = false; paused.value = false } else cue(p, at.first, at.second) }
                save()
            }
        }
    }

    fun nextLook() {
        val l = Look.entries[(look.value.ordinal + 1) % Look.entries.size]
        look.value = l
        viewModelScope.launch { store.saveLook(l) }
    }

    /** The cassette landing back in the deck after a flip. */
    fun clack() { clack?.let { mixer.play(it, 0.8f) } }

    fun flip() {
        player?.pause()
        playing.value = false
        paused.value = false
        tape.value = tape.value.flipped()
        queuedSide = -1
        save()
    }

    private fun save() { val t = tape.value; viewModelScope.launch { store.save(t) } }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val t = WheelKeys.turn(keyCode)
        when { t != 0 -> wind(t); WheelKeys.isPress(keyCode) -> if (event.repeatCount == 0) press(); else -> return volume.onKeyDown(keyCode) }
        return true
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = WheelKeys.isWheel(keyCode) || volume.isVolume(keyCode)
    override fun onCleared() { save(); volume.release(); player?.release(); mixer.release(); super.onCleared() }

    private fun clackSound(rate: Int): FloatArray {
        val n = (rate * 0.09).toInt()
        val r = kotlin.random.Random(7)
        var hp = 0.0; var prev = 0.0
        return FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val x = r.nextDouble() * 2 - 1
            hp = 0.6 * (hp + x - prev); prev = x
            // A plastic tick on top of a soft low knock.
            (hp * 0.55 * kotlin.math.exp(-t * 140) + sin(2 * Math.PI * 140 * t) * 0.5 * kotlin.math.exp(-t * 45)).toFloat()
        }
    }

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
        val paused by viewModel.paused.collectAsState()
        val rolling = playing && !paused
        val winding by viewModel.winding.collectAsState()
        val look by viewModel.look.collectAsState()
        var angle by remember { mutableFloatStateOf(0f) }
        // FLIP turns the cassette over: it lifts and turns away on the old side, and comes round
        // on the new one, settling with a little spring and a clack.
        val turn = remember { androidx.compose.animation.core.Animatable(0f) }
        var face by remember { mutableStateOf<Tape?>(null) }
        LaunchedEffect(tape.side) {
            if (face == null) return@LaunchedEffect
            // Over to B one way, back to A the other, like turning it in your hand and back.
            val dir = if (tape.side == 1) 1f else -1f
            turn.snapTo(0f)
            turn.animateTo(90f * dir, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(0.5f, 0f, 0.9f, 0.6f)))
            face = null
            turn.snapTo(-90f * dir)
            launch { delay(170); viewModel.clack() }
            turn.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 320f))
        }
        val shown = face ?: tape
        LaunchedEffect(rolling, winding) {
            var last = 0L
            while (rolling || winding != 0) withFrameNanos { n -> if (last != 0L) angle += ((n - last) / 1e9f) * (if (winding != 0) 900f * winding else 70f); last = n }
        }
        val at = tape.at(tape.posMs)
        val song = at?.let { tape.songs()[it.first] }
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                VolumeBar(viewModel.volume)
                LightTopBar(
                    leftButton = LightBarButton.Text(text = look.name.uppercase(), onClick = viewModel::nextLook),
                    center = LightTopBarCenter.TwoLineDetail("C60", "side ${if (tape.side == 0) "A" else "B"}"),
                )
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(
                        Modifier.fillMaxWidth(0.94f).aspectRatio(1.56f).graphicsLayer {
                            val k = kotlin.math.abs(sin(Math.toRadians(turn.value.toDouble()))).toFloat()
                            rotationY = turn.value
                            cameraDistance = 10f * density
                            scaleX = 1f - 0.07f * k; scaleY = scaleX
                            translationY = -14.dp.toPx() * k
                        }.pointerInput(Unit) {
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
                    ) {
                        cassette(shown, angle, look)
                        val k = sin(Math.toRadians(turn.value.toDouble().coerceIn(-90.0, 90.0))).let { it * it }.toFloat()
                        if (k > 0.01f) drawRoundRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f * k), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.04f))
                    }
                    LightText(text = Tape.clock(tape.posMs), variant = LightTextVariant.Heading, modifier = Modifier.padding(top = 0.4f.gridUnitsAsDp()))
                    when {
                        tape.empty -> LightText(text = "A blank tape. Press EJECT to record songs onto it.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center, modifier = Modifier.padding(top = 1f.gridUnitsAsDp()))
                        song != null -> {
                            LightText(text = "${at.first + 1}. ${song.title}", variant = LightTextVariant.Copy, align = TextAlign.Center, maxLines = 1)
                            LightText(text = song.artist, variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                        }
                        else -> LightText(text = "end of side ${if (tape.side == 0) "A" else "B"}. flip the tape", variant = LightTextVariant.Copy, lighten = true)
                    }
                    LightText(text = "${Tape.clock(Tape.SIDE_MS - tape.posMs)} left on side ${if (tape.side == 0) "A" else "B"}", variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.3f.gridUnitsAsDp()))
                }
                DeckKeys(
                    playing = playing,
                    paused = paused,
                    onWind = viewModel::wind,
                    onPlay = viewModel::play,
                    onPause = viewModel::pause,
                    onStop = viewModel::stop,
                    onFlip = { if (!turn.isRunning) { face = tape; viewModel.flip() } },
                    onEject = ::openRecord,
                )
            }
        }
    }

    private fun openRecord() = navigateTo(screenFactory = { RecordScreen(it, viewModel.store) })
}
