package com.picochat.app.ui.screens.chat

import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.picochat.app.data.cloud.CloudStore
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.Attachments
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.M3AppBar
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.voice.VoiceModeScreen
import com.picochat.app.util.LocalFile
import com.picochat.app.util.droppedFiles
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.nowMillis
import dev.whyoleg.cryptography.BinarySize.Companion.bytes
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What a new chat starts with: text shared from another app, or the dictation. */
class ChatStart(val draft: String = "", val dictate: Boolean = false)

/** Text typed and not sent yet, by chat: leaving a chat never loses it. Kept until the app closes. */
internal object ChatDrafts {
    private val texts = mutableMapOf<String?, String>()

    /** [chatId] null is the new chat. */
    operator fun get(chatId: String?): String = texts[chatId].orEmpty()

    operator fun set(chatId: String?, text: String) {
        if (text.isEmpty()) texts.remove(chatId) else texts[chatId] = text
    }
}

/** Width of the messages: it grows on big screens. */
internal fun contentWidth(window: Dp): Dp = if (window > 1700.dp) 1100.dp else if (window > 1300.dp) 960.dp else 820.dp

/** The conversation: bar with the model menu, messages or greeting, then the message field. */
@Composable
fun ChatScreen(
    chatId: String?,
    onBack: (() -> Unit)?,
    onOpenModels: () -> Unit,
    onChatCreated: (String) -> Unit,
    onOpenChat: (String) -> Unit = {},
    start: ChatStart? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val chats by ChatStore.chats.collectFlowAsState()
    val generatingId by ChatService.generatingChatId.collectFlowAsState()
    // Read so the screen follows a model that is installed, chosen or removed
    ModelManager.installed.collectFlowAsState().value
    CloudStore.accounts.collectFlowAsState().value
    val chat = chats.firstOrNull { it.id == chatId }
    val busy = generatingId != null
    val generating = busy && generatingId == chatId
    val canChat = ChatService.canChat()

    var input by rememberSaveable(chatId ?: "new", stateSaver = TextFieldValue.Saver) {
        val draft = ChatDrafts[chatId]
        mutableStateOf(TextFieldValue(draft, TextRange(draft.length)))
    }
    var files by remember(chatId) { mutableStateOf<List<Attachment>>(emptyList()) }
    val nav = currentNav()

    fun write(value: TextFieldValue) {
        input = value
        ChatDrafts[chatId] = value.text
    }

    fun target(): String = chat?.id ?: ChatStore.create().id.also(onChatCreated)

    fun send(text: String = input.text) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        if (!canChat) return onOpenModels()
        val attached = files
        write(TextFieldValue())
        files = emptyList()
        ChatService.send(target(), t, attached)
    }

    fun addFiles(list: List<LocalFile>) {
        val read = list.mapNotNull { Attachments.fromBytes(it.name, it.bytes) }
        files = files + read
        if (read.size < list.size) M3Overlay.toast(tr("file_unsupported"))
    }

    val drop = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val list = event.droppedFiles()
                addFiles(list)
                return list.isNotEmpty()
            }
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(scheme.surface).dragAndDropTarget(shouldStartDragAndDrop = { true }, target = drop),
    ) {
        val width = contentWidth(maxWidth)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            M3AppBar(
                title = chat?.title?.ifBlank { null } ?: tr("new_chat"),
                onBack = onBack,
                trailing = { ModelMenu(onOpenModels) },
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (chat == null || chat.messages.isEmpty()) {
                    EmptyChat(canChat, onSuggest = { send(it) }, onOpenModels = onOpenModels, onOpenChat = onOpenChat)
                } else {
                    MessageList(chat, generating, busy, width) { if (canChat) ChatService.regenerate(chat) else onOpenModels() }
                }
            }
            Box(Modifier.widthIn(max = width)) {
                ChatComposer(
                    value = input,
                    onValueChange = ::write,
                    files = files,
                    onFilesChange = { files = it },
                    onPasteFiles = ::addFiles,
                    enabled = canChat,
                    generating = generating,
                    canSend = input.text.isNotBlank() && canChat && !busy,
                    dictateNow = start?.dictate == true && canChat,
                    onSend = { send() },
                    onVoiceMode = {
                        val id = target()
                        nav.push("voice") { n ->
                            VoiceModeScreen(id, onClose = { n.pop() }) {
                                ModelMenu(onOpenModels = {
                                    n.pop()
                                    onOpenModels()
                                })
                            }
                        }
                    },
                )
            }
        }
    }

    LaunchedEffect(chatId) { scope.launch { ChatStore.flush() } }
}

