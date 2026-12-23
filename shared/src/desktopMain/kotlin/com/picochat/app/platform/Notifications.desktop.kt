// Ported from LastStats: desktopMain/.../system/DesktopSystem.kt (DesktopNotifications).
package com.picochat.app.platform

import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.Taskbar
import java.awt.Window
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What the notifications need from the window of the app. Set by desktopApp. */
object DesktopNotificationHost {
    /** The window whose taskbar button shows the progress (Windows). */
    @Volatile
    var window: Window? = null

    /** Shows a message from the icon near the clock. Null while there is no such icon. */
    @Volatile
    var tray: ((title: String, body: String) -> Unit)? = null

    /** Brings the window to the front, after a click on a notification. */
    @Volatile
    var open: () -> Unit = {}
}

/**
 * Native notifications of each system:
 * - Windows: the tray icon message, which Windows 10 and 11 show as a real toast in the action centre
 *   (named "PicoChat" with its icon, as the app sets its AppUserModelID at start);
 * - Linux: notify-send (libnotify), the notifications of GNOME, KDE and the others, with the app icon and buttons;
 * - macOS: the notification centre (osascript).
 * The progress of a download fills the taskbar button (Windows) or the Dock icon (macOS).
 */
actual object SystemNotifications {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val waiting = ConcurrentHashMap<Int, Process>() // notify-send, until the notification is closed

    init {
        Runtime.getRuntime().addShutdownHook(Thread { waiting.values.forEach { it.destroy() } })
    }

    actual val supported: Boolean get() = !GraphicsEnvironment.isHeadless()
    actual val keepsAlive = false

    private val taskbar: Taskbar? by lazy { runCatching { if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar() else null }.getOrNull() }
    private fun can(feature: Taskbar.Feature) = taskbar?.isSupported(feature) == true

    actual val showsProgress: Boolean
        get() = can(Taskbar.Feature.PROGRESS_VALUE) || can(Taskbar.Feature.PROGRESS_VALUE_WINDOW)

    actual fun hasPermission(): Boolean = supported
    actual suspend fun requestPermission(): Boolean = supported
    actual fun openSettings(): Boolean = false

    /** The app icon as a file, for notify-send. */
    private val iconFile: String by lazy {
        runCatching {
            val file = File.createTempFile("picochat_notification", ".png").apply { deleteOnExit() }
            checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")).use { from ->
                file.outputStream().use { from.copyTo(it) }
            }
            file.absolutePath
        }.getOrDefault("")
    }

    actual fun post(spec: NotificationSpec) {
        if (!supported) return
        scope.launch(Dispatchers.IO) {
            val shown = when (desktopOs) {
                DesktopOs.LINUX -> postLinux(spec)
                DesktopOs.MAC -> postMac(spec)
                DesktopOs.WINDOWS -> false
            }
            if (!shown) DesktopNotificationHost.tray?.invoke(spec.title, spec.body)
        }
    }

    private fun label(a: NotifAction) = when (a) {
        NotifAction.Pause -> tr("pause")
        NotifAction.Resume -> tr("resume")
        NotifAction.Retry -> tr("retry")
        NotifAction.Cancel -> tr("cancel")
        NotifAction.Stop -> tr("stop")
        NotifAction.Chat, NotifAction.OpenChat -> tr("n_act_chat")
    }

    /** With buttons when notify-send knows them (2021 and later), else a plain message. */
    private fun postLinux(spec: NotificationSpec): Boolean {
        val command = mutableListOf("notify-send", "--app-name=PicoChat", "--hint=string:desktop-entry:picochat")
        if (iconFile.isNotEmpty()) command += "--icon=$iconFile"
        // The body is read as markup by most desktops
        val body = spec.body.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val text = listOf("--", spec.title, body)
        val buttons = listOf("--wait", "--action=$TAP=${tr("tray_open")}") + spec.actions.map { "--action=${it.id}=${label(it)}" }
        return waitForClick(spec, command + buttons + text) || run(command + text)
    }

    /** Runs until the notification is clicked or closed. False when notify-send refused the command. */
    private fun waitForClick(spec: NotificationSpec, command: List<String>): Boolean = runCatching {
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        waiting.put(spec.id, process)?.destroy()
        val clicked = process.inputStream.bufferedReader().readText().trim()
        val ok = process.waitFor() == 0
        val replaced = !waiting.remove(spec.id, process)
        if (clicked.isNotEmpty()) onClick(spec, clicked)
        ok || replaced
    }.getOrDefault(false)

    private fun onClick(spec: NotificationSpec, clicked: String) {
        val action = if (clicked == TAP) spec.tap else NotifAction.of(clicked)
        if (action == null || action.opensApp) EventQueue.invokeLater { DesktopNotificationHost.open() }
        if (action != null) scope.launch { NotifService.handle(action, spec.target) }
    }

    private fun postMac(spec: NotificationSpec): Boolean = run(
        listOf(
            "osascript",
            "-e", "on run argv",
            "-e", "display notification (item 2 of argv) with title \"PicoChat\" subtitle (item 1 of argv)",
            "-e", "end run",
            spec.title, spec.body,
        ),
    )

    private fun run(command: List<String>): Boolean = runCatching {
        ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .start().waitFor() == 0
    }.getOrDefault(false)

    /** The desktop closes it when the program that waits for a click stops. */
    actual fun cancel(id: Int) {
        waiting.remove(id)?.destroy()
    }

    actual fun showRunning(spec: NotificationSpec) = progress(if (spec.indeterminate) null else spec.progress)

    actual fun stopRunning() = progress(NO_PROGRESS)

    /** [percent]: null = the end is not known. */
    private fun progress(percent: Int?) {
        if (!showsProgress) return
        EventQueue.invokeLater {
            runCatching {
                val window = DesktopNotificationHost.window
                if (window != null && can(Taskbar.Feature.PROGRESS_STATE_WINDOW)) {
                    val state = when (percent) {
                        null -> Taskbar.State.INDETERMINATE
                        NO_PROGRESS -> Taskbar.State.OFF
                        else -> Taskbar.State.NORMAL
                    }
                    taskbar?.setWindowProgressState(window, state)
                    if (percent != null && percent >= 0) taskbar?.setWindowProgressValue(window, percent)
                } else if (can(Taskbar.Feature.PROGRESS_VALUE)) {
                    taskbar?.setProgressValue(percent ?: 0) // below 0 = no bar
                }
            }
        }
    }

    private const val NO_PROGRESS = -1
    private const val TAP = "default"
}
