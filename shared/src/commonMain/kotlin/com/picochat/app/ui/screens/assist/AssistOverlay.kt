// Small assistant card that opens over any app: it starts the microphone right away or lets the person write, shows
// which AI answers (tap to change), and lets them circle something on the screen to ask about it.
// Ported from Flutter: lib/screens/assist_overlay.dart
package com.picochat.app.ui.screens.assist

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.picochat.app.AppBootstrap
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.rememberHaptics
import com.picochat.app.data.cloud.CLOUD_PREFIX
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.AppServices
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.DeviceData
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.VoiceCommands
import com.picochat.app.domain.VoiceDownloads
import com.picochat.app.domain.VoiceInput
import com.picochat.app.domain.VoiceService
import com.picochat.app.domain.VoiceTalk
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AssistHost
import com.picochat.app.ui.components.AssistGlow
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.ErrorCard
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.LensSelect
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.PicoImage
import com.picochat.app.ui.components.ThinkingDots
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.settings.logo
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.PicoChatTheme
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.util.Disk
import com.picochat.app.util.encodePng
import com.picochat.app.util.nowMillis
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.decodeToImageBitmap

private enum class AssistPhase { Listening, Thinking, Answered }

/** Text key of the notice that offers the download of the speech recognition. */
private const val NO_RECOGNITION = "assist_no_stt"

/** Longest side of the circled picture sent to the AI. */
private const val MAX_CROP = 1280

/** Time to start speaking: when the card opens, then after each answer. */
private const val FIRST_PATIENCE_MS = 15_000L
private const val NEXT_PATIENCE_MS = 8_000L

