package com.picochat.app.ui.screens.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.picochat.app.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** What to show of an answer: its [text] so far, and how much its end is faded. */
internal class LiveText(val text: String, val fade: Float)

/**
 * The pieces of an answer arrive in bursts: they are shown at an even pace, the newest characters faded in. Once the
 * answer is written, what is left runs out and the end comes to full colour. An old answer is shown as it is.
 */
@Composable
internal fun rememberLiveText(text: String, generating: Boolean): LiveText {
    val still = LocalReducedMotion.current
    val target by rememberUpdatedState(text)
    val writing by rememberUpdatedState(generating)
    var shown by remember { mutableIntStateOf(text.length) }
    var live by remember { mutableStateOf(generating) }
    if (generating && !live) live = true

    LaunchedEffect(Unit) {
        while (true) {
            snapshotFlow { live && (shown != target.length || !writing) }.first { it }
            while (shown < target.length) {
                shown = nextLength(target, shown)
                delay(FRAME_MS)
            }
            shown = target.length
            if (!writing) live = false
        }
    }
    val running = generating || (live && shown < text.length)
    val fade by animateFloatAsState(if (running && !still) 1f else 0f, tween(500), label = "liveText")
    if (still || !live) return LiveText(text, fade)
    val part = text.take(shown)
    return LiveText(if (running) closeMarks(part) else part, fade)
}

private const val FRAME_MS = 33L

/** A sixth of what waits, so that it never falls far behind. A pair of characters that make one is never cut. */
internal fun nextLength(text: String, shown: Int): Int {
    val next = (shown + maxOf(2, (text.length - shown) / 6)).coerceAtMost(text.length)
    return if (next < text.length && text[next - 1].isHighSurrogate()) next + 1 else next
}

/** Bold and code still open at the end of a text being written: closed, so that their signs never show. */
internal fun closeMarks(text: String): String {
    val line = text.substringAfterLast('\n')
    // Inside a block of code, the signs are part of the code
    if (text.lineSequence().count { it.trimStart().startsWith("```") } % 2 == 1 || line.trimStart().startsWith("```")) return text
    var out = text
    if (line.windowed(1).count { it == "`" } % 2 == 1) out = if (out.endsWith('`')) out.dropLast(1) else "$out`"
    if (line.split("**").size % 2 == 0) {
        out = when {
            out.endsWith("**") -> out.dropLast(2)
            out.endsWith("*") -> "$out*"
            else -> "$out**"
        }
    }
    return out
}
