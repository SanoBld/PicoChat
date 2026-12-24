// Light in the theme colours that travels along the border of a box (the assistant).
// Ported from Flutter: lib/widgets/opening_splash.dart
package com.picochat.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The outline in [stops], sharp, with a soft halo made of wider and fainter strokes. */
internal fun DrawScope.drawBorderLight(stops: Array<Pair<Float, Color>>, radiusPx: Float, alpha: Float, halo: Dp = 14.dp, line: Dp = 2.dp) {
    val brush = Brush.sweepGradient(*stops, center = Offset(size.width / 2, size.height / 2))
    val edge = 0.75f * density
    val at = Offset(edge, edge)
    val box = Size(size.width - 2 * edge, size.height - 2 * edge)
    val r = CornerRadius(radiusPx)
    for (i in 4 downTo 1) {
        drawRoundRect(brush, at, box, r, alpha = alpha * 0.10f, style = Stroke(halo.toPx() * i / 4))
    }
    drawRoundRect(brush, at, box, r, alpha = alpha, style = Stroke(line.toPx()))
}

/** The colours of a looping gradient after it turned by [turn] laps. [stops] go from 0 to 1. */
internal fun turnedStops(stops: List<Pair<Float, Color>>, turn: Float): Array<Pair<Float, Color>> {
    val t = turn - kotlin.math.floor(turn)
    fun at(x: Float): Color {
        val i = stops.indexOfLast { it.first <= x }.coerceIn(0, stops.size - 2)
        val (a, ca) = stops[i]
        val (b, cb) = stops[i + 1]
        return lerp(ca, cb, if (b > a) ((x - a) / (b - a)).coerceIn(0f, 1f) else 0f)
    }
    val seam = at((1 - t).coerceIn(0f, 1f))
    val moved = stops.map { (x, c) -> (x + t).let { if (it > 1f) it - 1f else it } to c }
        .filter { it.first > 0f && it.first < 1f }
        .sortedBy { it.first }
    return (listOf(0f to seam) + moved + (1f to seam)).toTypedArray()
}
