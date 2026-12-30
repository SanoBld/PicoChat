package com.picochat.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.picochat.app.domain.BackgroundService
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchActions
import com.picochat.app.l10n.tr
import com.picochat.app.platform.DesktopNotificationHost
import com.picochat.app.platform.NotifChannel
import com.picochat.app.platform.NotifId
import com.picochat.app.platform.NotificationSpec
import com.picochat.app.platform.SystemNotifications
import java.awt.Frame
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.Taskbar
import java.awt.Window
import javax.imageio.ImageIO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the close button does (Settings, Background). When the person wants PicoChat to keep running, the window
 * hides and an icon stays near the clock. Linux desktops without that icon get a minimised window instead,
 * otherwise nothing could open the app again.
 *
 * Without that setting, a window closed during an answer or a download is only hidden too: PicoChat finishes the
 * work, tells the result, then quits.
 */
class WindowPresence(val state: WindowState, private val exit: () -> Unit) {
    var visible by mutableStateOf(true)
        private set

    /** Set by the window itself, to bring it to the front. */
    var window: Window? = null

    /** The window was closed during some work: PicoChat quits when it is over. */
    var finishing by mutableStateOf(false)
        private set

    fun close() = when {
        Prefs.bgClose.value -> hide()
        // Closed twice: the person does not want to wait
        finishing || !BackgroundService.working.value -> quit()
        else -> {
            finishing = true
            hide()
            SystemNotifications.post(
                NotificationSpec(NotifId.FINISHING, NotifChannel.Background, tr("bg_finishing"), tr("bg_finishing_body")),
            )
        }
    }

    private fun hide() = if (isTraySupported) visible = false else state.isMinimized = true

    /** Runs as long as the app. */
    suspend fun quitWhenFinished() = snapshotFlow { finishing }.collectLatest { on ->
        if (!on) return@collectLatest
        coroutineScope {
            launch {
                // Leaves some time to open the app from the notification of the result
                BackgroundService.working.collectLatest { working ->
                    if (working) return@collectLatest
                    delay(QUIT_AFTER_MS)
                    quit()
                }
            }
            // A window that was only minimised is opened again without us.
            launch {
                snapshotFlow { state.isMinimized }.dropWhile { !it }.first { !it }
                if (visible) finishing = false
            }
        }
    }

    /** Started with the session: only the icon near the clock, or a minimised window where there is none. */
    fun startHidden() = hide()

    fun open() {
        if (finishing) SystemNotifications.cancel(NotifId.FINISHING) // it says that PicoChat will close
        finishing = false
        visible = true
        state.isMinimized = false
        (window as? Frame)?.toFront()
        window?.requestFocus()
    }

    fun quit() {
        visible = false
        exit()
    }

    private companion object {
        const val QUIT_AFTER_MS = 5 * 60_000L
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
            Item(tr("tray_new")) { ask(presence, LaunchAction.NewChat) }
            Item(tr("tray_voice")) { ask(presence, LaunchAction.Voice) }
            Separator()
            Item(tr("tray_quit"), onClick = presence::quit)
        },
    )
}

private fun ask(presence: WindowPresence, action: LaunchAction) {
    presence.open()
    LaunchActions.post(action)
}

/** macOS: the same two actions in the menu of the Dock icon. Other systems have no such menu for Java. */
@Composable
fun DockMenu(presence: WindowPresence) {
    if (!AppServices.ready) return
    DisposableEffect(presence) {
        val taskbar = if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar() else null
        if (taskbar?.isSupported(Taskbar.Feature.MENU) == true) {
            val menu = PopupMenu()
            listOf("tray_new" to LaunchAction.NewChat, "tray_voice" to LaunchAction.Voice).forEach { (label, action) ->
                menu.add(MenuItem(tr(label)).apply { addActionListener { ask(presence, action) } })
            }
            taskbar.menu = menu
        }
        onDispose {}
    }
}

private fun icon(name: String): BitmapPainter {
    val stream = checkNotNull(WindowPresence::class.java.getResourceAsStream("/tray/$name.png")) { "$name.png is missing" }
    return BitmapPainter(stream.use { ImageIO.read(it) }.toComposeImageBitmap())
}
