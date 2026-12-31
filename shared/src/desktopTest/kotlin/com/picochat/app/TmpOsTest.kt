package com.picochat.app.platform

import java.util.Base64
import kotlin.test.Test

class TmpOsTest {
    @Test
    fun native() {
        if (System.getenv("PICO_TEST_LOCATION") != "1") return
        when (desktopOs) {
            DesktopOs.WINDOWS -> {
                val extra = "\n\"status=\$(\$w.Status) permission=\$(\$w.Permission)\""
                val encoded = Base64.getEncoder().encodeToString((WindowsLocation.script + extra).toByteArray(Charsets.UTF_16LE))
                val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).redirectErrorStream(true).start()
                p.outputStream.close()
                println("TMP_OUT=" + p.inputStream.bufferedReader().readText())
                println("TMP_EXIT=" + p.waitFor())
                println("TMP_POINT=" + WindowsLocation.current())
            }
            DesktopOs.MAC -> println("TMP_POINT=" + MacLocation.current())
            DesktopOs.LINUX -> println("TMP_POINT=" + LinuxLocation.current())
        }
    }
}
