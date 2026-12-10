package io.github.sevgjan.c60

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The cassette designs you can switch between. */
enum class Look { Classic, Chrome, Stripes, Clear }

private class Palette(val shell: Color, val edge: Color, val label: Color, val ink: Color, val window: Color, val pack: Color, val hub: Color)

private fun palette(l: Look) = when (l) {
    Look.Classic -> Palette(Color(0xFF0E0E0E), Color.White, Color(0xFF1C1C1C), Color.White, Color.Black, Color(0xFF3A3A3A), Color.White)
    Look.Chrome -> Palette(Color(0xFFC4C4C4), Color(0xFF2E2E2E), Color(0xFFF4F4F4), Color(0xFF111111), Color(0xFF111111), Color(0xFF5A5A5A), Color.White)
    Look.Stripes -> Palette(Color(0xFF111111), Color.White, Color(0xFFEDEDED), Color(0xFF111111), Color.Black, Color(0xFF444444), Color.White)
    Look.Clear -> Palette(Color(0x1AFFFFFF), Color.White, Color(0x2EFFFFFF), Color.White, Color.Transparent, Color(0xFF4A4A4A), Color.White)
}

/**
 * The cassette. [angle] turns the hubs; the reel with less tape on it turns faster, as on a real
 * deck. The tape packs grow and shrink with the head's position on the side.
 */
fun DrawScope.cassette(t: Tape, angle: Float, look: Look) {
    val w = size.width; val h = size.height
    val c = palette(look)
    val corner = CornerRadius(w * 0.04f)
    drawRoundRect(c.shell, Offset(1f, 1f), Size(w - 2, h - 2), corner)
    drawRoundRect(c.edge, Offset(1f, 1f), Size(w - 2, h - 2), corner, style = Stroke(3f))
    drawRoundRect(c.edge.copy(alpha = 0.25f), Offset(w * 0.025f, h * 0.035f), Size(w * 0.95f, h * 0.93f), CornerRadius(w * 0.03f), style = Stroke(1.5f))

    val f = (t.posMs.toFloat() / Tape.SIDE_MS).coerceIn(0f, 1f)
    val wx = w * 0.22f; val wy = h * 0.31f; val ww = w * 0.56f; val wh = h * 0.25f
    val c0 = Offset(w * 0.33f, wy + wh / 2); val c1 = Offset(w * 0.67f, wy + wh / 2)
    val hub = wh * 0.25f
    val maxR = if (look == Look.Clear) w * 0.165f else w * 0.15f
    val r0 = hub + (maxR - hub) * (1 - f) * 0.92f + hub * 0.08f
    val r1 = hub + (maxR - hub) * f * 0.92f + hub * 0.08f

    if (look == Look.Clear) clearInsides(c0, c1, r0, r1, c)

    // Label.
    val lx = w * 0.07f; val ly = h * 0.09f; val lw = w * 0.86f
    val lh = if (look == Look.Clear) h * 0.16f else h * 0.6f
    drawRoundRect(c.label, Offset(lx, ly), Size(lw, lh), CornerRadius(w * 0.015f))
    if (look == Look.Stripes) clipRect(lx, ly, lx + lw, ly + lh) {
        drawRect(Color(0xFF111111), Offset(lx, ly + h * 0.17f), Size(lw, lh - h * 0.17f))
        for ((y, th, col) in listOf(Triple(0.585f, 0.026f, Color.White), Triple(0.625f, 0.02f, Color(0xFFBDBDBD)), Triple(0.658f, 0.014f, Color(0xFF7A7A7A)))) drawRect(col, Offset(lx, h * y), Size(lw, h * th))
    }
    if (look == Look.Classic || look == Look.Chrome) {
        drawLine(c.ink.copy(alpha = 0.35f), Offset(lx + w * 0.04f, ly + h * 0.18f), Offset(lx + lw - w * 0.1f, ly + h * 0.18f), 1.5f)
        drawRect(c.ink.copy(alpha = if (look == Look.Chrome) 0.85f else 0.2f), Offset(lx, ly + h * 0.5f), Size(lw, h * 0.045f))
    }
    val nc = drawContext.canvas.nativeCanvas
    val p = android.graphics.Paint().apply { isAntiAlias = true; color = c.ink.toArgb(); textSize = h * 0.085f; textSkewX = -0.25f }
    nc.drawText(t.name, lx + w * 0.04f, ly + h * 0.135f, p)
    p.textSkewX = 0f; p.isFakeBoldText = true; p.textSize = h * 0.115f; p.textAlign = android.graphics.Paint.Align.RIGHT
    nc.drawText(if (t.side == 0) "A" else "B", lx + lw - w * 0.035f, ly + h * 0.14f, p)
    if (look == Look.Classic || look == Look.Chrome) {
        p.textSize = h * 0.045f; p.isFakeBoldText = true; p.letterSpacing = 0.25f
        p.color = (if (look == Look.Chrome) Color.White else c.ink.copy(alpha = 0.7f)).toArgb()
        p.textAlign = android.graphics.Paint.Align.LEFT
        nc.drawText("C60", lx + w * 0.04f, ly + h * 0.535f, p)
        p.textAlign = android.graphics.Paint.Align.RIGHT
        nc.drawText("2 × 30 MIN", lx + lw - w * 0.035f, ly + h * 0.535f, p)
    }

    // Window with the tape packs.
    if (look != Look.Clear) {
        val window = Path().apply { addRoundRect(RoundRect(wx, wy, wx + ww, wy + wh, wh / 2, wh / 2)) }
        drawPath(window, c.window)
        clipPath(window) {
            drawCircle(c.pack, r0, c0)
            drawCircle(c.pack, r1, c1)
            drawCircle(Color.White.copy(alpha = 0.12f), r0, c0, style = Stroke(1f))
            drawCircle(Color.White.copy(alpha = 0.12f), r1, c1, style = Stroke(1f))
        }
        drawPath(window, if (look == Look.Chrome) Color(0xFF111111) else c.edge.copy(alpha = 0.9f), style = Stroke(2f))
        // Window scale.
        for (i in 0..4) { val x = w * (0.44f + i * 0.03f); drawLine(Color.White.copy(alpha = 0.5f), Offset(x, wy + wh * 0.78f), Offset(x, wy + wh * 0.92f), 1.5f) }
    }

    // Hubs: the emptier reel turns faster.
    for ((cc, r) in listOf(c0 to r0, c1 to r1)) {
        val k = (maxR * 0.55f) / r
        drawCircle(Color.Black, hub, cc)
        drawCircle(c.hub, hub, cc, style = Stroke(3f))
        rotate(angle * k, cc) {
            for (i in 0 until 6) {
                val a = i * Math.PI / 3
                drawLine(c.hub, Offset(cc.x + (hub * 0.62f * cos(a)).toFloat(), cc.y + (hub * 0.62f * sin(a)).toFloat()), Offset(cc.x + (hub * 0.98f * cos(a)).toFloat(), cc.y + (hub * 0.98f * sin(a)).toFloat()), 4f)
            }
            drawCircle(c.hub, hub * 0.3f, cc, style = Stroke(2f))
        }
    }

    // The bottom ridge with the head opening and capstan holes.
    val bt = Path().apply { moveTo(w * 0.2f, h - 1); lineTo(w * 0.25f, h * 0.79f); lineTo(w * 0.75f, h * 0.79f); lineTo(w * 0.8f, h - 1) }
    if (look != Look.Clear) drawPath(bt, c.shell)
    drawPath(bt, c.edge, style = Stroke(2f))
    for (x in listOf(0.33f, 0.67f)) drawCircle(c.edge.copy(alpha = 0.8f), h * 0.022f, Offset(w * x, h * 0.885f), style = Stroke(2f))
    drawRect(c.edge.copy(alpha = 0.8f), Offset(w * 0.45f, h * 0.86f), Size(w * 0.1f, h * 0.06f), style = Stroke(2f))
    for (x in listOf(0.39f, 0.61f)) drawRect(c.edge.copy(alpha = 0.6f), Offset(w * x - w * 0.015f, h * 0.87f), Size(w * 0.03f, h * 0.04f), style = Stroke(1.5f))
    for ((x, y) in listOf(0.04f to 0.06f, 0.96f to 0.06f, 0.04f to 0.92f, 0.96f to 0.92f, 0.5f to 0.06f)) {
        val sc = Offset(w * x, h * y); val sr = min(w, h) * 0.014f
        drawCircle(Color(0xFF777777), sr, sc)
        drawLine(Color.Black, Offset(sc.x - sr * 0.7f, sc.y), Offset(sc.x + sr * 0.7f, sc.y), 1.5f)
    }
}

