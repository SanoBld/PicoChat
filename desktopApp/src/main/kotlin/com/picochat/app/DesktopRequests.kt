package com.picochat.app

import com.picochat.app.platform.IncomingFiles
import com.picochat.app.platform.LaunchActions
import com.picochat.app.platform.LaunchLinks
import java.awt.Desktop
import java.io.File
import kotlin.concurrent.thread

/**
 * What the system asks the computer app: options of the command line, files opened with PicoChat ("Open with",
 * dropped on its icon) and picochat:// links.
 */
internal object DesktopRequests {
    /** Files get their full path: another PicoChat, already running, has another current folder. */
    fun normalize(args: Array<String>): List<String> = args.map { arg ->
        val file = File(arg)
        if (!arg.startsWith("-") && !arg.startsWith("${LaunchLinks.SCHEME}:") && file.isFile) file.absolutePath else arg
    }

    fun handle(args: List<String>) {
        args.firstNotNullOfOrNull(LaunchLinks::parse)?.let(LaunchActions::post)
        val paths = args.filter { LaunchLinks.parse(it) == null && File(it).isFile }
        if (paths.isNotEmpty()) open(paths)
    }

    private fun open(paths: List<String>) {
        thread(name = "open-files") { IncomingFiles.post("", IncomingFiles.read(paths)) }
    }

    /** macOS does not pass files and links as options: it sends events, also to the app already open. */
    fun listen(show: () -> Unit) {
        if (!Desktop.isDesktopSupported()) return
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.APP_OPEN_FILE)) {
            desktop.setOpenFileHandler { event ->
                show()
                open(event.files.map { it.absolutePath })
            }
        }
        if (desktop.isSupported(Desktop.Action.APP_OPEN_URI)) {
            desktop.setOpenURIHandler { event ->
                show()
                handle(listOf(event.uri.toString()))
            }
        }
    }
}
