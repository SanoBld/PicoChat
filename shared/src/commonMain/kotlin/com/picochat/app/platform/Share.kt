// "Share" of LastStats (system/AppShare.kt), for texts and files.
package com.picochat.app.platform

import com.picochat.app.util.Disk
import okio.Path.Companion.toPath

/** The system has a share sheet (phones and tablets). Computers have none for apps like this one. */
internal expect val shareSheet: Boolean

/** Opens the share sheet with a text, a file or both. False when it could not open. */
internal expect suspend fun openShareSheet(path: String?, mime: String, text: String?): Boolean

/** Sends a text or a file to another app. */
object AppShare {
    val supported: Boolean get() = shareSheet

    suspend fun text(text: String): Boolean = supported && openShareSheet(null, "text/plain", text)

    /** The file is written in a folder of its own, emptied at the next share: the other app reads it later. */
    suspend fun file(name: String, bytes: ByteArray): Boolean = supported && runCatching {
        val dir = Disk.dir("share").toPath()
        Disk.fs.list(dir).forEach { Disk.fs.deleteRecursively(it) }
        val file = dir / name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "file" }
        Disk.fs.write(file) { write(bytes) }
        openShareSheet(file.toString(), mimeOf(name), null)
    }.getOrDefault(false)

    internal fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "md", "log" -> "text/plain"
        "csv" -> "text/csv"
        "html", "htm" -> "text/html"
        "json" -> "application/json"
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "rtf" -> "application/rtf"
        "epub" -> "application/epub+zip"
        "zip" -> "application/zip"
        "ics" -> "text/calendar"
        "svg" -> "image/svg+xml"
        "stl" -> "model/stl"
        "obj" -> "model/obj"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }
}
