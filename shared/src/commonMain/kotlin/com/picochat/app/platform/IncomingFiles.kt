package com.picochat.app.platform

import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.util.Disk
import com.picochat.app.util.LocalFile
import okio.Path.Companion.toPath

/** Files another app hands to PicoChat ("Share", "Open with", a file dragged on the icon). */
object IncomingFiles {
    /** A document is read whole in memory: bigger ones are refused instead of closing the app. */
    const val MAX_BYTES = 30L * 1024 * 1024
    const val MAX_FILES = 10

    /** Reads the files at [paths]. Folders, missing files and files too big are left out. Not for the screen thread. */
    fun read(paths: List<String>): List<LocalFile> = paths.take(MAX_FILES).mapNotNull { path ->
        runCatching {
            val file = path.toPath()
            val info = Disk.fs.metadata(file)
            val size = info.size ?: return@runCatching null
            when {
                !info.isRegularFile -> null
                size > MAX_BYTES -> null.also { refused() }
                else -> LocalFile(file.name, Disk.fs.read(file) { readByteArray() })
            }
        }.getOrNull()
    }

    fun refused() = M3Overlay.toast(tr("file_too_big"))

    /** Shows what came from outside in a new chat. */
    fun post(text: String, files: List<LocalFile>) {
        if (text.isNotBlank() || files.isNotEmpty()) LaunchActions.post(LaunchAction.Draft(text, files))
    }
}
