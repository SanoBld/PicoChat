package com.picochat.app.ui.screens.chat

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataArray
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MapService
import com.picochat.app.domain.VoiceService
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppShare
import com.picochat.app.ui.components.ErrorCard
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.InfoCard
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.PicoAvatar
import com.picochat.app.ui.components.PicoMood
import com.picochat.app.ui.components.ShimmerText
import com.picochat.app.ui.components.StepsTimeline
import com.picochat.app.ui.components.StreamFade
import com.picochat.app.ui.components.ThinkingDots
import com.picochat.app.ui.theme.AppTooltip
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** The question bubble: its last corner is tight, on the side of the person. */
private val UserBubbleShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomEnd = 6.dp, bottomStart = 26.dp)

/** The box around an answer: its first corner is tight, on the side of Pico. */
private val AnswerBoxShape = RoundedCornerShape(topStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 28.dp)

@Composable
internal fun MessageView(
    chatId: String,
    message: ChatMessage,
    /** Pico sits next to the newest answer only. */
    showAvatar: Boolean,
    generating: Boolean,
    /** Last message, with nothing being written: it can be written again. */
    last: Boolean,
    onRegenerate: () -> Unit,
) {
    if (message.role == ChatRole.USER) return Question(message)
    val loading by ChatService.loadingModel.collectFlowAsState()
    val searching by ChatService.searching.collectFlowAsState()
    val waiting = generating && message.text.isEmpty()
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val boxed by AppContainer.instance.settings.collectAsState(Prefs.boxedAnswers)

    Row(Modifier.fillMaxWidth().hoverable(source).padding(vertical = 8.dp)) {
        Box(Modifier.size(34.dp)) {
            androidx.compose.animation.AnimatedVisibility(
                showAvatar,
                enter = fadeIn(tween(450)) + slideInVertically { -it / 2 } + scaleIn(initialScale = 0.5f),
                exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.5f),
            ) {
                PicoAvatar(
                    size = 34.dp,
                    mood = when {
                        !generating -> if (message.failed) PicoMood.Sad else PicoMood.Idle
                        loading -> PicoMood.Loading
                        searching -> PicoMood.Searching
                        waiting -> PicoMood.Thinking
                        else -> PicoMood.Writing
                    },
                )
            }
        }
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.padding(start = 12.dp).weight(1f).then(
                if (boxed) Modifier.clip(AnswerBoxShape).background(scheme.surfaceContainerLow).padding(16.dp) else Modifier,
            ),
        ) {
            if (message.steps.isNotEmpty() && Prefs.showSteps.value) StepsTimeline(message.steps, running = generating)
            message.cards.forEachIndexed { i, card ->
                InfoCard(
                    data = card,
                    onChange = { next -> saveCard(chatId, message.id, i, next) },
                    onRetryImage = { ChatService.retryImage(chatId, message.id, it) },
                    onRoute = { points, mode -> MapService.reroute(points, mode) },
                )
            }
            if (waiting) {
                ShimmerText(
                    tr(if (loading) "loading_model" else if (searching) "searching_web" else "thinking"),
                    Modifier.padding(top = 7.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (loading) M3WavyProgress(null, Modifier.padding(top = 10.dp).widthIn(max = 220.dp))
            } else if (message.text.isNotEmpty()) {
                StreamFade(generating, Modifier.fillMaxWidth().animateContentSize(tween(170))) {
                    MarkdownLite(if (generating) message.text else FileOutput.hide(message.text))
                }
            }
            if (generating && !waiting) ThinkingDots(Modifier.padding(top = 6.dp), size = 6.dp)
            if (!generating) {
                val written = remember(message.text) { FileOutput.extract(message.text) }
                written.forEach { WrittenFileCard(it) }
            }
            if (message.stopped) {
                Text(tr("stopped"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (message.failed) {
                FadeSlideIn { ErrorCard(message.errorKind, message.error, onRetry = if (last) onRegenerate else null) }
            }
            Extras(message, generating)
            AnimatedVisibility(!generating && message.text.isNotEmpty() && (last || hover)) { Actions(message, last, onRegenerate) }
        }
    }
}

private fun saveCard(chatId: String, messageId: String, index: Int, card: JsonObject) =
    ChatStore.updateMessage(chatId, messageId) { m -> m.copy(cards = m.cards.mapIndexed { i, old -> if (i == index) card else old }) }

@Composable
private fun Question(m: ChatMessage) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(start = 56.dp, top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.clip(UserBubbleShape).background(scheme.primaryContainer).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (name in m.files) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                    Text(name, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onPrimaryContainer)
                }
            }
            Text(m.text, style = MaterialTheme.typography.bodyLarge, color = scheme.onPrimaryContainer)
        }
    }
}