/** Cuts [area] (fractions of the picture, 0 to 1) out of the screenshot, at most [MAX_CROP] px on its long side. */
private fun crop(shot: ImageBitmap, area: Rect): ImageBitmap {
    val x = (area.left * shot.width).roundToInt().coerceIn(0, shot.width - 1)
    val y = (area.top * shot.height).roundToInt().coerceIn(0, shot.height - 1)
    val w = (area.width * shot.width).roundToInt().coerceIn(1, shot.width - x)
    val h = (area.height * shot.height).roundToInt().coerceIn(1, shot.height - y)
    val k = minOf(1f, MAX_CROP.toFloat() / max(w, h))
    val out = ImageBitmap(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
    Canvas(out).drawImageRect(
        shot, IntOffset(x, y), IntSize(w, h), IntOffset.Zero, IntSize(out.width, out.height),
        Paint().apply { filterQuality = FilterQuality.High },
    )
    return out
}

/** The question being asked, by voice or by text, and what was circled on the screen. */
private class AssistState(private val scope: CoroutineScope, private val onGoodbye: () -> Unit) {
    val chatId = ChatStore.create().id
    var phase by mutableStateOf(AssistPhase.Listening)
        private set
    var typing by mutableStateOf(false) // the person writes: no automatic send
        private set
    var micFailed by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null) // why the microphone closed, as a text key
        private set
    var field by mutableStateOf("")
    var question by mutableStateOf("") // what was asked: shown in the card, never left in the field
        private set
    var model by mutableStateOf(startModel())
        private set
    var shot by mutableStateOf<ImageBitmap?>(null)
        private set
    var selecting by mutableStateOf(false)
        private set
    var cropPath by mutableStateOf<String?>(null)
        private set
    var closing = false
    private var cropSent = false

    private var voice: Job? = null
    private val talk = VoiceTalk(chatId) { model }
    val voicePhase = talk.phase

    val micOn get() = phase == AssistPhase.Listening && !typing && !micFailed

    /** The model of the setting if it still exists, else the one of the app. */
    private fun startModel(): String {
        val saved = Prefs.assistModel.value
        val usable = if (saved.startsWith(CLOUD_PREFIX)) Prefs.cloudEnabled.value && CloudStore.byId(saved) != null
        else ModelManager.installed.value.any { it.id == saved }
        return if (usable) saved else CloudStore.active()?.id ?: ModelManager.activeModel()?.id ?: ""
    }

    fun choose(id: String) {
        model = id
        Prefs.assistModel.set(id)
    }

    /** Opens the microphone. With the "conversation" setting, answers are read out loud and it listens again after each one. */
    fun listen() {
        voice?.cancel()
        voice = scope.launch {
            launch { if (Prefs.assistTalk.value) talk.prepare() else ChatService.prepare(model) }
            converse()
        }
    }

    private suspend fun converse() {
        while (true) {
            field = ""
            phase = AssistPhase.Listening
            typing = false
            micFailed = false
            notice = null
            when (val said = talk.listen(if (question.isEmpty()) FIRST_PATIENCE_MS else NEXT_PATIENCE_MS)) {
                VoiceTalk.Heard.Unavailable -> {
                    micFailed = true
                    notice = if (SherpaModels.supported && !SherpaModels.hasAsr()) NO_RECOGNITION else "voice_unavailable"
                }
                // Nobody goes on: the last answer stays on screen, the microphone button starts again.
                VoiceTalk.Heard.Silence -> if (question.isEmpty()) {
                    micFailed = true
                    notice = "assist_nothing"
                } else phase = AssistPhase.Answered
                is VoiceTalk.Heard.Words -> {
                    if (VoiceCommands.isGoodbye(said.text)) return onGoodbye()
                    if (said.text.isEmpty() && cropPath.takeUnless { cropSent } == null) continue
                    phase = AssistPhase.Thinking
                    val aloud = Prefs.assistTalk.value
                    if (ask(said.text, aloud) && aloud) continue
                }
            }
            return
        }
    }

    /** Stops listening without closing the card. The microphone button opens it again. */
    fun mute() {
        voice?.cancel()
        micFailed = true
        notice = null
        phase = if (question.isEmpty()) AssistPhase.Listening else AssistPhase.Answered
        scope.launch { talk.close() }
    }

    /** The person taps the field: stop the microphone, keep what was already heard. */
    fun startTyping() {
        if (typing || phase == AssistPhase.Thinking) return
        voice?.cancel()
        field = if (phase == AssistPhase.Answered) "" else field.ifBlank { VoiceInput.transcript.value }
        notice = null
        typing = true
        phase = AssistPhase.Listening
        scope.launch { talk.close() }
    }

    fun send() {
        if (phase == AssistPhase.Thinking) return
        if (micOn) return talk.finishTurn()
        phase = AssistPhase.Thinking
        scope.launch { ask(field, aloud = false) }
    }

    /** Stops the answer being read, then listens again. */
    fun interrupt() = talk.interrupt()

    /** Asks and waits for the answer. False when nothing was sent. */
    private suspend fun ask(words: String, aloud: Boolean): Boolean {
        val picture = cropPath.takeUnless { cropSent }
        val text = words.trim().ifEmpty { if (picture != null) tr("assist_lens_q") else "" }
        if (text.isEmpty()) {
            phase = AssistPhase.Listening
            return false
        }
        if (picture != null && !ensureVision()) {
            M3Overlay.toast(tr("assist_need_vision"))
            backToField(text)
            return false
        }
        val files = listOfNotNull(picture?.let { Attachment("screen.png", "", imagePath = it) })
        val before = question
        question = text
        field = ""
        if (picture != null) cropSent = true
        val sent = if (aloud) {
            talk.answer(text, files)
        } else {
            val count = ChatStore.get(chatId)?.messages?.size ?: 0
            ChatService.send(chatId, text, files, model)
            (ChatStore.get(chatId)?.messages?.size ?: 0) > count
        }
        // No model ready, or the AI is busy with another chat.
        if (!sent) {
            question = before
            if (picture != null) cropSent = false
            backToField(text)
            return false
        }
        typing = false
        awaitAnswer()
        return true
    }

    private fun backToField(text: String) {
        field = text
        typing = true
        phase = AssistPhase.Listening
    }

    private suspend fun awaitAnswer() {
        ChatService.generatingChatId.first { it != chatId }
        ChatStore.flush() // kept in the history of the app
        phase = AssistPhase.Answered
    }

    /** The card closes: nothing may go on listening or speaking. */
    suspend fun stop() {
        voice?.cancel()
        talk.interrupt()
        talk.close()
        VoiceInput.release()
        VoiceService.release()
    }

    fun retry() {
        val chat = ChatStore.get(chatId) ?: return
        if (phase == AssistPhase.Thinking) return
        phase = AssistPhase.Thinking
        scope.launch {
            ChatService.regenerate(chat, model)
            awaitAnswer()
        }
    }

    /** A picture needs an AI that sees: switch to an external one if this one cannot. */
    private fun ensureVision(): Boolean {
        if (ChatService.canSee(model)) return true
        if (!Prefs.cloudEnabled.value) return false
        model = CloudStore.chatModels().firstOrNull { it.info.vision }?.id ?: return false
        return true
    }

    // ── Circle to search ──

    suspend fun gotShot(path: String) {
        if (shot != null || phase != AssistPhase.Listening) return
        shot = withContext(Dispatchers.IO) {
            runCatching { Disk.fs.read(path.toPath()) { readByteArray() }.decodeToImageBitmap() }.getOrNull()
        } ?: return
        selecting = true
    }

    fun forgetShot() {
        shot = null
        selecting = false
    }

    fun retake() {
        selecting = true
        cropPath = null
        cropSent = false
    }

    fun cancelCircle() {
        selecting = false
    }

    fun circled(area: Rect) {
        val from = shot ?: return
        selecting = false
        scope.launch {
            cropPath = withContext(Dispatchers.IO) {
                runCatching {
                    val png = encodePng(crop(from, area)) ?: return@runCatching null
                    val path = Disk.dir("files") + "/lens_${nowMillis()}.png"
                    Disk.fs.write(path.toPath()) { write(png) }
                    path
                }.getOrNull()
            }
            cropSent = false
        }
    }
}

