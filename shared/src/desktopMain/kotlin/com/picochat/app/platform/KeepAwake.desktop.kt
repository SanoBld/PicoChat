package com.picochat.app.platform

import com.sun.jna.Library
import com.sun.jna.Native
import java.util.concurrent.Executors

/**
 * Only the automatic sleep is held back: closing the lid or choosing "Sleep" still works, and the screen turns off.
 * - Windows: SetThreadExecutionState;
 * - macOS: caffeinate;
 * - Linux: the session of GNOME, or systemd.
 */
actual object KeepAwake {
    private interface Kernel32 : Library {
        fun SetThreadExecutionState(flags: Int): Int
    }

    private const val ES_CONTINUOUS = 0x80000000.toInt()
    private const val ES_SYSTEM_REQUIRED = 1

    // Windows ties the request to the thread that made it: always the same one, which never ends.
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "keep-awake").apply { isDaemon = true } }
    private val kernel by lazy { Native.load("kernel32", Kernel32::class.java) }
    private var helper: Process? = null

    actual val optional = true
    actual fun batteryRestricted() = false
    actual fun askUnrestricted() = Unit

    actual fun set(on: Boolean) = worker.execute {
        try {
            if (desktopOs == DesktopOs.WINDOWS) {
                kernel.SetThreadExecutionState(if (on) ES_CONTINUOUS or ES_SYSTEM_REQUIRED else ES_CONTINUOUS)
            } else {
                helper?.let { old ->
                    old.descendants().forEach { it.destroy() }
                    old.destroy()
                }
                helper = if (on) commands().firstNotNullOfOrNull(::start) else null
            }
        } catch (_: Throwable) {
            // the computer sleeps as usual
        }
    }

    /** Programs that hold the sleep back until they are stopped, or until PicoChat is gone. */
    private fun commands(): List<List<String>> {
        val pid = ProcessHandle.current().pid().toString()
        if (desktopOs == DesktopOs.MAC) return listOf(listOf("caffeinate", "-i", "-w", pid))
        val wait = listOf("tail", "--pid=$pid", "-f", "/dev/null")
        val why = "Answer or download in progress"
        val gnome = listOf("gnome-session-inhibit", "--app-id", "picochat", "--reason", why, "--inhibit", "suspend") + wait
        val systemd = listOf("systemd-inhibit", "--what=idle", "--who=PicoChat", "--why=$why") + wait
        return if ("GNOME" in System.getenv("XDG_CURRENT_DESKTOP").orEmpty()) listOf(gnome, systemd) else listOf(systemd)
    }

    private fun start(command: List<String>): Process? = runCatching {
        ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }.getOrNull()
}
