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
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.AppServices
import com.picochat.app.platform.DesktopNotificationHost
import com.picochat.app.ui.App
import java.awt.Desktop
import java.awt.Dimension
import java.awt.desktop.AppReopenedListener
import kotlinx.coroutines.delay

fun main(args: Array<String>) {
    // Before any window: Windows then names the app "PicoChat" in the taskbar
    WindowsChrome.setAppId()
    // Already running, maybe out of sight: its window opens instead of a second PicoChat on the same files
    val requests = DesktopRequests.normalize(args)
    val claimed = SingleInstance.claim(requests) { asked ->
        // Started again with the session: nothing to show
        if (asked != listOf(BACKGROUND)) DesktopNotificationHost.open()
        DesktopRequests.handle(asked)
    }
    if (!claimed) return
    AppBootstrap.start()
    DesktopRequests.listen { java.awt.EventQueue.invokeLater { DesktopNotificationHost.open() } }
    DesktopRequests.handle(requests)
    application {
        val icon = BitmapPainter(useResource("icon.png", ::loadImageBitmap))
        val windowState = rememberWindowState(size = DpSize(1180.dp, 800.dp))
        val presence = remember { WindowPresence(windowState, ::exitApplication).also { if (BACKGROUND in requests) it.startHidden() } }
        // A window never shown does not load the services by itself, and the tray menu needs them
        LaunchedEffect(Unit) { if (BACKGROUND in requests) AppServices.load() }
        val hotKey = Prefs.globalHotKey.value
        DisposableEffect(hotKey) {
            val stop = if (hotKey) GlobalHotKey.listen(presence::open) else ({})
            onDispose(stop)
        }
        PicoTray(presence)
        DockMenu(presence)
        LaunchedEffect(presence) { presence.quitWhenFinished() }
        DisposableEffect(presence) {
            val stop = onDockClick(presence::open)
            onDispose(stop)
        }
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
                DesktopNotificationHost.window = window
                DesktopNotificationHost.open = presence::open
                onDispose {
                    presence.window = null
                    DesktopNotificationHost.window = null
                }
            }
            window.minimumSize = Dimension(420, 640)
            // A minimized window, or one closed to the tray, counts as hidden: looping animations pause.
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

/** Option given by the start with the session: PicoChat waits out of sight. */
private const val BACKGROUND = "--background"

/** macOS: a click on the Dock icon brings back a hidden window. Returns what undoes it. */
private fun onDockClick(open: () -> Unit): () -> Unit {
    if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.APP_EVENT_REOPENED)) return {}
    val listener = AppReopenedListener { open() }
    Desktop.getDesktop().addAppEventListener(listener)
    return { Desktop.getDesktop().removeAppEventListener(listener) }
}
