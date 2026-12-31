// Voice mode: talk with the AI like on the phone. It listens, the AI answers, each sentence is spoken as soon as it is
// written, then it listens again. A tap on the circle interrupts. The conversation itself is in domain/VoiceTalk.kt.
// Ported from Flutter: lib/screens/voice_mode_screen.dart
package com.picochat.app.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.VoiceDownloads
import com.picochat.app.domain.VoiceProblem
import com.picochat.app.domain.VoiceCommands
import com.picochat.app.domain.VoiceInput
import com.picochat.app.domain.VoiceService
import com.picochat.app.domain.VoiceTalk
import com.picochat.app.l10n.tr
import com.picochat.app.platform.MicAccess
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.PicoFace
import com.picochat.app.ui.components.PicoMood
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.M3Switcher
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.theme.rememberLoop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class VoiceState { Starting, Listening, Thinking, Speaking, Paused, Problem }

/** The microphone closes by itself when nobody has spoken for this long. */
private const val PATIENCE_MS = 45_000L

/** The page slides in first: loading the models takes every core of the phone. */
private const val ENTRANCE_MS = 400L

/** One conversation out loud. It lives as long as the screen. */
private class VoiceCall(chatId: String, private val scope: CoroutineScope, private val onEnd: () -> Unit) {
    val talk = VoiceTalk(chatId)
    var paused by mutableStateOf(false)
        private set
    var problem by mutableStateOf<VoiceProblem?>(null)
        private set

    /** Outlives the screen: the microphone must close even when the page is already gone. */
    private val release = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    fun start() {
        paused = false
        problem = null
        loop?.cancel()
        loop = scope.launch {
            launch {
                delay(ENTRANCE_MS)
                talk.prepare()
            }
            while (true) {
                when (val said = talk.listen(PATIENCE_MS)) {
                    VoiceTalk.Heard.Unavailable -> {
                        problem = VoiceProblem.ofFailure()
                        return@launch
                    }
                    VoiceTalk.Heard.Silence -> {
                        paused = true
                        return@launch
                    }
                    is VoiceTalk.Heard.Words -> when {
                        said.text.isEmpty() -> Unit
                        VoiceCommands.isGoodbye(said.text) -> return@launch onEnd()
                        !talk.answer(said.text) -> {
                            problem = VoiceProblem.Model
                            return@launch
                        }
                    }
                }
            }
        }
    }

    /** Tap on the circle: interrupt the AI, send now without waiting for the pause, or start again. */
    fun tap() {
        when {
            paused || problem != null -> start()
            talk.phase.value == VoiceTalk.Phase.Listening -> talk.finishTurn()
            talk.phase.value != VoiceTalk.Phase.Idle -> talk.interrupt()
        }
    }

    fun togglePause() {
        if (paused || problem != null) return start()
        stop()
        paused = true
        release.launch { talk.close() }
    }

    private fun stop() {
        loop?.cancel()
        if (talk.phase.value == VoiceTalk.Phase.Thinking || talk.phase.value == VoiceTalk.Phase.Speaking) talk.interrupt()
    }

