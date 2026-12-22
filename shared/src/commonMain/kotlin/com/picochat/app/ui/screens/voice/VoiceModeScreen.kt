// Voice mode: talk with the AI like on the phone. It listens, the AI answers, each sentence is spoken as soon as it is
// written, then it listens again. A tap on the circle interrupts.
// Ported from Flutter: lib/screens/voice_mode_screen.dart
package com.picochat.app.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.VoiceInput
import com.picochat.app.domain.VoiceService
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.PicoFace
import com.picochat.app.ui.components.PicoMood
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.M3Switcher
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class VoiceState { Starting, Listening, Thinking, Speaking, Paused }

private val thinkBlock = Regex("""<think>[\s\S]*?</think>""")
private val hiddenTag = Regex("""\[\[[\s\S]*?]]""")

// A sentence is complete when something follows its end mark, so "3.5" is not cut.
private val sentence = Regex("""^[\s\S]*?[.!?…:\n](?=\s)""")

/** What can be said of an answer that is being written: no reasoning, no [[tags]], not even half-written ones. */
internal fun speakable(raw: String): String =
    raw.replace(thinkBlock, "").substringBefore("<think>").replace(hiddenTag, "").let { s ->
        val open = s.lastIndexOf("[[")
        if (open >= 0) s.substring(0, open) else s
    }

/** The next piece of [rest] to say, or null while the sentence is not finished. */
internal fun nextSentence(rest: String, finished: Boolean): String? =
    (sentence.find(rest)?.value ?: rest.takeIf { finished })?.takeIf { it.isNotBlank() }

/** One conversation out loud. It lives as long as the screen. */
private class VoiceCall(private val chatId: String, private val scope: CoroutineScope, private val onFail: () -> Unit) {
    var state by mutableStateOf(VoiceState.Starting)
        private set
    var heard by mutableStateOf("")
        private set
    var reply by mutableStateOf("")
        private set

    /** Outlives the screen: the microphone must close even when the page is already gone. */
    private val release = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var interrupted = false
    private var sendNow = false
    private var turn = 0

    fun start() {
        loop?.cancel()
        loop = scope.launch {
            while (true) {
                val text = listen() ?: return@launch
                if (text.isNotEmpty()) answer(text)
            }
        }
    }

    /** Waits for a sentence: the turn ends when the words stop changing for a moment. Null = no microphone. */
    private suspend fun listen(): String? {
        state = VoiceState.Listening
        sendNow = false
        if (!VoiceInput.start()) {
            M3Overlay.toast(tr("voice_unavailable"))
            onFail()
            return null
        }
        var last = ""
        var changed = nowMillis()
        while (true) {
            delay(200)
            val now = VoiceInput.transcript.value.trim()
            if (now != last) {
                last = now
                changed = nowMillis()
                heard = now
            }
            if (now.isNotEmpty() && (sendNow || nowMillis() - changed > 900)) break
        }
        state = VoiceState.Thinking
        VoiceInput.stop() // the last words arrive while it closes
        return VoiceInput.transcript.value.trim().ifEmpty { last }
    }

    private suspend fun answer(text: String) {
        interrupted = false
        heard = text
        reply = ""
        val before = ChatStore.get(chatId)?.messages?.size ?: 0
        ChatService.send(chatId, text)
        fun writing() = ChatService.generatingChatId.value == chatId
        fun answerText() = ChatStore.get(chatId)?.messages?.drop(before)?.lastOrNull { it.role == ChatRole.ASSISTANT }?.text
        if (!writing() && answerText() == null) {
            M3Overlay.toast(tr("no_model_title"))
            onFail()
            return
        }
        var said = 0
        while (!interrupted) {
            val finished = !writing() // read before the text: nothing can be added after it
            reply = speakable(answerText().orEmpty())
            said = minOf(said, reply.length)
            val rest = reply.substring(said)
            val next = nextSentence(rest, finished)
            when {
                next != null -> {
                    said += next.length
                    state = VoiceState.Speaking
                    VoiceService.speak("vm${turn++}", next)
                }
                finished -> break
                else -> delay(120)
            }
        }
        while (writing()) delay(50) // stopped: the engine must be free before the next question
    }

    /** Tap on the circle: interrupt the AI, or send now without waiting for the pause. */
    fun tap() {
        when (state) {
            VoiceState.Speaking, VoiceState.Thinking -> interrupt()
            VoiceState.Listening -> sendNow = true
            else -> Unit
        }
    }

    private fun interrupt() {
        interrupted = true
        ChatService.stop()
        VoiceService.stop()
    }

    fun togglePause() {
        if (state == VoiceState.Paused) return start()
        hangUp()
        state = VoiceState.Paused
    }

    fun hangUp() {
        loop?.cancel()
        if (state == VoiceState.Thinking || state == VoiceState.Speaking) interrupt()
        release.launch { VoiceInput.cancel() }
    }
}

