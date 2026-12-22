package com.picochat.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.picochat.app.core.AppVisibility
import com.picochat.app.ui.App
import java.awt.Dimension
import kotlinx.coroutines.delay

fun main() {
    // Before any window: Windows then names the app "PicoChat" in the taskbar
    WindowsChrome.setAppId()
    AppBootstrap.start()
    application {
        val icon = BitmapPainter(useResource("icon.png", ::loadImageBitmap))
        val windowState = rememberWindowState(size = DpSize(1180.dp, 800.dp))
        val presence = remember { WindowPresence(windowState, ::exitApplication) }
        PicoTray(presence)
        Window(
            onCloseRequest = presence::close,
            visible = presence.visible,
            title = "PicoChat",
            icon = icon,
            state = windowState,
            undecorated = isFramelessOs,
        ) {
            DisposableEffect(window) {
                presence.window = window
                onDispose { presence.window = null }
            }
            window.minimumSize = Dimension(420, 640)
            // A minimized or closed window counts as hidden: looping animations and background work pause.
            LaunchedEffect(windowState.isMinimized, presence.visible) { AppVisibility.set(presence.visible && !windowState.isMinimized) }
            App(
                frame = { content ->
                    if (isFramelessOs) {
                        DesktopFrame(windowState, presence::close, content)
                    } else {
                        if (isWindows) {
                            // Native frame (snap, resize, shadow), its title bar painted with the theme
                            val s = MaterialTheme.colorScheme
                            val dark = s.surface.luminance() < 0.5f
                            LaunchedEffect(s.surface, s.onSurface, s.outlineVariant, dark) {
                                var tries = 0
                                while (!window.isDisplayable && tries++ < 40) delay(50)
                                WindowsChrome.apply(window, dark, s.surface, s.onSurface, s.outlineVariant.copy(alpha = 0.6f).compositeOver(s.surface))
                            }
                        }
                        content()
                    }
                },
            )
        }
    }
}
