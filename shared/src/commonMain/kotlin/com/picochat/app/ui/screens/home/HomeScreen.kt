package com.picochat.app.ui.screens.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.PlatformBackHandler
import com.picochat.app.ui.screens.chat.ChatScreen
import com.picochat.app.ui.screens.models.ModelsScreen
import com.picochat.app.ui.screens.settings.SettingsScreen
import com.picochat.app.ui.theme.PicoMotion

enum class Dest(val labelKey: String, val icon: ImageVector) {
    CHATS("nav_chats", Icons.Default.Forum),
    MODELS("nav_models", Icons.Default.Storage),
    SETTINGS("nav_settings", Icons.Default.Settings),
}

/**
 * Adaptive Material navigation:
 *  - phones: navigation bar at the bottom, a chat opens full screen (back gesture returns to the list);
 *  - tablets / small windows: navigation rail on the side;
 *  - wide windows (>= 840 dp): rail + list of chats + open chat side by side.
 */
@Composable
fun HomeScreen() {
    var dest by remember { mutableStateOf(Dest.CHATS) }
    var chatId by remember { mutableStateOf<String?>(null) }
    var inChat by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val railLayout = maxWidth >= 600.dp
        val twoPane = maxWidth >= 840.dp
        // on one-pane layouts a chat replaces the list
        val chatFullScreen = dest == Dest.CHATS && inChat && !twoPane

        PlatformBackHandler(enabled = chatFullScreen) { inChat = false }

        val openChat: (String) -> Unit = { chatId = it; inChat = true }
        val newChat: () -> Unit = { chatId = null; inChat = true; dest = Dest.CHATS }

        val content: @Composable () -> Unit = {
            val screen = when {
                dest != Dest.CHATS -> dest.name
                twoPane -> "TWO_PANE"
                inChat -> "CHAT"
                else -> "LIST"
            }
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    when {
                        targetState == "CHAT" ->
                            (fadeIn(PicoMotion.effects()) + slideInHorizontally(animationSpec = PicoMotion.spatial()) { it / 5 }) togetherWith
                                fadeOut(PicoMotion.effects())
                        initialState == "CHAT" ->
                            fadeIn(PicoMotion.effects()) togetherWith
                                (fadeOut(PicoMotion.effects()) + slideOutHorizontally(animationSpec = PicoMotion.spatial()) { it / 5 })
                        else ->
                            (fadeIn(PicoMotion.effects()) + scaleIn(animationSpec = PicoMotion.spatial(), initialScale = 0.96f)) togetherWith
                                fadeOut(PicoMotion.effects())
                    }
                },
                label = "screen",
            ) { s ->
                when (s) {
                    "TWO_PANE" -> Row(Modifier.fillMaxSize()) {
                        ChatListScreen(chatId, openChat, newChat, Modifier.width(380.dp).fillMaxHeight())
                        Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                            ChatScreen(chatId, onBack = null, onOpenModels = { dest = Dest.MODELS }, onChatCreated = { chatId = it })
                        }
                    }
                    "CHAT" -> ChatScreen(
                        chatId,
                        onBack = { inChat = false },
                        onOpenModels = { dest = Dest.MODELS },
                        onChatCreated = { chatId = it },
                    )
                    "LIST" -> ChatListScreen(chatId, openChat, newChat)
                    Dest.MODELS.name -> ModelsScreen()
                    else -> SettingsScreen()
                }
            }
        }

        if (railLayout) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    header = {
                        FloatingActionButton(
                            onClick = newChat,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = MaterialTheme.shapes.large,
                        ) { Icon(Icons.Default.Edit, contentDescription = tr("new_chat")) }
                    },
                ) {
                    Dest.entries.forEach { d ->
                        NavigationRailItem(
                            selected = dest == d,
                            onClick = { dest = d; if (d == Dest.CHATS) inChat = false },
                            icon = { Icon(d.icon, contentDescription = null) },
                            label = { Text(tr(d.labelKey)) },
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { content() }
                if (!chatFullScreen) {
                    NavigationBar {
                        Dest.entries.forEach { d ->
                            NavigationBarItem(
                                selected = dest == d,
                                onClick = { dest = d; if (d == Dest.CHATS) inChat = false },
                                icon = { Icon(d.icon, contentDescription = null) },
                                label = { Text(tr(d.labelKey)) },
                            )
                        }
                    }
                }
            }
        }
    }
}
