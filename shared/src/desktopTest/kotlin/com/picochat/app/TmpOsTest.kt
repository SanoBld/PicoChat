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
            DesktopOs.MAC -> {
                com.sun.jna.NativeLibrary.getInstance("CoreLocation")
                val objc = com.sun.jna.NativeLibrary.getInstance("objc")
                val send = objc.getFunction("objc_msgSend")
                fun sel(n: String) = objc.getFunction("sel_registerName").invokePointer(arrayOf<Any>(n))
                val type = objc.getFunction("objc_getClass").invokePointer(arrayOf<Any>("CLLocation"))
                val raw = send.invokePointer(arrayOf<Any>(type, sel("alloc")))
                val place = send.invokePointer(arrayOf<Any>(raw, sel("initWithLatitude:longitude:"), 47.750839, 7.335888))
                val at = send.invoke(MacLocation.Coordinate::class.java, arrayOf<Any>(place, sel("coordinate"))) as MacLocation.Coordinate
                println("TMP_AT=" + at.latitude + " " + at.longitude)
            }
            DesktopOs.LINUX -> println("TMP_POINT=" + LinuxLocation.current())
        }
    }
}
