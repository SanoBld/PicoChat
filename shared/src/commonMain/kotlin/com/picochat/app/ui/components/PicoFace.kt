// Pico's smiley, drawn so it can move: it blinks, winks, looks around and reacts to what the AI is doing.
// Ported from Flutter: lib/widgets/pico_face.dart, widgets/pico_avatar.dart
package com.picochat.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.rememberHaptics
import com.picochat.app.ui.theme.LocalPageActive
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class PicoMood { Idle, Loading, Searching, Thinking, Writing, Happy, Excited, Sad, Surprised, Laugh, Sleepy, Curious }

/** The AI is working: the avatar changes shape. */
val PicoMood.busy: Boolean
    get() = this == PicoMood.Loading || this == PicoMood.Searching || this == PicoMood.Thinking || this == PicoMood.Writing

/** Last position of the mouse or finger, so an idle Pico can look at it. Fed by [trackPicoPointer] at the app root. */
object PicoPointer {
    internal var position: Offset? = null
    internal var moves = 0
}

/** Put it once on the root of the app: it only listens, every touch still reaches the app. */
fun Modifier.trackPicoPointer(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            e.changes.firstOrNull()?.let {
                PicoPointer.position = it.position
                PicoPointer.moves++
            }
        }
    }
}

/** [o] = how open the mouth is (0..1). */
private class Pose(
    var smile: Float,
    var mouthW: Float,
    var lookX: Float,
    var lookY: Float,
    var open: Float,
    var arch: Float,
    var tilt: Float,
    var o: Float = 0f,
) {
    fun glide(t: Pose, a: Float) {
        smile += (t.smile - smile) * a
        mouthW += (t.mouthW - mouthW) * a
        lookX += (t.lookX - lookX) * a
        lookY += (t.lookY - lookY) * a
        open += (t.open - open) * a
        arch += (t.arch - arch) * a
        tilt += (t.tilt - tilt) * a
        o += (t.o - o) * a
    }
}

private fun target(m: PicoMood, t: Float): Pose = when (m) {
    PicoMood.Idle -> Pose(0.9f, 1f, sin(t * 0.5f) * 0.2f, sin(t * 0.37f) * 0.05f, 1f, 0f, sin(t * 0.4f) * 0.02f)
    // Eyes circle slowly, small smile
    PicoMood.Loading -> Pose(0.35f, 0.85f, cos(t * 2.2f) * 0.7f, sin(t * 2.2f) * 0.5f - 0.1f, 0.8f, 0f, sin(t * 1.1f) * 0.05f)
    // Eyes dart left and right
    PicoMood.Searching -> {
        val s = sin(t * 3.4f)
        Pose(0.5f, 0.9f, sign(s) * sqrt(abs(s)) * 0.9f, -0.05f, 1.08f, 0f, 0f)
    }
    // Looks up and aside, head tilted
    PicoMood.Thinking -> Pose(0.15f, 0.7f, 0.55f + sin(t) * 0.1f, -0.7f, 0.95f, 0f, -0.06f + sin(t * 0.8f) * 0.015f)
    // Reads along, the mouth moves like talking
    PicoMood.Writing -> {
        val talk = ((sin(t * 10) + sin(t * 6.3f + 1)) / 4 + 0.5f).coerceIn(0f, 1f)
        Pose(0.5f + 0.5f * talk, 1 - 0.25f * talk, sin(t * 1.5f) * 0.55f, 0.3f, 0.9f, 0f, sin(t * 2) * 0.02f, talk * 0.6f)
    }
    PicoMood.Happy -> Pose(1.25f, 1.05f, 0f, 0f, 0.3f, 1f, 0f, 0.35f)
    PicoMood.Excited -> Pose(1.3f, 1.08f, 0f, 0f, 0.3f, 1f, sin(t * 10) * 0.08f, 0.6f)
    PicoMood.Sad -> Pose(-0.7f, 0.8f, 0f, 0.5f, 0.85f, 0f, 0.04f)
    // Tall eyes, small round mouth
    PicoMood.Surprised -> Pose(0.35f, 0.3f, 0f, -0.15f, 1.2f, 0f, 0f, 0.5f)
    // Eyes shut in arches, big open mouth, shaking
    PicoMood.Laugh -> Pose(1.3f, 1f, 0f, 0f, 0.3f, 1f, sin(t * 16) * 0.05f, 0.95f)
    // Half-closed eyes, slow sway
    PicoMood.Sleepy -> Pose(0.3f, 0.6f, 0f, 0.45f, 0.32f, 0f, sin(t * 0.8f) * 0.07f)
    // Head tilted, one look aside, wide eyes
    PicoMood.Curious -> Pose(0.55f, 0.8f, 0.6f, -0.2f, 1.1f, 0f, 0.1f)
}