/** Root of the assistant window: loads the app data, then shows the card over the current app. */
@Composable
fun AssistApp(host: AssistHost) {
    remember { AppBootstrap.start() } // the theme reads the settings
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        AppServices.load()
        ready = true
    }
    if (ready) PicoChatTheme { AssistOverlay(host) }
}

@Composable
fun AssistOverlay(host: AssistHost) {
    val s = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val leave = remember { mutableStateOf({}) }
    val state = remember { AssistState(scope) { leave.value() } }
    val eco = Prefs.ecoMode.value
    val enter = remember { Animatable(if (eco) 1f else 0f) }
    val glow = remember { Animatable(0f) }
    val locked by host.locked.collectAsState()
    val shotPath by host.screenshot.collectAsState()

    LaunchedEffect(locked) {
        DeviceData.locked = locked // on the lock screen the phone data stays private
        if (locked) state.forgetShot()
    }
    LaunchedEffect(shotPath, locked) { shotPath?.takeUnless { locked }?.let { state.gotShot(it) } }
    LaunchedEffect(Unit) {
        // The edge glow shows when the card opens and closes, it never stays.
        if (!eco) {
            launch { glow.animateTo(1f, tween(1700, easing = LinearEasing)) }
            enter.animateTo(1f, tween(480, easing = M3Motion.EmphasizedDecelerate))
        }
        // The microphone starts after the card, so the animation stays smooth.
        if (!state.typing && !state.closing) state.listen()
    }

    // The window can also be closed by Android, without the closing animation.
    DisposableEffect(state) {
        onDispose { CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { state.stop() } }
    }

    suspend fun freeMemory() {
        state.stop()
        ChatService.release()
        ChatStore.flush()
    }

    fun close() {
        if (state.closing) return
        state.closing = true
        focus.clearFocus()
        scope.launch {
            coroutineScope {
                launch { runCatching { freeMemory() } }
                if (!eco) {
                    launch {
                        glow.snapTo(0f)
                        glow.animateTo(1f, tween(520, easing = LinearEasing))
                    }
                    launch { enter.animateTo(0f, tween(300, easing = M3Motion.EmphasizedAccelerate)) }
                }
            }
            host.close()
        }
    }
    leave.value = ::close

    fun openApp() {
        if (state.closing) return
        state.closing = true
        scope.launch {
            runCatching { freeMemory() }
            host.openApp(state.chatId.takeIf { !ChatStore.get(it)?.messages.isNullOrEmpty() })
        }
    }

    PlatformBackHandler(true) { close() }

    Box(Modifier.fillMaxSize().keepScreenOn()) {
        Crossfade(state.shot.takeIf { state.selecting }, animationSpec = tween(if (eco) 0 else 320), label = "lens") { shot ->
            if (shot != null) LensSelect(shot, tr("assist_lens_hint"), onDone = state::circled, onCancel = state::cancelCircle)
        }
        AssistGlow(
            intensity = { if (eco) 0f else sin(PI.toFloat() * glow.value) },
            turn = { glow.value * 1.5f },
            scrim = { if (state.selecting) 0f else enter.value },
            colors = listOf(s.primary, s.tertiary, s.secondary),
        )
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            // A tap outside the card closes it, except while circling.
            Box(Modifier.weight(1f).fillMaxWidth().then(if (state.selecting) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { close() } }))
            Surface(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = enter.value
                        alpha = p
                        translationY = (1 - p) * 0.22f * size.height
                        scaleX = 0.96f + 0.04f * p
                        scaleY = scaleX
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    },
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = s.surfaceContainerHigh,
            ) { AssistCard(state, onOpen = ::openApp, onClose = ::close) }
        }
    }
}

