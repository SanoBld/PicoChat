package com.picochat.app.ui

import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.picochat.app.AppBootstrap
import com.picochat.app.core.LocaleManager
import androidx.compose.runtime.collectAsState
import com.picochat.app.domain.AppServices
import com.picochat.app.ui.components.M3OverlayHost
import com.picochat.app.ui.components.NetConsentHost
import com.picochat.app.ui.components.UpdateOfferHost
import com.picochat.app.ui.components.trackPicoPointer
import com.picochat.app.ui.navigation.AppNavigation
import com.picochat.app.ui.theme.LeaveFieldWithKeyboard
import com.picochat.app.ui.theme.PicoChatTheme
import com.picochat.app.ui.theme.dismissFocusOnOutsideTouch

/**
 * Root of the app on every platform. The whole tree is rebuilt when the language changes.
 *
 * [frame] lets a platform put something around the app inside the theme (the desktop title bar).
 */
@Composable
fun App(frame: @Composable (content: @Composable () -> Unit) -> Unit = { it() }) {
    remember { AppBootstrap.start() }
    LaunchedEffect(Unit) {
        AppServices.load()
    }
    val language by LocaleManager.code.collectAsState()
    key(language) {
        PicoChatTheme {
            frame {
                // A touch outside the field being typed in leaves it (the keyboard doesn't come back by itself)
                Box(Modifier.fillMaxSize().dismissFocusOnOutsideTouch().trackPicoPointer()) {
                    LeaveFieldWithKeyboard()
                    AppNavigation()
                    // A new version of the app is proposed over the pages
                    UpdateOfferHost()
                    // Bubble menu, snackbar and dialogs float above every page
                    M3OverlayHost()
                    // Asks before anything is sent to the internet
                    NetConsentHost()
                }
            }
        }
    }
}
