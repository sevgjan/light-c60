package io.github.sevgjan.c60

import android.media.AudioAttributes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.audio.DefaultLightAudio
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/** The deck: the cassette in it, what's playing, and the keys. */
@InitialScreen
class C60Screen(private val sealed: SealedLightActivity) : LightScreen<Unit, DeckViewModel>(sealed) {
    override val viewModelClass: Class<DeckViewModel> get() = DeckViewModel::class.java
    override fun createViewModel(): DeckViewModel {
        val audio = DefaultLightAudio(sealed)
        val rate = audio.capabilities.sampleRate.takeIf { it > 0 } ?: 44_100
        return DeckViewModel(TapeStore(lightContext.dataStore), audio, Mixer(rate, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, "c60-whirr"))
    }

    /** Where the cassette is: 0 in the deck, negative popped up out of it (EJECT). Kept across screens. */
    private val slot = Animatable(0f)
    private var out by mutableStateOf(false)

    override fun willShow() { out = false }

    private fun openSongs() = navigateTo(screenFactory = { SongsScreen(it, viewModel) })
    private fun openAdd() = navigateTo(screenFactory = { AddScreen(it, viewModel) })
    private fun openShelf() = navigateTo(screenFactory = { ShelfScreen(it, viewModel) })

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val shelf by viewModel.shelf.collectAsState()
        val tape = shelf.now
        val playing by viewModel.playing.collectAsState()
        val paused by viewModel.paused.collectAsState()
        val winding by viewModel.winding.collectAsState()
        val flips by viewModel.flips.collectAsState()
        val flipFrom by viewModel.flipFrom.collectAsState()
        val trouble by viewModel.trouble.collectAsState()
        val rolling = playing && !paused
        var angle by remember { mutableFloatStateOf(0f) }

        // FLIP turns the cassette over: it lifts and turns away on the old side, and comes round on
        // the new one, settling with a little spring and a clack. To B one way, back to A the other.
        val turn = remember { Animatable(0f) }
        LaunchedEffect(flips) {
            if (flips == 0) return@LaunchedEffect
            val dir = if (viewModel.tape.side == 1) 1f else -1f
            turn.snapTo(0f)
            turn.animateTo(90f * dir, tween(240, easing = CubicBezierEasing(0.5f, 0f, 0.9f, 0.6f)))
            viewModel.flipShown()
            turn.snapTo(-90f * dir)
            launch { delay(170); viewModel.clack() }
            turn.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 320f))
        }
        // EJECT pops the cassette up and out; coming back, the tape in the deck drops in.
        LaunchedEffect(out) {
            if (out) {
                slot.animateTo(-1.25f, tween(200, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)))
                openShelf()
            } else if (slot.value != 0f) {
                launch { delay(230); viewModel.clack() }
                slot.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 380f))
            }
        }
        LaunchedEffect(rolling, winding) {
            var last = 0L
            while (rolling || winding != 0) withFrameNanos { n -> if (last != 0L) angle += ((n - last) / 1e9f) * (if (winding != 0) 900f * winding else 70f); last = n }
        }
        val shown = flipFrom ?: tape
        val at = tape.at(tape.posMs)
        val song = at?.let { tape.songs()[it.first] }
        val sideName = if (tape.side == 0) "A" else "B"
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                VolumeBar(viewModel.volume)
                LightTopBar(
                    center = LightTopBarCenter.TwoLineDetail(tape.name, "side $sideName"),
                    rightButton = LightBarButton.Text(text = "SONGS", onClick = ::openSongs),
                )
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(
                        Modifier.fillMaxWidth(0.94f).aspectRatio(1.56f).graphicsLayer {
                            val k = abs(sin(Math.toRadians(turn.value.toDouble()))).toFloat()
                            rotationY = turn.value
                            cameraDistance = 10f * density
                            scaleX = 1f - 0.07f * k; scaleY = scaleX
                            translationY = -14.dp.toPx() * k + slot.value * size.height
                            alpha = (1f + slot.value / 1.25f * 0.6f).coerceIn(0f, 1f)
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
                        cassette(shown, angle, shown.look)
                        val k = sin(Math.toRadians(turn.value.toDouble().coerceIn(-90.0, 90.0))).let { it * it }.toFloat()
                        if (k > 0.01f) drawRoundRect(Color.Black.copy(alpha = 0.55f * k), cornerRadius = CornerRadius(size.width * 0.04f))
                    }
                    LightText(text = Tape.clock(tape.posMs), variant = LightTextVariant.Heading, modifier = Modifier.padding(top = 0.4f.gridUnitsAsDp()))
                    when {
                        tape.empty -> {
                            LightText(text = "This tape is blank.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center)
                            LightText(text = "ADD SONGS", variant = LightTextVariant.Copy, modifier = Modifier.lightClickable { openAdd() }.padding(0.4f.gridUnitsAsDp()))
                        }
                        song != null -> {
                            LightText(text = "${at.first + 1}. ${song.title}", variant = LightTextVariant.Copy, align = TextAlign.Center, maxLines = 1)
                            LightText(text = song.artist, variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                        }
                        tape.songs(1 - tape.side).isNotEmpty() && tape.side == 0 -> LightText(text = "End of side A. PLAY turns it over.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center)
                        tape.songs(1 - tape.side).isNotEmpty() -> LightText(text = "End of side B. PLAY turns it over.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center)
                        else -> LightText(text = "End of the songs. PLAY winds back.", variant = LightTextVariant.Copy, lighten = true, align = TextAlign.Center)
                    }
                    val stopped = trouble
                    if (stopped != null) LightText(text = stopped, variant = LightTextVariant.Fine, align = TextAlign.Center, modifier = Modifier.padding(top = 0.3f.gridUnitsAsDp()))
                    else if (!tape.empty) LightText(text = "${Tape.clock(Tape.SIDE_MS - tape.posMs)} left on side $sideName", variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.3f.gridUnitsAsDp()))
                }
                DeckKeys(
                    playing = playing,
                    paused = paused,
                    onWind = viewModel::wind,
                    onPlay = viewModel::play,
                    onPause = viewModel::pause,
                    onStop = viewModel::stop,
                    onFlip = viewModel::flip,
                    onEject = { if (!out) out = true },
                )
            }
        }
    }
}
