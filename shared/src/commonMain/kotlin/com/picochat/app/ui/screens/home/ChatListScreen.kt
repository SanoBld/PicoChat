package com.picochat.app.ui.screens.home

import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.picochat.app.ui.components.M3ShapedBox
import com.picochat.app.ui.components.m3MenuAnchor
import com.picochat.app.ui.components.showM3Menu
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The list of chats: title, search, one connected group of rows, and the button for a new chat. */
@Composable
fun ChatListScreen(
    selectedId: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val chats by ChatStore.chats.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Conversation?>(null) }
    var toRename by remember { mutableStateOf<Conversation?>(null) }
    val shown = remember(chats, query) { ChatStore.search(query).sortedByDescending { it.pinned } }
    val barSpace = LocalBottomBarSpace.current

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Text(
                tr("nav_chats"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.primary,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
            )
            M3SearchField(hint = tr("search_chats"), onChanged = { query = it }, initial = query)
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(bottom = barSpace + 72.dp), contentAlignment = Alignment.Center) {
                    M3EmptyState(Icons.Rounded.Forum, tr(if (query.isEmpty()) "chats_empty" else "no_results"))
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = barSpace + 104.dp),
                ) {
                    itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
                        ChatRow(
                            chat = c,
                            index = i,
                            count = shown.size,
                            selected = c.id == selectedId,
                            onOpen = { onOpen(c.id) },
                            onRename = { toRename = c },
                            onDelete = { toDelete = c },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
        NewChatButton(onNew, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = barSpace + 20.dp))
    }

    toRename?.let { RenameDialog(it) { toRename = null } }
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

/** Pill that squares off while it is pressed. */
@Composable
private fun NewChatButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    M3MorphSurface(
        rest = M3Corners.all(28.dp),
        pressed = M3Corners.all(16.dp),
        color = scheme.primaryContainer,
        height = 56.dp,
        padding = PaddingValues(horizontal = 20.dp),
        haptic = M3Haptic.Light,
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Edit, contentDescription = null, tint = scheme.onPrimaryContainer)
            Spacer(Modifier.width(12.dp))
            Text(
                tr("new_chat"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ChatRow(
    chat: Conversation,
    index: Int,
    count: Int,
    selected: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val anchor = remember { M3MenuAnchor() }
    val title = chat.title.ifBlank { tr("new_chat") }
    val preview = remember(chat) { chat.messages.lastOrNull { it.text.isNotBlank() }?.text.orEmpty().let { MarkdownParser.plain(it.take(400)) }.replace('\n', ' ') }

    fun menu() = showM3Menu(
        listOf(
            listOf(
                M3MenuItem(tr(if (chat.pinned) "chat_unpin" else "chat_pin"), icon = Icons.Rounded.PushPin, onTap = { ChatStore.setPinned(chat.id, !chat.pinned) }),
                M3MenuItem(tr("rename"), icon = Icons.Rounded.Edit, onTap = onRename),
                M3MenuItem(tr("export"), icon = Icons.Rounded.IosShare, onTap = { scope.launch { BackupManager.exportChat(chat) } }),
                M3MenuItem(tr("import"), icon = Icons.Rounded.Download, onTap = { scope.launch { importChat() } }),
            ),
            listOf(M3MenuItem(tr("delete"), icon = Icons.Rounded.DeleteOutline, destructive = true, onTap = onDelete)),
        ),
        anchor = anchor.rect,
    )

    M3SegmentTile(index, count, modifier, selected = selected) {
        Row(
            Modifier.fillMaxWidth()
                .m3Clickable(onClick = onOpen, onLongClick = { menu() }, captureOrigin = true)
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            M3ShapedBox(seed = chat.id, size = 48.dp) {
                Box(Modifier.fillMaxSize().background(scheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                    Text(
                        title.first().uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onTertiaryContainer,
                    )
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview.isNotEmpty()) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (chat.pinned) Icon(Icons.Rounded.PushPin, contentDescription = tr("chat_pin"), tint = scheme.primary, modifier = Modifier.size(18.dp))
            IconButton(onClick = { menu() }, modifier = Modifier.m3MenuAnchor(anchor)) {
                Icon(Icons.Rounded.MoreVert, contentDescription = tr("more"), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

/** Reads a chat file and says how it went. Nothing is said when the person cancels. */
private suspend fun importChat() {
    try {
        if (BackupManager.importFile() != null) M3Overlay.toast(tr("imported"))
    } catch (_: BackupManager.InvalidFile) {
        M3Overlay.toast(tr("import_failed"))
    }
}