/** Everything that changes from frame to frame. Only the drawing reads it, so a frame recomposes nothing. */
private class FaceState(mood: PicoMood) {
    val pose = target(mood, 0f)
    var blinkL = 1f
    var blinkR = 1f
    var bounce = 0f
    var bounds = Rect.Zero

    private var t = 0f
    private var nextBlink = 2.2f
    private var blinkP = -1f // -1 = not blinking, else 0..1
    private var winkSide = 0 // 0 = both eyes, 1 = left, 2 = right
    private var pokeAt = -10f
    private var flair: PicoMood? = null
    private var flairUntil = 0f
    private var nextFlair = 7f
    private var watchUntil = 0f
    private var nextWatch = 4f
    private var activity = 0f
    var asleep = false
        private set
    private var seenMoves = PicoPointer.moves

    fun still(mood: PicoMood) {
        pose.glide(target(mood, 0f), 1f)
        blinkL = 1f
        blinkR = 1f
        bounce = 0f
    }

    fun poke() {
        pokeAt = t
        activity = t
    }

    /** A change of mood starts with a blink: it links the two expressions. */
    fun blinkNow() {
        if (blinkP < 0) {
            blinkP = 0f
            winkSide = 0
        }
    }

    /** Nothing but slow movements for now. */
    var calm = false
        private set

