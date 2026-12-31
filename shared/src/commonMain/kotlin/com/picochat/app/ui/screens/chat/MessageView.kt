package com.picochat.app.ui.screens.chat

import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.screens.files.openFile
import com.picochat.app.domain.FileContext
import com.picochat.app.domain.DocStore
import com.picochat.app.util.platformName
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.domain.SavedPrompt
import com.picochat.app.domain.ModelManager
import com.picochat.app.data.cloud.CloudStore
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Expand
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.ProjectStore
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
import com.picochat.app.core.M3Haptic
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import androidx.compose.foundation.layout.width
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.components.PicoAvatar
import com.picochat.app.ui.components.PicoMood
import com.picochat.app.ui.components.ShimmerText
import com.picochat.app.ui.components.StepsTimeline
import com.picochat.app.ui.components.StreamFade
import com.picochat.app.ui.theme.AppTooltip
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** What a message can ask of its chat. */
internal class MessageActions(
    /** [model]: another one for this answer, "" = the usual one. [style]: what to change. [web]: true = search first. */
    val onRegenerate: (model: String, style: String, web: Boolean?) -> Unit,
    val onContinue: () -> Unit,
    val onEdit: (ChatMessage) -> Unit,
    val onBranch: (ChatMessage) -> Unit,
    val onAsk: (String) -> Unit,
)

/** The question bubble: its last corner is tight, on the side of the person. */
private val UserBubbleShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomEnd = 6.dp, bottomStart = 26.dp)

/** The box around an answer: its first corner is tight, on the side of Pico. */
private val AnswerBoxShape = RoundedCornerShape(topStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 28.dp)

