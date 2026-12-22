package com.picochat.app.data.store

import com.picochat.app.util.Disk
import com.picochat.app.util.Http
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import okio.ByteString.Companion.encodeUtf8
import okio.Path.Companion.toPath

/** Pictures from the web, kept on disk so they are downloaded once. */
object OfflineImageCache {
    private const val MAX_FILES = 200

    private fun dir() = Disk.dir("cache/images")

    /** Bytes of the picture at [url], from the disk or the network. Null when it cannot be loaded. */
    suspend fun bytesFor(url: String): ByteArray? {
        val path = (dir() + "/" + url.encodeUtf8().sha256().hex()).toPath()
        if (Disk.fs.exists(path)) return Disk.fs.read(path) { readByteArray() }
        val answer = Http.api.get(url)
        if (!answer.status.isSuccess()) return null
        val bytes = answer.readRawBytes()
        Disk.fs.write(path) { write(bytes) }
        trim()
        return bytes
    }

    fun clear() = Disk.listNames(dir()).forEach { Disk.delete(dir() + "/" + it) }

    private fun trim() {
        val files = Disk.fs.list(dir().toPath())
        if (files.size <= MAX_FILES) return
        files.sortedBy { Disk.fs.metadataOrNull(it)?.lastModifiedAtMillis ?: 0L }
            .take(files.size - MAX_FILES)
            .forEach { Disk.fs.delete(it, mustExist = false) }
    }
}