    fun step(dt: Float, wanted: PicoMood) {
        t += dt
        if (PicoPointer.moves != seenMoves) {
            seenMoves = PicoPointer.moves
            activity = t
        }

        // A poke (or a finished answer) plays a short happy reaction.
        val since = t - pokeAt
        val reacting = since >= 0 && since < 1.1f
        val idle = wanted == PicoMood.Idle

        // Idle only: fall asleep after a long time without any activity and wake up surprised;
        // otherwise pull a small expression now and then.
        if (idle && !reacting) {
            if (!asleep && t - activity > 45) {
                asleep = true
            } else if (asleep && t - activity < 1) {
                asleep = false
                flair = PicoMood.Surprised
                flairUntil = t + 1.1f
            }
            if (!asleep && flair == null && t >= nextFlair) {
                val f = flairs[Random.nextInt(flairs.size)]
                flair = f
                flairUntil = t + if (f == PicoMood.Laugh) 1.6f else 1.3f
            }
            if (flair != null && t >= flairUntil) {
                flair = null
                nextFlair = t + 7 + Random.nextFloat() * 9
            }
        } else {
            if (!idle) asleep = false
            flair = null
        }

        val mood = when {
            reacting -> PicoMood.Excited
            idle && asleep -> PicoMood.Sleepy
            idle -> flair ?: wanted
            else -> wanted
        }
        val fast = reacting || mood == PicoMood.Writing || mood == PicoMood.Searching || mood == PicoMood.Laugh
        val goal = target(mood, t)

        // Idle: from time to time Pico looks at the mouse (if it moved lately).
        val pointer = PicoPointer.position
        if (mood == PicoMood.Idle && pointer != null && t - activity < 8) {
            if (t >= nextWatch && t >= watchUntil) {
                watchUntil = t + 2.5f + Random.nextFloat() * 3
                nextWatch = watchUntil + 3 + Random.nextFloat() * 6
            }
            if (t < watchUntil && bounds != Rect.Zero) {
                val d = pointer - bounds.center
                val len = d.getDistance()
                if (len > 1) {
                    val k = (len / 160).coerceIn(0f, 1f)
                    goal.lookX = d.x / len * k
                    goal.lookY = d.y / len * k * 0.9f
                    goal.tilt = goal.lookX * 0.05f
                }
            }
        }
        pose.glide(goal, 1 - exp(-dt * if (fast) 16f else 8f))

        // Squash and stretch after a poke.
        bounce = if (reacting) exp(-4 * since) * sin(15 * since) * 0.13f else 0f

        // Blink every few seconds; sometimes a wink when idle.
        if (blinkP < 0 && t >= nextBlink && !reacting && pose.arch < 0.5f) {
            blinkP = 0f
            winkSide = if (mood == PicoMood.Idle && Random.nextFloat() < 0.18f) 1 + Random.nextInt(2) else 0
        }
        var lid = 1f
        if (blinkP >= 0) {
            blinkP += dt / if (winkSide == 0) 0.18f else 0.3f
            if (blinkP >= 1) {
                blinkP = -1f
                nextBlink = t + 2 + Random.nextFloat() * 3
            } else {
                lid = 1 - sin(PI.toFloat() * blinkP)
            }
        }
        calm = idle && !reacting && flair == null && blinkP < 0 && t > flairUntil + 1 && (pointer == null || t - activity > 8)
        blinkL = if (winkSide == 2) 1f else lid
        blinkR = if (winkSide == 1) 1f else lid
    }

    private companion object {
        val flairs = listOf(PicoMood.Curious, PicoMood.Surprised, PicoMood.Happy, PicoMood.Laugh, PicoMood.Curious)
    }
}

/**
 * The smiley alone, in a [size] square.
 * [animated] false = still picture (side bar, about page). Change [poke] to make it jump for joy.
 */
@Composable
fun PicoFace(
    size: Dp,
    color: Color,
    modifier: Modifier = Modifier,
    mood: PicoMood = PicoMood.Idle,
    animated: Boolean = true,
    poke: Int = 0,
) {
    val face = remember { FaceState(mood) }
    val wanted by rememberUpdatedState(mood)
    var frame by remember { mutableLongStateOf(0L) }
    val visible by AppVisibility.visible.collectAsState()
    val run = animated && visible && LocalPageActive.current && !LocalReducedMotion.current

    LaunchedEffect(mood, run) {
        if (run) face.blinkNow() else {
            face.still(mood)
            frame++
        }
    }
    var firstPoke by remember { mutableStateOf(true) }
    LaunchedEffect(poke) { if (firstPoke) firstPoke = false else face.poke() }
    LaunchedEffect(run) {
        if (!run) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                face.step(((now - last) / 1e9f).coerceIn(0f, 0.12f), wanted)
                last = now
                frame = now
            }
            // Every frame of the face draws the window again: one that only breathes does not need the full speed of the screen.
            if (face.calm) delay(if (face.asleep) 80 else 40)
        }
    }
    Canvas(modifier.size(size).onGloballyPositioned { face.bounds = it.boundsInRoot() }) {
        frame // redraw at every step
        drawFace(face, color)
    }
}

