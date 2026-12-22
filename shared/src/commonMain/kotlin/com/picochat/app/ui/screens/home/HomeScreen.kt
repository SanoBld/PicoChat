package com.picochat.app.ui.screens.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.ui.navigation.AppTab
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.chat.ChatScreen

private val TWO_PANE_WIDTH = 840.dp
private val LIST_WIDTH = 380.dp

/** The Chats tab: the list alone on phones, the list and the open chat side by side on wide windows. */
@Composable
fun HomeScreen() {
    val nav = currentNav()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= TWO_PANE_WIDTH) {
            Row(Modifier.fillMaxSize()) {
                ChatListScreen(
                    selectedId = selected,
                    onOpen = { selected = it },
                    onNew = { selected = null },
                    modifier = Modifier.width(LIST_WIDTH).fillMaxHeight(),
                )
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    ChatScreen(
                        chatId = selected,
                        onBack = null,
                        onOpenModels = { nav.selectTab(AppTab.Models) },
                        onChatCreated = { selected = it },
                    )
                }
            }
        } else {
            ChatListScreen(selectedId = null, onOpen = { nav.openChat(it) }, onNew = { nav.openChat(null) })
        }
    }
}

/** Opens a chat as a page above the tabs. A null [id] starts a new one. */
fun NavController.openChat(id: String?) = push("chat") { nav ->
    var current by rememberSaveable { mutableStateOf(id) }
    ChatScreen(
        chatId = current,
        onBack = { nav.pop() },
        onOpenModels = { nav.selectTab(AppTab.Models) },
        onChatCreated = { current = it },
    )
}