@Composable
private fun AssistCard(state: AssistState, onOpen: () -> Unit, onClose: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Column(
        Modifier.navigationBarsPadding().imePadding().padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 16.dp)
            .animateContentSize(M3Motion.spatialDefault()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.model.isNotEmpty()) ModelChip(state.model, enabled = state.phase != AssistPhase.Thinking) { picking = true }
            Spacer(Modifier.weight(1f))
            if (state.shot != null && !state.selecting && state.cropPath == null) {
                SmallButton(Icons.Rounded.Gesture, tr("assist_retake"), state::retake)
            }
            SmallButton(Icons.AutoMirrored.Rounded.OpenInNew, tr("assist_open"), onOpen)
            SmallButton(Icons.Rounded.Close, tr("close"), onClose)
        }
        state.cropPath?.let { path ->
            FadeSlideIn {
                val shape = RoundedCornerShape(18.dp)
                PicoImage(
                    path, tr("assist_retake"),
                    Modifier.size(170.dp, 96.dp).clip(shape).m3Clickable(onClick = state::retake, shape = shape),
                    ContentScale.Crop,
                )
            }
        }
        if (state.model.isEmpty()) {
            Text(tr("assist_no_model"), style = MaterialTheme.typography.bodyLarge)
            M3LabelButton(tr("assist_open"), onOpen, Modifier.fillMaxWidth(), kind = M3ButtonKind.Filled)
        } else {
            val haptics = rememberHaptics()
            LaunchedEffect(state.micOn) { if (state.micOn) haptics(M3Haptic.Light) } // "speak now", without looking
            Body(state)
            state.notice?.let { Notice(it, onReady = state::listen) }
            InputRow(state)
        }
    }
    if (picking) ModelSheet(state.model, onDismiss = { picking = false }) {
        picking = false
        state.choose(it)
    }
}

