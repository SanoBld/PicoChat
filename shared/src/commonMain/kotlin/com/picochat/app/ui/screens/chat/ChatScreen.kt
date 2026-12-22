package com.picochat.app.ui.screens.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.text
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.AppMark
import com.picochat.app.ui.components.M3AppBar
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LoadingIndicator
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.MarkdownLite
import com.picochat.app.ui.theme.M3PopIn
import com.picochat.app.ui.theme.M3Switcher
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Below this width the bubbles use the whole screen. */
private val CONTENT_WIDTH = 820.dp

/** The question bubble: its last corner is tight, on the side of the person. */
val UserBubbleShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomEnd = 6.dp, bottomStart = 26.dp)

/** The box around an answer: its first corner is tight, on the side of the assistant. */
val AnswerBoxShape = RoundedCornerShape(topStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 28.dp)

@Composable
fun ChatScreen(
    chatId: String?,
    onBack: (() -> Unit)?,
    onOpenModels: () -> Unit,
    onChatCreated: (String) -> Unit,
) {
    val chats by ChatStore.chats.collectFlowAsState()
    val chat = chats.firstOrNull { it.id == chatId }
    val generatingId by ChatService.generatingChatId.collectFlowAsState()
    val installed by ModelManager.installed.collectFlowAsState()
    val active = installed.firstOrNull { it.id == Prefs.activeModelId.value }
    val generating = generatingId != null && generatingId == chat?.id
    val busy = generatingId != null
    var input by remember(chatId) { mutableStateOf("") }

    fun send(text: String = input) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        val id = chat?.id ?: ChatStore.create(active?.id ?: "").id.also(onChatCreated)
        input = ""
        ChatService.send(id, t)
    }

    PlainScaffold(
        topBar = {
            M3AppBar(
                title = chat?.title?.ifBlank { null } ?: tr("new_chat"),
                subtitle = active?.displayName ?: tr("demo_model"),
                onBack = onBack,
                modifier = Modifier.statusBarsPadding(),
            )
        },
        bottomBar = {
            Composer(
                value = input,
                onValueChange = { input = it },
                hint = if (active == null) tr("no_model_hint") else tr("chat_hint"),
                generating = generating,
                canSend = input.isNotBlank() && !busy,
                onSend = { send() },
                onStop = { ChatService.stop() },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (active == null) DemoBanner(onOpenModels)
            if (chat == null || chat.messages.isEmpty()) {
                EmptyState(onPick = { send(it) })
            } else {
                MessageList(chat.messages, generating, onRegenerate = { ChatService.regenerate(chat) })
            }
        }
    }
}

/** The bar, the messages, then the composer that stays above the keyboard. */
@Composable
private fun PlainScaffold(topBar: @Composable () -> Unit, bottomBar: @Composable () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), horizontalAlignment = Alignment.CenterHorizontally) {
        topBar()
        Box(Modifier.weight(1f).widthIn(max = CONTENT_WIDTH).fillMaxWidth()) { content() }
        Box(Modifier.widthIn(max = CONTENT_WIDTH)) { bottomBar() }
    }
}

/** Rounded input container; the send button becomes a stop button (and changes shape) while answering. */
@Composable
private fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    generating: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sendOnEnter by AppContainer.instance.settings.collectAsState(Prefs.sendOnEnter)
    val live = generating || canSend
    Surface(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(32.dp),
        color = scheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                    // desktop: Enter sends, Shift+Enter adds a line (phones keep the newline key)
                    if (sendOnEnter && platformName == "desktop" && e.key == Key.Enter && e.type == KeyEventType.KeyDown && !e.isShiftPressed) {
                        onSend()
                        true
                    } else {
                        false
                    }
                },
                placeholder = { Text(hint) },
                maxLines = 6,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
            // Round to send, a squarer block to stop: the corners, the colour and the icon all morph
            M3MorphSurface(
                rest = M3Corners.all(if (generating) 16.dp else 24.dp),
                pressed = M3Corners.all(12.dp),
                color = if (generating) scheme.tertiary else if (canSend) scheme.primary else scheme.surfaceContainerHighest,
                enabled = live,
                haptic = M3Haptic.Light,
                height = 48.dp,
                onClick = if (generating) onStop else onSend,
                modifier = Modifier.padding(bottom = 4.dp).width(48.dp),
            ) {
                M3Switcher(generating) { stopping ->
                    Icon(
                        if (stopping) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                        contentDescription = if (stopping) tr("stop") else tr("send"),
                        tint = if (stopping) scheme.onTertiary else if (canSend) scheme.onPrimary else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoBanner(onOpenModels: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(28.dp)).background(scheme.tertiaryContainer)
            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("demo_banner"), Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onTertiaryContainer)
        M3LabelButton(tr("get_model"), onClick = onOpenModels, height = 40.dp)
    }
}