/** [modelPicker] is the model menu of the chat, shown at the top right. */
@Composable
fun VoiceModeScreen(chatId: String, onClose: () -> Unit, modifier: Modifier = Modifier, modelPicker: @Composable () -> Unit = {}) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    val call = remember(chatId) { VoiceCall(chatId, scope, onClose) }
    DisposableEffect(call) {
        call.start()
        onDispose { call.hangUp() }
    }
    PlatformBackHandler(true, onClose)
    val label = tr(
        when (call.state) {
            VoiceState.Starting -> "vm_starting"
            VoiceState.Listening -> "vm_listening"
            VoiceState.Thinking -> "vm_thinking"
            VoiceState.Speaking -> "vm_speaking"
            VoiceState.Paused -> "vm_paused"
        },
    )

    Column(modifier.fillMaxSize().background(s.surface).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTooltip(tr("vm_end")) {
                Box(Modifier.size(48.dp).m3Clickable(onClick = onClose, shape = CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, tr("vm_end"))
                }
            }
            Text(tr("vm_title"), Modifier.weight(1f), style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
            modelPicker()
        }
        Spacer(Modifier.weight(1f))
        Orb(call.state, call::tap)
        M3Switcher(label, Modifier.padding(top = 28.dp, bottom = 14.dp)) {
            Text(it, style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
        }
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 28.dp).animateContentSize(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedVisibility(call.heard.isNotEmpty()) {
                Text(
                    "“${call.heard}”", maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = t.bodyLarge, fontStyle = FontStyle.Italic, color = s.onSurfaceVariant,
                )
            }
            if (call.reply.isNotEmpty()) {
                val scroll = rememberScrollState()
                var follow by remember { mutableStateOf(true) }
                // Follow the text, unless the person scrolled up to read.
                LaunchedEffect(scroll.isScrollInProgress) { if (!scroll.isScrollInProgress) follow = scroll.maxValue - scroll.value < 40 }
                LaunchedEffect(scroll.maxValue) { if (follow) scroll.scrollTo(scroll.maxValue) }
                Text(call.reply, Modifier.heightIn(max = 240.dp).verticalScroll(scroll), textAlign = TextAlign.Center, style = t.bodyLarge)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.padding(top = 8.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val paused = call.state == VoiceState.Paused
            CallButton(if (paused) Icons.Rounded.MicOff else Icons.Rounded.Mic, tr("vm_mic"), s.secondaryContainer, s.onSecondaryContainer, call::togglePause)
            CallButton(Icons.Rounded.CallEnd, tr("vm_end"), s.error, s.onError, onClose)
        }
    }
}

/** Round at rest, square while pressed, like every big button. */
@Composable
private fun CallButton(icon: ImageVector, label: String, color: Color, tint: Color, onClick: () -> Unit) {
    AppTooltip(label) {
        M3MorphSurface(
            rest = M3Corners.all(32.dp), pressed = M3Corners.all(18.dp), color = color,
            modifier = Modifier.size(64.dp), height = 64.dp, onClick = onClick,
        ) { Icon(icon, label, Modifier.size(30.dp), tint = tint) }
    }
}

/** Pico in a circle that grows with the voice and breathes while the AI works. */
@Composable
private fun Orb(state: VoiceState, onTap: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val levels by VoiceInput.levels.collectAsState()
    val target = if (state == VoiceState.Listening && levels.isNotEmpty()) levels.takeLast(6).average().toFloat() else 0f
    val level by animateFloatAsState(target.coerceIn(0f, 1f), M3Motion.spatialFast(), label = "voice")
    val loop = rememberLoop(2800, state == VoiceState.Thinking || state == VoiceState.Speaking)
    val color by animateColorAsState(if (state == VoiceState.Paused) s.surfaceContainerHighest else s.primaryContainer, M3Motion.effectsSlow(), label = "orb")
    val halo = if (state == VoiceState.Paused) 0f else 1f
    val mood = when (state) {
        VoiceState.Listening -> PicoMood.Curious
        VoiceState.Thinking -> PicoMood.Thinking
        VoiceState.Speaking -> PicoMood.Writing
        VoiceState.Paused -> PicoMood.Sleepy
        VoiceState.Starting -> PicoMood.Loading
    }
    Box(
        Modifier
            .size(200.dp)
            .graphicsLayer {
                val breathe = 0.08f * (1 - abs(2 * loop.value - 1))
                scaleX = 1 + level * 0.3f + breathe
                scaleY = scaleX
            }
            .drawBehind {
                val r = size.minDimension / 2 + (26 + level * 56).dp.toPx()
                val edge = size.minDimension / 2 / r
                drawCircle(
                    Brush.radialGradient(
                        0f to s.primary.copy(alpha = (0.28f + level * 0.3f) * halo),
                        edge to s.primary.copy(alpha = (0.28f + level * 0.3f) * halo),
                        1f to Color.Transparent,
                        radius = r,
                    ),
                    radius = r,
                )
            }
            .background(color, CircleShape)
            .m3Clickable(onClick = onTap, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) { PicoFace(110.dp, s.onPrimaryContainer, mood = mood) }
}
