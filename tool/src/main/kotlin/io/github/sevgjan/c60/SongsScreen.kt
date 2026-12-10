package io.github.sevgjan.c60

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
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
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The songs on the tape in the deck, side by side, like the card in a cassette case. Tap one to
 * wind the tape to it. EDIT: change the order (drag the lines), take songs off, change the design,
 * rename or delete the tape.
 */
class SongsScreen(sealed: SealedLightActivity, private val deck: DeckViewModel) : SimpleLightScreen<Unit>(sealed) {
    private val scope = MainScope()
    private var editing by mutableStateOf(false)
    private var dragging by mutableStateOf<String?>(null)
    private var dragY by mutableFloatStateOf(0f)
    private var rowH by mutableIntStateOf(1)
    private var removed by mutableStateOf<Pair<Int, Song>?>(null)
    private var sure by mutableStateOf(false)

    override fun onScreenDestroy() { scope.cancel() }

    private fun rename() = editText(title = "Name the tape", text = deck.tape.name, singleLine = true, submitLabel = "DONE") { r ->
        if (r is LightTextEditResult.Submitted && r.text.isNotBlank()) deck.change { it.copy(name = r.text.trim()) }
    }

    private fun takeOff(i: Int, s: Song) {
        deck.change { it.remove(s.path) }
        removed = i to s
        scope.launch { delay(6000); if (removed?.second == s) removed = null }
    }

    private fun undo() {
        val (i, s) = removed ?: return
        deck.change { t -> t.copy(list = t.list.toMutableList().apply { add(i.coerceAtMost(size), s) }) }
        removed = null
    }

