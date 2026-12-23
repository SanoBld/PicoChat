package com.picochat.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.AppServices
import com.picochat.app.l10n.tr
import com.picochat.app.platform.DesktopNotificationHost
import java.awt.Frame
import java.awt.Window
import javax.imageio.ImageIO

/**
 * What the close button does (Settings, Background). When the person wants PicoChat to keep running, the window
 * hides and an icon stays near the clock. Linux desktops without that icon get a minimised window instead,
 * otherwise nothing could open the app again.
 */
class WindowPresence(val state: WindowState, private val exit: () -> Unit) {
    var visible by mutableStateOf(true)
        private set

    /** Set by the window itself, to bring it to the front. */
    var window: Window? = null

    fun close() = when {
        !Prefs.bgClose.value -> quit()
        isTraySupported -> visible = false
        else -> state.isMinimized = true
    }

    fun open() {
        visible = true
        state.isMinimized = false
        (window as? Frame)?.toFront()
        window?.requestFocus()
    }

    fun quit() {
        visible = false
        exit()
    }
}

/** Icon near the clock: it changes while PicoChat runs in the background. */
@Composable
fun ApplicationScope.PicoTray(presence: WindowPresence) {
    if (!isTraySupported || !AppServices.ready) return // the texts of the menu come with the rest
    val normal = remember { icon("tray") }
    val background = remember { icon("tray_bg") }
    val state = rememberTrayState()
    DisposableEffect(state) {
        // No kind: Windows shows the app icon in the message instead of a generic "info" sign
        DesktopNotificationHost.tray = { title, body -> state.sendNotification(Notification(title, body, Notification.Type.None)) }
        onDispose { DesktopNotificationHost.tray = null }
    }
    Tray(
        state = state,
        icon = if (presence.visible) normal else background,
        tooltip = "PicoChat",
        onAction = presence::open,
        menu = {
            Item(tr("tray_open"), onClick = presence::open)
            Separator()
            Item(tr("tray_quit"), onClick = presence::quit)
        },
    )
}

private fun icon(name: String): BitmapPainter {
    val stream = checkNotNull(WindowPresence::class.java.getResourceAsStream("/tray/$name.png")) { "$name.png is missing" }
    return BitmapPainter(stream.use { ImageIO.read(it) }.toComposeImageBitmap())
}
