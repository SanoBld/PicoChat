package com.picochat.app.platform

import com.picochat.app.util.LocalFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the assistant card can ask to the window that shows it (AssistActivity on Android). */
interface AssistHost {
    /** Picture of the screen given by Android (JPEG path), or null. It can arrive after the card is open. */
    val screenshot: StateFlow<String?>

    /** True on the lock screen: no screenshot and no phone data there. */
    val locked: StateFlow<Boolean>

    /** Closes the window at once (play the closing animation before). */
    fun close()

    /** Opens the app on [chatId], after the PIN or fingerprint when the phone is locked. */
    fun openApp(chatId: String? = null)
}

/** Something asked from outside the app: launcher shortcut, "Share" menu, text selection menu, assistant card. */
sealed interface LaunchAction {
    data object NewChat : LaunchAction
    /** New chat, then start the dictation. */
    data object Voice : LaunchAction
    /** New chat with the web search on. */
    data object Web : LaunchAction
    /** New chat with [text] in the message field and [files] attached. Nothing is sent: the person does it. */
    data class Draft(val text: String, val files: List<LocalFile> = emptyList()) : LaunchAction
    data class OpenChat(val chatId: String) : LaunchAction
}

/** The home screen collects [pending], runs the action, then calls [consume]. */
object LaunchActions {
    private val _pending = MutableStateFlow<LaunchAction?>(null)
    val pending: StateFlow<LaunchAction?> = _pending

    fun post(action: LaunchAction) {
        _pending.value = action
    }

    fun consume() {
        _pending.value = null
    }
}
