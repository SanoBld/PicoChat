package com.picochat.app.ui.navigation

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import com.picochat.app.data.store.Prefs
import com.picochat.app.ui.components.closeOpenMenu
import com.picochat.app.ui.screens.home.newChat
import com.picochat.app.util.platformName

/** Closes the open menu, or goes one step back. False when there is nothing to leave. */
internal fun NavController.dismiss(): Boolean = closeOpenMenu() || back()

/**
 * Keyboard shortcuts of the whole app, pages above the tabs included:
 *  - Alt+Left (Cmd+[ on a Mac): one step back, like Escape, which [PlatformPredictiveBackHandler] receives;
 *  - Ctrl or Cmd with N: new chat, B: the list of chats (with Shift: the menu), 1 to 5: the tabs, M: the models, comma: the settings.
 *
 * They only get the keys that the field being typed in did not use, and none while a dialog is open.
 */
private fun NavController.onShortcut(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.isAltPressed) return event.key == Key.DirectionLeft && !event.isCtrlPressed && dismiss()
    if (!event.isCtrlPressed && !event.isMetaPressed) return false
    when (event.key) {
        Key.LeftBracket -> return event.isMetaPressed && dismiss()
        Key.N -> newChat()
        Key.B -> (if (event.isShiftPressed) Prefs.railCollapsed else Prefs.chatListCollapsed).let { it.set(!it.value) }
        Key.M -> selectTab(AppTab.Models)
        Key.Comma -> selectTab(AppTab.Settings)
        else -> selectTab(AppTab.shown(twoPane).getOrNull(DIGITS.indexOf(event.key)) ?: return false)
    }
    return true
}

private val DIGITS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five)

@Composable
internal fun Modifier.appShortcuts(nav: NavController): Modifier {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        // Keys only arrive where the focus is. When a click or a closed page leaves it nowhere, the app takes it back.
        // Android moves the focus by itself: there it is only asked for once.
        // Some platforms refuse focus before the first layout. The shortcuts then wait for a click.
        if (!focused && (platformName != "android" || !asked)) runCatching { focus.requestFocus() }
        asked = true
    }
    return onKeyEvent(nav::onShortcut).onFocusChanged { focused = it.hasFocus }.focusRequester(focus).focusable()
}