/** Pill with the model in use: opens the installed models, the cloud ones, and the store. */
@Composable
internal fun ModelMenu(onOpenModels: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val anchor = remember { M3MenuAnchor() }
    val installed by ModelManager.installed.collectFlowAsState()
    val accounts by CloudStore.accounts.collectFlowAsState()
    val cloudOn = Prefs.cloudEnabled.value
    val cloudModels = remember(accounts, cloudOn) { if (cloudOn) CloudStore.chatModels() else emptyList() }
    val cloud = CloudStore.active()
    val local = installed.firstOrNull { it.id == Prefs.activeModelId.value }

    fun open() = showM3Menu(
        listOf(
            installed.take(6).map { m ->
                M3MenuItem(m.displayName, Icons.Rounded.Smartphone, selected = cloud == null && m.id == local?.id, onTap = {
                    CloudStore.clearActive()
                    ModelManager.setActive(m.id)
                })
            },
            cloudModels.take(8).map { m ->
                M3MenuItem(m.displayName, Icons.Rounded.Cloud, selected = m.id == cloud?.id, onTap = { CloudStore.select(m.id) })
            },
            listOf(M3MenuItem(tr("see_more"), Icons.Rounded.Storefront, onTap = onOpenModels)),
        ),
        anchor = anchor.rect,
    )

    M3MorphSurface(
        rest = M3Corners.all(20.dp),
        pressed = M3Corners.all(12.dp),
        color = scheme.surfaceContainerHigh,
        height = 40.dp,
        padding = PaddingValues(start = 12.dp, end = 6.dp),
        onClick = { open() },
        modifier = Modifier.m3MenuAnchor(anchor),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (cloud != null) CloudProviderLogo(cloud.provider, size = 18.dp)
            else Icon(Icons.Rounded.Smartphone, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                cloud?.displayName ?: local?.displayName ?: tr("select_model"),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp).widthIn(max = 150.dp),
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

/** The messages. The list follows the answer being written until the person scrolls up; an arrow brings back to the end. */
@Composable
private fun MessageList(chat: Conversation, generating: Boolean, busy: Boolean, width: Dp, onRegenerate: () -> Unit) {
    val messages = chat.messages
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follow by remember(chat.id) { mutableStateOf(true) }
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    val atEnd by remember(scroll) { derivedStateOf { !scroll.canScrollForward } }

    // The wheel and the finger both move the list back: following stops there and starts again at the end
    val watchUp = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y > 0f && source == NestedScrollSource.UserInput) follow = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(atEnd, dragged) { if (atEnd && !dragged) follow = true }
    // A new question always goes to the end
    LaunchedEffect(chat.id, messages.size) {
        follow = true
        scroll.scrollToItem(messages.lastIndex.coerceAtLeast(0), Int.MAX_VALUE)
    }
    LaunchedEffect(chat.id, generating) {
        // The text grows smoothly between two pieces: the end stays in view on every frame
        // and so do the files, sources and buttons that unfold once the answer is complete
        val end = nowMillis() + SETTLE_MS
        while (generating || nowMillis() < end) {
            withFrameNanos { }
            if (follow && scroll.canScrollForward) scroll.scroll { scrollBy(1_000_000f) }
        }
    }
    // The keyboard opens or closes
    val height by remember(scroll) { derivedStateOf { scroll.layoutInfo.viewportSize.height } }
    LaunchedEffect(height) { if (follow && scroll.canScrollForward) scroll.scroll { scrollBy(1_000_000f) } }

    val lastAnswer = messages.indexOfLast { it.role == ChatRole.ASSISTANT }
    Box(Modifier.fillMaxSize().nestedScroll(watchUp), contentAlignment = Alignment.TopCenter) {
        SelectionContainer {
            LazyColumn(
                state = scroll,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                    // Only a message written just now slides in: an old one scrolled back into view stays still
                    val old = remember { nowMillis() - isoToMillis(m.createdAt) > FRESH_MS }
                    FadeSlideIn(Modifier.widthIn(max = width).fillMaxWidth(), skip = old) {
                        val last = i == messages.lastIndex
                        MessageView(
                            chatId = chat.id,
                            message = m,
                            showAvatar = i == lastAnswer,
                            generating = generating && last && m.role == ChatRole.ASSISTANT,
                            last = last && !busy,
                            onRegenerate = onRegenerate,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = !atEnd && !follow,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
        ) {
            val s = MaterialTheme.colorScheme
            M3MorphSurface(
                rest = M3Corners.all(22.dp),
                pressed = M3Corners.all(12.dp),
                color = s.primary,
                height = 44.dp,
                onClick = {
                    scope.launch {
                        scroll.animateScrollToItem(messages.lastIndex, Int.MAX_VALUE)
                        follow = true
                    }
                },
                modifier = Modifier.width(44.dp),
            ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = tr("jump_end"), tint = s.onPrimary) }
        }
    }
}

private const val FRESH_MS = 2500L
private const val SETTLE_MS = 1000L
