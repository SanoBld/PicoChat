package com.picochat.app.ui.screens.chat

import androidx.compose.ui.text.font.FontWeight
import com.picochat.app.data.cloud.CloudProvider
import com.picochat.app.ui.screens.home.rememberChatActions
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.platform.AppShare
import com.picochat.app.domain.PromptLibrary
import com.picochat.app.domain.ChatExport
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Download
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.ui.screens.projects.openProject
import com.picochat.app.domain.Attachment
import com.picochat.app.domain.Attachments
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.components.FadeSlideIn
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.M3BackButton
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.screens.settings.CloudProviderLogo
import com.picochat.app.ui.screens.settings.logo
import com.picochat.app.ui.screens.voice.VoiceModeScreen
import com.picochat.app.util.LocalFile
import com.picochat.app.util.droppedFiles
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.nowMillis
import dev.whyoleg.cryptography.BinarySize.Companion.bytes
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What a new chat starts with: text and files shared from another app, or the dictation. */
class ChatStart(val draft: String = "", val dictate: Boolean = false, files: List<LocalFile> = emptyList(), val projectId: String = "", send: Boolean = false) {
    private var toSend = send

    /** True once, when the draft must go as soon as the chat shows. */
    fun takeSend(): Boolean = toSend.also { toSend = false }

    private var waiting = files

    /** The files, once: the screen can be drawn again with the same start. */
    fun takeFiles(): List<LocalFile> = waiting.also { waiting = emptyList() }
}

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

/**
 * The conversation: a bar, the messages or the greeting, then the message field.
 *
 * [onMenu] opens the side menu of a phone, [onNew] starts another chat; null where they have no use.
 */
