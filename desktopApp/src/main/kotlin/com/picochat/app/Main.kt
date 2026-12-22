package com.picochat.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.picochat.app.ui.App

fun main() = application {
    val state = rememberWindowState()
    val presence = remember { WindowPresence(state, ::exitApplication) }
    PicoTray(presence)
    Window(onCloseRequest = presence::close, state = state, visible = presence.visible, title = "PicoChat") {
        DisposableEffect(window) {
            presence.window = window
            onDispose { presence.window = null }
        }
        App()
    }
}
