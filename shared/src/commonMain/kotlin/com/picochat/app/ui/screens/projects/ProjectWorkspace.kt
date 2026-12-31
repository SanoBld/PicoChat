// One project: its chats live here. On wide windows they are listed on the left with the open one beside;
// on a phone the page of the project lists them.
package com.picochat.app.ui.screens.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3BackButton
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.navigation.PlatformBackHandler
import com.picochat.app.ui.screens.chat.ChatDrafts
import com.picochat.app.ui.screens.chat.ChatScreen
import com.picochat.app.ui.screens.chat.ChatStart
import com.picochat.app.ui.screens.home.PaneRow
import com.picochat.app.ui.screens.home.newChatInPage
import com.picochat.app.ui.screens.home.openChatPage
import com.picochat.app.ui.screens.home.rememberChatActions
import com.picochat.app.ui.theme.m3Clickable

/** The chat open beside a project's list on wide windows. [chatId] null = a new one, not written yet. */
@Stable
internal class ProjectView(chatId: String?, val start: ChatStart? = null) {
    var chatId by mutableStateOf(chatId)
}

private fun key(id: String) = "project:$id"

/** Opens a project on its overview, or on one of its chats on a wide window. */
fun NavController.openProject(id: String, chatId: String? = null) {
    menuOpen = false
    if (chatId != null) projectViews[id] = ProjectView(chatId) else projectViews.remove(id)
    if (isOnTop(key(id))) return
    close(key(id))
    push(key(id)) { ProjectWorkspace(it, id) }
}

/** Shows a chat inside its project: beside the project's chats, or as a page above the project on a phone. */
internal fun NavController.showProjectChat(projectId: String, chatId: String) {
    if (twoPane) return openProject(projectId, chatId)
    menuOpen = false
    if (!isOpen(key(projectId))) openProject(projectId)
    openChatPage(chatId)
}

/** A new chat of the project, with the question already written when it comes from the project's page. */
internal fun NavController.startProjectChat(start: ChatStart) {
    if (!twoPane) return newChatInPage(start)
    // Kept in the field if no AI can answer yet
    if (start.draft.isNotEmpty()) ChatDrafts[null] = start.draft
    projectViews[start.projectId] = ProjectView(null, start)
}

@Composable
private fun ProjectWorkspace(nav: NavController, id: String) {
    val projects by ProjectStore.projects.collectAsState()
    val chats by ChatStore.chats.collectAsState()
    val project = projects.firstOrNull { it.id == id }
    LaunchedEffect(project == null) { if (project == null) nav.close(key(id)) }
    if (project == null) return
    if (!nav.twoPane) return ProjectOverview(nav, project, wide = false)

    val scheme = MaterialTheme.colorScheme
    val own = chats.filter { it.projectId == id && it.messages.isNotEmpty() }
    val view = nav.projectViews[id]
    // The open chat was deleted or moved out of the project
    LaunchedEffect(chats, view?.chatId) {
        val open = view?.chatId ?: return@LaunchedEffect
        if (chats.none { it.id == open && it.projectId == id }) nav.projectViews.remove(id)
    }
    PlatformBackHandler(view != null) { nav.projectViews.remove(id) }
    val actions = rememberChatActions()
    val shape = RoundedCornerShape(28.dp)

    Row(Modifier.fillMaxSize().background(scheme.surfaceContainer), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(280.dp).fillMaxHeight().clip(shape).background(scheme.surface).statusBarsPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                M3BackButton({ nav.pop() })
                ProjectBadge(project, 36.dp, Modifier.padding(start = 8.dp))
                Text(
                    project.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            M3LabelButton(
                tr("new_chat"), onClick = { nav.startProjectChat(ChatStart(projectId = id)) }, icon = Icons.Rounded.EditNote,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), expand = true,
            )
            Row(
                Modifier.fillMaxWidth().height(46.dp).m3Clickable(onClick = { nav.projectViews.remove(id) }, shape = RoundedCornerShape(16.dp))
                    .background(if (view == null) scheme.secondaryContainer else scheme.surface).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Dashboard, contentDescription = null, tint = projectColor(project.color))
                Text(tr("proj_overview"), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "${tr("nav_chats")} · ${own.size}", Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant,
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(own.sortedByDescending { it.pinned }, key = { it.id }) { c ->
                    PaneRow(c, c.id == view?.chatId, { nav.projectViews[id] = ProjectView(c.id) }, actions, Modifier.animateItem())
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clip(shape).background(scheme.surface)) {
            if (view == null) {
                ProjectOverview(nav, project, wide = true)
            } else {
                key(view) {
                    ChatScreen(
                        chatId = view.chatId,
                        onBack = null,
                        onOpenModels = { nav.selectTab(com.picochat.app.ui.navigation.AppTab.Models) },
                        onChatCreated = { view.chatId = it },
                        onOpenChat = { nav.projectViews[id] = ProjectView(it) },
                        start = view.start ?: ChatStart(projectId = id),
                        inProject = true,
                    )
                }
            }
        }
    }
    actions.Dialogs()
}
