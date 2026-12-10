package io.github.sevgjan.c60

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

private enum class Icon { Rew, Play, Ffwd, Pause, Stop, Flip, Eject }

/**
 * The deck's piano keys: REW and F.FWD wind while held, PLAY and PAUSE latch down like the real
 * thing, STOP releases them, FLIP turns the tape over and EJECT opens the tape to record it.
 */
@Composable
fun DeckKeys(
    playing: Boolean,
    paused: Boolean,
    onWind: (Int) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onFlip: () -> Unit,
    onEject: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(78.dp).background(Color(0xFF0B0B0B)).padding(horizontal = 6.dp, vertical = 4.dp)) {
        Key("REW", Icon.Rew, latched = false, repeat = { onWind(-1) })
        Key("PLAY", Icon.Play, latched = playing, onClick = onPlay)
        Key("F.FWD", Icon.Ffwd, latched = false, repeat = { onWind(1) })
        Key("PAUSE", Icon.Pause, latched = paused, onClick = onPause)
        Key("STOP", Icon.Stop, latched = false, onClick = onStop)
        Key("FLIP", Icon.Flip, latched = false, onClick = onFlip)
        Key("EJECT", Icon.Eject, latched = false, onClick = onEject)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Key(label: String, icon: Icon, latched: Boolean, onClick: () -> Unit = {}, repeat: (() -> Unit)? = null) {
    var held by remember { mutableStateOf(false) }
    Canvas(
        Modifier.weight(1f).fillMaxHeight().pointerInput(label) {
            detectTapGestures(onPress = {
                held = true
                if (repeat != null) coroutineScope {
                    // Held down, the tape keeps winding, faster after the first moment.
                    val job = launch { repeat(); delay(260); while (true) { repeat(); delay(140) } }
                    tryAwaitRelease()
                    job.cancel()
                } else if (tryAwaitRelease()) onClick()
                held = false
            })
        },
    ) { key(label, icon, down = held || latched, lit = latched) }
}

private fun DrawScope.key(label: String, icon: Icon, down: Boolean, lit: Boolean) {
    val w = size.width; val h = size.height
    val gap = w * 0.06f
    val labelH = h * 0.26f
    // Label, with a lamp beside it on a latched key.
    val nc = drawContext.canvas.nativeCanvas
    val p = android.graphics.Paint().apply {
        isAntiAlias = true; textSize = labelH * 0.62f; letterSpacing = 0.08f; isFakeBoldText = true
        color = (if (lit) Color.White else Color(0xFF8A8A8A)).toArgb(); textAlign = android.graphics.Paint.Align.CENTER
    }
    nc.drawText(label, w / 2, labelH * 0.72f, p)
    val lip = if (down) h * 0.03f else h * 0.09f
    val top = labelH + (if (down) h * 0.07f else 0f)
    val bottom = h - h * 0.02f
    val x0 = gap / 2; val kw = w - gap
    val r = CornerRadius(w * 0.06f)
    // Key front (the lip you see below the face), then the face.
    drawRoundRect(Color(0xFF050505), Offset(x0, top), Size(kw, bottom - top), r)
    drawRoundRect(if (down) Color(0xFF181818) else Color(0xFF2C2C2C), Offset(x0, top), Size(kw, bottom - top - lip), r)
    if (!down) drawLine(Color(0xFF555555), Offset(x0 + w * 0.08f, top + 1.5f), Offset(x0 + kw - w * 0.08f, top + 1.5f), 2f)
    drawRoundRect(Color(0xFF3A3A3A), Offset(x0, top), Size(kw, bottom - top), r, style = Stroke(1.5f))
    if (lit) drawRoundRect(Color.White, Offset(x0 + kw * 0.3f, top + h * 0.05f), Size(kw * 0.4f, h * 0.025f), CornerRadius(4f))
    val cy = top + (bottom - top - lip) * 0.56f
    glyph(icon, Offset(w / 2, cy), min(kw, bottom - top) * 0.2f, if (down) Color(0xFFBDBDBD) else Color.White)
}

private fun DrawScope.glyph(icon: Icon, c: Offset, s: Float, col: Color) {
    fun tri(cx: Float, dir: Int) = Path().apply { moveTo(cx - s * 0.5f * dir, c.y - s * 0.6f); lineTo(cx + s * 0.5f * dir, c.y); lineTo(cx - s * 0.5f * dir, c.y + s * 0.6f); close() }
    when (icon) {
        Icon.Play -> drawPath(tri(c.x + s * 0.1f, 1), col)
        Icon.Rew -> { drawPath(tri(c.x - s * 0.45f, -1), col); drawPath(tri(c.x + s * 0.45f, -1), col) }
        Icon.Ffwd -> { drawPath(tri(c.x - s * 0.45f, 1), col); drawPath(tri(c.x + s * 0.45f, 1), col) }
        Icon.Pause -> { drawRect(col, Offset(c.x - s * 0.5f, c.y - s * 0.6f), Size(s * 0.33f, s * 1.2f)); drawRect(col, Offset(c.x + s * 0.17f, c.y - s * 0.6f), Size(s * 0.33f, s * 1.2f)) }
        Icon.Stop -> drawRect(col, Offset(c.x - s * 0.55f, c.y - s * 0.55f), Size(s * 1.1f, s * 1.1f))
        Icon.Eject -> {
            drawPath(Path().apply { moveTo(c.x - s * 0.65f, c.y + s * 0.15f); lineTo(c.x, c.y - s * 0.65f); lineTo(c.x + s * 0.65f, c.y + s * 0.15f); close() }, col)
            drawRect(col, Offset(c.x - s * 0.65f, c.y + s * 0.38f), Size(s * 1.3f, s * 0.25f))
        }
        Icon.Flip -> {
            // Two arrows passing each other: the tape turned over.
            val y1 = c.y - s * 0.35f; val y2 = c.y + s * 0.35f
            drawLine(col, Offset(c.x - s * 0.75f, y1), Offset(c.x + s * 0.5f, y1), s * 0.18f)
            drawPath(Path().apply { moveTo(c.x + s * 0.4f, y1 - s * 0.3f); lineTo(c.x + s * 0.8f, y1); lineTo(c.x + s * 0.4f, y1 + s * 0.3f); close() }, col)
            drawLine(col, Offset(c.x + s * 0.75f, y2), Offset(c.x - s * 0.5f, y2), s * 0.18f)
            drawPath(Path().apply { moveTo(c.x - s * 0.4f, y2 - s * 0.3f); lineTo(c.x - s * 0.8f, y2); lineTo(c.x - s * 0.4f, y2 + s * 0.3f); close() }, col)
        }
    }
}