private fun DrawScope.drawFace(m: FaceState, color: Color) {
    val p = m.pose
    // The glyph lives in a 1024 box; its visible centre is (512, 505).
    val k = size.width / 1024 * 1.5f
    withTransform({
        translate(size.width / 2, size.height / 2)
        rotate(p.tilt * 180 / PI.toFloat(), Offset.Zero)
        scale(k * (1 - m.bounce * 0.6f), k * (1 + m.bounce), Offset.Zero)
        translate(-512f, -505f)
    }) {
        // Eyes: pills that squash to a line when they blink, or arches when happy.
        for (i in 0..1) {
            val cx = (if (i == 0) 348f else 676f) + p.lookX * 34
            val cy = 357f + p.lookY * 44 + p.arch * 10
            val h = (250 * p.open * if (i == 0) m.blinkL else m.blinkR).coerceIn(18f, 300f)
            if (p.arch < 0.98f) {
                drawRoundRect(
                    color,
                    topLeft = Offset(cx - 48, cy - h / 2),
                    size = Size(96f, h),
                    cornerRadius = CornerRadius(min(48f, h / 2)),
                    alpha = (1 - p.arch).coerceIn(0f, 1f),
                )
            }
            if (p.arch > 0.02f) {
                val arch = Path().apply {
                    moveTo(cx - 62, cy + 30)
                    quadraticTo(cx, cy - 90, cx + 62, cy + 30)
                }
                drawPath(arch, color, alpha = p.arch.coerceIn(0f, 1f), style = Stroke(80f, cap = StrokeCap.Round))
            }
        }

        // Mouth: one curve; below the line = smile, above = frown.
        val halfW = 276 * p.mouthW
        val down = if (p.smile < 0) -p.smile * 90 else 0f
        val y0 = 600 + down
        val mouth = Path().apply {
            moveTo(512 - halfW, y0)
            quadraticTo(512f, 600 + 260 * p.smile + down, 512 + halfW, y0)
        }
        // Open mouth: the space between the lip line and the curve is filled.
        if (p.o > 0.02f && p.smile > 0) drawPath(mouth, color, alpha = p.o.coerceIn(0f, 1f))
        drawPath(mouth, color, style = Stroke(96f, cap = StrokeCap.Round))
    }
}

/**
 * The assistant's bubble: a cookie badge with the animated smiley. While the AI works the bubble keeps
 * changing shape and the face follows [mood]. Tap = it jumps for joy, press and hold = it spins.
 */
@Composable
fun PicoAvatar(modifier: Modifier = Modifier, size: Dp = 34.dp, mood: PicoMood = PicoMood.Idle) {
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptics()
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val spin = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }

    // Answer finished: a small happy jump.
    var wasBusy by remember { mutableStateOf(mood.busy) }
    LaunchedEffect(mood) {
        if (wasBusy && mood == PicoMood.Idle) poke++
        wasBusy = mood.busy
    }

    Box(
        modifier
            .size(size)
            .graphicsLayer { rotationZ = spin.value * 360 }
            .pointerInput(still) {
                var turning: Job? = null
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        // Let go: finish the current turn with a soft slow-down.
                        if (held) {
                            held = false
                            turning?.cancel()
                            scope.launch {
                                val left = 1 - spin.value
                                spin.animateTo(1f, tween(350 + (900 * left).toInt(), easing = M3Motion.EaseOutCubic))
                                spin.snapTo(0f)
                            }
                        }
                    },
                    onLongPress = {
                        if (!still) {
                            held = true
                            haptic(M3Haptic.Medium)
                            turning = scope.launch {
                                while (true) {
                                    spin.animateTo(1f, tween(650, easing = LinearEasing))
                                    spin.snapTo(0f)
                                }
                            }
                        }
                    },
                    onTap = {
                        haptic(M3Haptic.Light)
                        poke++
                    },
                )
            },
    ) {
        val shown = if (held) PicoMood.Excited else mood
        Crossfade(mood.busy, label = "picoBubble") { busy ->
            val face = @Composable { PicoFace(size * 0.54f, scheme.onPrimary, mood = shown, poke = poke) }
            if (busy) M3MorphBlob(scheme.primary, size = size, content = face)
            else M3CookieBadge(scheme.primary, size = size, content = face)
        }
    }
}
