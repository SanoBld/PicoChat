package com.picochat.app.platform

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Start with the session, the way each system does it: the "Run" list of Windows, a launch agent on macOS,
 * an autostart entry on Linux. PicoChat then starts out of sight (--background).
 */
actual object SystemStartup {
    private val os = System.getProperty("os.name").lowercase()
    private val windows = "win" in os
    private val mac = "mac" in os

    /** The installed program. Empty when PicoChat runs from the sources: nothing to start then. */
    private val program: String = System.getProperty("jpackage.app-path").orEmpty()

    actual val supported: Boolean = program.isNotEmpty()
    actual val hotKeySupported: Boolean = windows

    private val home = System.getProperty("user.home")

    private val file: File
        get() = if (mac) {
            File(home, "Library/LaunchAgents/com.picochat.app.autostart.plist")
        } else {
            val config = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config"
            File(config, "autostart/picochat.desktop")
        }

    private const val RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"

    actual fun enabled(): Boolean = supported && runCatching {
        if (windows) run("reg", "query", "HKCU\\$RUN_KEY", "/v", "PicoChat") else file.isFile
    }.getOrDefault(false)

    actual fun set(on: Boolean): Boolean = supported && runCatching {
        when {
            windows -> setWindows(on)
            !on -> !file.exists() || file.delete()
            else -> {
                file.parentFile.mkdirs()
                file.writeText(if (mac) launchAgent(program) else desktopEntry(program))
                true
            }
        }
    }.getOrDefault(false)

    /** Through a .reg file: a command line cannot reliably carry a quoted path inside a value. */
    private fun setWindows(on: Boolean): Boolean {
        val reg = File.createTempFile("picochat", ".reg")
        return try {
            val value = if (on) "\"" + "\"$program\" --background".replace("\\", "\\\\").replace("\"", "\\\"") + "\"" else "-"
            val text = "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\$RUN_KEY]\r\n\"PicoChat\"=$value\r\n"
            reg.writeText("\uFEFF$text", Charsets.UTF_16LE)
            run("reg", "import", reg.absolutePath)
        } finally {
            reg.delete()
        }
    }

    private fun run(vararg command: String): Boolean {
        val process = ProcessBuilder(*command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start()
        return process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0
    }

    internal fun desktopEntry(program: String): String {
        val quoted = program.replace("\\", "\\\\").replace("\"", "\\\"").replace("`", "\\`").replace("$", "\\$")
        return "[Desktop Entry]\nType=Application\nName=PicoChat\nExec=\"$quoted\" --background\nTerminal=false\n"
    }

    internal fun launchAgent(program: String): String {
        val path = program.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
    <key>Label</key><string>com.picochat.app.autostart</string>
    <key>ProgramArguments</key><array><string>$path</string><string>--background</string></array>
    <key>RunAtLoad</key><true/>
</dict></plist>
"""
    }
}
