package com.picochat.app.ui.screens.home

import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.runtime.Stable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import com.picochat.app.util.isoToMillis
import com.picochat.app.util.nowMillis
import com.picochat.app.util.platformName
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.core.M3Haptic
import com.picochat.app.data.backup.BackupManager
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.data.store.Project
import com.picochat.app.ui.screens.projects.ProjectBadge
import com.picochat.app.ui.screens.projects.openProject
import com.picochat.app.ui.screens.projects.togglePin
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.key
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.projects.openProjects
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3DialogButtons
import com.picochat.app.ui.components.M3EmptyState
import com.picochat.app.ui.components.M3MenuAnchor
import com.picochat.app.ui.components.M3MenuItem
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.components.M3SearchField
import com.picochat.app.ui.components.M3SegmentTile
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The menu of a chat, the same in the lists and in the chat itself. Its dialogs are drawn by [Dialogs]. */
@Stable
internal class ChatActions(private val scope: CoroutineScope) {
    private var toDelete by mutableStateOf<Conversation?>(null)
    private var toRename by mutableStateOf<Conversation?>(null)
    private var toMove by mutableStateOf<Conversation?>(null)

    fun keep(chat: Conversation): List<M3MenuItem> = listOf(
        M3MenuItem(tr(if (chat.pinned) "chat_unpin" else "chat_pin"), icon = Icons.Rounded.PushPin, onTap = { ChatStore.setPinned(chat.id, !chat.pinned) }),
        M3MenuItem(tr("rename"), icon = Icons.Rounded.Edit, onTap = { toRename = chat }),
        M3MenuItem(tr("proj_move"), icon = Icons.Rounded.FolderOpen, onTap = { toMove = chat }),
    )

    fun files(chat: Conversation): List<M3MenuItem> = listOf(
        M3MenuItem(tr("export"), icon = Icons.Rounded.IosShare, onTap = { scope.launch { BackupManager.exportChat(chat) } }),
        M3MenuItem(tr("import"), icon = Icons.Rounded.Download, onTap = { scope.launch { importChat() } }),
    )

    fun remove(chat: Conversation): List<M3MenuItem> =
        listOf(M3MenuItem(tr("delete"), icon = Icons.Rounded.DeleteOutline, destructive = true, onTap = { toDelete = chat }))

    @Composable
    fun Dialogs() {
        toRename?.let { RenameDialog(it) { toRename = null } }
        toMove?.let { MoveDialog(it) { toMove = null } }
        toDelete?.let { c ->
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text(tr("delete_chat_q")) },
                text = { Text(tr("delete_chat_body")) },
                confirmButton = {
                    M3DialogButtons(
                        dismissLabel = tr("cancel"),
                        onDismiss = { toDelete = null },
                        confirmLabel = tr("delete"),
                        destructive = true,
                        onConfirm = {
                            ChatStore.delete(c.id)
                            toDelete = null
                        },
                    )
                },
            )
        }
    }
}

@Composable
internal fun rememberChatActions(): ChatActions {
    val scope = rememberCoroutineScope()
    return remember { ChatActions(scope) }
}

/** The chats of the main list: those of a project are listed in their project. */
internal fun outsideProjects(chats: List<Conversation>, projects: List<Project>): List<Conversation> {
    val ids = projects.mapTo(HashSet()) { it.id }
    return chats.filterNot { it.projectId in ids }
}

/** The chats under the headings of the list: the pinned ones, then by day. The headings are keys of the texts. */
internal fun chatSections(chats: List<Conversation>, today: LocalDate): List<Pair<String, List<Conversation>>> = chats.groupBy { c ->
    val days = localDate(isoToMillis(c.updatedAt)).daysUntil(today)
    when {
        c.pinned -> "chats_pinned"
        days <= 0 -> "chats_today"
        days == 1 -> "chats_yesterday"
        days <= 7 -> "chats_week"
        else -> "chats_older"
    }
}.toList().sortedBy { SECTIONS.indexOf(it.first) }

private val SECTIONS = listOf("chats_pinned", "chats_today", "chats_yesterday", "chats_week", "chats_older")

