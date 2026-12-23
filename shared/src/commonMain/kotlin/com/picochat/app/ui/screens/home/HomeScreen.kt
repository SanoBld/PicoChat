package com.picochat.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.picochat.app.data.store.ChatStore
import com.picochat.app.domain.AppServices
import com.picochat.app.ui.navigation.AppTab
import com.picochat.app.ui.navigation.LocalBottomBarSpace
import com.picochat.app.ui.navigation.LocalTwoPane
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.chat.ChatDrafts
import com.picochat.app.ui.screens.chat.ChatScreen
import com.picochat.app.ui.screens.chat.ChatStart

private val LIST_WIDTH = 360.dp

/** Space between the panel of the list and the panel of the chat, the same as around them. */
private val PANE_GAP = 8.dp
private val PANE_SHAPE = RoundedCornerShape(28.dp)

/** What the main page shows: the chat [chatId], or a new one when it is null. */
@Stable
class HomeState(chat: MutableState<String?> = mutableStateOf(null)) {
    var chatId by chat
        private set
    internal var start by mutableStateOf<ChatStart?>(null)
        private set

    internal fun open(id: String?, with: ChatStart? = null) {
        if (!with?.draft.isNullOrEmpty()) ChatDrafts[id] = with.draft
        chatId = id
        start = with
    }

    /** The new chat has got its first message: the page goes on with it. */
    internal fun created(id: String) {
        chatId = id
    }
}

/**
 * The main page: a new chat, ready to be typed in. Wide windows list the chats in a panel of their own on the
 * left, phones have a tab for them.
 */
@Composable
fun HomeScreen() {
    val nav = currentNav()
    val home = nav.home
    val chats by ChatStore.chats.collectAsState()
    // The open chat was deleted, here or on another device
    LaunchedEffect(chats, home.chatId, AppServices.ready) {
        val id = home.chatId
        if (AppServices.ready && id != null && chats.none { it.id == id }) home.open(null)
    }

    if (LocalTwoPane.current) {
        val scheme = MaterialTheme.colorScheme
        Row(Modifier.fillMaxSize().background(scheme.surfaceContainer), horizontalArrangement = Arrangement.spacedBy(PANE_GAP)) {
            Box(Modifier.width(LIST_WIDTH).fillMaxHeight().clip(PANE_SHAPE).background(scheme.surface)) {
                ChatListScreen(selectedId = home.chatId, onOpen = { home.open(it) }, onNew = { nav.newChat() })
            }
            Box(Modifier.weight(1f).fillMaxHeight().clip(PANE_SHAPE)) { HomeChat(nav, onBack = null) }
        }
    } else {
        val bar = LocalBottomBarSpace.current
        Box(Modifier.fillMaxSize().padding(bottom = bar).consumeWindowInsets(PaddingValues(bottom = bar))) {
            HomeChat(nav, onBack = if (home.chatId != null) ({ nav.newChat() }) else null)
        }
    }
}

@Composable
private fun HomeChat(nav: NavController, onBack: (() -> Unit)?) {
    val home = nav.home
    key(home.start) {
        ChatScreen(
            chatId = home.chatId,
            onBack = onBack,
            onOpenModels = { nav.selectTab(AppTab.Models) },
            onChatCreated = { home.created(it) },
            onOpenChat = { nav.showChat(it) },
            start = home.start,
        )
    }
}

/** Brings the main page to the front with a new chat. */
fun NavController.newChat(start: ChatStart? = null) {
    selectTab(AppTab.Home)
    home.open(null, start)
}

/** Shows a chat of the list: next to it on wide windows, as a page above the tabs on phones. */
fun NavController.showChat(id: String) {
    if (twoPane) {
        selectTab(AppTab.Home)
        home.open(id)
    } else {
        openChat(id)
    }
}

/** Opens a chat as a page above the tabs. */
private fun NavController.openChat(id: String) = push("chat") { nav ->
    var current by rememberSaveable { mutableStateOf<String?>(id) }
    ChatScreen(
        chatId = current,
        onBack = { nav.pop() },
        onOpenModels = { nav.selectTab(AppTab.Models) },
        onChatCreated = { current = it },
        onOpenChat = { current = it },
    )
}
