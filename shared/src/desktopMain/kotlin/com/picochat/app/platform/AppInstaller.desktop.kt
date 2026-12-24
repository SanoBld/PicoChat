// Ported from LastStats: DesktopInstaller of system/DesktopSystem.kt
package com.picochat.app.platform

import com.picochat.app.core.platformKey
import com.picochat.app.data.update.InstallKind
import java.io.File
import kotlin.system.exitProcess

internal actual object AppInstaller {
    private val kind by lazy {
        val launcher = appLauncher()
        InstallKind(
            platformKey(),
            linuxPackage = if (desktopOs == DesktopOs.LINUX) linuxPackage(launcher) else null,
            // The setup leaves its uninstaller next to the app
            windowsSetup = desktopOs == DesktopOs.WINDOWS &&
                launcher?.let { File(it).parentFile }?.list().orEmpty().any { it.startsWith("unins") && it.endsWith(".exe") },
        )
    }

    actual fun kind(): InstallKind = kind
    actual fun allowed() = true
    actual fun askAllowed() = Unit

    actual fun install(path: String): Boolean = runCatching {
        when (desktopOs) {
            // Switches of Inno Setup (desktopApp/installer.iss), which opens the app again at the end
            DesktopOs.WINDOWS -> ProcessBuilder(path, "/SILENT", "/SUPPRESSMSGBOXES", "/CLOSEAPPLICATIONS", "/RESTARTAPPLICATIONS").start()
            DesktopOs.MAC -> runOnceClosed(UpdateScripts.mac(path, appLauncher()))
            DesktopOs.LINUX -> runOnceClosed(UpdateScripts.linux(path, appLauncher()))
        }
        // The time to show that the installation starts
        Thread {
            Thread.sleep(800)
            exitProcess(0)
        }.start()
    }.isSuccess

    /** The program of the installed app (jpackage sets it), e.g. /opt/picochat/bin/picochat. */
    private fun appLauncher(): String? = System.getProperty("jpackage.app-path")?.takeIf { File(it).exists() }

    /** "deb" or "rpm" when this copy was installed from that package (it lives in /opt/picochat). */
    private fun linuxPackage(launcher: String?): String? {
        if (launcher == null || !launcher.startsWith("/opt/")) return null
        fun knows(vararg command: String): Boolean = runCatching {
            val p = ProcessBuilder(*command).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            p.waitFor() == 0
        }.getOrDefault(false)
        return when {
            knows("dpkg", "-S", launcher) -> "deb"
            knows("rpm", "-qf", launcher) -> "rpm"
            else -> null
        }
    }

    /** Runs [script] on its own, as soon as this app has quit. */
    private fun runOnceClosed(script: String) {
        val file = File.createTempFile("picochat-update", ".sh")
        file.writeText("while kill -0 ${ProcessHandle.current().pid()} 2>/dev/null; do sleep 0.3; done\nrm -f \"$0\"\n$script\n")
        ProcessBuilder("/bin/sh", file.absolutePath)
            .redirectOutput(File(file.parentFile, "picochat-update.log"))
            .redirectErrorStream(true)
            .start()
    }
}

/** What replaces the app once it has quit. */
internal object UpdateScripts {
    private fun quoted(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /**
     * macOS: puts the app of the disk image in place of the installed one, then opens it. When that is not possible
     * (no right to write there), the old app stays and the disk image opens, for an installation by hand.
     */
    fun mac(dmg: String, launcher: String?): String {
        val bundle = launcher?.let { File(it).parentFile?.parentFile?.parentFile }?.takeIf { it.name.endsWith(".app") }
        return """
            DMG=${quoted(dmg)}
            DEST=${quoted(bundle?.path ?: "/Applications/PicoChat.app")}
            MNT=$(mktemp -d /tmp/picochat-update.XXXXXX)
            if hdiutil attach -nobrowse -quiet -mountpoint "${'$'}MNT" "${'$'}DMG"; then
              APP=$(ls -d "${'$'}MNT"/*.app | head -n 1)
              rm -rf "${'$'}DEST.old"
              if [ -n "${'$'}APP" ] && mv "${'$'}DEST" "${'$'}DEST.old"; then
                if ditto "${'$'}APP" "${'$'}DEST"; then
                  rm -rf "${'$'}DEST.old"
                  xattr -dr com.apple.quarantine "${'$'}DEST" 2>/dev/null
                  hdiutil detach -quiet "${'$'}MNT"
                  open "${'$'}DEST"
                  exit 0
                fi
                rm -rf "${'$'}DEST"
                mv "${'$'}DEST.old" "${'$'}DEST"
              fi
              hdiutil detach -quiet "${'$'}MNT"
            fi
            open "${'$'}DMG"
        """.trimIndent()
    }

    /**
     * Linux: installs the package with the tool of the system, behind its password window (pkexec), then opens the
     * app again. Without pkexec, or when it fails, the package opens in the software centre.
     */
    fun linux(pkg: String, launcher: String?): String {
        val install = if (pkg.endsWith(".deb")) {
            """apt-get install -y --allow-downgrades "$0" || dpkg -i "$0""""
        } else {
            """dnf install -y "$0" || zypper --non-interactive install --allow-unsigned-rpm "$0" || rpm -U --replacepkgs "$0""""
        }
        return """
            if command -v pkexec >/dev/null 2>&1 && pkexec sh -c ${quoted(install)} ${quoted(pkg)}; then
              nohup ${quoted(launcher ?: "/opt/picochat/bin/picochat")} >/dev/null 2>&1 &
              exit 0
            fi
            xdg-open ${quoted(pkg)}
        """.trimIndent()
    }
}