/** A new chat: the logo, a greeting and four ideas to start with. */
@Composable
private fun EmptyState(onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val name = Prefs.userName.value.trim()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        M3PopIn { M3CookieBadge(color = scheme.primaryContainer, size = 104.dp) { AppMark(60.dp) } }
        Spacer(Modifier.height(20.dp))
        Text(
            if (name.isEmpty()) tr("empty_title") else tr("empty_title_name", mapOf("name" to name)),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Text(
            tr("empty_sub"),
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
        Column(Modifier.widthIn(max = 520.dp)) {
            SuggestionKeys.forEachIndexed { i, key ->
                val text = tr(key)
                M3SegmentTile(i, SuggestionKeys.size) {
                    Text(
                        text,
                        Modifier.fillMaxWidth().m3Clickable(onClick = { onPick(text) }).padding(horizontal = 20.dp, vertical = 16.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

private val SuggestionKeys = listOf("suggest_1", "suggest_2", "suggest_3", "suggest_4")

@Composable
private fun MessageList(messages: List<ChatMessage>, generating: Boolean, onRegenerate: () -> Unit) {
    val state = rememberLazyListState()
    val lastLen = messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(messages.size, lastLen) {
        if (messages.isNotEmpty()) state.scrollToItem(messages.lastIndex)
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(messages, key = { it.id }) { m ->
            val isLast = m.id == messages.last().id
            Box(Modifier.animateItem()) {
                MessageItem(
                    m,
                    showActions = isLast && !generating && m.role == ChatRole.ASSISTANT,
                    streaming = isLast && generating,
                    onRegenerate = onRegenerate,
                )
            }
        }
    }
}

@Composable
private fun MessageItem(m: ChatMessage, showActions: Boolean, streaming: Boolean, onRegenerate: () -> Unit) {
    if (m.role == ChatRole.USER) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                m.text,
                Modifier.widthIn(max = 560.dp).clip(UserBubbleShape).background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        return
    }
    val boxed by AppContainer.instance.settings.collectAsState(Prefs.boxedAnswers)
    Column(
        Modifier.fillMaxWidth().widthIn(max = 760.dp).then(
            if (boxed) Modifier.clip(AnswerBoxShape).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp) else Modifier,
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (m.text.isNotEmpty()) MarkdownLite(m.text)
        if (streaming && m.text.isEmpty()) M3LoadingIndicator(size = 40.dp)
        if (m.failed) ErrorCard(m, onRetry = onRegenerate)
        if (m.memories.isNotEmpty()) {
            M3Chip(tr("memory_saved"), selected = false, onSelected = null, icon = Icons.Rounded.Psychology, compact = true)
        }
        if (m.stopped) Text(tr("stopped"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showActions) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                M3BarAction(Icons.Rounded.ContentCopy, tr("copy"), onClick = { M3Overlay.copy(m.text, tr("copied")) }, index = 0, groupSize = 2)
                M3BarAction(Icons.Rounded.Refresh, tr("regenerate"), onClick = onRegenerate, index = 1, groupSize = 2)
                speedLabel(m)?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

/** "12 tok/s" computed from the answer stats, or null while unknown. */
private fun speedLabel(m: ChatMessage): String? {
    val pieces = (m.stats["pieces"] as? JsonPrimitive)?.longOrNull ?: return null
    val ms = (m.stats["ms"] as? JsonPrimitive)?.longOrNull ?: return null
    if (pieces < 3 || ms <= 0) return null
    return tr("chat_tps", mapOf("n" to (pieces * 1000 / ms).toString()))
}

@Composable
private fun ErrorCard(m: ChatMessage, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val kind = m.errorKind.ifEmpty { "other" }
    var details by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(24.dp)).background(scheme.errorContainer).animateContentSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(tr("err_t_$kind"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = scheme.onErrorContainer)
        Text(tr("err_b_$kind"), style = MaterialTheme.typography.bodyMedium, color = scheme.onErrorContainer)
        if (details) Text(m.error, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            M3LabelButton(tr("retry"), onClick = onRetry, icon = Icons.Rounded.Refresh, height = 40.dp)
            if (m.error.isNotEmpty()) {
                M3LabelButton(tr(if (details) "err_hide" else "err_details"), onClick = { details = !details }, kind = M3ButtonKind.Text, height = 40.dp)
            }
        }
    }
}