@Composable
fun ChatScreen(
    chatId: String?,
    onBack: (() -> Unit)?,
    onMenu: (() -> Unit)? = null,
    onNew: (() -> Unit)? = null,
    onOpenModels: () -> Unit,
    onChatCreated: (String) -> Unit,
    onOpenChat: (String) -> Unit = {},
    start: ChatStart? = null,
    /** The project's chats are listed beside this one: no need to name the project. */
    inProject: Boolean = false,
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
    val projects by ProjectStore.projects.collectFlowAsState()
    // A chat of a project, started or about to be
    val projectId = chat?.projectId ?: start?.projectId.orEmpty()
    val project = projects.firstOrNull { it.id == projectId }
    /** Question being changed: its id, and what was in the field before. */
    var editing by remember(chatId) { mutableStateOf<Pair<String, String>?>(null) }
    var prompts by remember { mutableStateOf(false) }
    var instructions by remember { mutableStateOf(false) }

    fun write(value: TextFieldValue) {
        input = value
        if (editing == null) ChatDrafts[chatId] = value.text
    }

    fun cancelEdit() {
        val before = editing?.second.orEmpty()
        editing = null
        write(TextFieldValue(before, TextRange(before.length)))
    }

    // Back and Escape leave the change of a question first, then the chat.
    PlatformBackHandler(editing != null) { cancelEdit() }

    fun target(): String = chat?.id ?: ChatStore.create().id.also { id ->
        if (projectId.isNotEmpty()) ChatStore.update(id) { it.copy(projectId = projectId) }
        onChatCreated(id)
    }

    fun send(text: String = input.text) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        if (!canChat) return onOpenModels()
        editing?.let { (id, before) ->
            editing = null
            write(TextFieldValue(before, TextRange(before.length)))
            return ChatService.edit(chat?.id ?: return, id, t)
        }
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

    LaunchedEffect(start) {
        start?.takeFiles()?.takeIf { it.isNotEmpty() }?.let(::addFiles)
        if (start?.takeSend() == true) send(start.draft)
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
            val crumb = project?.takeUnless { inProject }
            ChatBar(
                chat, onBack, onMenu, onNew, onOpenModels, onInstructions = { instructions = true },
                project = crumb?.let { if (nav.twoPane) "${it.icon} ${it.name}" else it.icon }, onProject = { if (crumb != null) nav.openProject(crumb.id) },
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (chat == null || chat.messages.isEmpty()) {
                    EmptyChat(canChat, onSuggest = { send(it) }, onOpenModels = onOpenModels, project = project)
                } else {
                    MessageList(
                        chat, generating, busy, width,
                        MessageActions(
                            onRegenerate = { model, style, web -> if (canChat) ChatService.regenerate(chat, model, style, web) else onOpenModels() },
                            onContinue = { if (canChat) ChatService.continueAnswer(chat.id) else onOpenModels() },
                            onEdit = { m ->
                                editing = m.id to (editing?.second ?: input.text)
                                input = TextFieldValue(m.text, TextRange(m.text.length))
                            },
                            onBranch = { m -> ChatService.branch(chat.id, m.id)?.let(onOpenChat) },
                            onAsk = { send(it) },
                        ),
                    )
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
                    editing = editing != null,
                    onCancelEdit = ::cancelEdit,
                    onPrompts = { prompts = true },
                    onInstructions = { instructions = true },
                    instructed = !chat?.instructions.isNullOrEmpty(),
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
    if (prompts) {
        PromptsSheet(
            onPick = { p ->
                prompts = false
                // What is already typed becomes the text to work on.
                val text = p.text.withRoom() + input.text.takeUnless { PromptLibrary.command(it) != null }.orEmpty()
                write(TextFieldValue(text, TextRange(text.length)))
            },
            onDismiss = { prompts = false },
        )
    }
    if (instructions) {
        ChatInstructionsDialog(chat?.instructions.orEmpty(), onSave = { text ->
            if (chat != null || text.isNotEmpty()) ChatStore.update(target()) { it.copy(instructions = text) }
        }) { instructions = false }
    }
}

/** The side menu or back, the chat with its model, then a new chat and what can be done with this one. */
@Composable
private fun ChatBar(
    chat: Conversation?,
    onBack: (() -> Unit)?,
    onMenu: (() -> Unit)?,
    onNew: (() -> Unit)?,
    onOpenModels: () -> Unit,
    onInstructions: () -> Unit,
    /** The project of the chat, named beside the model; a press on it opens the project. */
    project: String?,
    onProject: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val started = chat?.takeIf { it.messages.isNotEmpty() }
    Row(
        Modifier.fillMaxWidth().background(scheme.surface).statusBarsPadding().height(60.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) M3BackButton(onBack)
        else if (onMenu != null) ToolButton(Icons.Rounded.Menu, tr("chat_menu"), onClick = onMenu)
        ModelTitle(started?.title.orEmpty(), onOpenModels, Modifier.weight(1f).padding(start = 4.dp))
        if (project != null) {
            Text(
                project,
                Modifier.padding(horizontal = 4.dp).widthIn(max = 160.dp).m3Clickable(onClick = onProject, shape = RoundedCornerShape(14.dp))
                    .background(scheme.secondaryContainer, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (onNew != null) ToolButton(Icons.Rounded.EditNote, tr("new_chat"), onClick = onNew)
        if (started != null) ChatMenu(started, onInstructions)
    }
}

/** What can be done with the whole chat. */
@Composable
private fun ChatMenu(chat: Conversation, onInstructions: () -> Unit) {
    val scope = rememberCoroutineScope()
    val anchor = remember { M3MenuAnchor() }
    val actions = rememberChatActions()
    fun open() = showM3Menu(
        listOf(
            actions.keep(chat) + M3MenuItem(tr("chat_instructions"), Icons.Rounded.Tune, onTap = onInstructions, selected = chat.instructions.isNotEmpty()),
            listOf(
                M3MenuItem(
                    tr(if (AppShare.supported) "chat_share_text" else "chat_export_text"),
                    if (AppShare.supported) Icons.Rounded.Share else Icons.Rounded.Download,
                    onTap = { scope.launch { if (ChatExport.send(chat) && !AppShare.supported) M3Overlay.toast(tr("file_saved")) } },
                ),
            ),
            actions.remove(chat),
        ),
        anchor = anchor.rect,
    )
    ToolButton(Icons.Rounded.MoreVert, tr("more"), Modifier.m3MenuAnchor(anchor), onClick = { open() })
    actions.Dialogs()
}

/** The model in use, and its menu: the installed models, the cloud ones, and the store. */
private class ModelPick(val name: String, val cloud: CloudProvider?, val open: () -> Unit)

@Composable
private fun rememberModelPick(anchor: M3MenuAnchor, onOpenModels: () -> Unit): ModelPick {
    val installed by ModelManager.installed.collectFlowAsState()
    val accounts by CloudStore.accounts.collectFlowAsState()
    val cloudOn = Prefs.cloudEnabled.value
    val cloudModels = remember(accounts, cloudOn) { if (cloudOn) CloudStore.chatModels() else emptyList() }
    val cloud = CloudStore.active()
    val local = installed.firstOrNull { it.id == Prefs.activeModelId.value }

    return ModelPick(cloud?.displayName ?: local?.displayName ?: tr("select_model"), cloud?.provider) {
        showM3Menu(
            listOf(
                installed.take(6).map { m ->
                    M3MenuItem(m.displayName, Icons.Rounded.Smartphone, asset = makerLogo(m.displayName), selected = cloud == null && m.id == local?.id, onTap = {
                        CloudStore.clearActive()
                        ModelManager.setActive(m.id)
                    })
                },
                cloudModels.take(8).map { m ->
                    M3MenuItem(m.displayName, Icons.Rounded.Cloud, asset = makerLogo(m.info.id) ?: m.provider.logo, selected = m.id == cloud?.id, onTap = { CloudStore.select(m.id) })
                },
                listOf(M3MenuItem(tr("see_more"), Icons.Rounded.Storefront, onTap = onOpenModels)),
            ),
            anchor = anchor.rect,
        )
    }
}

/** The title of the chat over the name of its model. A new chat only has the model. A press changes the model. */
@Composable
private fun ModelTitle(title: String, onOpenModels: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val anchor = remember { M3MenuAnchor() }
    val pick = rememberModelPick(anchor, onOpenModels)
    Box(modifier) {
        Column(
            Modifier.m3MenuAnchor(anchor).m3Clickable(onClick = pick.open, shape = RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (title.isNotEmpty()) {
                Text(title, style = type.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pick.name,
                    style = if (title.isEmpty()) type.titleMedium else type.labelMedium,
                    fontWeight = if (title.isEmpty()) FontWeight.Bold else FontWeight.Medium,
                    color = if (title.isEmpty()) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = tr("select_model"), tint = scheme.onSurfaceVariant, modifier = Modifier.size(if (title.isEmpty()) 22.dp else 16.dp))
            }
        }
    }
}

/** Pill with the model in use, for the voice mode. */
@Composable
internal fun ModelMenu(onOpenModels: () -> Unit) {
    val anchor = remember { M3MenuAnchor() }
    val pick = rememberModelPick(anchor, onOpenModels)
    M3MorphSurface(
        rest = M3Corners.all(20.dp),
        pressed = M3Corners.all(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        height = 40.dp,
        padding = PaddingValues(start = 12.dp, end = 6.dp),
        onClick = pick.open,
        modifier = Modifier.m3MenuAnchor(anchor),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pick.cloud != null) CloudProviderLogo(pick.cloud, size = 18.dp)
            else BrandIcon(makerLogo(pick.name), Icons.Rounded.Smartphone, size = 18.dp)
            Text(
                pick.name,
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
private fun MessageList(chat: Conversation, generating: Boolean, busy: Boolean, width: Dp, actions: MessageActions) {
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
                            generating = generating && last && m.role == ChatRole.ASSISTANT,
                            last = last && !busy,
                            busy = busy,
                            actions = actions,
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