/** The day it is here, to group the chats. */
internal fun today(): LocalDate = localDate(nowMillis())

private fun localDate(ms: Long): LocalDate = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.currentSystemDefault()).date

/**
 * The chats: title and new chat, search, then the chats by day.
 *
 * [pane]: next to the open chat, or in the side menu of a phone. Only the titles then, without cards.
 * [onCollapse] reduces the panel, where it can be.
 */
@Composable
fun ChatListScreen(
    selectedId: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
    pane: Boolean = false,
    onCollapse: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val chats by ChatStore.chats.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val projects by ProjectStore.projects.collectAsState()
    val sections = remember(chats, query, projects) {
        // A chat opened but never used (voice mode closed at once, for example) is not worth a line.
        val used = ChatStore.search(query).filter { it.messages.isNotEmpty() || !it.instructions.isNullOrEmpty() }
        chatSections(outsideProjects(used, projects), localDate(nowMillis()))
    }
    val actions = rememberChatActions()
    val barSpace = LocalBottomBarSpace.current
    val side = if (pane) 12.dp else 16.dp

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = side, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("nav_chats"),
                style = if (pane) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (onCollapse != null) {
                AppTooltip(tr("panel_list_reduce")) {
                    IconButton(onClick = onCollapse) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = tr("panel_list_reduce"), tint = scheme.onSurfaceVariant)
                    }
                }
            }
            NewChatButton(onNew)
        }
        M3SearchField(
            hint = tr("search_chats"), onChanged = { query = it }, initial = query,
            padding = PaddingValues(start = side, end = side, top = 10.dp, bottom = 4.dp),
        )
        ProjectsRow(side)
        if (sections.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(bottom = barSpace), contentAlignment = Alignment.Center) {
                M3EmptyState(Icons.Rounded.Forum, tr(if (query.isEmpty()) "chats_empty" else "no_results"))
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, bottom = barSpace + 16.dp)) {
                for ((title, list) in sections) {
                    item(key = title) {
                        Text(
                            tr(title), Modifier.animateItem().padding(start = 8.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant,
                        )
                    }
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        val open = { onOpen(c.id) }
                        if (pane) PaneRow(c, c.id == selectedId, open, actions, Modifier.animateItem())
                        else M3SegmentTile(i, list.size, Modifier.animateItem(), selected = c.id == selectedId) { ChatRow(c, open, actions) }
                    }
                }
            }
        }
    }
    actions.Dialogs()
}

