package com.picochat.app.ui.screens.intro

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.picochat.app.core.rememberHaptics
import com.picochat.app.core.tx
import com.picochat.app.data.store.Prefs
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.ui.theme.toShape
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * End of the tour, about 2.6 s. A Material shape grows and morphs (soft burst to cookie) behind the real
 * logo, which lands with a bounce and a firm vibration; two rings ripple out, four small Material shapes
 * settle around it, then "Welcome to PicoChat" rises word by word with the name of the person under it.
 * To leave, the shape swells to fill the screen and everything melts into the app.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WelcomeSplash(onDone: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = com.picochat.app.core.rememberHaptics()
    val who = remember { Prefs.userName.value.trim() }

    val grow = remember { Animatable(0f) } // backdrop shape size
    val morph = remember { Animatable(0f) } // soft burst -> cookie
    val mark = remember { Animatable(0f) } // logo
    val ring = remember { Animatable(0f) } // ripples
    val orbit = remember { Animatable(0f) } // small shapes
    val words = remember { Animatable(0f) } // title, word after word
    val sub = remember { Animatable(0f) } // name under the title
    val leave = remember { Animatable(0f) } // exit
    val spin = com.picochat.app.ui.theme.rememberLoop(9000)

    val title = tx("onb_welcome")
    val parts = remember(title) { title.split(' ').filter { it.isNotEmpty() } }

    LaunchedEffect(Unit) {
        launch { grow.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 180f)) }
        launch { morph.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
        delay(260)
        launch { mark.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 320f)) }
        delay(120)
        haptic(com.picochat.app.core.M3Haptic.Medium)
        launch { ring.animateTo(1f, tween(1100, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) }
        launch { orbit.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 90f)) }
        delay(240)
        launch { words.animateTo(1f, tween(260 + 120 * parts.size, easing = FastOutSlowInEasing)) }
        delay(160L + 90L * parts.size)
        launch { sub.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        delay(900)
        haptic(com.picochat.app.core.M3Haptic.Light)
        leave.animateTo(1f, tween(520, easing = androidx.compose.animation.core.FastOutLinearInEasing))
        onDone()
    }

    val burst = remember { androidx.graphics.shapes.Morph(com.picochat.app.ui.theme.MaterialShapes.SoftBurst, com.picochat.app.ui.theme.MaterialShapes.Cookie12) }
    val smallShapes = remember {
        listOf(
            com.picochat.app.ui.theme.MaterialShapes.Clover4.toShape(),
            com.picochat.app.ui.theme.MaterialShapes.Sunny.toShape(),
            com.picochat.app.ui.theme.MaterialShapes.Pentagon.toShape(),
            com.picochat.app.ui.theme.MaterialShapes.Flower.toShape(),
        )
    }
    val smallColors = listOf(scheme.tertiary, scheme.secondary, scheme.primary, scheme.tertiaryContainer)

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().background(scheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        val diag = kotlin.math.sqrt(maxWidth.value * maxWidth.value + maxHeight.value * maxHeight.value)
        val base = 200.dp
        val exit = leave.value
        // Filling the screen on exit: the shape grows past the corners
        val fill = 1f + exit * (diag / base.value * 1.25f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
                // Backdrop shape: on exit it swells past the corners of the screen, in the page colour
                Box(
                    Modifier.size(base)
                        .graphicsLayer {
                            val g = grow.value * fill
                            scaleX = g
                            scaleY = g
                            rotationZ = spin.value * 360f * 0.35f
                        }
                        .clip(com.picochat.app.ui.theme.MorphShape(burst, morph.value.coerceIn(0f, 1f)))
                        .background(androidx.compose.ui.graphics.lerp(scheme.primaryContainer, scheme.surface, ((exit - 0.45f) / 0.55f).coerceIn(0f, 1f))),
                )
                // Ripples
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val r = ring.value
                    if (r > 0f && r < 1f) {
                        for (k in 0 until 2) {
                            val t = (r - k * 0.22f).coerceIn(0f, 1f)
                            if (t <= 0f) continue
                            drawCircle(
                                scheme.primary.copy(alpha = (1f - t) * 0.45f * (1f - exit)),
                                radius = size.minDimension / 2f * (0.42f + 0.58f * t),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = (6f - 4f * t) * density),
                            )
                        }
                    }
                }
                // Small shapes settling around the logo
                for (i in 0 until 4) {
                    val o = orbit.value
                    val ang = (-60f + i * 90f + (1f - o) * 140f + spin.value * 360f * 0.15f) * (kotlin.math.PI.toFloat() / 180f)
                    val dist = 112f + (1f - o) * 140f
                    Box(
                        Modifier.size(if (i % 2 == 0) 22.dp else 16.dp)
                            .graphicsLayer {
                                translationX = kotlin.math.cos(ang) * dist * density
                                translationY = kotlin.math.sin(ang) * dist * density
                                alpha = o.coerceIn(0f, 1f) * (1f - exit)
                                rotationZ = spin.value * 360f * (if (i % 2 == 0) 1f else -1f)
                                scaleX = o
                                scaleY = o
                            }
                            .clip(smallShapes[i])
                            .background(smallColors[i]),
                    )
                }
                // The real logo: lands with a bounce
                Box(
                    Modifier.graphicsLayer {
                        val m = mark.value
                        scaleX = m * (1f - 0.3f * exit)
                        scaleY = m * (1f - 0.3f * exit)
                        alpha = (m * 1.4f).coerceIn(0f, 1f) * (1f - exit)
                        rotationZ = (1f - m) * -30f
                    },
                ) { com.picochat.app.ui.components.AppMark(132.dp) }
            }
            Spacer(Modifier.height(8.dp))
            // Title: each word rises on its own
            FlowRow(horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(horizontal = 28.dp)) {
                parts.forEachIndexed { i, w ->
                    val start = i.toFloat() / (parts.size + 1)
                    val t = ((words.value - start) / (1f - start).coerceAtLeast(0.01f) * 1.6f).coerceIn(0f, 1f)
                    val last = i == parts.lastIndex
                    Text(
                        w + if (last) "" else " ",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = if (last) FontWeight.Black else FontWeight.ExtraBold,
                        color = if (last) scheme.primary else scheme.onSurface,
                        modifier = Modifier.graphicsLayer {
                            alpha = t * (1f - exit)
                            translationY = (1f - t) * 22.dp.toPx() - exit * 12.dp.toPx()
                        },
                    )
                }
            }
            if (who.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.graphicsLayer {
                        alpha = sub.value * (1f - exit)
                        translationY = (1f - sub.value) * 10.dp.toPx()
                        scaleX = 0.9f + 0.1f * sub.value
                        scaleY = 0.9f + 0.1f * sub.value
                    }.clip(CircleShape).background(scheme.secondaryContainer).padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer)
                }
            }
            // Keeps the logo block near the middle of the screen
            Spacer(Modifier.height(48.dp))
        }
    }
}
