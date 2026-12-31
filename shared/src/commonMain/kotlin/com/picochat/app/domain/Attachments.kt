package com.picochat.app.domain

import com.picochat.app.util.Disk
import com.picochat.app.util.FilePick
import com.picochat.app.util.Zip
import com.picochat.app.util.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath

data class Attachment(
    val name: String,
    /** Text read from the file ("" for an image). */
    val text: String,
    /** Set for images: the file the vision model reads. */
    val imagePath: String? = null,
    /** A copy of the file itself, kept to open it again and to change it. */
    val path: String? = null,
) {
    val isImage: Boolean get() = imagePath != null
}

/** Reads the files added to a message. Documents become text, images go to vision models. */
object Attachments {
    private val textTypes = (
        "txt md csv tsv json xml html htm yaml yml toml log ini cfg conf env sh bat ps1 dart py js jsx ts tsx java kt kts swift " +
            "c cpp cc h hpp cs go rs rb php lua r sql css scss vue svelte gradle tex rtf srt gitignore svg ics vcf scad"
        ).split(' ')
    /** Archives can be opened and listed; their text files are read. */
    private val archiveTypes = listOf("zip")
    /** Long lists of points: the person sees the object, the AI is only told what it is. */
    private val meshTypes = listOf("stl", "obj", "ply", "off", "gltf", "glb")
    private val imageTypes = listOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

    /** Every extension that can be read. */
    val extensions: List<String> = textTypes + DocRead.zipped + "pdf" + archiveTypes + meshTypes + imageTypes

    /** Opens the file dialog. Files that cannot be read are left out. */
    suspend fun pick(): List<Attachment> = withContext(Dispatchers.IO) {
        FilePick.open(extensions, multiple = true).mapNotNull { f ->
            runCatching { f.bytes() }.getOrNull()?.let { fromBytes(f.name, it) }
        }
    }

    /** Reads one file (picked, dropped or pasted). Null when the format is not supported or holds no text. */
    fun fromBytes(name: String, bytes: ByteArray): Attachment? {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in imageTypes) return runCatching { Attachment(name, "", saveImage(ext, bytes)) }.getOrNull()
        val text = read(name, bytes) ?: return null
        return Attachment(name, text, path = runCatching { saveCopy(bytes) }.getOrNull())
    }

    /** The text of a document, null when the format is not supported or it holds none. */
    fun read(name: String, bytes: ByteArray): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return runCatching {
            when {
                ext == "pdf" -> withText(pdfText(bytes))
                ext == "rtf" -> withText(DocRead.rtf(bytes.decodeToString()))
                ext in DocRead.zipped -> withText(Zip.open(bytes) { DocRead.read(ext, it) })
                ext in archiveTypes -> withText(Zip.open(bytes, ::readArchive))
                ext in meshTypes -> "3D object ($ext, ${bytes.size / 1024 + 1} KB), shown to the user by the app. Its shape cannot be read here."
                ext in textTypes || '.' !in name -> bytes.decodeToString()
                else -> null
            }
        }.getOrNull()
    }

    private const val ARCHIVE_TEXT = 200_000

    /** The names of an archive, then the text of its files. */
    private fun readArchive(zip: Zip.Archive): String {
        val out = StringBuilder("Files: ").append(zip.names.joinToString()).append('\n')
        for (name in zip.names) {
            if (out.length > ARCHIVE_TEXT) break
            if (name.substringAfterLast('.', "").lowercase() !in textTypes || zip.size(name) > ARCHIVE_TEXT) continue
            out.append("\n=== ").append(name).append(" ===\n").append(zip.text(name).orEmpty())
        }
        return out.toString()
    }

    private fun saveCopy(bytes: ByteArray): String {
        val path = "${Disk.dir("cache/docs")}/${newId()}"
        Disk.fs.write(path.toPath()) { write(bytes) }
        return path
    }

    /** A scanned PDF or an empty document has nothing to read. */
    private fun withText(text: String): String? = text.ifBlank { null }

    private fun dir() = Disk.dir("cache/images")

    /** The engine reads images from a path. */
    private fun saveImage(ext: String, bytes: ByteArray): String {
        val path = "${dir()}/${newId()}.$ext"
        Disk.fs.write(path.toPath()) { write(bytes) }
        return path
    }

    /** Images are only needed while the app runs: called at startup. */
    fun clearCache() {
        for (folder in listOf(dir(), Disk.dir("cache/docs"))) {
            Disk.listNames(folder).forEach { runCatching { Disk.delete("$folder/$it") } }
        }
    }
}
