package com.picochat.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.picochat.app.AppBootstrap
import com.picochat.app.core.LocaleManager
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.collectAsState
import com.picochat.app.domain.ModelManager
import com.picochat.app.ui.components.M3OverlayHost
import com.picochat.app.ui.navigation.AppNavigation
import com.picochat.app.ui.theme.PicoChatTheme
import com.picochat.app.ui.theme.dismissFocusOnOutsideTouch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Root of the app on every platform. The whole tree is rebuilt when the language changes.
 *
 * [frame] lets a platform put something around the app inside the theme (the desktop title bar).
 */
@Composable
fun App(frame: @Composable (content: @Composable () -> Unit) -> Unit = { it() }) {
    remember { AppBootstrap.start() }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            ChatStore.load()
            MemoryStore.load()
            ModelManager.init()
        }
    }
    val language by LocaleManager.code.collectAsState()
    key(language) {
        PicoChatTheme {
            frame {
                // A touch outside the field being typed in leaves it (the keyboard doesn't come back by itself)
                Box(Modifier.fillMaxSize().dismissFocusOnOutsideTouch()) {
                    AppNavigation()
                    // Bubble menu, snackbar and dialogs float above every page
                    M3OverlayHost()
                }
            }
        }
    }
}