/** See-through shell: the packs at full size, the tape running round the guides to the head. */
private fun DrawScope.clearInsides(c0: Offset, c1: Offset, r0: Float, r1: Float, c: Palette) {
    val w = size.width; val h = size.height
    val g0 = Offset(w * 0.12f, h * 0.84f); val g1 = Offset(w * 0.88f, h * 0.84f)
    val tape = Color(0xFF6A6A6A)
    drawLine(tape, Offset(c0.x - r0, c0.y), Offset(g0.x - h * 0.02f, g0.y), 2f)
    drawLine(tape, Offset(c1.x + r1, c1.y), Offset(g1.x + h * 0.02f, g1.y), 2f)
    drawLine(tape, Offset(g0.x, g0.y + h * 0.02f), Offset(g1.x, g1.y + h * 0.02f), 2f)
    drawCircle(c.pack, r0, c0)
    drawCircle(c.pack, r1, c1)
    for (k in 1..3) { drawCircle(Color.White.copy(alpha = 0.08f), r0 * k / 4f, c0, style = Stroke(1f)); drawCircle(Color.White.copy(alpha = 0.08f), r1 * k / 4f, c1, style = Stroke(1f)) }
    for (g in listOf(g0, g1)) { drawCircle(Color.White.copy(alpha = 0.7f), h * 0.02f, g, style = Stroke(2f)) }
    // Faint outline of the window moulding.
    drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(w * 0.22f, h * 0.31f), Size(w * 0.56f, h * 0.25f), CornerRadius(h * 0.125f), style = Stroke(1.5f))
}