@Composable
private fun ModelChip(model: String, enabled: Boolean, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val cloud = CloudStore.byId(model)
    val name = cloud?.displayName ?: ModelManager.installed.collectAsState().value.firstOrNull { it.id == model }?.displayName
    M3MorphSurface(
        rest = M3Corners.all(18.dp), pressed = M3Corners.all(10.dp), color = s.secondaryContainer,
        height = 36.dp, enabled = enabled, onClick = onClick,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).widthIn(max = 200.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cloud != null) CloudProviderLogo(cloud.provider, size = 18.dp, color = s.onSecondaryContainer)
            else BrandIcon(name?.let(::makerLogo), Icons.Rounded.Memory, size = 18.dp, color = s.onSecondaryContainer)
            Text(
                name ?: tr("no_installed"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, color = s.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    AppTooltip(label) {
        Box(Modifier.size(44.dp).m3Clickable(onClick = onClick, shape = CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Why nothing is heard, with the way to fix it when there is one. */
@Composable
private fun Notice(key: String, onReady: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val tasks by VoiceDownloads.tasks.collectAsState()
    val progress by SherpaModels.progress.collectAsState()
    val task = tasks[VoiceDownloads.ASR].takeIf { key == NO_RECOGNITION }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(tasks) { if (asked && SherpaModels.hasAsr()) onReady() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(key), style = t.bodyLarge, color = s.onSurfaceVariant)
        if (key != NO_RECOGNITION) return@Column
        if (task == null || task.state == VoiceDownloads.State.FAILED) {
            if (task != null) Text(tr("vm_dl_fail"), style = t.bodyMedium, color = s.error)
            M3LabelButton(tr("assist_get_stt"), {
                asked = true
                VoiceDownloads.start(VoiceDownloads.ASR)
            }, Modifier.fillMaxWidth(), kind = M3ButtonKind.Filled)
        } else {
            LinearProgressIndicator({ progress ?: 0f }, Modifier.fillMaxWidth())
        }
    }
}

/** Voice waves while listening, then the question with its answer. */
@Composable
private fun Body(state: AssistState) {
    // In a conversation the last answer stays above the waves.
    if (state.micOn && state.question.isEmpty()) return ListeningView()
    if (state.question.isEmpty() || (state.phase == AssistPhase.Listening && !state.micOn)) return
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val chats by ChatStore.chats.collectAsState()
    val writing by ChatService.generatingChatId.collectAsState()
    // Only the answer to the last question: an older one must not show while a new one is written.
    val reply: ChatMessage? = chats.firstOrNull { it.id == state.chatId }?.messages?.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(state.question, style = t.bodyMedium, color = s.onSurfaceVariant)
        when {
            reply != null && reply.failed && reply.text.isEmpty() -> ErrorCard(reply.errorKind, reply.error, onRetry = state::retry)
            reply == null || reply.text.isEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ThinkingDots()
                Text(tr("assist_thinking"), style = t.bodyLarge)
            }
            else -> Answer(if (writing == state.chatId) reply.text else FileOutput.hide(reply.text))
        }
        if (state.micOn) ListeningView()
        val voice by state.voicePhase.collectAsState()
        if (voice == VoiceTalk.Phase.Speaking) Text(tr("assist_speaking"), style = t.labelLarge, color = s.primary)
    }
}

@Composable
private fun Answer(text: String) {
    val scroll = rememberScrollState()
    val tall = LocalWindowInfo.current.containerDpSize.height * 0.4f
    // Follow the text while it is written, unless the person scrolled up.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(scroll.isScrollInProgress) { if (!scroll.isScrollInProgress) follow = scroll.maxValue - scroll.value < 80 }
    LaunchedEffect(scroll.maxValue) { if (follow) scroll.scrollTo(scroll.maxValue) }
    SelectionContainer {
        Box(Modifier.heightIn(max = tall).verticalScroll(scroll)) {
            MarkdownLite(text, style = MaterialTheme.typography.bodyLarge, linkColor = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ListeningView() {
    val s = MaterialTheme.colorScheme
    val levels by VoiceInput.levels.collectAsState()
    val heard by VoiceInput.transcript.collectAsState()
    val loading by VoiceInput.loading.collectAsState()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            for (v in levels) {
                val h by animateFloatAsState(6 + v * 38, tween(90), label = "wave")
                Box(Modifier.width(5.dp).height(h.dp).background(s.primary, CircleShape))
            }
        }
        Text(
            heard.ifEmpty { if (loading) "…" else tr("assist_listening") },
            style = MaterialTheme.typography.titleMedium, color = if (heard.isEmpty()) s.onSurfaceVariant else s.onSurface,
        )
    }
}

@Composable
private fun InputRow(state: AssistState) {
    val s = MaterialTheme.colorScheme
    val voice by state.voicePhase.collectAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = state.field,
            onValueChange = {
                state.startTyping()
                state.field = it
            },
            modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) state.startTyping() },
            maxLines = 3,
            placeholder = { Text(tr("assist_type_hint")) },
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { state.send() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = s.surfaceContainerHighest,
                unfocusedContainerColor = s.surfaceContainerHighest,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        when {
            voice == VoiceTalk.Phase.Speaking -> RoundButton(Icons.Rounded.Stop, tr("voice_stop"), filled = true, onClick = state::interrupt)
            state.phase == AssistPhase.Thinking -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { ThinkingDots() }
            state.micOn -> {
                RoundButton(Icons.Rounded.MicOff, tr("assist_mute"), onClick = state::mute)
                RoundButton(Icons.Rounded.ArrowUpward, tr("assist_send"), filled = true, pulse = true, onClick = state::send)
            }
            else -> {
                RoundButton(Icons.Rounded.Mic, tr("vm_mic"), onClick = { state.listen() })
                RoundButton(Icons.Rounded.ArrowUpward, tr("assist_send"), filled = true, onClick = state::send)
            }
        }
    }
}

/** Round button that turns square while pressed. [pulse]: waves around it while the microphone listens. */
@Composable
private fun RoundButton(icon: ImageVector, label: String, filled: Boolean = false, pulse: Boolean = false, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val wave = rememberLoop(1400, pulse)
    AppTooltip(label) {
        M3MorphSurface(
            rest = M3Corners.all(24.dp), pressed = M3Corners.all(14.dp),
            color = if (filled) s.primary else s.secondaryContainer,
            modifier = Modifier.size(48.dp).drawBehind {
                if (pulse) drawCircle(s.primary.copy(alpha = 0.35f * (1 - wave.value)), size.minDimension / 2 + 14.dp.toPx() * wave.value)
            },
            height = 48.dp, onClick = onClick,
        ) { Icon(icon, label, tint = if (filled) s.onPrimary else s.onSecondaryContainer) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val t = MaterialTheme.typography
    val primary = MaterialTheme.colorScheme.primary
    val installed by ModelManager.installed.collectAsState()
    val cloud = if (Prefs.cloudEnabled.value) CloudStore.chatModels() else emptyList()
    val tall: Dp = LocalWindowInfo.current.containerDpSize.height * 0.7f

    @Composable
    fun line(id: String, name: String, sees: Boolean = false, logo: (@Composable () -> Unit)? = null) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.fillMaxWidth().m3Clickable(onClick = { onPick(id) }, shape = shape).padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                id == current -> Icon(Icons.Rounded.RadioButtonChecked, null, tint = primary)
                logo != null -> logo()
                else -> Icon(Icons.Rounded.RadioButtonUnchecked, null)
            }
            Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.bodyLarge)
            if (sees) Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.heightIn(max = tall).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            Text(tr("assist_choose_model"), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = t.titleLarge, fontWeight = FontWeight.ExtraBold)
            if (installed.isNotEmpty()) Text(tr("assist_on_device"), Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp), style = t.labelLarge, color = primary)
            installed.forEach { m -> line(m.id, m.displayName, logo = makerLogo(m.displayName)?.let { { BrandIcon(it, Icons.Rounded.Memory) } }) }
            if (cloud.isNotEmpty()) Text(tr("assist_cloud"), Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp), style = t.labelLarge, color = primary)
            cloud.forEach { m -> line(m.id, m.displayName, m.info.vision) { BrandIcon(makerLogo(m.info.id) ?: m.provider.logo, Icons.Rounded.Memory) } }
        }
    }
}