@Composable
internal fun MessageView(
    chatId: String,
    message: ChatMessage,
    generating: Boolean,
    /** Last message, with nothing being written: it can be written again. */
    last: Boolean,
    /** An answer is being written somewhere: the chat cannot change. */
    busy: Boolean,
    actions: MessageActions,
) {
    if (message.role == ChatRole.USER) return Question(chatId, message, busy, actions)
    val loading by ChatService.loadingModel.collectFlowAsState()
    val searching by ChatService.searching.collectFlowAsState()
    val waiting = generating && message.text.isEmpty()
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val boxed by AppContainer.instance.settings.collectAsState(Prefs.boxedAnswers)

    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().hoverable(source).padding(vertical = 8.dp)) {
        Column(
            Modifier.fillMaxWidth().then(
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PicoAvatar(size = 30.dp, mood = if (loading) PicoMood.Loading else if (searching) PicoMood.Searching else PicoMood.Thinking)
                    ShimmerText(
                        tr(if (loading) "loading_model" else if (searching) "searching_web" else "thinking"),
                        Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (loading) M3WavyProgress(null, Modifier.padding(top = 10.dp).widthIn(max = 220.dp))
            } else if (message.text.isNotEmpty()) {
                StreamFade(generating, Modifier.fillMaxWidth().animateContentSize(tween(170))) {
                    MarkdownLite(if (generating) message.text else FileOutput.hide(message.text))
                }
            }
            // Pico writes under the text, and leaves its place to the buttons
            if (generating && !waiting) PicoAvatar(Modifier.padding(top = 10.dp), size = 30.dp, mood = PicoMood.Writing)
            if (!generating) {
                val written = remember(message.text) { FileOutput.extract(message.text) }
                written.forEach { WrittenFileCard(it, message) }
                if (written.size > 1) AllFilesButton(written, message)
            }
            if (message.stopped) {
                Text(tr("stopped"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (message.failed) {
                FadeSlideIn { ErrorCard(message.errorKind, message.error, onRetry = if (last) ({ actions.onRegenerate("", "", null) }) else null) }
            }
            Extras(message, generating)
            if (last && message.role == ChatRole.ASSISTANT && message.text.isNotEmpty() && (message.stopped || message.cut)) {
                if (message.cut) {
                    Text(tr("msg_cut"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                M3LabelButton(
                    tr("msg_continue"), onClick = actions.onContinue, modifier = Modifier.padding(top = 8.dp),
                    kind = M3ButtonKind.Tonal, icon = Icons.Rounded.PlayArrow,
                )
            }
            // Phones have no pointer to point at an older answer: its buttons are always there.
            AnimatedVisibility(!generating && (message.text.isNotEmpty() || message.versions.isNotEmpty())) {
                Pointed(last || hover || platformName != "desktop") { Actions(chatId, message, last, busy, actions) }
            }
            if (last) FollowUps(message.followUps, actions.onAsk)
        }
    }
}

/** A document sent with a question: the file when it was kept, else what was read from it. */
private fun openAttached(nav: NavController, m: ChatMessage, name: String) {
    val text = FileContext.read(m.context).firstOrNull { it.name == name }?.text
    val bytes = DocStore.find(m, name)?.let(DocStore::bytes)
    when {
        bytes != null -> nav.openFile(name, bytes)
        text != null -> nav.openFile(if (name.endsWith(".txt")) name else "$name.txt", text.encodeToByteArray())
        else -> M3Overlay.toast(tr("viewer_unreadable"))
    }
}

private fun saveCard(chatId: String, messageId: String, index: Int, card: JsonObject) =
    ChatStore.updateMessage(chatId, messageId) { m -> m.copy(cards = m.cards.mapIndexed { i, old -> if (i == index) card else old }) }

/** Buttons shown while the pointer is on the message. They keep their place when hidden: the text must not move under the pointer. */
@Composable
private fun Pointed(shown: Boolean, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val alpha by animateFloatAsState(if (shown) 1f else 0f)
    Row(modifier.graphicsLayer { this.alpha = alpha }, content = content)
}

/** The question. A press (or the pointer on a computer) shows what can be done with it. */
@Composable
private fun Question(chatId: String, m: ChatMessage, busy: Boolean, actions: MessageActions) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().hoverable(source).padding(start = 56.dp, top = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.End) {
        Column(
            Modifier.clip(UserBubbleShape).background(scheme.primaryContainer).m3Clickable(onClick = { open = !open }, shape = UserBubbleShape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val nav = currentNav()
            for (name in m.files) {
                Row(Modifier.m3Clickable(onClick = { openAttached(nav, m, name) }, shape = RoundedCornerShape(8.dp)), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                    Text(name, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onPrimaryContainer)
                }
            }
            Text(m.text, style = MaterialTheme.typography.bodyLarge, color = scheme.onPrimaryContainer)
        }
        AnimatedVisibility(open || platformName == "desktop") {
            val anchor = remember { M3MenuAnchor() }
            var saving by remember { mutableStateOf(false) }
            Pointed(open || hover, Modifier.padding(top = 6.dp)) {
                QuietAction(Icons.Rounded.ContentCopy, tr("copy")) { M3Overlay.copy(m.text, tr("copied")) }
                QuietAction(Icons.Rounded.Edit, tr("edit"), enabled = !busy) { actions.onEdit(m) }
                QuietAction(Icons.Rounded.MoreVert, tr("more"), Modifier.m3MenuAnchor(anchor)) {
                    showM3Menu(
                        listOf(listOf(M3MenuItem(tr("prompts_save_msg"), Icons.Rounded.BookmarkAdd, onTap = { saving = true })), commonItems(chatId, m, busy, actions)),
                        anchor = anchor.rect,
                    )
                }
            }
            if (saving) PromptDialog(remember { SavedPrompt(title = "", text = m.text) }) { saving = false }
        }
    }
}

/** A button of a message: small and without background, so that the text comes first. */
@Composable
private fun QuietAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    AppTooltip(label) {
        M3MorphSurface(
            rest = M3Corners.all(20.dp),
            pressed = M3Corners.all(10.dp),
            color = if (selected) s.secondaryContainer else s.surface.copy(alpha = 0f),
            enabled = enabled,
            haptic = M3Haptic.Light,
            height = 40.dp,
            onClick = onClick,
            modifier = modifier.width(40.dp),
        ) {
            Icon(
                icon, contentDescription = label, modifier = Modifier.size(19.dp),
                tint = if (selected) s.onSecondaryContainer else s.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
            )
        }
    }
}

/** Actions of every message: a chat that starts there, and delete. */
private fun commonItems(chatId: String, m: ChatMessage, busy: Boolean, actions: MessageActions): List<M3MenuItem> = buildList {
    add(M3MenuItem(tr("msg_branch"), Icons.AutoMirrored.Rounded.CallSplit, onTap = { actions.onBranch(m) }))
    // In a project, an answer worth keeping becomes one of its documents
    val chat = ChatStore.get(chatId)
    val project = ProjectStore.get(chat?.projectId.orEmpty())
    if (project != null && m.role == ChatRole.ASSISTANT && m.text.isNotBlank()) {
        add(M3MenuItem(tr("proj_save_answer"), Icons.Rounded.BookmarkAdd, onTap = {
            val at = chat?.messages.orEmpty().indexOfFirst { it.id == m.id }
            val question = chat?.messages.orEmpty().take(at.coerceAtLeast(0)).lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
            if (ProjectStore.addText(project.id, question.lineSequence().first().ifBlank { chat?.title.orEmpty() }, m.text)) M3Overlay.toast(tr("proj_saved"))
        }))
    }
    if (!busy) add(M3MenuItem(tr("delete"), Icons.Rounded.DeleteOutline, destructive = true, onTap = { ChatService.delete(chatId, m.id) }))
}

/** Questions to go on with, when the setting is on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FollowUps(questions: List<String>, onAsk: (String) -> Unit) {
    if (questions.isEmpty()) return
    FadeSlideIn(Modifier.padding(top = 12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (q in questions) M3Chip(q, selected = false, onSelected = { onAsk(q) })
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

/** "2/3" between two arrows: the answers written for the same question. */
@Composable
private fun VersionPicker(chatId: String, m: ChatMessage, enabled: Boolean) {
    val count = m.versions.size + 1
    Row(verticalAlignment = Alignment.CenterVertically) {
        M3BarAction(
            Icons.Rounded.ChevronLeft, tr("msg_prev"), onClick = { ChatService.showVersion(chatId, m.id, m.versionAt - 1) },
            index = 0, groupSize = 2, enabled = enabled && m.versionAt > 0,
        )
        Text(
            "${m.versionAt + 1}/$count", Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        M3BarAction(
            Icons.Rounded.ChevronRight, tr("msg_next"), onClick = { ChatService.showVersion(chatId, m.id, m.versionAt + 1) },
            index = 1, groupSize = 2, enabled = enabled && m.versionAt < count - 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(chatId: String, m: ChatMessage, last: Boolean, busy: Boolean, actions: MessageActions) {
    val scope = rememberCoroutineScope()
    val speaking by VoiceService.speakingId.collectFlowAsState()
    val reading = speaking == m.id
    val anchor = remember { M3MenuAnchor() }

    fun read() {
        if (reading) VoiceService.stop() else scope.launch { VoiceService.speak(m.id, m.text) }
    }

    fun again(label: String, icon: ImageVector, style: String) = M3MenuItem(tr(label), icon, onTap = { actions.onRegenerate("", style, null) })

    fun more() = showM3Menu(
        listOf(
            if (!last) emptyList() else listOf(
                again("msg_shorter", Icons.Rounded.Compress, "much shorter, only the essentials."),
                again("msg_longer", Icons.Rounded.Expand, "more detailed, with explanations and examples."),
                again("msg_simpler", Icons.Rounded.ChildCare, "simpler, with everyday words, as for a beginner."),
                M3MenuItem(tr("msg_web"), Icons.Rounded.Public, onTap = { actions.onRegenerate("", "", true) }),
            ),
            if (last) otherModels().map { (id, name) -> M3MenuItem(name, Icons.Rounded.Refresh, onTap = { actions.onRegenerate(id, "", null) }) } else emptyList(),
            buildList {
                if (!last) add(M3MenuItem(tr(if (reading) "voice_stop" else "voice_read"), Icons.AutoMirrored.Rounded.VolumeUp, onTap = { read() }))
                if (AppShare.supported) add(M3MenuItem(tr("share"), Icons.Rounded.Share, onTap = { scope.launch { AppShare.text(m.text) } }))
                addAll(commonItems(chatId, m, busy, actions))
            },
        ),
        anchor = anchor.rect,
    )

    FlowRow(
        Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        // An older answer only keeps the essential, the rest is in its menu
        Row {
            QuietAction(Icons.Rounded.ContentCopy, tr("copy")) { M3Overlay.copy(m.text, tr("copied")) }
            if (last || reading) {
                QuietAction(
                    if (reading) Icons.Rounded.StopCircle else Icons.AutoMirrored.Rounded.VolumeUp, tr(if (reading) "voice_stop" else "voice_read"),
                    selected = reading,
                ) { read() }
            }
            if (last) QuietAction(Icons.Rounded.Refresh, tr("regenerate")) { actions.onRegenerate("", "", null) }
            QuietAction(Icons.Rounded.MoreVert, tr("more"), Modifier.m3MenuAnchor(anchor)) { more() }
        }
        if (m.versions.isNotEmpty()) VersionPicker(chatId, m, enabled = !busy)
    }
}

/** The other models that could answer, a few of each kind. */
private fun otherModels(): List<Pair<String, String>> {
    val cloud = if (Prefs.cloudEnabled.value) CloudStore.chatModels() else emptyList()
    val active = CloudStore.active()?.id ?: Prefs.activeModelId.value
    return (ModelManager.installed.value.map { it.id to it.displayName }.take(3) + cloud.map { it.id to it.displayName }.take(3)).filter { it.first != active }
}