/** The way to the projects, above the chats, with the pinned ones right under it. */
@Composable
private fun ProjectsRow(side: Dp) {
    val scheme = MaterialTheme.colorScheme
    val nav = currentNav()
    val projects by ProjectStore.projects.collectAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = side).height(46.dp)
            .m3Clickable(onClick = { nav.openProjects() }, shape = RoundedCornerShape(16.dp)).padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
        Text(tr("proj_title"), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (projects.isNotEmpty()) Text("${projects.count { !it.archived }}", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
    }
    // A long list of pinned projects must leave room for the chats
    Column(Modifier.heightIn(max = 184.dp).verticalScroll(rememberScrollState())) {
        for (project in projects.filter { it.pinned && !it.archived }) {
            key(project.id) {
                val anchor = remember { M3MenuAnchor() }
                fun menu() = showM3Menu(
                    listOf(listOf(M3MenuItem(tr("chat_unpin"), icon = Icons.Rounded.PushPin, onTap = { togglePin(project.id) }))),
                    anchor = anchor.rect,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = side).height(44.dp).m3MenuAnchor(anchor)
                        .m3Clickable(onClick = { nav.openProject(project.id) }, onLongClick = { menu() }, shape = RoundedCornerShape(16.dp))
                        .padding(start = 10.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProjectBadge(project, 26.dp)
                    Text(project.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.PushPin, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/** Puts a chat in a project, or takes it out. */
@Composable
private fun MoveDialog(chat: Conversation, onDismiss: () -> Unit) {
    val projects by ProjectStore.projects.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("proj_move")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val choices = projects.filter { !it.archived || it.id == chat.projectId }.map { it.id to "${it.icon}  ${it.name}" }
                if (choices.isEmpty()) Text(tr("proj_none_yet"))
                else for ((id, label) in listOf("" to tr("proj_none")) + choices) {
                    Row(
                        Modifier.fillMaxWidth().m3Clickable(
                            onClick = {
                                ChatStore.update(chat.id) { it.copy(projectId = id) }
                                onDismiss()
                            },
                            shape = RoundedCornerShape(16.dp),
                        ).padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (id == chat.projectId) Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = { M3DialogButtons(tr("cancel"), onDismiss, null, {}) },
    )
}

@Composable
private fun RenameDialog(chat: Conversation, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(chat.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("rename")) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            M3DialogButtons(
                dismissLabel = tr("cancel"),
                onDismiss = onDismiss,
                confirmLabel = tr("save"),
                confirmEnabled = title.isNotBlank(),
                onConfirm = {
                    ChatStore.rename(chat.id, title.trim())
                    onDismiss()
                },
            )
        },
    )
}

/** Round button that squares off while it is pressed. */
@Composable
internal fun NewChatButton(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    M3MorphSurface(
        rest = M3Corners.all(22.dp),
        pressed = M3Corners.all(12.dp),
        color = scheme.primaryContainer,
        height = 44.dp,
        haptic = M3Haptic.Light,
        onClick = onClick,
        modifier = Modifier.width(44.dp),
    ) { Icon(Icons.Rounded.EditNote, contentDescription = tr("new_chat"), tint = scheme.onPrimaryContainer) }
}

/** A chat next to the open one: its title only. Its menu shows under the pointer, and always on a phone. */
@Composable
internal fun PaneRow(chat: Conversation, selected: Boolean, onOpen: () -> Unit, actions: ChatActions, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val anchor = remember { M3MenuAnchor() }
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(16.dp)
    val menu = { showM3Menu(listOf(actions.keep(chat), actions.files(chat), actions.remove(chat)), anchor = anchor.rect) }
    Row(
        modifier.fillMaxWidth().height(46.dp).hoverable(source)
            .m3Clickable(onClick = onOpen, onLongClick = menu, shape = shape)
            .background(if (selected) scheme.secondaryContainer else Color.Transparent).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            chat.title.ifBlank { tr("new_chat") }, Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        MoreButton(menu, anchor, Modifier.alpha(if (hover || selected || platformName != "desktop") 1f else 0f))
    }
}

@Composable
private fun MoreButton(onClick: () -> Unit, anchor: M3MenuAnchor, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.m3MenuAnchor(anchor)) {
        Icon(Icons.Rounded.MoreVert, contentDescription = tr("more"), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
    }
}

/** A chat of the full page: its title and one line of its last message. */
@Composable
private fun ChatRow(chat: Conversation, onOpen: () -> Unit, actions: ChatActions) {
    val scheme = MaterialTheme.colorScheme
    val anchor = remember { M3MenuAnchor() }
    val preview = remember(chat) { chat.messages.lastOrNull { it.text.isNotBlank() }?.text.orEmpty().let { MarkdownParser.plain(it.take(400)) }.replace('\n', ' ') }
    val menu = { showM3Menu(listOf(actions.keep(chat), actions.files(chat), actions.remove(chat)), anchor = anchor.rect) }
    Row(
        Modifier.fillMaxWidth().m3Clickable(onClick = onOpen, onLongClick = menu, captureOrigin = true)
            .padding(start = 18.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                chat.title.ifBlank { tr("new_chat") }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (preview.isNotEmpty()) {
                Text(preview, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        MoreButton(menu, anchor)
    }
}

/** Reads a chat file and says how it went. Nothing is said when the person cancels. */
private suspend fun importChat() {
    try {
        if (BackupManager.importFile() != null) M3Overlay.toast(tr("imported"), M3Haptic.Success)
    } catch (_: BackupManager.InvalidFile) {
        M3Overlay.toast(tr("import_failed"), M3Haptic.Error)
    }
}