    /** End of the conversation: the voice models leave the memory. */
    fun hangUp() {
        stop()
        release.launch {
            talk.close()
            VoiceInput.release()
            VoiceService.release()
        }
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
    val phase by call.talk.phase.collectAsState()
    val heard by call.talk.heard.collectAsState()
    val lines by call.talk.lines.collectAsState()
    val line by call.talk.line.collectAsState()
    val hasVoice by call.talk.hasVoice.collectAsState()
    val micOn by VoiceInput.listening.collectAsState()
    val modelLoading by ChatService.loadingModel.collectAsState()
    val searching by ChatService.searching.collectAsState()
    val problem = call.problem
    val downloads by VoiceDownloads.tasks.collectAsState()
    val download = downloads[VoiceDownloads.ASR]
    val progress by SherpaModels.progress.collectAsState()
    // The recognition the person just asked for is there: the conversation starts by itself.
    LaunchedEffect(problem, download) {
        if (problem == VoiceProblem.Recognition && download == null && SherpaModels.hasAsr()) call.start()
    }
    val downloading = problem == VoiceProblem.Recognition && download != null && download.state != VoiceDownloads.State.FAILED
    // Back from the system page where the microphone was allowed.
    val visible by AppVisibility.visible.collectAsState()
    LaunchedEffect(visible) { if (visible && call.problem == VoiceProblem.Microphone && !MicAccess.denied()) call.start() }
    val state = when {
        downloading -> VoiceState.Starting
        problem != null -> VoiceState.Problem
        call.paused -> VoiceState.Paused
        phase == VoiceTalk.Phase.Idle || (phase == VoiceTalk.Phase.Listening && !micOn) -> VoiceState.Starting
        phase == VoiceTalk.Phase.Listening -> VoiceState.Listening
        phase == VoiceTalk.Phase.Thinking -> VoiceState.Thinking
        else -> VoiceState.Speaking
    }
    val label = when (state) {
        VoiceState.Starting -> tr(if (downloading) "upd_loading" else "vm_starting")
        VoiceState.Listening -> tr("vm_listening")
        VoiceState.Thinking -> if (searching) tr("searching_web") else if (modelLoading) tr("step_load") else tr("vm_thinking")
        VoiceState.Speaking -> tr("vm_speaking")
        VoiceState.Paused -> tr("vm_paused")
        VoiceState.Problem -> tr("vm_err_title")
    }
    // What a tap on the circle does right now
    val help = when (state) {
        VoiceState.Starting, VoiceState.Thinking -> ""
        VoiceState.Listening -> if (heard.isEmpty()) tr("vm_hint") else ""
        VoiceState.Speaking -> if (Prefs.voiceBargeIn.value) tr("vm_help_barge") else tr("vm_help_stop")
        VoiceState.Paused -> tr("vm_help_resume")
        VoiceState.Problem -> ""
    }

    Column(modifier.fillMaxSize().keepScreenOn().background(s.surface).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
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
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Orb(state, call::tap) }
        M3Switcher(label, Modifier.padding(bottom = 12.dp)) {
            Text(it, style = t.titleLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        }
        Column(
            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 28.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) {
                if (!downloading) Text(problem.message, textAlign = TextAlign.Center, style = t.bodyLarge, color = s.onSurfaceVariant)
                when {
                    problem == VoiceProblem.Recognition && download?.state == VoiceDownloads.State.FAILED ->
                        Button({ VoiceDownloads.start(VoiceDownloads.ASR) }) { Text(tr("vm_dl_fail") + " · " + tr("vm_err_retry")) }
                    downloading -> {
                        LinearProgressIndicator({ progress ?: 0f }, Modifier.fillMaxWidth())
                        Text("${((progress ?: 0f) * 100).toInt()} %", style = t.labelLarge)
                    }
                    problem == VoiceProblem.Recognition -> Button({ VoiceDownloads.start(VoiceDownloads.ASR) }) { Text(tr("vm_dl_btn")) }
                    problem == VoiceProblem.Microphone -> Button(MicAccess::openSettings) { Text(tr("vm_err_mic_btn")) }
                    problem == VoiceProblem.Listening -> Button(call::start) { Text(tr("vm_err_retry")) }
                }
            } else {
                AnimatedVisibility(heard.isNotEmpty()) {
                    Text(
                        "“$heard”", maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        style = t.bodyLarge, fontStyle = FontStyle.Italic, color = s.onSurfaceVariant,
                    )
                }
                if (lines.isNotEmpty()) Captions(lines, line)
                AnimatedVisibility(help.isNotEmpty()) {
                    Text(help, textAlign = TextAlign.Center, style = t.bodyMedium, color = s.onSurfaceVariant)
                }
                if (!hasVoice) Text(tr("vm_no_voice"), textAlign = TextAlign.Center, style = t.bodyMedium, color = s.error)
            }
        }
        Row(Modifier.padding(top = 8.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val paused = call.paused
            CallButton(
                if (paused) Icons.Rounded.MicOff else Icons.Rounded.Mic, tr("vm_mic"), tr(if (paused) "vm_mic_off" else "vm_mic_on"),
                s.secondaryContainer, s.onSecondaryContainer, call::togglePause,
            )
            // Back to the chat, where the conversation goes on in writing.
            CallButton(Icons.Rounded.Keyboard, tr("vm_write"), tr("vm_write"), s.secondaryContainer, s.onSecondaryContainer, onClose)
            CallButton(Icons.Rounded.CallEnd, tr("vm_end"), tr("vm_end"), s.error, s.onError, onClose)
        }
    }
}

/** The answer as it is read: the sentence being said stands out, and stays on screen. */
@Composable
private fun Captions(lines: List<String>, current: Int) {
    val s = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val start = lines.take(current.coerceAtLeast(0)).sumOf { it.length + 1 }
    val text = buildAnnotatedString {
        lines.forEachIndexed { i, sentence ->
            if (i > 0) append(' ')
            // After the reading the whole answer is as clear as the rest of the page.
            withStyle(SpanStyle(color = if (current < 0 || i == current) s.onSurface else s.onSurfaceVariant.copy(alpha = 0.6f))) { append(sentence) }
        }
    }
    LaunchedEffect(current, layout) {
        val at = layout?.takeIf { current >= 0 && start < it.layoutInput.text.length } ?: return@LaunchedEffect
        scroll.animateScrollTo(at.getLineTop(at.getLineForOffset(start)).toInt())
    }
    Text(
        text, Modifier.heightIn(max = 240.dp).verticalScroll(scroll), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.titleMedium, onTextLayout = { layout = it },
    )
}

/** Round at rest, square while pressed, like every big button. */
@Composable
private fun CallButton(icon: ImageVector, label: String, caption: String, color: Color, tint: Color, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppTooltip(label) {
            M3MorphSurface(
                rest = M3Corners.all(32.dp), pressed = M3Corners.all(18.dp), color = color,
                modifier = Modifier.size(64.dp), height = 64.dp, onClick = onClick,
            ) { Icon(icon, label, Modifier.size(30.dp), tint = tint) }
        }
        Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pico in a circle that grows with the voice and breathes while the AI works. */
@Composable
private fun Orb(state: VoiceState, onTap: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val levels by VoiceInput.levels.collectAsState()
    val target = if (state == VoiceState.Listening && levels.isNotEmpty()) levels.takeLast(6).average().toFloat() else 0f
    val level by animateFloatAsState(target.coerceIn(0f, 1f), M3Motion.spatialFast(), label = "voice")
    val loop = rememberLoop(2800, state != VoiceState.Paused && state != VoiceState.Problem)
    val color by animateColorAsState(
        when (state) {
            VoiceState.Paused -> s.surfaceContainerHighest
            VoiceState.Problem -> s.errorContainer
            else -> s.primaryContainer
        },
        M3Motion.effectsSlow(), label = "orb",
    )
    val calm = state == VoiceState.Paused || state == VoiceState.Problem
    val halo by animateFloatAsState(if (calm) 0f else 1f, M3Motion.effectsSlow(), label = "halo")
    val mood = when (state) {
        VoiceState.Listening -> PicoMood.Curious
        VoiceState.Thinking -> PicoMood.Thinking
        VoiceState.Speaking -> PicoMood.Writing
        VoiceState.Paused, VoiceState.Problem -> PicoMood.Sleepy
        VoiceState.Starting -> PicoMood.Loading
    }
    Box(
        Modifier
            .size(168.dp)
            .drawBehind {
                // Read while drawing: the voice moves the rings without rebuilding the page.
                val breathe = 1 - abs(2 * loop.value - 1)
                for (ring in 3 downTo 1) {
                    val grow = (ring * 14 + level * ring * 22 + breathe * ring * 4).dp.toPx()
                    drawCircle(s.primary.copy(alpha = halo * (0.2f - ring * 0.045f)), size.minDimension / 2 + grow)
                }
            }
            .graphicsLayer {
                scaleX = 1 + level * 0.12f + 0.03f * (1 - abs(2 * loop.value - 1))
                scaleY = scaleX
            }
            .background(color, CircleShape)
            .m3Clickable(onClick = onTap, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) { PicoFace(100.dp, if (state == VoiceState.Problem) s.onErrorContainer else s.onPrimaryContainer, mood = mood) }
}
