// Effects of the assistant card: the coloured glow around the screen, and the "circle what you want" picker.
// Ported from Flutter: lib/widgets/assist_fx.dart
package com.picochat.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.picochat.app.l10n.tr
import com.picochat.app.ui.theme.rememberLoop
import kotlin.math.max
import kotlin.math.min

private fun loopStops(colors: List<Color>, turn: Float): Array<Pair<Float, Color>> {
    val all = colors + colors.first()
    return turnedStops(all.mapIndexed { i, c -> i.toFloat() / (all.size - 1) to c }, turn)
}

/**
 * Glow around the edge of the screen, shown for a moment when the card opens and closes.
 * The values are read while drawing: [intensity] 0..1, [turn] laps of the colours, [scrim] 0..1 soft shade
 * behind the card, in the lower part only, so the screen stays visible.
 */
@Composable
fun AssistGlow(intensity: () -> Float, turn: () -> Float, scrim: () -> Float, colors: List<Color>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val shade = scrim().coerceIn(0f, 1f)
        if (shade > 0) {
            drawRect(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.26f * shade)))
        }
        val k = intensity().coerceIn(0f, 1f)
        if (k > 0.01f) drawBorderLight(loopStops(colors, turn()), 38.dp.toPx(), alpha = 0.9f * k, halo = 44.dp, line = 2.5.dp)
    }
}

/**
 * The person circles something on [shot], a picture of the whole screen.
 * [onDone] gets the area as a rectangle of the picture, from 0 to 1.
 */
@Composable
fun LensSelect(shot: ImageBitmap, hint: String, onDone: (Rect) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    val points = remember { mutableStateListOf<Offset>() }
    var picked by remember { mutableStateOf<Rect?>(null) }
    val loop = rememberLoop(2400)
    val colors = listOf(s.primary, s.tertiary, s.secondary)

    Box(
        modifier.fillMaxSize().pointerInput(Unit) {
            detectDragGestures(
                onDragStart = {
                    if (picked == null) {
                        points.clear()
                        points += it
                    }
                },
                onDragCancel = { if (picked == null) points.clear() },
                onDragEnd = {
                    if (picked == null) {
                        val area = circledArea(points, Size(size.width.toFloat(), size.height.toFloat()), density)
                        if (area == null) points.clear() else {
                            picked = area
                            onDone(Rect(area.left / size.width, area.top / size.height, area.right / size.width, area.bottom / size.height))
                        }
                    }
                },
            ) { change, _ ->
                change.consume()
                if (picked == null) points += change.position
            }
        },
    ) {
        Image(shot, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) {
            val dim = Color.Black.copy(alpha = 0.42f)
            val area = picked
            if (area != null) {
                // Dark everywhere except the picked area.
                val r = CornerRadius(24.dp.toPx())
                val hole = Path().apply { addRoundRect(RoundRect(area, r)) }
                clipPath(hole, ClipOp.Difference) { drawRect(dim) }
                drawRoundRect(Color.White, area.topLeft, area.size, r, style = Stroke(3.dp.toPx()))
            } else {
                drawRect(dim)
                if (points.size > 1) {
                    val path = Path().apply {
                        moveTo(points[0].x, points[0].y)
                        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                    }
                    val brush = Brush.sweepGradient(*loopStops(colors, loop.value), center = path.getBounds().center)
                    for (i in 4 downTo 1) {
                        drawPath(path, brush, alpha = 0.18f, style = Stroke(26.dp.toPx() * i / 4, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawPath(path, Color.White, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        if (picked == null && points.isEmpty()) {
            Row(
                Modifier
                    .safeDrawingPadding()
                    .padding(start = 20.dp, top = 14.dp, end = 72.dp)
                    .clip(CircleShape)
                    .background(s.surfaceContainerHigh)
                    .padding(start = 14.dp, top = 9.dp, end = 18.dp, bottom = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Gesture, null, Modifier.size(18.dp), tint = s.primary)
                Text(hint, style = MaterialTheme.typography.labelLarge, color = s.onSurface)
            }
        }
        M3CircleButton(
            Icons.Rounded.Close,
            Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(top = 6.dp, end = 10.dp),
            onTap = onCancel,
            tooltip = tr("cancel"),
        )
    }
}

/** The box around the drawn line with a small margin, or null when the gesture was only a tap or a scratch. */
internal fun circledArea(points: List<Offset>, box: Size, density: Float): Rect? {
    if (points.size < 8) return null
    val r = Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    if (r.width < 28 * density && r.height < 28 * density) return null
    val margin = max(min(r.width, r.height) * 0.08f, 10 * density)
    return r.inflate(margin).intersect(Rect(Offset.Zero, box))
}
