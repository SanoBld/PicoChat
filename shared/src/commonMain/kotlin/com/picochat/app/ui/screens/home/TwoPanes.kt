package com.picochat.app.ui.screens.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picochat.app.data.model.Conversation
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.theme.AppTooltip
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.m3Clickable

/** Bounds of the width of the list of chats, in dp. */
internal const val CHAT_LIST_MIN_WIDTH = 220
internal const val CHAT_LIST_MAX_WIDTH = 420

/** The list reduced to a thin column. */
private val STRIP_WIDTH = 64.dp

/** Room the open chat keeps, whatever width was chosen for the list. */
private val CHAT_MIN_WIDTH = 440.dp

/** Dragged this far under the narrowest width, the list is reduced. */
private const val COLLAPSE_DRAG = 80

/** Space between the panel of the list and the panel of the chat, the same as around them. */
private val PANE_GAP = 8.dp
private val PANE_SHAPE = RoundedCornerShape(28.dp)

/**
 * The list of chats beside the open one. The list can be reduced, to a thin column or out of sight
 * (the chat's bar then brings it back), and its edge can be dragged to change its width.
 */
@Composable
internal fun TwoPanes(nav: NavController) {
    val home = nav.home
    val scheme = MaterialTheme.colorScheme
    val collapsed = Prefs.chatListCollapsed.value
    val hidden = collapsed && Prefs.chatListReduced.value == "hidden"
    // The width under the finger, saved once it lets go
    var dragged by remember { mutableStateOf<Float?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surfaceContainer)) {
        val max = (maxWidth - CHAT_MIN_WIDTH).coerceIn(CHAT_LIST_MIN_WIDTH.dp, CHAT_LIST_MAX_WIDTH.dp)
        val open = (dragged ?: Prefs.chatListWidth.value.toFloat()).dp.coerceIn(CHAT_LIST_MIN_WIDTH.dp, max)
        val target = when {
            hidden -> 0.dp
            collapsed -> STRIP_WIDTH
            else -> open
        }
        val width by animateDpAsState(
            target,
            if (dragged != null || LocalReducedMotion.current) snap() else tween(300, easing = M3Motion.Emphasized),
            label = "chatList",
        )
        Row(Modifier.fillMaxSize()) {
            if (width > 0.dp) {
                Box(Modifier.width(width).fillMaxHeight().clip(PANE_SHAPE).background(scheme.surface).clipToBounds()) {
                    // The content keeps its own width while the panel slides, so nothing gets squeezed
                    if (collapsed) {
                        ChatStrip(nav, Modifier.requiredWidth(STRIP_WIDTH))
                    } else {
                        ChatListScreen(
                            selectedId = home.chatId, onOpen = { home.open(it) }, onNew = { nav.newChat() },
                            modifier = Modifier.requiredWidth(open), pane = true,
                            onCollapse = { Prefs.chatListCollapsed.set(true) },
                        )
                    }
                }
            }
            when {
                !collapsed -> ResizeHandle(
                    start = { open.value },
                    onDrag = { dragged = it },
                    onEnd = { raw ->
                        if (raw < CHAT_LIST_MIN_WIDTH - COLLAPSE_DRAG) Prefs.chatListCollapsed.set(true)
                        else Prefs.chatListWidth.set(raw.toInt().coerceIn(CHAT_LIST_MIN_WIDTH, max.value.toInt()))
                        dragged = null
                    },
                )
                !hidden -> Box(Modifier.width(PANE_GAP))
            }
            Box(Modifier.weight(1f).fillMaxHeight().clip(PANE_SHAPE)) {
                HomeChat(
                    nav, onBack = null,
                    onMenu = if (hidden) ({ Prefs.chatListCollapsed.set(false) }) else null,
                    onNew = if (hidden && home.chatId != null) ({ nav.newChat() }) else null,
                )
            }
        }
    }
}

/** The gap between the panels, dragged to change the width of the list. */
@Composable
private fun ResizeHandle(start: () -> Float, onDrag: (Float) -> Unit, onEnd: (Float) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val active by source.collectIsDraggedAsState()
    var width by remember { mutableStateOf(0f) }
    val state = rememberDraggableState { delta ->
        width += delta / density
        onDrag(width)
    }
    val label = tr("panel_list_resize")
    Box(
        Modifier.width(PANE_GAP).fillMaxHeight().hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            .draggable(
                state, Orientation.Horizontal, interactionSource = source,
                onDragStarted = { width = start() },
                onDragStopped = { onEnd(width) },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(4.dp).height(if (active) 64.dp else 40.dp).clip(CircleShape)
                .background(if (active || hover) scheme.primary else scheme.outlineVariant),
        )
    }
}

/** The reduced list: open it again, a new chat, then the chats by their first letter. */
@Composable
private fun ChatStrip(nav: NavController, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val chats by ChatStore.chats.collectAsState()
    val projects by ProjectStore.projects.collectAsState()
    val sorted = remember(chats, projects) { chatSections(outsideProjects(ChatStore.search(""), projects), today()).flatMap { it.second } }
    Column(modifier.fillMaxSize().statusBarsPadding().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppTooltip(tr("panel_list_show")) {
            IconButton(onClick = { Prefs.chatListCollapsed.set(false) }) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = tr("panel_list_show"), tint = scheme.onSurfaceVariant)
            }
        }
        Box(Modifier.padding(vertical = 8.dp)) {
            AppTooltip(tr("new_chat")) { NewChatButton { nav.newChat() } }
        }
        LazyColumn(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(sorted, key = { it.id }) { c -> ChatDot(c, c.id == nav.home.chatId, Modifier.animateItem()) { nav.home.open(c.id) } }
        }
    }
}

@Composable
private fun ChatDot(chat: Conversation, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val title = chat.title.ifBlank { tr("new_chat") }
    AppTooltip(title) {
        Box(
            modifier.size(40.dp).m3Clickable(onClick = onClick, shape = CircleShape).clip(CircleShape)
                .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh)
                .semantics { contentDescription = title },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initial(title),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            )
        }
    }
}

/** First letter of a title, or its first emoji whole. */
internal fun initial(title: String): String {
    val t = title.trimStart()
    return t.take(if (t.firstOrNull()?.isHighSurrogate() == true) 2 else 1).uppercase()
}
