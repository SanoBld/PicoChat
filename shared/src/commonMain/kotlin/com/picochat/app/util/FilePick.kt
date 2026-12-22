package com.picochat.app.util

import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitMode
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.source
import io.github.vinceglb.filekit.write
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/** A file chosen by the person. */
class PickedFile internal constructor(private val file: PlatformFile) {
    val name: String get() = file.name
    val size: Long get() = file.size()

    suspend fun bytes(): ByteArray = file.readBytes()

    /** The first [n] bytes (fewer when the file is shorter). */
    fun head(n: Int): ByteArray = file.source().buffered().use { if (it.request(n.toLong())) it.readByteArray(n) else it.readByteArray() }

    /** Copies the file to [path] piece by piece: works for files of several GB. */
    fun copyTo(path: String, onProgress: (Long) -> Unit = {}) {
        val buf = ByteArray(256 * 1024)
        var done = 0L
        file.source().buffered().use { from ->
            Disk.fs.sink(path.toPath()).buffer().use { to ->
                while (true) {
                    val n = from.readAtMostTo(buf)
                    if (n < 0) break
                    to.write(buf, 0, n)
                    done += n
                    onProgress(done)
                }
            }
        }
    }
}

/** "Open" and "save as" dialogs of the system. */
object FilePick {
    /** Files with one of the [extensions] (null = any file). Empty when cancelled. */
    suspend fun open(extensions: List<String>? = null, multiple: Boolean = false): List<PickedFile> {
        val type = extensions?.let { FileKitType.File(it) } ?: FileKitType.File()
        val files = if (multiple) {
            FileKit.openFilePicker(type = type, mode = FileKitMode.Multiple()).orEmpty()
        } else {
            listOfNotNull(FileKit.openFilePicker(type = type))
        }
        return files.map(::PickedFile)
    }

    /** Asks where to save and writes the file. False when cancelled. */
    suspend fun save(name: String, bytes: ByteArray): Boolean {
        val ext = name.substringAfterLast('.', "")
        val target = FileKit.openFileSaver(suggestedName = name.removeSuffix(".$ext"), extension = ext.ifEmpty { "txt" }) ?: return false
        target.write(bytes)
        return true
    }
}
