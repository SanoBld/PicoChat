// Discreet start animation: a thin light in the theme colours travels once around the message box, then fades.
// It is only drawn on the border: nothing covers the screen and touches go through.
// Ported from Flutter: lib/widgets/opening_splash.dart
package com.picochat.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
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
import com.picochat.app.data.store.Prefs
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/** Once per app start. */
private var played = false

/** Wraps the message box. Skipped when the option is off, in energy saving and with reduced motion. */
@Composable
fun ComposerIntro(modifier: Modifier = Modifier, radius: Dp = 28.dp, content: @Composable () -> Unit) {
    val still = LocalReducedMotion.current
    val play = remember { !played && !still && Prefs.openingAnim.value && !Prefs.ecoMode.value }
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        played = true
        if (play) {
            delay(450) // the home screen settles first, so the light is noticed
            p.animateTo(1f, tween(2200, easing = LinearEasing))
        }
    }
    val s = MaterialTheme.colorScheme
    val colors = listOf(s.primary, s.tertiary, s.secondary)
    Box(
        if (!play) modifier else modifier.drawWithContent {
            drawContent()
            val v = p.value
            if (v > 0f && v < 1f) {
                val turn = M3Motion.Emphasized.transform(v) // one full lap
                drawBorderLight(lapStops(colors, turn), radius.toPx(), alpha = sin(PI.toFloat() * v))
            }
        },
    ) { content() }
}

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

/** A comet of [colors] that covers 62% of the outline, turned by [turn] laps. A sweep gradient cannot be rotated, so its stops are. */
private fun lapStops(colors: List<Color>, turn: Float): Array<Pair<Float, Color>> {
    val comet = listOf(
        0f to colors[0].copy(alpha = 0f), 0.18f to colors[0], 0.4f to colors[1], 0.55f to colors[2],
        0.62f to colors[2].copy(alpha = 0f), 1f to colors[0].copy(alpha = 0f),
    )
    return turnedStops(comet, turn)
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
