package com.picochat.app.ui.screens.home

import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.Prefs
import androidx.compose.runtime.collectAsState
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchActions
import com.picochat.app.ui.navigation.AppTab
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.chat.ChatScreen
import com.picochat.app.ui.screens.chat.ChatStart

private val TWO_PANE_WIDTH = 840.dp
private val LIST_WIDTH = 380.dp

/** The Chats tab: the list alone on phones, the list and the open chat side by side on wide windows. */
@Composable
fun HomeScreen() {
    val nav = currentNav()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var start by remember { mutableStateOf<ChatStart?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= TWO_PANE_WIDTH

        fun open(id: String?, with: ChatStart? = null) {
            if (wide) {
                selected = id
                start = with
            } else {
                nav.openChat(id, with)
            }
        }

        // Launcher shortcut, "Share" menu, assistant card, Ctrl+N. AppNavigation has brought this tab to the front.
        val action by LaunchActions.pending.collectAsState()
        LaunchedEffect(action) {
            val a = action ?: return@LaunchedEffect
            LaunchActions.consume()
            when (a) {
                LaunchAction.NewChat -> open(null)
                LaunchAction.Voice -> open(null, ChatStart(dictate = true))
                LaunchAction.Web -> {
                    Prefs.webSearch.set(true)
                    open(null)
                }
                is LaunchAction.Draft -> open(null, ChatStart(draft = a.text))
                is LaunchAction.OpenChat -> open(a.chatId)
            }
        }

        if (wide) {
            Row(Modifier.fillMaxSize()) {
                ChatListScreen(
                    selectedId = selected,
                    onOpen = { open(it) },
                    onNew = { open(null) },
                    modifier = Modifier.width(LIST_WIDTH).fillMaxHeight(),
                )
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    key(start) {
                        ChatScreen(
                            chatId = selected,
                            onBack = null,
                            onOpenModels = { nav.selectTab(AppTab.Models) },
                            onChatCreated = { selected = it },
                            onOpenChat = { open(it) },
                            start = start,
                        )
                    }
                }
            }
        } else {
            ChatListScreen(selectedId = null, onOpen = { open(it) }, onNew = { open(null) })
        }
    }
}

/** Opens a chat as a page above the tabs. A null [id] starts a new one. */
fun NavController.openChat(id: String?, start: ChatStart? = null) = push("chat") { nav ->
    var current by rememberSaveable { mutableStateOf(id) }
    ChatScreen(
        chatId = current,
        onBack = { nav.pop() },
        onOpenModels = { nav.selectTab(AppTab.Models) },
        onChatCreated = { current = it },
        onOpenChat = { current = it },
        start = start,
    )
}