    private fun deleteTape() {
        if (!sure) { sure = true; scope.launch { delay(3000); sure = false }; return }
        deck.delete(deck.tape.id)
        goBack(Unit)
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val shelf by deck.shelf.collectAsState()
        val playing by deck.playing.collectAsState()
        val t = shelf.now
        LightTheme(colors = themeColors) {
            Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = { goBack(Unit) }),
                    center = LightTopBarCenter.TwoLineDetail(
                        t.name,
                        if (editing) "tap to rename" else if (t.empty) "blank tape" else "${t.list.size} songs · ${Tape.clock(t.length)}",
                        onClick = ::rename,
                    ),
                )
                LightScrollView(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1f.gridUnitsAsDp())) {
                    if (editing) EditList(t) else Card(t, playing)
                }
                LightBottomBar(
                    listOf(
                        if (removed != null) LightBarButton.Text(text = "UNDO", onClick = ::undo)
                        else LightBarButton.Text(text = "ADD SONGS", onClick = { navigateTo(screenFactory = { AddScreen(it, deck) }) }),
                        LightBarButton.Text(text = if (editing) "DONE" else "EDIT", onClick = { editing = !editing; sure = false }),
                    ),
                )
            }
        }
    }

    /** The tape's card: side A, side B, and what doesn't fit. */
    @Composable
    private fun Card(t: Tape, playing: Boolean) {
        if (t.empty) {
            LightText(text = "This tape is blank. Tap ADD SONGS to choose what goes on it.", variant = LightTextVariant.Copy, lighten = true, modifier = Modifier.padding(top = 0.8f.gridUnitsAsDp()))
            return
        }
        val now = t.at(t.posMs)?.first
        for (side in 0..1) {
            val list = t.songs(side)
            if (list.isEmpty()) continue
            Header("SIDE ${if (side == 0) "A" else "B"} · ${Tape.clock(t.used(side))} of 30:00")
            list.forEachIndexed { i, s ->
                val here = side == t.side && i == now
                SongRow(
                    number = "${i + 1}", song = s,
                    right = if (here) (if (playing) "PLAYING" else "HERE") else null,
                    modifier = Modifier.lightClickable { deck.windToSong(side, i); goBack(Unit) },
                )
            }
        }
        if (t.over.isNotEmpty()) {
            Header("DOESN'T FIT")
            t.over.forEach { s -> SongRow(number = "", song = s, dim = true) }
        }
        LightText(
            text = if (t.over.isNotEmpty()) "Tap a song to wind the tape to it. Songs that don't fit aren't played: take some off in EDIT." else "Tap a song to wind the tape to it.",
            variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(vertical = 0.8f.gridUnitsAsDp()),
        )
    }

    @Composable
    private fun EditList(t: Tape) {
        // The design: tap the cassette for the next one.
        Column(Modifier.fillMaxWidth().padding(top = 0.6f.gridUnitsAsDp()), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.fillMaxWidth(0.55f).aspectRatio(1.56f).lightClickable { deck.change { it.copy(look = Look.entries[(it.look.ordinal + 1) % Look.entries.size]) } }) {
                cassette(t, 0f, t.look)
            }
            LightText(text = "${t.look.name.uppercase()} · tap the cassette to change it", variant = LightTextVariant.Fine, lighten = true, align = TextAlign.Center, modifier = Modifier.padding(top = 0.3f.gridUnitsAsDp()))
        }
        // A working copy while a row is dragged; saved when it's let go.
        var order by remember(t.list) { mutableStateOf(t.list) }
        val preview = Tape(list = order)
        if (order.isNotEmpty()) Header("SONGS, IN THE ORDER THEY PLAY")
        order.forEachIndexed { i, s ->
            key(s.path) {
                val moving = s.path == dragging
                val (side, n) = preview.place(i)
                Row(
                    Modifier.fillMaxWidth().zIndex(if (moving) 1f else 0f)
                        .graphicsLayer { translationY = if (moving) dragY else 0f }
                        .background(if (moving) Color(0xFF1A1A1A) else Color.Transparent)
                        .onSizeChanged { rowH = it.height.coerceAtLeast(1) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Take it off.
                    Canvas(Modifier.width(1.3f.gridUnitsAsDp()).height(1.6f.gridUnitsAsDp()).lightClickable { takeOff(i, s) }) {
                        val r = size.minDimension * 0.22f; val c = center
                        drawLine(Color(0xFFBBBBBB), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), 4f)
                        drawLine(Color(0xFFBBBBBB), Offset(c.x - r, c.y + r), Offset(c.x + r, c.y - r), 4f)
                    }
                    LightText(text = when (side) { 0 -> "A${n + 1}"; 1 -> "B${n + 1}"; else -> "-" }, variant = LightTextVariant.Fine, lighten = true, maxLines = 1, modifier = Modifier.width(2.1f.gridUnitsAsDp()).padding(start = 0.2f.gridUnitsAsDp()))
                    Column(Modifier.weight(1f).padding(vertical = 0.35f.gridUnitsAsDp())) {
                        LightText(text = s.title, variant = LightTextVariant.Copy, lighten = side == 2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LightText(text = listOfNotNull(s.artist.ifBlank { null }, Tape.clock(s.ms)).joinToString(" · "), variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
                    }
                    // The grip: drag it up or down, as in the toolbox.
                    Canvas(
                        Modifier.padding(start = 0.4f.gridUnitsAsDp()).width(1.4f.gridUnitsAsDp()).height(1.6f.gridUnitsAsDp())
                            .pointerInput(s.path) {
                                detectDragGestures(
                                    onDragStart = { dragging = s.path; dragY = 0f },
                                    onDrag = { ch, d ->
                                        ch.consume()
                                        dragY += d.y
                                        val from = order.indexOfFirst { it.path == dragging }
                                        if (from >= 0) {
                                            val to = (from + (dragY / rowH).roundToInt()).coerceIn(order.indices)
                                            if (to != from) {
                                                order = order.toMutableList().apply { add(to, removeAt(from)) }
                                                dragY -= (to - from) * rowH
                                            }
                                        }
                                    },
                                    onDragEnd = { dragging = null; dragY = 0f; val o = order; deck.change { it.copy(list = o) } },
                                    onDragCancel = { dragging = null; dragY = 0f; order = t.list },
                                )
                            },
                    ) {
                        val w = size.width * 0.62f
                        val x0 = (size.width - w) / 2
                        for (k in -1..1) {
                            val y = size.height / 2 + k * size.height * 0.17f
                            drawLine(Color(0xFFAAAAAA), Offset(x0, y), Offset(x0 + w, y), 4f)
                        }
                    }
                }
            }
        }
        LightText(
            text = if (order.isEmpty()) "No songs yet. Tap ADD SONGS." else "Drag the lines to change the order, tap the cross to take a song off. Side B starts with the first song that no longer fits on side A.",
            variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.8f.gridUnitsAsDp()),
        )
        LightText(
            text = if (sure) "TAP AGAIN TO DELETE THIS TAPE" else "DELETE TAPE",
            variant = LightTextVariant.Copy,
            modifier = Modifier.padding(vertical = 1f.gridUnitsAsDp()).lightClickable { deleteTape() },
        )
    }
}

@Composable
internal fun Header(text: String) =
    LightText(text = text.uppercase(), variant = LightTextVariant.Fine, lighten = true, modifier = Modifier.padding(top = 0.8f.gridUnitsAsDp(), bottom = 0.1f.gridUnitsAsDp()))

@Composable
internal fun SongRow(number: String, song: Song, right: String? = null, dim: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 0.4f.gridUnitsAsDp()), verticalAlignment = Alignment.CenterVertically) {
        if (number.isNotEmpty()) LightText(text = number, variant = LightTextVariant.Copy, lighten = true, modifier = Modifier.width(1.3f.gridUnitsAsDp()))
        Column(Modifier.weight(1f)) {
            LightText(text = song.title, variant = LightTextVariant.Copy, lighten = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LightText(text = listOfNotNull(song.artist.ifBlank { null }, Tape.clock(song.ms)).joinToString(" · "), variant = LightTextVariant.Fine, lighten = true, maxLines = 1)
        }
        if (right != null) LightText(text = right, variant = LightTextVariant.Fine, modifier = Modifier.padding(start = 0.5f.gridUnitsAsDp()))
    }
}
