package com.picochat.app.ui.components

import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.picochat.app.AppContainer
import com.picochat.app.ui.theme.AppSnackbarHost
import com.picochat.app.ui.theme.showApp
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.picochat.app.core.M3Haptic
import com.picochat.app.core.rememberHaptics

/**
 * Things that float over the whole app and can be started from anywhere without a context:
 * the bubble menu, the confetti and one shared snackbar. Put [M3OverlayHost] once at the app root.
 */
object M3Overlay {
    val snackbar = SnackbarHostState()

    /**
     * A full-screen layer drawn above every page (profile menu). A Popup stops at the system bars on a phone:
     * this is part of the app window, so its dimmed background covers the whole screen.
     */
    var layer by androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
        internal set

    internal var uriHandler: UriHandler? = null
    internal var clipboard: ClipboardManager? = null

    internal var vibrate: ((M3Haptic) -> Unit)? = null

    /** Shows [message] in the shared snackbar. [haptic] says how something ended (success or error). */
    fun toast(message: String, haptic: M3Haptic? = null) {
        if (haptic != null) vibrate?.invoke(haptic)
        val scope = AppContainer.instanceOrNull?.appScope ?: return
        scope.launch { snackbar.showApp(message) }
    }

    /** A message with one button, to take back what was just done. */
    fun offerUndo(message: String, label: String, undo: () -> Unit) {
        val scope = AppContainer.instanceOrNull?.appScope ?: return
        scope.launch {
            if (snackbar.showApp(message, label, withDismissAction = true) == SnackbarResult.ActionPerformed) undo()
        }
    }

    /** Opens a web address in the browser. */
    fun openUrl(url: String) {
        try {
            uriHandler?.openUri(url)
        } catch (_: Throwable) {
            // No browser to open it: nothing else to do.
        }
    }

    /** Copies text and tells the person with [confirm] when it is given. */
    fun copy(text: String, confirm: String? = null) {
        clipboard?.setText(androidx.compose.ui.text.AnnotatedString(text))
        if (confirm != null) toast(confirm)
    }
}

/** Draws the menu, the confetti and the snackbar. Needs to sit above every page. */
@Composable
fun M3OverlayHost() {
    val uri = LocalUriHandler.current
    val clip = LocalClipboardManager.current
    val haptics = rememberHaptics()
    val uiScope = rememberCoroutineScope()
    SideEffect {
        // Messages can come from background work: the vibration goes through the UI thread
        M3Overlay.vibrate = { type -> uiScope.launch { haptics(type) } }
        M3Overlay.uriHandler = uri
        M3Overlay.clipboard = clip
    }
    Box(Modifier.fillMaxSize()) {
        M3ConfettiLayer()
        AppSnackbarHost(
            M3Overlay.snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
        M3Overlay.layer?.invoke()
        M3MenuLayer()
    }
}
