package com.picochat.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import com.picochat.app.ui.components.M3Corners
import com.picochat.app.ui.components.M3MorphSurface
import com.picochat.app.ui.components.M3PressRow
import com.picochat.app.ui.navigation.LocalChatMenu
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

private val LIST_WIDTH = 300.dp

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
 * left, phones have a side menu and a tab for them.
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
                ChatListScreen(selectedId = home.chatId, onOpen = { home.open(it) }, onNew = { nav.newChat() }, pane = true)
            }
            Box(Modifier.weight(1f).fillMaxHeight().clip(PANE_SHAPE)) { HomeChat(nav, onBack = null) }
        }
    } else if (LocalChatMenu.current) {
        val menu = rememberDrawerState(DrawerValue.Closed)
        LaunchedEffect(nav.menuOpen) { if (nav.menuOpen) menu.open() else menu.close() }
        // A finger opens and closes it too
        LaunchedEffect(menu) {
            snapshotFlow { menu.isAnimationRunning to menu.currentValue }.collect { (moving, value) -> if (!moving) nav.menuOpen = value == DrawerValue.Open }
        }
        val focus = LocalFocusManager.current
        LaunchedEffect(menu.targetValue) { if (menu.targetValue == DrawerValue.Open) focus.clearFocus() }
        ModalNavigationDrawer(
            drawerContent = { ChatMenuDrawer(nav, menu) },
            drawerState = menu,
        ) {
            HomeChat(
                nav, onBack = null,
                onMenu = { nav.menuOpen = true },
                onNew = if (home.chatId != null) ({ nav.newChat() }) else null,
            )
        }
    } else {
        val bar = LocalBottomBarSpace.current
        Box(Modifier.fillMaxSize().padding(bottom = bar).consumeWindowInsets(PaddingValues(bottom = bar))) {
            HomeChat(nav, onBack = if (home.chatId != null) ({ nav.newChat() }) else null)
        }
    }
}

/** The side menu of a phone: a new chat, the chats, and the other tabs at the bottom. */
@Composable
private fun ChatMenuDrawer(nav: NavController, state: DrawerState) {
    val scheme = MaterialTheme.colorScheme
    ModalDrawerSheet(
        drawerState = state,
        modifier = Modifier.width(320.dp),
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        drawerContainerColor = scheme.surfaceContainerLow,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Box(Modifier.weight(1f)) {
            ChatListScreen(
                selectedId = nav.home.chatId,
                onOpen = { nav.showChat(it) },
                onNew = { nav.newChat() },
                pane = true,
            )
        }
        M3PressRow(Modifier.navigationBarsPadding().padding(12.dp), spacing = 4.dp) {
            for (tab in listOf(AppTab.Models, AppTab.Memory, AppTab.Settings)) {
                M3MorphSurface(
                    rest = M3Corners.all(20.dp),
                    pressed = M3Corners.all(12.dp),
                    color = scheme.surfaceContainerHigh,
                    height = 60.dp,
                    onClick = { nav.selectTab(tab) },
                    modifier = Modifier.weight(1f),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(tab.outlined, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        Text(
                            tab.label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeChat(nav: NavController, onBack: (() -> Unit)?, onMenu: (() -> Unit)? = null, onNew: (() -> Unit)? = null) {
    val home = nav.home
    key(home.start) {
        ChatScreen(
            chatId = home.chatId,
            onBack = onBack,
            onMenu = onMenu,
            onNew = onNew,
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

/**
 * Shows a chat. The main page does it, except for a chat picked in another tab or page on a phone: it then rises
 * above that page, and back returns there. Both look the same, without the tab bar.
 */
fun NavController.showChat(id: String) {
    if (twoPane || (selectedTab == AppTab.Home && !canPop)) {
        selectTab(AppTab.Home)
        home.open(id)
    } else {
        openChat(id)
    }
}

/** A new chat as a page above the current one: back returns to the project it was started from. */
internal fun NavController.newChatInPage(start: ChatStart) {
    var created by mutableStateOf<String?>(null)
    start.draft.takeIf { it.isNotEmpty() }?.let { ChatDrafts[null] = it }
    push("chat:new:${start.projectId}") { nav ->
        ChatScreen(
            chatId = created,
            onBack = { nav.pop() },
            onOpenModels = { nav.selectTab(AppTab.Models) },
            onChatCreated = { created = it },
            onOpenChat = { nav.showChat(it) },
            start = start,
        )
    }
}

/** Opens a chat as a page above the tabs. */
private fun NavController.openChat(id: String) = push("chat:$id") { nav ->
    val chats by ChatStore.chats.collectAsState()
    LaunchedEffect(chats) { if (AppServices.ready && chats.none { it.id == id }) nav.close("chat:$id") }
    ChatScreen(
        chatId = id,
        onBack = { nav.pop() },
        onNew = { nav.newChat() },
        onOpenModels = { nav.selectTab(AppTab.Models) },
        onChatCreated = { },
        onOpenChat = { nav.showChat(it) },
    )
}