/** What was remembered, the numbers of the developer mode, the web pages read. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Extras(m: ChatMessage, generating: Boolean) {
    var prompt by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(false) }
    FlowRow(
        Modifier.padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (m.sources.isNotEmpty()) {
            M3Chip(sourcesLabel(m.sources), selected = false, onSelected = { sources = true }, icon = Icons.Rounded.Public, compact = true)
        }
        if (m.memories.isNotEmpty()) {
            AppTooltip(m.memories.joinToString("\n")) {
                M3Chip(tr("memory_saved"), selected = false, onSelected = null, icon = Icons.Rounded.Psychology, compact = true)
            }
        }
        if (Prefs.devMode.value && !generating && m.stats.isNotEmpty()) {
            fun number(key: String) = (m.stats[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            fun text(key: String) = (m.stats[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
            fun tenth(v: Double) = "${(v * 10).roundToInt() / 10.0}"
            Stat(Icons.Rounded.Speed, "${tenth(number("tps"))} ${tr("dev_tps")}")
            Stat(Icons.Rounded.DataArray, "${text("tokens")} ${tr("dev_tokens")}")
            Stat(Icons.Rounded.Timer, "${tenth(number("firstMs") / 1000)} s ${tr("dev_first")}")
            Stat(Icons.Rounded.Schedule, "${tenth(number("totalMs") / 1000)} s")
            Stat(Icons.Rounded.Memory, text("model"))
            Stat(Icons.Rounded.ViewHeadline, "${tr("dev_prompt_tok")} ~${text("promptTok")} / ctx ${text("ctx")}")
            if (m.prompt.isNotEmpty()) {
                M3Chip(tr("dev_view_prompt"), selected = false, onSelected = { prompt = true }, icon = Icons.Rounded.Terminal, compact = true)
            }
        }
    }
    if (prompt) PromptSheet(m.prompt) { prompt = false }
    if (sources) SourcesSheet(m.sources) { sources = false }
}

@Composable
private fun Stat(icon: ImageVector, label: String) = M3Chip(label, selected = false, onSelected = null, icon = icon, compact = true)

@Composable
private fun Actions(m: ChatMessage, last: Boolean, onRegenerate: () -> Unit) {
    val scope = rememberCoroutineScope()
    val speaking by VoiceService.speakingId.collectFlowAsState()
    val reading = speaking == m.id
    val count = (if (last) 3 else 2) + if (AppShare.supported) 1 else 0
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        M3BarAction(Icons.Rounded.ContentCopy, tr("copy"), onClick = { M3Overlay.copy(m.text, tr("copied")) }, index = 0, groupSize = count)
        M3BarAction(
            if (reading) Icons.Rounded.StopCircle else Icons.AutoMirrored.Rounded.VolumeUp,
            tr(if (reading) "voice_stop" else "voice_read"),
            onClick = { if (reading) VoiceService.stop() else scope.launch { VoiceService.speak(m.id, m.text) } },
            index = 1, groupSize = count, selected = reading,
        )
        if (AppShare.supported) {
            M3BarAction(Icons.Rounded.Share, tr("share"), onClick = { scope.launch { AppShare.text(m.text) } }, index = 2, groupSize = count)
        }
        if (last) M3BarAction(Icons.Rounded.Refresh, tr("regenerate"), onClick = onRegenerate, index = count - 1, groupSize = count)
    }
}
