// Small animations of the chat that LastStats has no equivalent for.
// Ported from Flutter: lib/widgets/pc_motion.dart, M3MorphBlob of widgets/skeleton.dart
package com.picochat.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.MaterialShapes
import com.picochat.app.ui.theme.appendCubics
import com.picochat.app.ui.theme.rememberLoop
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** Capped delay for the items of a list: item 40 does not wait 1.4 s to appear. */
fun staggerDelay(index: Int, stepMs: Int = 35): Int = index.coerceIn(0, 10) * stepMs

/** Entrance: fades in while it slides up a little (or sideways with [dx], a share of the width). */
@Composable
fun FadeSlideIn(modifier: Modifier = Modifier, delayMs: Int = 0, skip: Boolean = false, dx: Float = 0f, content: @Composable () -> Unit) {
    val still = LocalReducedMotion.current
    val p = remember { Animatable(if (skip || still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (p.value < 1f) {
            delay(delayMs.toLong())
            p.animateTo(1f, tween(380, easing = M3Motion.EmphasizedDecelerate))
        }
    }
    Box(
        modifier.graphicsLayer {
            alpha = p.value.coerceIn(0f, 1f)
            translationX = (1 - p.value) * dx * size.width
            translationY = (1 - p.value) * 0.06f * size.height
        },
    ) { content() }
}

/** Loader for unknown waiting times: the shape that morphs, with Pico inside and an optional label. */
@Composable
fun WavyLoader(modifier: Modifier = Modifier, label: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                M3LoadingIndicator(size = 56.dp, color = scheme.primaryContainer)
                PicoFace(22.dp, scheme.primary, mood = PicoMood.Loading)
            }
            if (label != null) Text(label, Modifier.padding(top = 14.dp), color = scheme.onSurfaceVariant)
        }
    }
}

/** Three dots that bounce one after the other. */
@Composable
fun ThinkingDots(modifier: Modifier = Modifier, size: Dp = 8.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val loop = rememberLoop(1300)
    Canvas(modifier.size(size * 4.68f, size * 2.6f)) {
        val d = size.toPx()
        for (i in 0..2) {
            val wave = max(0f, sin((loop.value - i * 0.14f) * 2 * PI.toFloat()))
            drawCircle(
                color.copy(alpha = 0.4f + 0.6f * wave),
                radius = d / 2,
                center = Offset(d * (0.78f + 1.56f * i), this.size.height - d / 2 - wave * d * 1.1f),
            )
        }
    }
}

/** A label with a light that sweeps over it. */
@Composable
fun ShimmerText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberLoop(1800)
    Text(
        text,
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val dx = size.width * (2 * loop.value - 1)
                drawRect(
                    Brush.horizontalGradient(
                        0.25f to scheme.onSurfaceVariant, 0.5f to scheme.primary, 0.75f to scheme.onSurfaceVariant,
                        startX = dx, endX = dx + size.width,
                    ),
                    blendMode = BlendMode.SrcIn,
                )
            },
        color = scheme.onSurfaceVariant,
        style = style,
    )
}

/** Breathes while [active]: used on something that is live or working. */
@Composable
fun PulseScale(active: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val loop = rememberLoop(1800, active)
    val on by animateFloatAsState(if (active) 1f else 0f, M3Motion.effectsSlow(), label = "pulse")
    Box(
        modifier.graphicsLayer {
            val s = 1 + 0.14f * on * M3Motion.EaseInOut.transform(1 - abs(2 * loop.value - 1))
            scaleX = s
            scaleY = s
        },
    ) { content() }
}

/** Text being written: its last lines fade in softly while [active]. */
@Composable
fun StreamFade(active: Boolean, modifier: Modifier = Modifier, fadeHeight: Dp = 44.dp, content: @Composable () -> Unit) {
    val still = LocalReducedMotion.current
    val v by animateFloatAsState(if (active && !still) 1f else 0f, tween(450, easing = M3Motion.EaseOut), label = "streamFade")
    Box(
        modifier
            .graphicsLayer { compositingStrategy = if (v > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
            .drawWithContent {
                drawContent()
                if (v > 0f && size.height > 0f) {
                    val from = (size.height - fadeHeight.toPx()).coerceAtLeast(0f)
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.White, Color.White.copy(alpha = 1 - 0.85f * v)),
                            startY = from, endY = size.height,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { content() }
}

/** The shape of the loading indicator in one plain colour, with something inside (the avatar at work). */
@Composable
fun M3MorphBlob(color: Color, modifier: Modifier = Modifier, size: Dp = 34.dp, content: @Composable () -> Unit = {}) {
    val morphs = remember {
        val shapes = MaterialShapes.LoaderSequence
        shapes.indices.map { Morph(shapes[it], shapes[(it + 1) % shapes.size]) }
    }
    val loop = rememberLoop(650 * morphs.size)
    val path = remember { Path() }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val at = loop.value * morphs.size
            val i = at.toInt().coerceIn(0, morphs.size - 1)
            // Each step springs to the next shape while the whole blob keeps turning.
            val step = M3Motion.SpatialDefault.transform((at - i).coerceIn(0f, 1f))
            path.rewind()
            appendCubics(path, morphs[i].asCubics(step.coerceIn(0f, 1f)), this.size, rotation = loop.value * 360 + 90 * (i + step))
            drawPath(path, color)
        }
        content()
    }
}
